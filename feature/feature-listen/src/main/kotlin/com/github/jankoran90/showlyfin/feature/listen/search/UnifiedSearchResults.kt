package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatAutor
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatClovek
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie

/**
 * Katalog #25 OP6 / RB1 — skupiny výsledků Hledat (vyčleněno z [UnifiedSearchScreen], strop velikosti souboru):
 * nahoře Autoři a Čtou a hrají jako menší kruhy, pod nimi Knihy · Série · Díly · pořady · Ke koupi jako řádky
 * ([SearchHitRow]). Ve „Vše“ každá skupina [GroupData.rows] řádků a „Vše ›“, po čipu celá.
 */
internal class GroupData(
    val all: Boolean,
    val order: List<SearchGroup>,
    /** Řádků skupiny ve „Vše“ (Nastavení › Hledat). */
    val rows: Int,
    /** Autor nahoře jako nejlepší shoda se v Autorech neopakuje (user 18:31). */
    val topAuthor: String?,
    val authors: List<HledatAutor>,
    val people: List<HledatClovek>,
    val books: List<SearchHit>,
    val booksLoading: Boolean,
    val series: List<Serie>,
    val library: List<Audiobook>,
    val episodes: List<SourceEpisode>,
    val episodesLoading: Boolean,
    val mySources: List<PodcastSource>,
    val newShows: List<SourceSearchResult>,
    val newLoading: Boolean,
    val shop: List<SearchHit>,
    val shopLoading: Boolean,
    val albums: List<SourceSearchResult>,
    val albumsLoading: Boolean,
)

internal class GroupActions(
    val more: (SearchGroup) -> (() -> Unit)?,
    val openAuthor: (HledatAutor) -> Unit,
    val openPerson: (HledatClovek) -> Unit,
    val openSerie: (Serie) -> Unit,
    val openSource: (PodcastSource) -> Unit,
    val openShow: (SourceSearchResult) -> Unit,
    val followShow: (SourceSearchResult) -> Unit,
    val isFollowed: (SourceSearchResult) -> Boolean,
)

internal fun LazyListScope.searchGroups(
    d: GroupData,
    a: GroupActions,
    episodeRow: @Composable (SourceEpisode) -> Unit,
    episodeSort: @Composable () -> Unit,
) {
    fun <T> cut(list: List<T>) = if (d.all) list.take(d.rows) else list
    val authors = if (d.topAuthor != null && d.all) d.authors.filterNot { it.jmeno == d.topAuthor } else d.authors
    if (authors.isNotEmpty()) {
        item(key = "h-authors") { ShelfHeader(SearchGroup.AUTORI.label, authors.size, false, a.more(SearchGroup.AUTORI)) }
        if (d.all) item(key = "authors-row") { AuthorShelf(authors) { a.openAuthor(it) } }
        else items(authors, key = { "au" + it.jmeno }) { p -> AuthorRow(p) { a.openAuthor(p) } }
    }
    if (d.people.isNotEmpty()) {
        item(key = "h-people") { ShelfHeader(SearchGroup.LIDE.label, d.people.size, false, a.more(SearchGroup.LIDE)) }
        if (d.all) item(key = "people-row") { PeopleShelf(d.people) { a.openPerson(it) } }
        else items(d.people, key = { "pe" + it.jmeno }) { p -> PeopleRow(p) { a.openPerson(p) } }
    }
    for (g in d.order) when (g) {
        SearchGroup.KNIHY -> hitGroup("books", "Knihy", d.books, d.booksLoading, d.all, d.rows, a.more(g))
        SearchGroup.SERIE -> {
            val list = cut(d.series)
            serieGroup(list, d.series.size, d.library, a.more(g)) { a.openSerie(it) }
        }
        SearchGroup.EPISODES -> if (d.episodesLoading || d.episodes.isNotEmpty()) {
            item(key = "h-episodes") {
                ShelfHeader(SearchGroup.EPISODES.label, d.episodes.size.takeIf { !d.episodesLoading }, d.episodesLoading, a.more(g))
            }
            if (!d.all && d.episodes.size > 1) item(key = "ep-sort") { episodeSort() }
            items(cut(d.episodes), key = { "e" + (it.resumeKey ?: it.id) }) { episodeRow(it) }
        }
        SearchGroup.MINE -> if (d.mySources.isNotEmpty()) {
            item(key = "h-sources") { ShelfHeader("Moje pořady", d.mySources.size, false, a.more(g)) }
            items(cut(d.mySources), key = { "s" + it.key }) { s -> SourceResultRow(s) { a.openSource(s) } }
        }
        SearchGroup.NEW -> if (d.newLoading || d.newShows.isNotEmpty()) {
            item(key = "h-new") { ShelfHeader("Podcasty k odběru", d.newShows.size.takeIf { !d.newLoading }, d.newLoading, a.more(g)) }
            items(cut(d.newShows), key = { "n" + it.type + it.ref }) { r ->
                NewShowRow(r, onOpen = { a.openShow(r) }, onFollow = { a.followShow(r) })
            }
        }
        SearchGroup.AUDIOTEKA -> hitGroup("shop", "Ke koupi · Audiotéka", d.shop, d.shopLoading, d.all, d.rows, a.more(g))
        SearchGroup.ALBUMS -> if (d.albumsLoading || d.albums.isNotEmpty()) {
            item(key = "h-albums") { ShelfHeader("Hudba z YouTube Music", d.albums.size.takeIf { !d.albumsLoading }, d.albumsLoading, a.more(g)) }
            items(cut(d.albums), key = { "al" + it.ref }) { r ->
                NewShowRow(r, onOpen = { a.openShow(r) }, onFollow = { a.followShow(r) }.takeUnless { a.isFollowed(r) })
            }
        }
        else -> Unit   // ALL je čip, Autoři a Čtou a hrají jsou nahoře
    }
}

/** Skupina řádků [SearchHitRow] s nadpisem (počet až po doběhnutí všech zdrojů skupiny). */
private fun LazyListScope.hitGroup(
    id: String,
    title: String,
    hits: List<SearchHit>,
    loading: Boolean,
    all: Boolean,
    rows: Int,
    onMore: (() -> Unit)?,
) {
    if (!loading && hits.isEmpty()) return
    item(key = "h-$id") { ShelfHeader(title, hits.size.takeIf { !loading }, loading, onMore) }
    items(if (all) hits.take(rows) else hits, key = { "$id-" + it.key }) { SearchHitRow(it) }
}
