package com.github.jankoran90.showlyfin.data.uploader

import android.content.Context
import android.content.SharedPreferences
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

/**
 * BESPOKE (SHW-95) F3 — jedna položka vlastního hodnocení (1–10 hvězd). [stars] ≥8 = kladný signál
 * kurátorovi (loved), ≤4 = záporný (avoid + tvrdý skryt v „Pro tebe"). [traktId] pro zrcadlení do Traktu
 * (0 = neznámý → jen lokálně). Dedup dle tmdbId (fallback imdbId/traktId).
 */
data class UserRating(
    val tmdbId: Long? = null,
    val imdbId: String? = null,
    val traktId: Long = 0L,
    val type: String = "MOVIE",   // MOVIE | SHOW
    val title: String = "",
    val year: Int? = null,
    val stars: Int = 0,           // 1–10
    val ratedAtMs: Long = 0L,
)

/** Obálka serverového JSONu `{"ratings":[…]}` (endpoint /api/profiles/{key}/ratings). */
private data class RatingsEnvelope(val ratings: List<UserRating> = emptyList())

/**
 * BESPOKE (SHW-95) F3 — úložiště vlastních hodnocení 1–10 hvězd, **synchronizované přes backend** (per-profil,
 * sdílené TV↔telefon). Vzor [FavoritesStore] (server=pravda, union při shodě profilu, adopce při přepnutí,
 * offline chrání lokál). Primární zdroj signálu pro kurátora ([com.github.jankoran90.showlyfin.feature.discover.curator.CuratorLoader.buildTaste])
 * — funguje i offline / bez Traktu; zrcadlení do Traktu řeší volající (RatingViewModel).
 */
