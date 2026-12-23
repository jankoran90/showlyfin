package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.jankoran90.showlyfin.core.ui.CoverCard
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeAction
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeActionSheet
import com.github.jankoran90.showlyfin.feature.listen.ui.bookModel

/**
 * Slovo 2026-12-14 (user 18:15 „chipy u vyhledávání pro skupiny výsledků … díly se zobrazí pod sebou a ne jako
 * police, roluješ nekonečně, než najdeš další kategorii"): Hledat ve „Vše" = každá skupina jako police
 * (vodorovný pruh + „Vše ›"), chip skupiny = jen ta skupina celá pod sebou.
 */
internal enum class SearchGroup(val label: String) {
    // Chip = stejné jméno jako skupina (user 2026-12-15 15:14 „nerozumím názvům chipů a polic“).
    // Katalog #25 OP6/RB1: skupiny Knihy · Čtou a hrají · Díly (a Ke koupi). Knihy = knihovna, katalog, Procházet,
    // fórum i YouTube v jednom seznamu se štítkem zdroje (dřív zvlášť „Hry a četba“, „Ke stažení z fóra“,
    // „Knihy z YouTube“, „Moje knihovna“). Autoři a Čtou a hrají jsou kruhy nahoře.
    ALL("Vše"), AUTORI("Autoři"), LIDE("Čtou a hrají"), KNIHY("Knihy"), SERIE("Série"), EPISODES("Díly"),
    MINE("Moje pořady"), NEW("Podcasty"), AUDIOTEKA("Ke koupi"), ALBUMS("Hudba"),
}

/** Audiokniha z YouTube (složená z dílů, `ytkniha:`) vs. album YouTube Music — obojí z `AlbumSearchViewModel`. */
internal fun SourceSearchResult.isYtBook() = ref.startsWith("ytkniha:")

@Composable
internal fun SearchGroupChips(groups: List<SearchGroup>, selected: SearchGroup, onSelect: (SearchGroup) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        groups.forEach { g ->
            FilterChip(selected = g == selected, onClick = { onSelect(g) }, label = { Text(g.label) })
        }
    }
}

/** Nadpis police: název, počet, kolečko při hledání; „Vše ›" přepne na chip skupiny. */
@Composable
internal fun ShelfHeader(title: String, count: Int?, loading: Boolean, onAll: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.l, top = Spacing.l, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        if (count != null) {
            Text("$count", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (loading) CircularProgressIndicator(Modifier.size(Spacing.l), strokeWidth = Spacing.xxs)
        Row(Modifier.weight(1f)) {}
        if (onAll != null) Text(
            "Vše ›",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable(onClick = onAll).padding(Spacing.xs),
        )
    }
}

@Composable
private fun <T> Shelf(items: List<T>, key: (T) -> String, card: @Composable (T) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        items(items, key = key) { card(it) }
    }
}

@Composable
internal fun BookShelf(books: List<Audiobook>, onOpen: (Audiobook) -> Unit) = Shelf(books, { "b" + it.id }) { b ->
    val m = bookModel(b)
    CoverCard(
        title = b.title, subtitle = b.author, imageUrl = m.coverUrl, onClick = { onOpen(b) },
        modifier = Modifier.width(CoverSize.card), placeholder = Icons.AutoMirrored.Rounded.LibraryBooks,
    )
}

@Composable
internal fun SourceShelf(sources: List<PodcastSource>, onOpen: (PodcastSource) -> Unit) = Shelf(sources, { "s" + it.key }) { s ->
    CoverCard(
        title = s.title, subtitle = null, imageUrl = s.thumbnail, onClick = { onOpen(s) },
        modifier = Modifier.width(CoverSize.card), placeholder = Icons.Rounded.Podcasts,
    )
}

/**
 * Epizody v polici: ťuk = nabídka dílu (Přehrát / Na konec fronty / Stáhnout), nikdy rovnou poslech
 * (pravidlo „ťuk otevře kartu“, tester 2.0.7); dlouhý stisk = celá skupina (akce Video, fronta, stažení).
 */
@Composable
internal fun EpisodeShelf(
    episodes: List<SourceEpisode>,
    onPlay: (SourceEpisode) -> Unit,
    onEnqueue: (SourceEpisode) -> Unit,
    onDownload: (SourceEpisode) -> Unit,
    onMore: () -> Unit,
) {
    var sheetFor by remember { mutableStateOf<SourceEpisode?>(null) }
    Shelf(episodes, { "e" + (it.resumeKey ?: it.id) }) { ep ->
        CoverCard(
            title = ep.title,
            subtitle = listOfNotNull(ep.subtitle, episodeLength(ep.durationSec)).joinToString(" · ").ifBlank { null },
            imageUrl = ep.imageUrl, onClick = { sheetFor = ep }, onLongClick = onMore,
            modifier = Modifier.width(CoverSize.card),
        )
    }
    sheetFor?.let { ep ->
        ListenEpisodeActionSheet(
            title = ep.title,
            infoLine = listOfNotNull(ep.subtitle, episodeLength(ep.durationSec)).joinToString(" · ").ifBlank { null },
            actions = listOf(
                ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát") { onPlay(ep) },
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Na konec fronty") { onEnqueue(ep) },
                ListenEpisodeAction(Icons.Rounded.Download, "Stáhnout do telefonu") { onDownload(ep) },
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.LibraryBooks, "Všechny nalezené díly") { onMore() },
            ),
            onDismiss = { sheetFor = null },
        )
    }
}

@Composable
internal fun NewShowShelf(shows: List<SourceSearchResult>, onOpen: (SourceSearchResult) -> Unit, onFollow: (SourceSearchResult) -> Unit) =
    Shelf(shows, { "n" + it.type + it.ref }) { r ->
        CoverCard(
            title = r.title, subtitle = r.subtitle?.takeIf { it.isNotBlank() } ?: r.category, imageUrl = r.thumbnail,
            onClick = { onOpen(r) }, modifier = Modifier.width(CoverSize.card), placeholder = Icons.Rounded.Podcasts,
            overlay = {
                FilledTonalIconButton(onClick = { onFollow(r) }, modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xs)) {
                    Icon(Icons.Rounded.Add, contentDescription = "Sledovat")
                }
            },
        )
    }

/** Zvolená skupina karet (Audioteka, audioknihy, alba): celá pod sebou, po třech v řádku. */
@Composable
internal fun <T> CardGridRow(row: List<T>, columns: Int = GRID_COLUMNS, card: @Composable (T, Modifier) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        row.forEach { card(it, Modifier.weight(1f)) }
        repeat(columns - row.size) { Row(Modifier.weight(1f)) {} }
    }
}

internal const val GRID_COLUMNS = 3

/** Sloupců v mřížce Procházet (Nastavení › Hledání; user 2026-12-14 19:21: „dva sloupce, tím bude pole textu větší“). */
@Composable
internal fun browseGridColumns(): Int = SearchPrefs.browseColumns(androidx.compose.ui.platform.LocalContext.current)

private fun episodeLength(sec: Double): String? {
    val m = (sec / 60).toInt()
    return when {
        m <= 0 -> null
        m < 60 -> "$m min"
        else -> "${m / 60} h ${m % 60} min"
    }
}
