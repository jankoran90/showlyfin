package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.data.abs.model.Chapter
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.ListenSourceTarget
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.Bookmark
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode

/*
 * Části přehrávače (obal, název, posuvník + ovládání, seznam pod ním) — skládá je AudiobookPlayerScreen
 * pod sebe (na výšku) nebo do dvou sloupců (na šířku, N55 user 19. 12.).
 */

/** YouTube / ČT náhled = širší 16:9 rám s ořezem (zapečené černé pruhy), jinak čtverec. */
internal fun PlayerState.wideCover(): Boolean =
    currentEpisodeId?.let { it.startsWith("yt:") || it.startsWith("ctv:") } == true

/** Obal; ťuk = karta pořadu / knihy (PERCH SHW-69). Velikost dává [modifier]. */
@Composable
internal fun PlayerCover(state: PlayerState, onOpen: () -> Unit, modifier: Modifier, coverUrl: String? = state.coverUrl) {
    val wide = state.wideCover()
    Box(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        if (coverUrl != null) {
            AsyncImage(
                model = coverUrl,
                contentDescription = state.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = if (wide) ContentScale.Crop else ContentScale.Fit,
            )
        }
        if (state.isBuffering) CircularProgressIndicator()
    }
}

/** Host, název se srdíčkem, autoři, kapitola a přepínač na video. */
@Composable
internal fun PlayerInfo(
    state: PlayerState,
    viewModel: AudiobookPlayerViewModel,
    audioOnly: Boolean,
    onOpenSource: (ListenSourceTarget) -> Unit,
    onOpenPerson: ((String, String) -> Unit)?,
    onOpenVersions: ((com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed) -> Unit)?,
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit,
    /** Katalog #25 OP2: název dřív, než položka opravdu hraje (start z karty knihy). */
    titleOverride: String? = null,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Host jako poutač nad titulkem i v now-playing (když je rozpoznán a zapnuto).
        state.guest?.takeIf { it.isNotBlank() && viewModel.episodeDisplay.highlightGuest }?.let { g ->
            Text(
                g,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        // Název = proklik na kartu pořadu / knihy (jako obal); srdíčko vpravo = Oblíbené díly (user 2026-12-14 19:25–19:27).
        val favs by viewModel.favorites.collectAsStateWithLifecycle()
        val isEpisode = state.isPodcastEpisode && state.currentEpisodeId != null
        val isFav = isEpisode && favs.any { it.episodeId == state.currentEpisodeId }
        // User 19. 12. 22:00: Záložka vlevo jako zrcadlo srdíčka vpravo (Nastavení › Záložky); prázdné místo drží název uprostřed.
        // Katalog #25 OP2: v řadě čipů (PR1) je Záložka čipem, tlačítko u názvu odpadá.
        val chipRow = viewModel.playerPrefs.chipRow
        val showBookmark = !audioOnly && viewModel.playerPrefs.transportBookmark && !chipRow
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (showBookmark) PlayerBookmarkButton(viewModel) else if (isEpisode) Spacer(Modifier.size(48.dp))
            Text(
                (titleOverride ?: state.title).ifBlank { "Načítám…" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clickable { viewModel.currentSourceTarget()?.let(onOpenSource) },
            )
            if (isEpisode) IconButton(onClick = { viewModel.toggleFavoriteCurrent() }) {
                Icon(
                    if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isFav) "Odebrat z oblíbených" else "Přidat do oblíbených",
                    tint = if (isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (showBookmark) Spacer(Modifier.size(48.dp))
        }
        // Kniha z fóra (user 20. 12. „vše musí být s vazbou“): autor, čtenář a karta knihy ze serveru.
        val forum by viewModel.forumBook.collectAsStateWithLifecycle()
        val versions = rememberVersions(state, viewModel, onOpenVersions)
        // Katalog #25 OP2: Verze je čip pod ovládáním → ve štítku jen série.
        val versionsInChip = chipRow && viewModel.playerPrefs.chipVersions && versions != null
        PlayerBookCredits(
            if (titleOverride != null) state.copy(author = null, narrator = null, seriesName = null) else state,
            onOpenPerson, forum = forum,
            onOpenVersions = versions?.second?.takeIf { !versionsInChip },
            sourceInChip = versionsInChip,
        )
        state.currentChapterTitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        // ADAPT (2026-09-04): přepínač na video verzi PRÁVĚ HRANÉ epizody — jen YouTube/ČT
        // (RSS video jde přes jfItemId, ten fronta nenese), jen dospělý profil.
        if (!audioOnly && viewModel.hasVideoOption()) {
            OutlinedButton(
                onClick = { viewModel.switchToVideo()?.let { url -> onPlayVideo(url, state.title, state.coverUrl) } },
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Přepnout na video", Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** Posuvník s časy, hlavní ovládání a řada doplňků (Zesílit, Ticho pryč, záložka). */
@Composable
internal fun PlayerSeekAndControls(
    state: PlayerState,
    chapters: List<Chapter>,
    queue: List<QueuedEpisode>,
    viewModel: AudiobookPlayerViewModel,
    audioOnly: Boolean,
    itemBookmarks: List<Bookmark>,
    /** Katalog #25 OP2: čip Verze (zdroj + proklik), null = bez čipu. */
    versions: Pair<String, () -> Unit>? = null,
) {
    var scrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf(0f) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val dur = state.durationMs.coerceAtLeast(1L)
        val sliderValue = if (scrubbing) scrubMs else state.positionMs.toFloat()
        if (!audioOnly && viewModel.playerPrefs.bookmarkMarks) BookmarkMarks(itemBookmarks, state.durationMs)
        Slider(
            value = sliderValue.coerceIn(0f, dur.toFloat()),
            onValueChange = { scrubbing = true; scrubMs = it },
            onValueChangeFinished = { viewModel.seekTo(scrubMs.toLong()); scrubbing = false },
            valueRange = 0f..dur.toFloat(),
        )
        // Katalog #25 OP2 (PR1): kapitoly vyznačené na ose (Nastavení › Přehrávač).
        if (viewModel.playerPrefs.chapterMarks) ChapterMarks(chapters, state.durationMs)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt(sliderValue.toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val rightLabel = if (state.showRemainingTime) {
                "-" + fmt((state.durationMs - sliderValue.toLong()).coerceAtLeast(0L))
            } else fmt(state.durationMs)
            Text(rightLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        PlayerTransportRow(state, chapters, queue, viewModel)
        // AMPHORA F4 / PR1: Zesílit hlas · tento pořad, Ticho pryč, nabídka po spánku.
        PlayerExtrasRow(state, viewModel, canBookmark = !audioOnly, chapters = chapters, versions = versions)
    }
}

/**
 * Subtilní seznam pod ovládáním: fronta (podcast) nebo kapitoly (audiokniha), hrající zvýrazněno.
 * AMPHORA F5: má-li položka záložky, přepínač Kapitoly / Fronta ↔ Záložky (bez jiného seznamu rovnou záložky).
 * Zabere zbytek výšky sloupce.
 */
@Composable
internal fun ColumnScope.PlayerBottomList(
    state: PlayerState,
    chapters: List<Chapter>,
    queue: List<QueuedEpisode>,
    viewModel: AudiobookPlayerViewModel,
    audioOnly: Boolean,
    itemBookmarks: List<Bookmark>,
    showBookmarks: Boolean,
    onShowBookmarks: (Boolean) -> Unit,
    onOpenSource: (ListenSourceTarget) -> Unit,
    onClearAll: () -> Unit,
) {
    // N11: díl z YouTube s kapitolami a frontou s dalšími díly → přepínač Fronta | Kapitoly (revize P2: kapitoly
    // nesmí zůstat schované za frontou); jediný díl ve frontě = rovnou kapitoly.
    val queueAvail = state.isPodcastEpisode && queue.isNotEmpty()
    val both = queueAvail && chapters.isNotEmpty() && queue.size > 1
    var wantChapters by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val queueFirst = queueAvail && (chapters.isEmpty() || (both && !wantChapters))
    val otherList = when {
        queueFirst -> "Fronta"
        chapters.isNotEmpty() -> "Kapitoly"
        else -> null
    }
    val hasBookmarks = !audioOnly && itemBookmarks.isNotEmpty()
    val bookmarksShown = hasBookmarks && (showBookmarks || otherList == null)
    if (both) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().padding(vertical = com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.xxs),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.s),
        ) {
            androidx.compose.material3.FilterChip(
                selected = !bookmarksShown && !wantChapters, label = { Text("Fronta") },
                onClick = { wantChapters = false; onShowBookmarks(false) },
            )
            androidx.compose.material3.FilterChip(
                selected = !bookmarksShown && wantChapters, label = { Text("Kapitoly") },
                onClick = { wantChapters = true; onShowBookmarks(false) },
            )
            if (hasBookmarks) androidx.compose.material3.FilterChip(
                selected = bookmarksShown, onClick = { onShowBookmarks(true) },
                label = { Text("Záložky (${itemBookmarks.size})") }, leadingIcon = { BookmarkChipIcon() },
            )
        }
    } else if (hasBookmarks) {
        PlayerListToggle(otherList, itemBookmarks.size, bookmarksShown, onShowBookmarks)
    }
    if (bookmarksShown) {
        PlayerBookmarkList(
            bookmarks = itemBookmarks,
            onSeek = viewModel::seekToBookmark,
            onSaveNote = { b, note -> viewModel.updateBookmarkNote(b.id, note) },
            onDelete = { viewModel.deleteBookmark(it.id) },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    } else if (queueFirst) {
        InlineQueueList(
            modifier = Modifier.fillMaxWidth().weight(1f),
            queue = queue,
            currentEpisodeId = state.currentEpisodeId,
            display = viewModel.episodeDisplay,
            swipeLeft = state.queueSwipeLeft,
            swipeRight = state.queueSwipeRight,
            // Právě hrající řádek = proklik na kartu pořadu (user 2026-12-14 19:26).
            onPlay = { q ->
                if (q.episodeId == state.currentEpisodeId) viewModel.currentSourceTarget()?.let(onOpenSource)
                else viewModel.playQueued(q)
            },
            onSwipe = { ep, action -> viewModel.onQueueSwipe(ep, action) },
            onMove = { from, to -> viewModel.moveQueueItem(from, to) },
            // Prohlídka 2026-12-19: zastaví přehrávání a smaže celou frontu — jen po potvrzení.
            onClear = onClearAll,
            // Tester 2.0.7: s přepínačem „Fronta | Záložky“ nad seznamem by nadpis „Fronta“ byl dvakrát.
            showHeader = itemBookmarks.isEmpty() || audioOnly,
            clearAtEnd = true,
        )
    } else if (chapters.isNotEmpty()) {
        InlineChapterList(
            modifier = Modifier.fillMaxWidth().weight(1f),
            chapters = chapters,
            currentIndex = state.currentChapterIndex,
            onSeek = { viewModel.seekToChapter(it) },
        )
    }
}

/**
 * Proklik „Verze“ (karta knihy s jinými nahrávkami) a zdroj právě hrané nahrávky; null = není kniha
 * nebo není kam (dětský profil, díl pořadu).
 */
@Composable
internal fun rememberVersions(
    state: PlayerState,
    viewModel: AudiobookPlayerViewModel,
    onOpenVersions: ((com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed) -> Unit)?,
): Pair<String, () -> Unit>? {
    val forum by viewModel.forumBook.collectAsStateWithLifecycle()
    val open = onOpenVersions ?: return null
    val action: () -> Unit = forum?.let { r -> { open(com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed.of(r)) } }
        // N96: audiokniha z YouTube → karta knihy s Jinými verzemi (podle názvu a autora).
        ?: state.book?.let { b -> { open(com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed(b.title, b.author, cover = state.coverUrl)) } }
        ?: (viewModel.currentSourceTarget() as? ListenSourceTarget.Audiobook)?.let { t ->
            { open(com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed(state.title, state.author, bookId = t.itemId, cover = state.coverUrl)) }
        }
        ?: return null
    return playerSourceOnly(state, fromForum = forum != null) to action
}
