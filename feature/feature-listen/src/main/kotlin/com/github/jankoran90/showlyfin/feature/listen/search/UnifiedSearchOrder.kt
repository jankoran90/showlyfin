package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import com.github.jankoran90.showlyfin.core.domain.normalizeForSearch
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatTop
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import com.github.jankoran90.showlyfin.feature.listen.books.serie.SerieResultRow

/**
 * Pořadí skupin výsledků Hledat a skupiny vyčleněné z [UnifiedSearchScreen] (strop velikosti souboru).
 *
 * User 2026-12-18: pořadí ve „Vše“ podle toho, co dotaz trefil. Je-li nejlepší shoda autor (nebo kniha / série),
 * jdou napřed jeho knihy, série a nahrávky k poslechu; cizí pořady o něm (Podcasty k odběru, díly pořadů)
 * až za nimi. Jinak (herec, nic) zůstává dosavadní pořadí polic = pořadí [SearchGroup].
 */
internal fun groupOrder(top: HledatTop?): List<SearchGroup> = when (top) {
    is HledatTop.Autor, is HledatTop.Kniha, is HledatTop.Serie -> BOOKS_FIRST
    else -> DEFAULT_ORDER
}

private val DEFAULT_ORDER = SearchGroup.entries.filter { it != SearchGroup.ALL }

private val BOOKS_FIRST = listOf(
    SearchGroup.MINE, SearchGroup.KNIHY, SearchGroup.SERIE, SearchGroup.FORUM, SearchGroup.BOOKS, SearchGroup.SPOKEN,
    SearchGroup.AUDIOTEKA, SearchGroup.AUTORI, SearchGroup.LIDE, SearchGroup.NEW, SearchGroup.EPISODES, SearchGroup.ALBUMS,
)

/**
 * Série do police: bez dvojic stejného jména (Databáze knih i Wikidata) a ve „Vše“ bez série, která je nahoře
 * jako nejlepší shoda (tester: „Série X“ dvakrát; stejně jako autor nahoře se v Autorech neopakuje).
 */
internal fun shelfSeries(hits: List<Serie>, top: HledatTop?, all: Boolean): List<Serie> {
    val topSerie = (top as? HledatTop.Serie)?.takeIf { all }
    return hits.distinctBy { it.nazev.normalizeForSearch() + "|" + it.autor.orEmpty().normalizeForSearch() }
        .filterNot { topSerie != null && (it.id == topSerie.id || it.nazev.normalizeForSearch() == topSerie.nazev.normalizeForSearch()) }
}

/**
 * Obal série: od serveru (obal série / prvního dílu, který obal má), jinak nejnižší díl té série z knihovny
 * („Harry Potter #1“ z Audiobookshelf).
 */
internal fun serieCover(s: Serie, library: List<Audiobook>): String? {
    s.obal?.let { return it }
    s.dily.firstNotNullOfOrNull { it.obal }?.let { return it }
    val name = s.nazev.normalizeForSearch()
    return library.filter { b -> b.coverUrl != null && b.seriesName?.substringBefore(" #")?.trim()?.normalizeForSearch() == name }
        .minByOrNull { b -> b.seriesSequence?.toDoubleOrNull() ?: b.seriesName?.substringAfter(" #", "")?.trim()?.toDoubleOrNull() ?: Double.MAX_VALUE }
        ?.coverUrl
}

internal fun LazyListScope.serieGroup(
    series: List<Serie>,
    total: Int,
    library: List<Audiobook>,
    onMore: (() -> Unit)?,
    onOpen: (Serie) -> Unit,
) {
    if (series.isEmpty()) return
    item(key = "h-serie") { ShelfHeader("Série", total, false, onMore) }
    items(series, key = { "serie-" + it.id }) { s -> SerieResultRow(s, serieCover(s, library)) { onOpen(s) } }
}

internal fun LazyListScope.forumGroup(
    forum: List<WfRecording>,
    total: Int,
    loading: Boolean,
    onMore: (() -> Unit)?,
    onOpen: (WfRecording) -> Unit,
    onAddToLibrary: (WfRecording) -> Unit,
    onPlay: ((WfRecording) -> Unit)? = null,
) {
    if (!loading && forum.isEmpty()) return
    item(key = "h-forum") { ShelfHeader("Ke stažení z fóra", total.takeIf { !loading }, loading, onMore) }
    items(forum, key = { "wf" + it.id }) { rec ->
        WarforumRow(rec, onOpen = { onOpen(rec) }, onAddToLibrary = { onAddToLibrary(rec) }, onPlay = onPlay?.let { p -> { p(rec) } })
    }
}

/** Shoda autora: aspoň jedno slovo jména (≥ 3 znaky, bez diakritiky) společné; bez autora shoda není. */
internal fun sameAuthor(a: String?, b: String?): Boolean {
    fun words(t: String?) = t?.normalizeForSearch()?.split(' ', ',', '.', '&')?.filter { it.length >= 3 }?.toSet().orEmpty()
    val wb = words(b)
    return words(a).any { it in wb }
}

/** Knihy podle názvu, autora, interpreta i série; shoda na začátku názvu první.
 *  N63: běží v kompozici při každém písmenu → každé pole se normalizuje jednou, ne při každém porovnání řazení. */
internal fun matchBooks(books: List<Audiobook>, norm: String): List<Audiobook> = books
    .mapNotNull { b ->
        val title = b.title.normalizeForSearch()
        val hit = title.contains(norm) ||
            listOfNotNull(b.author, b.narrator, b.seriesName).any { it.normalizeForSearch().contains(norm) }
        if (hit) Triple(b, title.startsWith(norm), title.contains(norm)) else null
    }
    .sortedWith(
        compareByDescending<Triple<Audiobook, Boolean, Boolean>> { it.second }
            .thenByDescending { it.third }
            .thenByDescending { it.first.lastUpdate ?: 0L },
    )
    .map { it.first }
