package com.github.jankoran90.showlyfin.feature.listen.search

import android.content.Context
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.SavedWorkRef
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hry a humor v knihovně (user 2026-12-14 19:35–19:41: „ukládat do knihovny rozhlasové hry“, „jen rozhl. hry“,
 * „Humor dej“; četba a povídky patří do Knih, pohádky jen dětem). Dílo z Procházet ([SourceSearchResult] s `kat`)
 * se ukládá per profil v telefonu, nejnovější první; otevře se stejně jako z Procházet.
 */
@Singleton
class SavedWorksStore @Inject constructor(
    @ApplicationContext context: Context,
    profileRepository: ProfileRepository,
    private val sources: PodcastSourcesRepository,
) {
    private val prefs = context.getSharedPreferences("slovo_saved_works", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val type = object : TypeToken<List<SourceSearchResult>>() {}.type
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var profileKey: String? = null
    @Volatile private var refreshedAt = 0L
    @Volatile private var refreshedKey: String? = null
    /** Dětský profil (ne admin): záložku Hry a humor nemá → nic neukládat (revize P2 1.0.133). */
    @Volatile var kids = false
        private set

    private val _works = MutableStateFlow<List<SourceSearchResult>>(emptyList())
    val works: StateFlow<List<SourceSearchResult>> = _works.asStateFlow()

    init {
        scope.launch {
            profileRepository.activeProfile
                .map { p -> p?.profileUuid?.takeIf { uuid -> uuid.isNotBlank() } to (p?.isAdmin == false) }
                .distinctUntilChanged()
                .collect { (key, isKids) ->
                    // Revize P1: klíč profilu a jeho seznam měň naráz se zápisem (toggle je @Synchronized na tomtéž
                    // zámku) — jinak by toggle mezi nimi uložil seznam předchozího profilu pod nový.
                    val loaded = key?.let(::load).orEmpty()
                    synchronized(this@SavedWorksStore) {
                        profileKey = key
                        kids = isKids
                        _works.value = loaded
                    }
                    refreshFromServer()          // i při přepnutí profilu (revize P2)
                }
        }
    }

    private fun load(key: String): List<SourceSearchResult> = runCatching {
        prefs.getString("p:$key", null)?.let { gson.fromJson<List<SourceSearchResult>>(it, type) }.orEmpty()
    }.onFailure { Timber.w(it, "[HRY] čtení selhalo") }.getOrDefault(emptyList())

    fun isSaved(ref: String?): Boolean = ref != null && _works.value.any { it.ref == ref }

    /** Uložené dílo: podle ref, jinak podle názvu a autora — ref se mění, když server dohledá úplnější verzi
     *  (user 2026-12-15 14:19: „po přidání zpět už není vidět v knihovně“; detail ukazoval „Do knihovny“). */
    private fun match(work: SourceSearchResult): SourceSearchResult? =
        _works.value.firstOrNull { it.ref == work.ref }
            ?: identity(work)?.let { id -> _works.value.firstOrNull { identity(it) == id } }

    /** Jen odebrat (potvrzení v knihovně): nikdy nepřidá, i kdyby se mezitím přepnul profil (revize P2). */
    @Synchronized
    fun remove(work: SourceSearchResult) {
        val key = profileKey ?: return
        // Prohlídka P3: shoda jako u toggle (ref, jinak název + autor) — ref se mezitím mohl změnit.
        val found = match(work) ?: return
        val list = _works.value.filterNot { it === found }
        _works.value = list
        prefs.edit().putString("p:$key", gson.toJson(list)).apply()
        Timber.i("[HRY] odebráno %s (%s)", work.title, work.ref)
    }

    /** Uloží / odebere dílo; vrací true = teď je v knihovně, null = nejde uložit (jiná kategorie, bez profilu). */
    @Synchronized
    fun toggle(work: SourceSearchResult): Boolean? {
        val key = profileKey ?: return null
        val found = match(work)
        val exists = found != null
        if (!exists && (kids || !canSave(work))) return null
        // Důvod shody z „K poslechu zdarma“ do knihovny nepatří.
        val list = if (found != null) _works.value.filterNot { it.ref == found.ref } else listOf(work.copy(matchReason = null, kat = if (work.kat == KAT_POHADKY) KAT_HRY else work.kat)) + _works.value
        Timber.i("[HRY] %s %s (%s)", if (exists) "odebráno" else "uloženo", work.title, work.ref)
        _works.value = list
        prefs.edit().putString("p:$key", gson.toJson(list)).apply()
        return !exists
    }

    /**
     * Obnoví uložená díla podle serveru: obal a „o čem to je“ dohledané později, dohledaná úplnější verze
     * (user 2026-12-15 13:17: „když mám už něco v knihovně, fotka se neaktualizuje, když ji našel v rozhlasových
     * hrách“). Nejvýš 1× za 10 min a profil; chyba sítě = beze změny, dílo, které server nezná, zůstane jak je.
     */
    fun refreshFromServer() {
        val key = profileKey ?: return
        val now = System.currentTimeMillis()
        if (refreshedKey == key && now - refreshedAt < 10 * 60_000L) return
        val snapshot = _works.value.takeIf { it.isNotEmpty() } ?: return
        refreshedKey = key
        refreshedAt = now
        scope.launch {
            // Po dávkách (server bere nejvýš 500 naráz, revize P2); chyba = příště znovu, ne až za 10 min.
            val cards = runCatching {
                snapshot.chunked(200).flatMap { part -> sources.browseCards(part.map { SavedWorkRef(it.ref, it.title) }) }
            }.onFailure { Timber.w(it, "[HRY] obnova karet selhala") }.getOrNull()
            if (cards == null || cards.size != snapshot.size) {
                refreshedAt = 0L
                return@launch
            }
            val fresh = snapshot.indices.mapNotNull { i -> cards[i]?.let { snapshot[i].ref to it } }.toMap()
            synchronized(this@SavedWorksStore) {
                if (profileKey != key) return@launch
                val cur = _works.value
                // Kategorie zůstává uložená (pohádka uložená mezi hry); důvod shody do knihovny nepatří.
                val updated = cur.map { w -> fresh[w.ref]?.copy(kat = w.kat, matchReason = null) ?: w }.distinctBy { it.ref }
                if (updated != cur) {
                    _works.value = updated
                    prefs.edit().putString("p:$key", gson.toJson(updated)).apply()
                    Timber.i("[HRY] obnoveno ${updated.count { it !in cur }} děl")
                }
            }
        }
    }

    companion object {
        const val KAT_HRY = "hry"
        const val KAT_HUMOR = "humor"
        /** Pohádka v Rozhlasových hrách (žánr Pohádka) → uloží se mezi hry (user 2026-12-15 05:21 „chybí dát do knihovny“). */
        const val KAT_POHADKY = "pohadky"

        /** Totožnost díla bez ref: název + první část podtitulku (autor / herci). */
        fun identity(w: SourceSearchResult): String? {
            // Bez autora / herců to není důkaz shody (dvě různá díla téhož názvu, revize P2).
            val who = w.subtitle.orEmpty().substringBefore(" · ").trim().lowercase().ifBlank { return null }
            return w.title.trim().lowercase() + "|" + who
        }

        fun canSave(work: SourceSearchResult?): Boolean =
            work?.kat == KAT_HRY || work?.kat == KAT_HUMOR || work?.kat == KAT_POHADKY
    }
}
