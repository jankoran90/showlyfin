package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import com.github.jankoran90.showlyfin.core.domain.normalizeForSearch
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatTop
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie
import com.github.jankoran90.showlyfin.feature.listen.books.serie.SerieResultRow

/**
 * Pořadí skupin výsledků Hledat a skupiny vyčleněné z [UnifiedSearchScreen] (strop velikosti souboru).
 *
 * User 2026-12-18: pořadí ve „Vše“ podle toho, co dotaz trefil. Je-li nejlepší shoda autor (nebo kniha / série),
 * jdou napřed jeho knihy, série a Ke koupi; cizí pořady o něm (Podcasty, díly pořadů) až za nimi. Jinak (herec,
 * nic) pořadí [SearchGroup]. Katalog #25 RB1: Autoři a Čtou a hrají jsou vždy nahoře jako kruhy (mimo toto pořadí).
 */
internal fun groupOrder(top: HledatTop?): List<SearchGroup> = when (top) {
    is HledatTop.Autor, is HledatTop.Kniha, is HledatTop.Serie -> BOOKS_FIRST
    else -> DEFAULT_ORDER
}

// N97 (user 24. 12. Ano): Ke koupi vždy na konec — nejdřív to, co jde pustit hned.
private val DEFAULT_ORDER = SearchGroup.entries.filter {
    it != SearchGroup.ALL && it != SearchGroup.AUTORI && it != SearchGroup.LIDE && it != SearchGroup.AUDIOTEKA
} + SearchGroup.AUDIOTEKA

private val BOOKS_FIRST = listOf(
    SearchGroup.KNIHY, SearchGroup.SERIE, SearchGroup.EPISODES, SearchGroup.MINE, SearchGroup.NEW,
    SearchGroup.ALBUMS, SearchGroup.AUDIOTEKA,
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
