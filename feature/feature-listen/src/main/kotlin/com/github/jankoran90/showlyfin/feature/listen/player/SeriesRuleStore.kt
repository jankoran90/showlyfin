package com.github.jankoran90.showlyfin.feature.listen.player

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.github.jankoran90.showlyfin.feature.listen.ui.PodcastEpisodeSeriesGrouping
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Slovo 2026-10-13 (user „vybrané pořady nebo balíčky v nich dodatečně převést na kapitoly série" →
 * „Chci to") — RUČNÍ kniha v pořadu: díly, jejichž název obsahuje [SeriesRule.match], tvoří knihu
 * [SeriesRule.title]. Pravidlo místo seznamu dílů → sama pobere i budoucí (a později dotažené starší) díly.
 * Ruční pravidlo má přednost před automatickou detekcí série. Ukládá se v telefonu (traktPreferences).
 */
data class SeriesRule(val title: String, val match: String)

@Singleton
class SeriesRuleStore @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
    private val profiles: Provider<ProfileRepository>,
) {
    private val _rules = MutableStateFlow(load())
    /** sourceKey (`rss:…`, `youtube:…`, `ctv:…`) → pravidla knih toho pořadu. */
    val rules: StateFlow<Map<String, List<SeriesRule>>> = _rules.asStateFlow()

    /** Název ruční knihy pro díl [episodeTitle] ve zdroji [sourceKey], nebo null. */
    fun titleFor(sourceKey: String, episodeTitle: String): String? {
        val hay = fold(episodeTitle)
        return _rules.value[sourceKey]?.firstOrNull { it.match.isNotBlank() && hay.contains(fold(it.match)) }?.title
    }

    /**
     * Tester 2.0.6 (P2): ruční kniha žije jen v telefonu, kde vznikla — dítě na svém telefonu (i emulátor) pak
     * u schválené série neuvidělo žádný díl (Na Výbornou › „Audiokniha Nedokončená dobrodružství“ bez dvojtečky,
     * automatika sérii nepozná). Schválená série (z configu KTERÉHOKOLI profilu v telefonu — rodič i dítě vidí
     * stejné zařazení) proto slouží jako POSLEDNÍ možnost: jen díl, který jinak do žádné série nepatří (revize:
     * díl jiné série se nesmí přesunout do schválené), a jen když název dá stejný slug jako schválení.
     */
    fun approvedTitleFor(sourceKey: String, episodeTitle: String): String? {
        ensureApprovedWatch()
        val list = _approved.value[sourceKey] ?: return null
        val hay = fold(episodeTitle)
        // Revize: překryv názvů („Příběh“ × „Příběh lesa“) → nejdelší (nejkonkrétnější) shoda.
        return list.filter { hay.contains(fold(it.match)) }.maxByOrNull { it.match.length }?.title
    }

    private val _approved = MutableStateFlow<Map<String, List<SeriesRule>>>(emptyMap())
    /** Schválené série dětí jako pravidla (zdroj → pravidla) — klíč pro přepočet zařazení v obrazovkách. */
    val approvedRules: StateFlow<Map<String, List<SeriesRule>>>
        get() { ensureApprovedWatch(); return _approved.asStateFlow() }
    private val watching = java.util.concurrent.atomic.AtomicBoolean(false)
    private val loaded = MutableStateFlow(false)
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    /** Revize 2.0.7 (P1): synchronizace stažení dětí čeká na první načtení schválených sérií (studený start). */
    suspend fun awaitApproved() {
        ensureApprovedWatch()
        kotlinx.coroutines.withTimeoutOrNull(5_000) { loaded.first { it } }
    }

    private fun build(keys: Sequence<String>) = keys
        .mapNotNull { PodcastEpisodeSeriesGrouping.parseSeriesKey(it) }
        .filter { it.title.length >= 3 && PodcastEpisodeSeriesGrouping.seriesSlug(it.title) == it.slug }
        .groupBy({ it.sourceKey }, { SeriesRule(it.title, it.title) })
        .mapValues { (_, v) -> v.distinctBy { it.title } }

    private fun ensureApprovedWatch() {
        if (!watching.compareAndSet(false, true)) return
        // Hned aspoň aktivní profil (dítě má schválení ve svém configu), všechny profily dorazí z DB.
        runCatching { _approved.value = build(profiles.get().activeConfig.value.visibleForKidsSourceKeys.asSequence()) }
        scope.launch {
            profiles.get().observeAll().collect { list ->
                _approved.value = build(list.asSequence().flatMap { ProfileConfig.fromJson(it.configJson).visibleForKidsSourceKeys.asSequence() })
                loaded.value = true
            }
        }
    }

    /** Přidá nebo přepíše (stejný název) pravidlo knihy. */
    fun put(sourceKey: String, rule: SeriesRule) = update(sourceKey) { list ->
        list.filterNot { it.title.equals(rule.title, ignoreCase = true) } + rule
    }

    fun remove(sourceKey: String, title: String) = update(sourceKey) { list ->
        list.filterNot { it.title.equals(title, ignoreCase = true) }
    }

    private fun update(sourceKey: String, change: (List<SeriesRule>) -> List<SeriesRule>) {
        val next = _rules.value.toMutableMap()
        val list = change(next[sourceKey].orEmpty())
        if (list.isEmpty()) next.remove(sourceKey) else next[sourceKey] = list
        _rules.value = next
        prefs.edit().putString(KEY, serialize(next)).apply()
    }

    private fun load(): Map<String, List<SeriesRule>> = runCatching {
        val root = JSONObject(prefs.getString(KEY, null) ?: return emptyMap())
        root.keys().asSequence().associateWith { key ->
            val arr = root.getJSONArray(key)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SeriesRule(o.optString("title"), o.optString("match"))
            }.filter { it.title.isNotBlank() && it.match.isNotBlank() }
        }
    }.getOrElse { emptyMap() }

    private fun serialize(map: Map<String, List<SeriesRule>>): String {
        val root = JSONObject()
        map.forEach { (key, list) ->
            root.put(key, JSONArray().apply { list.forEach { put(JSONObject().put("title", it.title).put("match", it.match)) } })
        }
        return root.toString()
    }

    /** Porovnání bez ohledu na velikost písmen a diakritiku („Mezi svety" najde „Mezi světy"). */
    private fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private companion object {
        const val KEY = "slovo_series_rules"
    }
}
