package com.github.jankoran90.showlyfin.feature.listen.ui

import com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * SLOVO-KIDS-EPISODE (2026-08-15, user „šikovný skript", dynamicky/autonomně) — automatická detekce
 * SÉRIE uvnitř epizod JEDNOHO vlastního zdroje (RSS/YouTube) z názvu epizody, např. podcast „Na
 * Výbornou" vydává segmenty „Ďábelský káry: …", „Strašidelná noc: …", „Černá vysílačka: …",
 * „Nedokončená dobrodružství N. část: …" — každý název před dvojtečkou = kandidát na sérii. Čistě
 * heuristika nad texty, ŽÁDNÝ perzistovaný stav → nové epizody se samy zařadí, jakmile název sedí.
 */
internal object PodcastEpisodeSeriesGrouping {

    internal sealed interface EpisodeShelfItem<T> {
        data class Standalone<T>(val item: T) : EpisodeShelfItem<T>
        data class SeriesGroup<T>(val slug: String, val title: String, val members: List<T>) : EpisodeShelfItem<T>
    }

    /**
     * Kandidátní název série z titulku: „(tag) Název: zbytek" → „Název" (tag typu „(audiobonus)"/
     * „(video, plná verze)" na začátku se ignoruje). Číslovaný díl v prefixu („8. část, závěrečná",
     * „, 3.část") se odsekne, ať různě číslované díly TÉŽE série spadnou do STEJNÉHO klíče. Bez
     * dvojtečky nebo příliš krátký/dlouhý prefix = žádná série (jednorázová epizoda, ne segment).
     */
    fun detectSeriesTitle(rawTitle: String): String? {
        val stripped = rawTitle.replace(Regex("^\\([^)]*\\)\\s*"), "")
        val colonIdx = stripped.indexOf(':')
        if (colonIdx < 1) return null
        val prefix = stripped.substring(0, colonIdx).trim()
            .replace(Regex(",?\\s*\\d+\\.\\s*(?:část|díl|dil)\\b.*$", RegexOption.IGNORE_CASE), "")
            .trim()
        return prefix.takeIf { it.length in 3..60 }
    }

    /** Normalizovaný slug názvu série (malá písmena, bez diakritiky, jen a-z0-9-) — stabilní group-by klíč. */
    fun seriesSlug(seriesTitle: String): String {
        val noDiacritics = Normalizer.normalize(seriesTitle.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noDiacritics.replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "serie" }
    }

    /**
     * Seskupí epizody do sérií (min. [minSize] členů, jinak zůstanou samostatné epizody). Pořadí
     * zachovává pozici PRVNÍHO výskytu série ve vstupu — feed bývá newest-first, takže série se
     * zobrazí na pozici svého nejnovějšího dílu.
     */
    fun <T> group(
        items: List<T>,
        titleOf: (T) -> String,
        minSize: Int = 2,
        // Slovo 2026-10-13: ČT řady nejsou v názvu dílu → volající umí dodat vlastní název série.
        seriesTitleOf: (T) -> String? = { detectSeriesTitle(titleOf(it)) },
    ): List<EpisodeShelfItem<T>> {
        val bySlug = LinkedHashMap<String, MutableList<T>>()
        val titleBySlug = HashMap<String, String>()
        val firstIndex = HashMap<String, Int>()
        val standalone = mutableListOf<Pair<Int, T>>()
        items.forEachIndexed { idx, item ->
            val seriesTitle = seriesTitleOf(item)
            if (seriesTitle == null) {
                standalone += idx to item
            } else {
                val slug = seriesSlug(seriesTitle)
                bySlug.getOrPut(slug) { mutableListOf() }.add(item)
                titleBySlug.putIfAbsent(slug, seriesTitle)
                firstIndex.putIfAbsent(slug, idx)
            }
        }
        val positioned = mutableListOf<Pair<Int, EpisodeShelfItem<T>>>()
        standalone.forEach { (idx, item) -> positioned += idx to EpisodeShelfItem.Standalone(item) }
        bySlug.forEach { (slug, members) ->
            val idx = firstIndex.getValue(slug)
            if (members.size >= minSize) {
                positioned += idx to EpisodeShelfItem.SeriesGroup(slug, titleBySlug.getValue(slug), members)
            } else {
                members.forEach { item -> positioned += idx to EpisodeShelfItem.Standalone(item) }
            }
        }
        return positioned.sortedBy { it.first }.map { it.second }
    }

    private val numberedRegex = Regex("^\\s*(\\d{1,3})\\s*/\\s*(\\d{1,3})\\b")

    /** „3/18 Název" → (3, 18); jinak null. ČT čísluje díly konečných seriálů takhle. */
    fun numberedPart(title: String): Pair<Int, Int>? =
        numberedRegex.find(title)?.let { m -> m.groupValues[1].toInt() to m.groupValues[2].toInt() }

    /**
     * Slovo 2026-10-13 (user „Po jedné stopě, Trabantem… jako audioknihy") — název série ČT dílu:
     * 1) ČT řada ze serveru („Po jedné stopě do Afriky I"); 2) číslovaný díl „N/M" bez řady → celý
     * pořad je jeden seriál (víc různých M = víc seriálů → „Pořad (M dílů)"); 3) prefix před dvojtečkou.
     */
    fun ctvSeriesTitleOf(
        episodes: List<com.github.jankoran90.showlyfin.data.uploader.model.CtvEpisode>,
        showTitle: String,
    ): (com.github.jankoran90.showlyfin.data.uploader.model.CtvEpisode) -> String? {
        val totals = episodes.filter { it.seasonTitle.isNullOrBlank() }
            .mapNotNull { numberedPart(it.title)?.second }.toSet()
        return { ep ->
            ep.seasonTitle?.takeIf { it.isNotBlank() }
                ?: numberedPart(ep.title)?.let { (_, total) -> if (totals.size <= 1) showTitle else "$showTitle ($total dílů)" }
                ?: detectSeriesTitle(ep.title)
        }
    }

    /**
     * Pořadí kapitol knihy ze série: „N/M" číslo dílu, jinak datum vydání vzestupně, jinak obrácené
     * pořadí feedu (feedy jsou od nejnovějšího). Vrací nový seznam, vstup nemění.
     * [feedAscending] = feed už je v pořadí knihy (nahrávka z fóra: stopy podle souborů, všechny se
     * stejným datem) → nech ho, jak je (tester F4: kapitoly z fóra hrály 14 → 1).
     */
    fun <T> chapterOrder(members: List<T>, titleOf: (T) -> String, dateOf: (T) -> String?, feedAscending: Boolean = false): List<T> {
        if (feedAscending) return members.toList()
        val indexed = members.withIndex().toList()
        val allNumbered = members.all { numberedPart(titleOf(it)) != null }
        val sorted = if (allNumbered) {
            indexed.sortedBy { numberedPart(titleOf(it.value))!!.first }
        } else {
            indexed.sortedWith(
                compareBy<IndexedValue<T>> { PodcastTimelineViewModel.parseEpisodeDate(dateOf(it.value)) ?: Long.MAX_VALUE }
                    .thenByDescending { it.index },
            )
        }
        return sorted.map { it.value }
    }

    /**
     * Composite klíč série pro [com.github.jankoran90.showlyfin.core.domain.ProfileConfig.
     * visibleForKidsSourceKeys] — vedle klíčů celého zdroje (`type:ref`) nese i konkrétní sérii
     * (`type:ref#series:slug|Titulek`). Titulek uložen NEkódovaný (JSON string, plný Unicode bez
     * problému) → dětská obrazovka umí kartu popsat BEZ dalšího síťového dotazu na epizody.
     */
    fun buildSeriesKey(sourceKey: String, seriesTitle: String): String =
        "$sourceKey#series:${seriesSlug(seriesTitle)}|$seriesTitle"

    /**
     * WATCHDOG (2026-08-15, user „sbalené s datem posledního dílu, řazené sestupně") — nejnovější
     * datum mezi členy série (ms epoch), pro řazení tlačítka „Jen série". [dateOf] extrahuje syrový
     * datum string z konkrétního typu epizody (`RssEpisode.date`/`YtEpisode.uploadDate`/…).
     */
    fun <T> latestDateMs(members: List<T>, dateOf: (T) -> String?): Long? =
        members.mapNotNull { PodcastTimelineViewModel.parseEpisodeDate(dateOf(it)) }.maxOrNull()

    /** ms epoch → „d. M. yyyy" pro [PodcastSeriesRow] popisek. */
    fun formatSeriesDate(ms: Long): String = SimpleDateFormat("d. M. yyyy", Locale("cs")).format(ms)

    data class ParsedSeriesKey(val sourceKey: String, val slug: String, val title: String)

    /** Totožnost série = zdroj + zkratka (název za „|“ se může lišit, dítě má přístup podle zkratky). */
    fun seriesIdentity(key: String): Pair<String, String>? = parseSeriesKey(key)?.let { it.sourceKey to it.slug }

    /** Prohlídka P1: je série [key] schválená — i pod klíčem s jiným názvem (dřív rodič viděl „Zobrazit dětem“). */
    fun hasSeries(keys: Set<String>, key: String): Boolean {
        if (key in keys) return true
        val id = seriesIdentity(key) ?: return false
        return keys.any { seriesIdentity(it) == id }
    }

    /** null = [key] není klíč série (je to klíč celého zdroje, nebo nevalidní formát). */
    fun parseSeriesKey(key: String): ParsedSeriesKey? {
        val marker = "#series:"
        val markerIdx = key.indexOf(marker)
        if (markerIdx < 0) return null
        val sourceKey = key.substring(0, markerIdx)
        val rest = key.substring(markerIdx + marker.length)
        val pipeIdx = rest.indexOf('|')
        if (pipeIdx < 0) return null
        return ParsedSeriesKey(sourceKey, rest.substring(0, pipeIdx), rest.substring(pipeIdx + 1))
    }

    /**
     * BUG (2026-09-04, user screenshot „Líbilo by se mi kdyby ty rozposlouchané byly pinned at the
     * top"): rozkoukané/rozposlouchané epizody napřed (stabilní pořadí mezi sebou navzájem — [isPinned]
     * samo o sobě neurčuje řazení uvnitř přišpendlené skupiny, jen KDO tam patří), zbytek beze změny
     * pořadí za nimi. Skupina (SeriesGroup) se přišpendlí, pokud je rozkoukaný KTERÝKOLI člen — sbalená
     * karta série tak pozná, že je uvnitř něco rozečteného, aniž bych rozbaloval.
     */
    fun <T> pinInProgress(items: List<EpisodeShelfItem<T>>, isPinned: (T) -> Boolean): List<EpisodeShelfItem<T>> {
        val (pinned, rest) = items.partition { item ->
            when (item) {
                is EpisodeShelfItem.Standalone -> isPinned(item.item)
                is EpisodeShelfItem.SeriesGroup -> item.members.any(isPinned)
            }
        }
        return if (pinned.isEmpty()) items else pinned + rest
    }

    /** Flat-list varianta [pinInProgress] pro obrazovky bez shelf groupingu (seriesFilter scope). */
    fun <T> pinInProgressFlat(items: List<T>, isPinned: (T) -> Boolean): List<T> {
        val (pinned, rest) = items.partition(isPinned)
        return if (pinned.isEmpty()) items else pinned + rest
    }
}