@Singleton
class UserRatingStore @Inject constructor(
    @ApplicationContext context: Context,
    private val gson: Gson,
    private val uploaderDs: UploaderRemoteDataSource,
    @param:Named("traktPreferences") private val appPrefs: SharedPreferences,
    private val profileRepository: com.github.jankoran90.showlyfin.core.data.ProfileRepository,
) {
    private val prefs = context.getSharedPreferences("user_ratings", Context.MODE_PRIVATE)
    private val storeKey = "ratings"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<UserRating>> = _items.asStateFlow()

    /** Zámek, poslední synchronizovaný profil (persistovaný) a čekající smazání — viz [ProfileListGuard]. */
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

    /** Dedup klíč položky: tmdbId, fallback imdbId, fallback traktId. */
    private fun keyOf(r: UserRating): String = ratingKey(r.tmdbId, r.imdbId) ?: "trakt_${r.traktId}"

    private fun load(): List<UserRating> {
        val raw = prefs.getString(storeKey, null) ?: return emptyList()
        return runCatching {
            gson.fromJson<List<UserRating>>(raw, object : TypeToken<List<UserRating>>() {}.type)
        }.onFailure { Timber.w(it, "[BESPOKE] ratings parse failed") }.getOrNull() ?: emptyList()
    }

    private fun persist(list: List<UserRating>) {
        _items.value = list
        prefs.edit().putString(storeKey, gson.toJson(list)).apply()
    }

    fun refresh() {
        scope.launch { syncFromServer() }
    }

    /** Hvězdy pro daný titul (1–10) nebo null. */
    fun ratingOf(tmdbId: Long?, imdbId: String?): Int? {
        val k = ratingKey(tmdbId, imdbId) ?: return null
        return _items.value.firstOrNull { ratingKey(it.tmdbId, it.imdbId) == k }?.stars
    }

    /** Ohodnoť titul (přepíše dřívější hodnocení téhož titulu). [stars] mimo 1–10 se ignoruje. */
    fun rate(rating: UserRating) {
        if (rating.stars !in 1..10) return
        val key = profileKey(); ensureOwner(key)
        val k = keyOf(rating.copy(ratedAtMs = 0))
        val without = _items.value.filterNot { keyOf(it) == k }
        guard.markAdded(key, k)
        persist(listOf(rating.copy(ratedAtMs = System.currentTimeMillis())) + without)
        pushToServer(key)
    }

    /** Zruš hodnocení titulu. */
    fun clear(tmdbId: Long?, imdbId: String?) {
        val k = ratingKey(tmdbId, imdbId) ?: return
        val key = profileKey(); ensureOwner(key)
        _items.value.filter { ratingKey(it.tmdbId, it.imdbId) == k }.forEach { guard.markRemoved(key, keyOf(it)) }
        persist(_items.value.filterNot { ratingKey(it.tmdbId, it.imdbId) == k })
        pushToServer(key)
    }

    /**
     * BEZPEČNÝ sync (vzor [FavoritesStore], pravidla [ProfileListGuard]): přepnutý profil → lokál hned
     * pryč; jinak UNION dle klíče (lokál = novější zápisy má přednost) bez lokálně smazaných.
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
            val server = parseServer(uploaderDs.getProfileRatings(base, cookie, key)) ?: return@withLock
            val seen = HashSet<String>()
            var removed: Set<String> = emptySet()
            val merged = synchronized(guard.lock) {
                if (!guard.owns(key)) return@withLock  // lokál mezitím připadl jinému profilu
                // Náhrobky číst pod týmž zámkem jako lokál: odebrání mezi snímkem a sjednocením by položku vrátilo (revize 2.0.5).
                removed = guard.removedSnapshot(key)
                // Aktivní je už jiný profil (sběrač ho ještě nezpracoval): sync nic nezapíše; push změny
                // profilu [key] smí jen na server, lokál nechá být.
                if (profileKey() != key && pushFor == null) return@withLock
                (_items.value + server.filterNot { keyOf(it) in removed }).filter { seen.add(keyOf(it)) }
                    .also { if (profileKey() == key) persist(it) }
            }
            if (pushFor != null || merged.toSet() != server.toSet()) {  // i stejný počet s jiným obsahem (offline −1/+1)
                if (pushNow(key, base, cookie, merged)) guard.confirmPushed(key, removed)
            }
        }.onFailure { Timber.w(it, "[BESPOKE] sync hodnocení selhal") }
    }

    private fun parseServer(raw: String?): List<UserRating>? {
        if (raw == null) return null
        return runCatching { gson.fromJson(raw, RatingsEnvelope::class.java)?.ratings ?: emptyList() }
            .onFailure { Timber.w(it, "[BESPOKE] parse server ratings") }.getOrNull()
    }

    /** @return true = server PUT přijal. */
    private suspend fun pushNow(key: String, base: String, cookie: String, list: List<UserRating>): Boolean =
        runCatching {
            uploaderDs.putProfileRatings(base, cookie, key, gson.toJson(RatingsEnvelope(list)))
        }.onFailure { Timber.w(it, "[BESPOKE] push hodnocení selhal") }.isSuccess

    /**
     * PUT nahradí na serveru CELÝ seznam → po lokální změně jde stejnou cestou jako sync (GET, sjednocení,
     * PUT pod zámkem). Dřív slepý PUT: na novém/offline zařízení jedno hodnocení smazalo zbytek, hodnocení
     * dospělého se po neúspěšném syncu zapsala Matymu a pozdější starší PUT přepsal novější.
     */
    private fun pushToServer(key: String) {
        if (key.isBlank()) return
        scope.launch { syncFromServer(pushFor = key) }
    }

    /** Lokál patří profilu [key]; patřil-li jinému, vyprázdni ho hned (i offline) — viz [ProfileListGuard]. */
    private fun ensureOwner(key: String = profileKey()) {
        guard.ensureOwner(key) { persist(emptyList()) }
    }

    private companion object {
        const val KEY_LAST_PROFILE = "user_ratings_last_profile"
        const val LOG_TAG = "[BESPOKE] hodnocení:"
    }
}

/** Sdílený dedup/lookup klíč hodnocení: tmdbId, fallback imdbId. null = titul bez id. */
fun ratingKey(tmdbId: Long?, imdbId: String?): String? =
    tmdbId?.takeIf { it > 0L }?.let { "t$it" } ?: imdbId?.takeIf { it.isNotBlank() }?.let { "i$it" }
