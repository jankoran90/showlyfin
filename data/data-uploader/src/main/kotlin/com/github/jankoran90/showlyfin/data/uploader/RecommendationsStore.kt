package com.github.jankoran90.showlyfin.data.uploader

import android.content.Context
import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.core.domain.MediaItem
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/** Obálka serverového JSONu `{"recommendations":[…]}` (endpoint /api/profiles/{key}/recommendations). */
private data class RecommendationsEnvelope(val recommendations: List<MediaItem> = emptyList())

/**
 * BESPOKE (SHW-95) F2 — perzistentní AKUMULACE kurátorské sekce „Pro tebe", **synchronizovaná přes backend**.
 *
 * Nahrazuje dřívější lokální `ForYouAccumulationStore` (core-domain, prefs per-ZAŘÍZENÍ, bez syncu) → TV a
 * telefon teď sdílí jeden rostoucí seznam per-profil a přežije i čistý reinstall (server = zdroj pravdy).
 * Vzor = [FavoritesStore] (bezpečný sync: union při shodě profilu, adopce serveru při přepnutí, offline chrání
 * lokál), rozšířený o akumulační merge kurátorských snímků:
 *  - Kurátor ([com.github.jankoran90.showlyfin.feature.discover.curator.CuratorLoader]) vrací při každém
 *    načtení jen aktuální snímek (~60 dle vkusu); [accumulate] ho MERGuje s dřívějšími (dedup, strop) →
 *    doporučené filmy se hromadí místo aby při obměně vkusu/profilu mizely.
 *  - Prázdný `fresh` (kurátor vypnutý / studený vkus / mozek down) akumulaci NEMAŽE.
 *  - Strop [CAP]; při přetečení se ořízne NEJSTARŠÍ (začátek seznamu), nejnovější na konci.
 *
 * [MediaItem] je čistá data class → serializace přímo přes [Gson] (computed gettery `displayTitle`/`posterUrl`
 * se neserializují).
 *
 * **Per-profil izolace** přes `jellyfin_user_id` (shodně s [FavoritesStore]); přepnutí profilu adoptuje jeho
 * vlastní serverový seznam. Reaktivní [items] (StateFlow) → sekce se aktualizuje okamžitě.
 */
