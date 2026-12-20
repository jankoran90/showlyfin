package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.data.offline.OfflineStatus
import com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel
import com.github.jankoran90.showlyfin.feature.listen.SeriesBookChapter
import com.github.jankoran90.showlyfin.feature.listen.SeriesBookViewModel

/**
 * Slovo 2026-10-13 (user „Po jedné stopě, Trabantem, Ďábelské káry jako audioknihy — kapitoly", vzor
 * obrazovka knihy „Pohádky z vesmíru") — série dílů jako kniha: obálka, autor (= pořad), délka a počet
 * kapitol, Stáhnout vše, Přehrát/Pokračovat, pod tím kapitoly = díly. [chapters] jsou už v pořadí knihy.
 * [wideCover] = 16:9 obrázky (YouTube/ČT) nad hlavičkou místo čtvercové obálky vedle ní.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesBookScreen(
    title: String,
    author: String?,
    cover: String?,
    chapters: List<SeriesBookChapter>,
    onBack: () -> Unit,
    onOpenAudioPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    wideCover: Boolean = false,
    highlightKey: String? = null,
    /** Ruční kniha → tužka v liště (upravit / zrušit knihu). */
    onEdit: (() -> Unit)? = null,
    /** Admin: schválení série dětem (dřív jen dlouhý stisk na kartě série, ta se u pořadu o jedné sérii přeskočí). */
    kidsVisible: Boolean? = null,
    onToggleKids: (visible: Boolean) -> Unit = {},
    /** Album (Slovo 2026-12-14): kapitoly = stopy → „Stopy“ / „16 stop“, pod hlavičkou popisek alba. */
    asAlbum: Boolean = false,
    description: String? = null,
    /** Úplnost díla vedle délky (decentně v metadatech, user 2026-12-15 14:57). */
    completeness: String? = null,
    /** Pod kapitolami (Slovo 2026-12-14: „Jiné nahrávky“ audioknihy z YouTube). */
    footer: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
    /** FOLIANT F4: Pustit z detailu knihy → jednou rovnou pustit (od rozposlouchané kapitoly) a otevřít přehrávač. */
    autoPlay: Boolean = false,
    viewModel: SeriesBookViewModel = hiltViewModel(),
) {
    BackHandler(onBack = onBack)
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    // Kniha z fóra: autor › a čtenář › jako u alba pod umělcem (user 20. 12.).
    val firstKey = chapters.firstOrNull()?.key
    val forum by androidx.compose.runtime.produceState<com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording?>(null, firstKey) {
        value = viewModel.forumItem(firstKey)
    }
    // Pozice/stažení čte VM synchronně (progressOf) — sběr flowů tu jen vynutí překreslení při změně.
    val resumeMarks by viewModel.resumeMarks.collectAsStateWithLifecycle()
    val videoMarks by viewModel.videoResumeMarks.collectAsStateWithLifecycle()
    val offlineStates by viewModel.offlineStates.collectAsStateWithLifecycle()
    var menuChapter by remember { mutableStateOf<SeriesBookChapter?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    val continueIdx = remember(chapters, resumeMarks, videoMarks, playerState.currentEpisodeId) { viewModel.continueIndex(chapters) }
    val anyProgress = remember(chapters, resumeMarks, videoMarks) { chapters.any { viewModel.progressOf(it.key) != null } }
    val totalSec = chapters.sumOf { it.durationSec }
    val years = chapters.mapNotNull { PodcastTimelineViewModel.parseEpisodeDate(it.date) }
        .map { java.util.Calendar.getInstance().apply { timeInMillis = it }.get(java.util.Calendar.YEAR) }
        .distinct().sorted()
    val yearLabel = when {
        years.isEmpty() -> null
        years.size == 1 -> "${years.first()}"
        else -> "${years.first()}–${years.last()}"
    }

    var autoPlayed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(autoPlay, chapters.isNotEmpty()) {
        if (autoPlay && !autoPlayed && chapters.isNotEmpty()) {
            autoPlayed = true
            viewModel.playFrom(chapters, viewModel.continueIndex(chapters))
            onOpenAudioPlayer()
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(highlightKey, chapters) {
        // Prvních pár kapitol se vejde pod hlavičku → nescrolluj (Pokračovat/Stáhnout zůstanou vidět);
        // dál nech nad zvýrazněnou jednu kapitolu pro orientaci (emulátor 2026-10-13).
        val idx = chapters.indexOfFirst { it.key == highlightKey }
        if (idx >= 4) listState.scrollToItem(idx + HEADER_ITEMS - 1 + (if (description.isNullOrBlank()) 0 else 1))
    }

    ListenExpressiveTheme {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět") }
                    },
                    actions = {
                        // User 2026-12-18 17:19 „dětská ikona pryč úplně, na to je Matyho police / sama appka“:
                        // přepínač Zobrazit dětem z detailu knihy zrušen (kidsVisible/onToggleKids zůstávají kvůli volajícím).
                        if (onEdit != null) {
                            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, contentDescription = "Upravit knihu") }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            },
        ) { pad ->
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = pad.calculateTopPadding() + 12.dp,
                    bottom = pad.calculateBottomPadding() + 96.dp,
                ),
            ) {
                item(key = "header") {
                    // AMPHORA F8 (DS2): obal jako hrdina (16:9 u YouTube/ČT série).
                    val meta = listOfNotNull(author.takeIf { forum == null }, yearLabel, DownloadFormat.duration(totalSec).takeIf { totalSec > 0 }, if (asAlbum) albumTrackCount(chapters.size) else "${chapters.size} kap.", completeness?.takeIf { it.isNotBlank() })
                        .joinToString(" · ")
                    SourceHero(coverUrl = cover, title = forum?.let { it.bookTitle ?: it.title } ?: title, subtitle = meta, wide = wideCover) {
                        forum?.let { r -> SeriesBookForumCredits(r) }
                        SeriesBookDownloadRow(
                            chapters = chapters,
                            states = offlineStates,
                            onDownloadAll = { viewModel.downloadAll(chapters) },
                            onCancel = { viewModel.cancelDownloads(chapters) },
                            onDeleteAll = { confirmDeleteAll = true },
                        )
                    }
                }
                item(key = "play") {
                    val target = chapters.getOrNull(continueIdx)
                    val p = target?.let { viewModel.progressOf(it.key) }
                    val isCurrent = target != null && playerState.isActive && playerState.currentEpisodeId == target.key
                    val label = when {
                        isCurrent && playerState.isPlaying -> "Hraje: ${target!!.title}"
                        anyProgress && target != null -> "Pokračovat: ${target.title}"
                        else -> "Přehrát"
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                if (isCurrent && playerState.isPlaying) onOpenAudioPlayer()
                                else { viewModel.playFrom(chapters, continueIdx); onOpenAudioPlayer() }
                            },
                            enabled = chapters.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(label, modifier = Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (anyProgress) {
                            FilledTonalButton(onClick = { viewModel.playFromStart(chapters); onOpenAudioPlayer() }) {
                                Icon(Icons.Rounded.Replay, contentDescription = "Od začátku", modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    if (p != null && !p.isFinished && p.durMs > 0 && !isCurrent) {
                        Text(
                            DownloadFormat.eta((p.durMs - p.posMs).coerceAtLeast(0L) / 1000).replace("zbývá", "Z kapitoly zbývá"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (!description.isNullOrBlank()) item(key = "description") {
                    var expanded by remember { mutableStateOf(false) }
                    Text(
                        description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 16.dp).clickable { expanded = !expanded },
                    )
                }
                item(key = "chaptersTitle") {
                    Text(
                        if (asAlbum) "Stopy" else "Kapitoly",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 22.dp, bottom = 4.dp),
                    )
                }
                itemsIndexed(chapters, key = { _, ch -> ch.key }) { idx, ch ->
                    SeriesBookChapterRow(
                        number = idx + 1,
                        chapter = ch,
                        progress = viewModel.progressOf(ch.key),
                        offline = offlineStates[ch.key],
                        isCurrent = playerState.isActive && playerState.currentEpisodeId == ch.key,
                        isPlaying = playerState.isPlaying,
                        highlighted = ch.key == highlightKey,
                        onClick = { menuChapter = ch },
                        onPlay = {
                            val current = playerState.isActive && playerState.currentEpisodeId == ch.key
                            if (current && playerState.isPlaying) onOpenAudioPlayer()
                            else { viewModel.playFrom(chapters, idx); onOpenAudioPlayer() }
                        },
                        onMore = { menuChapter = ch },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                }
                footer?.invoke(this)
            }
        }
    }

    menuChapter?.let { ch ->
        val idx = chapters.indexOfFirst { it.key == ch.key }
        val p = viewModel.progressOf(ch.key)
        val dl = offlineStates[ch.key]?.status
        ListenEpisodeActionSheet(
            title = ch.title,
            // Karta kapitoly (ťuk na řádek): popis dílu nad akcemi, pokud ho zdroj má.
            infoLine = homeDescription(ch.description)?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.length > 400) it.take(400).trimEnd() + "…" else it },
            actions = listOfNotNull(
                ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát od této kapitoly") {
                    viewModel.playFrom(chapters, idx); onOpenAudioPlayer()
                },
                ch.onVideo?.let { v -> ListenEpisodeAction(Icons.Rounded.OndemandVideo, "Přehrát video", onClick = v) },
                when {
                    ch.download == null -> null
                    dl == OfflineStatus.DOWNLOADED -> ListenEpisodeAction(
                        Icons.Rounded.Delete, "Smazat z telefonu", confirmMessage = "Stažený díl se smaže z telefonu.",
                    ) { viewModel.deleteDownload(ch) }
                    dl == OfflineStatus.QUEUED || dl == OfflineStatus.DOWNLOADING ->
                        ListenEpisodeAction(Icons.Rounded.Close, "Zrušit stahování") { viewModel.cancelDownloads(listOf(ch)) }
                    else -> ListenEpisodeAction(Icons.Rounded.Download, "Stáhnout do telefonu") { viewModel.download(ch) }
                },
                if (p?.isFinished != true) {
                    ListenEpisodeAction(Icons.Rounded.CheckCircle, "Označit jako poslechnuté") { viewModel.markFinished(ch) }
                } else null,
                if (p != null) {
                    ListenEpisodeAction(
                        Icons.Rounded.Close, "Ukončit poslech",
                        confirmMessage = "Smaže se uložená pozice poslechu této kapitoly.",
                    ) { viewModel.resetPosition(ch) }
                } else null,
            ),
            onDismiss = { menuChapter = null },
        )
    }

    if (confirmDeleteAll) {
        ListenEpisodeActionSheet(
            title = "Smazat staženou knihu?",
            infoLine = "Smažou se všechny stažené kapitoly této série z telefonu.",
            actions = listOf(
                ListenEpisodeAction(Icons.Rounded.Delete, "Smazat všechny stažené kapitoly") { viewModel.deleteAllDownloads(chapters) },
            ),
            onDismiss = { confirmDeleteAll = false },
        )
    }
}

/** Počet položek LazyColumn před první kapitolou (hlavička, tlačítka, nadpis) — pro scroll na zvýrazněnou. */
private const val HEADER_ITEMS = 3


/** „1 stopa“, „2–4 stopy“, „5 stop“. */
internal fun albumTrackCount(n: Int): String = when {
    n == 1 -> "1 stopa"
    n in 2..4 -> "$n stopy"
    else -> "$n stop"
}