@Singleton
class RecommendationsStore @Inject constructor(
    @ApplicationContext context: Context,
    private val gson: Gson,
    private val uploaderDs: UploaderRemoteDataSource,
    @param:Named("traktPreferences") private val appPrefs: SharedPreferences,
    private val profileRepository: com.github.jankoran90.showlyfin.core.data.ProfileRepository,
) {
    private val prefs = context.getSharedPreferences("for_you_recommendations", Context.MODE_PRIVATE)
    private val storeKey = "recommendations"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    /** Persistovaný poslední synchronizovaný profil (detekce přepnutí vs. shoda; vzor FavoritesStore). */
    private val guard = ProfileListGuard(appPrefs, KEY_LAST_PROFILE)

    init {
        // 🔴 2026-08-26 — stejný vzor jako WorkingSourceStore (viz jeho komentář u initu): jednorázový
        // sync jen při startu procesu appky NEreagoval na přepnutí profilu. Fix = reaktivní sync na
        // KAŽDOU reálnou změnu aktivního profilu.
        scope.launch {
            profileRepository.activeProfile
                .map { it?.id }
                .distinctUntilChanged()
                .collectLatest { id -> if (id != null) { ensureOwner(); syncFromServer() } }
        }
    }

    private fun profileKey(): String = appPrefs.getString("jellyfin_user_id", "").orEmpty()
    private fun baseUrl(): String = appPrefs.getString("uploader_base_url", "").orEmpty()
    private fun cookie(): String = appPrefs.getString("uploader_session_cookie", "").orEmpty()

    /** Dedup klíč: tmdbId+type (kurátor plní tmdbId), fallback traktId. */
    private fun keyOf(m: MediaItem): String =
        m.tmdbId?.takeIf { it > 0L }?.let { "${m.type.name}_$it" } ?: "trakt_${m.traktId}"

    private fun load(): List<MediaItem> {
        val raw = prefs.getString(storeKey, null) ?: return emptyList()
        return runCatching {
            gson.fromJson<List<MediaItem>>(raw, object : TypeToken<List<MediaItem>>() {}.type)
        }.onFailure { Timber.w(it, "[BESPOKE] recommendations parse failed") }.getOrNull() ?: emptyList()
    }

    private fun persist(list: List<MediaItem>) {
        _items.value = list
        prefs.edit().putString(storeKey, gson.toJson(list)).apply()
    }

    /** Dotáhni doporučení aktuálního profilu ze serveru (server = zdroj pravdy). Volá se z UI (sekce open). */
    fun refresh() {
        scope.launch { syncFromServer() }
    }

    /** Sekvenční varianta [refresh] — volající počká, než se dorovná profil, a teprve pak [accumulate]. */
    suspend fun syncNow() = syncFromServer()

    /**
     * Slouči čerstvý snímek kurátora s akumulovaným seznamem (dedup + strop + nové na konec), ulož lokálně
     * i na server, vrať výsledek. Prázdný `fresh` = akumulaci nemaže (vrátí stávající).
     */
    fun accumulate(fresh: List<MediaItem>): List<MediaItem> {
        val key = profileKey(); ensureOwner(key)
        val existing = _items.value
        if (fresh.isEmpty()) return existing

        val result = ArrayList(existing)
        val seen = HashSet<String>(existing.size + fresh.size)
        existing.forEach { seen.add(keyOf(it)) }
        var added = false
        for (item in fresh) {
            if (seen.add(keyOf(item))) { result.add(item); added = true; guard.markAdded(key, keyOf(item)) }
        }
        val capped = capTo(result, key)
        if (added || capped.size != existing.size) {
            persist(capped)
            pushToServer(key)
        }
        return capped
    }

    /**
     * Vyhoď z akumulace tituly, které už uživatel ZNÁ (zhlédnuté / ohodnocené / v „Chci vidět").
     *
     * User 2026-07-31: „měly by mizet filmy zhlédnuté a zhodnocené z Pro tebe. Chuť čaje tam pořád je."
     * Měl pravdu a příčina je v povaze akumulace: filtr „co už znám" běžel jen na ČERSTVÉM snímku
     * kurátora ([CuratorLoader.postProcess]), kdežto tip uložený dřív tu zůstal navždy — i když ho
     * mezitím viděl a dal mu 10/10 (The Taste of Tea, tmdb 15318: zhlédnuto i hodnoceno 2026-02-15).
     * Úklid patří sem, k úložišti — jinak ho každá další cesta čtení obejde.
     */
    fun pruneKnown(knownTmdbIds: Set<Long>): List<MediaItem> {
        val key = profileKey(); ensureOwner(key)
        val existing = _items.value
        if (knownTmdbIds.isEmpty() || existing.isEmpty()) return existing
        val (gone, kept) = existing.partition { it.tmdbId != null && it.tmdbId in knownTmdbIds }
        if (gone.isEmpty()) return existing
        gone.forEach { guard.markRemoved(key, keyOf(it)) }  // jinak by je sjednocení se serverem vrátilo
        persist(kept)
        pushToServer(key)
        return kept
    }

    /**
     * BEZPEČNÝ sync (vzor [FavoritesStore], pravidla [ProfileListGuard]):
     *  - **Přepnutí profilu:** lokál patří jinému profilu → hned pryč (i offline), pak sjednoť se serverem.
     *  - **Stejný profil / první běh:** UNION(lokál, server) bez lokálně odklizených; lokál první = přednost
     *    pořadí při shodě klíče. Liší-li se od serveru (nebo [pushFor] po lokální změně) → PUT.
     *  - Offline / 404 → nesahat na lokál; odpověď pro už neaktivní profil se zahodí.
     */
    private suspend fun syncFromServer(pushFor: String? = null): Unit = guard.mutex.withLock {
        val key = pushFor ?: profileKey(); val base = baseUrl(); val cookie = cookie()
        if (key.isBlank() || base.isBlank()) return@withLock
        if (pushFor == null) {
            ensureOwner(key)
        } else if (!guard.owns(key)) {
            Timber.w("%s změna zahozena — lokál mezitím připadl jinému profilu", LOG_TAG)
            return@withLock
        }
        runCatching {
            val server = parseServer(uploaderDs.getProfileRecommendations(base, cookie, key)) ?: return@withLock
            var removed: Set<String> = emptySet()
            val capped = synchronized(guard.lock) {
                if (!guard.owns(key)) return@withLock  // lokál mezitím připadl jinému profilu
                // Náhrobky číst pod týmž zámkem jako lokál: odebrání mezi snímkem a sjednocením by položku vrátilo (revize 2.0.5).
                removed = guard.removedSnapshot(key)
                // Aktivní je už jiný profil (sběrač ho ještě nezpracoval): sync nic nezapíše; push změny
                // profilu [key] smí jen na server, lokál nechá být.
                if (profileKey() != key && pushFor == null) return@withLock
                val merged = (_items.value + server.filterNot { keyOf(it) in removed }).distinctBy { keyOf(it) }
                capTo(merged, key).also { if (profileKey() == key) persist(it) }
            }
            if (pushFor != null || capped.toSet() != server.toSet()) {  // i stejný počet s jiným obsahem (offline −1/+1)
                if (pushNow(key, base, cookie, capped)) guard.confirmPushed(key, removed)
            }
        }.onFailure { Timber.w(it, "[BESPOKE] sync doporučení selhal") }
    }

    private fun parseServer(raw: String?): List<MediaItem>? {
        if (raw == null) return null
        return runCatching { gson.fromJson(raw, RecommendationsEnvelope::class.java)?.recommendations ?: emptyList() }
            .onFailure { Timber.w(it, "[BESPOKE] parse server recommendations") }.getOrNull()
    }

    /** @return true = server PUT přijal. */
    private suspend fun pushNow(key: String, base: String, cookie: String, list: List<MediaItem>): Boolean =
        runCatching {
            uploaderDs.putProfileRecommendations(base, cookie, key, gson.toJson(RecommendationsEnvelope(list)))
        }.onFailure { Timber.w(it, "[BESPOKE] push doporučení selhal") }.isSuccess

    /** Po lokální změně = sync s vynuceným PUT (zámek, sjednocení, kontrola profilu; dřív slepý souběžný PUT). */
    private fun pushToServer(key: String) {
        if (key.isBlank()) return
        scope.launch { syncFromServer(pushFor = key) }
    }

    /** Lokál patří profilu [key]; patřil-li jinému, vyprázdni ho hned (i offline) — viz [ProfileListGuard]. */
    private fun ensureOwner(key: String = profileKey()) {
        guard.ensureOwner(key) { persist(emptyList()) }
    }

    /**
     * Strop seznamu: ořízne nejstarší (začátek) a označí je jako smazané — jinak by je sjednocení
     * se serverem vrátilo na konec jako „nejnovější" a místo nich vypadly čerstvé tipy (revize 2026-12-19).
     */
    private fun capTo(list: List<MediaItem>, key: String): List<MediaItem> {
        if (list.size <= CAP) return list
        list.take(list.size - CAP).forEach { guard.markRemoved(key, keyOf(it)) }
        return list.takeLast(CAP)
    }

    private companion object {
        /** Strop akumulovaného seznamu; přetečení ořízne nejstarší (začátek). */
        const val CAP = 200
        /** Persistovaný poslední synchronizovaný profil (per-device v trakt_prefs). */
        const val KEY_LAST_PROFILE = "for_you_recommendations_last_profile"
        const val LOG_TAG = "[BESPOKE] doporučení:"
    }
}
