package com.github.jankoran90.showlyfin.feature.listen.ui

import com.github.jankoran90.showlyfin.feature.listen.share.EpisodeShareTarget
import com.github.jankoran90.showlyfin.feature.listen.share.rememberEpisodeShareActions
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.data.offline.OfflineStatus
import com.github.jankoran90.showlyfin.feature.listen.MergedPodcastViewModel
import com.github.jankoran90.showlyfin.feature.listen.PodcastPairing

/**
 * TWINE (SHW-74 / plán F7): sloučená obrazovka propojeného pořadu (audio RSS + video YouTube pod 1 kartou).
 * Spárované epizody = jeden řádek s „Přehrát" (audio) i „Video"; nespárované se svou dostupnou verzí.
 * Datum se bere z audio/RSS (vydáno dřív = správnější). Přehrávání jde sdíleným poslechovým přehrávačem.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergedPodcastScreen(
    groupId: String,
    title: String,
    onBack: () -> Unit,
    onOpenAudioPlayer: () -> Unit,
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit,
    onUnlinked: () -> Unit,
    // SLOVO-KIDS-EPISODE (2026-08-15) — dětský profil: vždy jen audio, video volby úplně skryté
    // (i když je pořad TWINE-propojený s YouTube členem).
    audioOnly: Boolean = false,
    // User 2026-10-12 — dítě offline vidí jen stažené díly (Codex review: i sloučený pořad).
    onlyDownloaded: Boolean = false,
    modifier: Modifier = Modifier,
    // WEFT (SHW-75/W2-FIX): klíč epizody (`rss:`/`yt:`) k zvýraznění + odscrollování — proklik z časové
    // osy / z coveru přehrávače na SLOUČENÝ pořad. Match na audio NEBO video verzi spárované epizody.
    highlightEpisodeKey: String? = null,
    viewModel: MergedPodcastViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val offlineStates by viewModel.offlineStates.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val resumeMarks by viewModel.resumeMarks.collectAsStateWithLifecycle()
    var actionItem by remember { mutableStateOf<PodcastPairing.MergedEpisode?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    // WEFT (SHW-75/W2-FIX): zvýrazni + odscrolluj na epizodu, ze které se uživatel proklikl (časová osa /
    // cover přehrávače). Spárovaná epizoda = match na audio NEBO video resumeKey. Jednorázově po načtení.
    fun matchesHighlight(item: PodcastPairing.MergedEpisode): Boolean =
        highlightEpisodeKey != null &&
            (item.audio?.resumeKey == highlightEpisodeKey || item.video?.resumeKey == highlightEpisodeKey)
    val listState = rememberLazyListState()
    var scrolledToHighlight by remember { mutableStateOf(false) }
    LaunchedEffect(highlightEpisodeKey, state.episodes) {
        if (!scrolledToHighlight && highlightEpisodeKey != null && state.episodes.isNotEmpty()) {
            val idx = state.episodes.indexOfFirst { matchesHighlight(it) }
            if (idx >= 0) {
                listState.scrollToItem(idx + 1) // +1 = hlavička (SourceHero)
                scrolledToHighlight = true
            }
        }
    }

    // WEFT (SHW-75/W1): výsledek castu na TV → jednorázový Toast (parita s YT/RSS sekcemi).
    val castMessage by viewModel.castMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(castMessage) {
        castMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.consumeCastMessage()
        }
    }

    LaunchedEffect(groupId) { viewModel.load(groupId) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.title.ifBlank { title }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět")
                    }
                },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Další akce")
                    }
                    androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Zrušit propojení") },
                            leadingIcon = { Icon(Icons.Rounded.LinkOff, contentDescription = null) },
                            onClick = { menuOpen = false; viewModel.unlink(); onUnlinked() },
                        )
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.isLoading && state.episodes.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

            state.error != null && state.episodes.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(state.error!!, color = MaterialTheme.colorScheme.error)
                }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 96.dp,
                    start = 12.dp, end = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // AMPHORA F8 (DS2): obal jako hrdina nad díly.
                item(key = "source_hero") {
                    SourceHero(coverUrl = state.image, title = state.title.ifBlank { title }, subtitle = episodeCountLabel(state.episodes.size), wide = false)
                }
                val shownEpisodes = if (!onlyDownloaded) state.episodes
                else state.episodes.filter { offlineStates[it.key]?.status == OfflineStatus.DOWNLOADED }
                items(shownEpisodes, key = { it.key }) { item ->
                    val key = item.key
                    val isCurrent = playerState.currentEpisodeId == key && playerState.isActive
                    val mark = resumeMarks[key]
                    val isFinished = mark?.isFinished == true
                    val progress: Float? = when {
                        isCurrent && playerState.durationMs > 0 ->
                            (playerState.positionMs.toFloat() / playerState.durationMs).coerceIn(0f, 1f)
                        mark != null && mark.durMs > 0 -> (mark.posMs.toFloat() / mark.durMs).coerceIn(0f, 1f)
                        else -> null
                    }
                    val canResume = !isCurrent && mark != null && !isFinished
                    val remainingLabel = if (canResume && mark.durMs > 0)
                        "zbývá ${formatMergedClock((mark.durMs - mark.posMs).coerceAtLeast(0L))}" else null
                    MergedEpisodeRow(
                        item = item,
                        downloaded = offlineStates[key]?.status == OfflineStatus.DOWNLOADED,
                        isCurrent = isCurrent,
                        highlighted = matchesHighlight(item),
                        isPlaying = isCurrent && playerState.isPlaying,
                        progress = progress,
                        canResume = canResume,
                        remainingLabel = remainingLabel,
                        isFinished = isFinished,
                        onPlayAudio = {
                            if (isCurrent) viewModel.resumeCurrent() else viewModel.playAudio(item)
                            onOpenAudioPlayer()
                        },
                        showVideo = !audioOnly,
                        onPlayVideo = {
                            viewModel.videoUrl(item)?.let { url -> onPlayVideo(url, item.title, item.imageUrl) }
                        },
                        onMore = { actionItem = item },
                        onEndListening = { viewModel.resetPosition(item) },
                    )
                }
            }
        }
    }

    actionItem?.let { item ->
        val shareActions = rememberEpisodeShareActions()
        ListenEpisodeActionSheet(
            title = item.title.ifBlank { state.title },
            // WEFT (SHW-75/W1): jednotné menu jako NaVýbornou/RSS — Přehrát · Video · Na TV · fronta×2 · stáhnout.
            // SLOVO-KIDS-EPISODE: dětský profil (audioOnly) = video volby se ani nenabídnou.
            actions = listOfNotNull(
                ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát") {
                    viewModel.playAudio(item); onOpenAudioPlayer()
                },
                item.audio?.let {
                    ListenEpisodeAction(Icons.Rounded.Speaker, "Na repro (receiver)") {
                        viewModel.castAudioToSpeaker(item)
                    }
                },
                if (!audioOnly) {
                    item.video?.let {
                        ListenEpisodeAction(Icons.Rounded.OndemandVideo, "Přehrát video") {
                            viewModel.videoUrl(item)?.let { url -> onPlayVideo(url, item.title, item.imageUrl) }
                        }
                    }
                } else null,
                if (!audioOnly) {
                    item.video?.let {
                        ListenEpisodeAction(Icons.Rounded.Tv, "Přehrát na TV (video)") {
                            viewModel.castVideoToTv(item)
                        }
                    }
                } else null,
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "Přidat do fronty (další)") {
                    viewModel.enqueue(item, atFront = true)
                },
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Přidat do fronty (na konec)") {
                    viewModel.enqueue(item, atFront = false)
                },
                offlineDownloadAction(
                    status = offlineStates[item.key]?.status ?: OfflineStatus.NONE,
                    progress = offlineStates[item.key]?.progress ?: 0f,
                    onDownload = { viewModel.download(item) },
                    onDelete = { viewModel.deleteOffline(item) },
                ),
                // User (2026-08-15 16:49) — „Reset poslechu" jen u rozposlouchané epizody.
                if (resumeMarks[item.key] != null) {
                    ListenEpisodeAction(
                        Icons.Rounded.Close, "Ukončit poslech",
                        confirmMessage = "Smaže se uložená pozice poslechu a epizoda zmizí z Domů z „Pokračovat“.",
                    ) { viewModel.resetPosition(item) }
                } else null,
                // User (2026-08-16 12:51, „chci volbu, která označí jako poslechnuto") — parita s audioknihami.
                if (resumeMarks[item.key]?.isFinished != true) {
                    ListenEpisodeAction(
                        Icons.Rounded.CheckCircle, "Označit jako poslechnuté",
                        confirmMessage = "Epizoda se označí jako poslechnutá a zmizí z Domů z „Pokračovat“.",
                    ) { viewModel.markFinished(item) }
                } else null,
            ) + if (audioOnly) emptyList() else shareActions(
                EpisodeShareTarget(
                    title = item.title.ifBlank { state.title.ifBlank { title } },
                    show = state.title.ifBlank { title },
                    audioUrl = item.audio?.streamUrl?.takeIf { it.isNotBlank() },
                    offlineKey = item.key,
                    // Zvuk z YouTube jde přes proxy serveru (s přihlášením) → odkazem sdílej YouTube.
                    youtubeVideoId = item.audio?.takeIf { it.resumeKey?.startsWith("yt:") == true }?.id
                        ?: if (item.audio == null) item.video?.id else null,
                    imageUrl = item.imageUrl ?: state.image,
                    description = item.description,
                    pageLink = item.audio?.link,
                ),
            ),
            onDismiss = { actionItem = null },
        )
    }
}

@Composable
private fun MergedEpisodeRow(
    item: PodcastPairing.MergedEpisode,
    downloaded: Boolean,
    isCurrent: Boolean,
    highlighted: Boolean,
    isPlaying: Boolean,
    progress: Float?,
    canResume: Boolean,
    remainingLabel: String?,
    showVideo: Boolean = true,
    isFinished: Boolean = false,
    onPlayAudio: () -> Unit,
    onPlayVideo: () -> Unit,
    onMore: () -> Unit,
    onEndListening: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    // WEFT (SHW-75/W2-FIX): zvýrazni hranou epizodu (isCurrent) i tu, ze které se uživatel proklikl
    // (highlighted) — vzor z RssPodcastScreen/NAVIGATE.
    val emphasized = isCurrent || highlighted
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (emphasized) accent.copy(alpha = 0.12f) else Color.Transparent)
            .padding(if (emphasized) 6.dp else 0.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = item.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(72.dp).height(72.dp).clip(RoundedCornerShape(8.dp)),
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (emphasized) accent else MaterialTheme.colorScheme.onBackground,
                )
                val meta = listOfNotNull(
                    formatMergedDate(item.date),
                    if (item.durationSec > 0) formatMergedDuration(item.durationSec) else null,
                    remainingLabel,
                    if (item.video != null && showVideo) "video" else null,
                ).joinToString(" · ")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (downloaded) {
                        Icon(
                            Icons.Rounded.DownloadDone,
                            contentDescription = "Staženo do telefonu",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp).padding(end = 4.dp),
                        )
                    }
                    if (isFinished) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = "Poslechnuto",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp).padding(end = 4.dp),
                        )
                    }
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (progress != null && !isFinished) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp).padding(top = 6.dp),
                        color = accent,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        }
        if (!item.description.isNullOrBlank()) {
            Text(
                cleanMergedDescription(item.description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clickable { expanded = !expanded },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (playIcon, playLabel) = when {
                isCurrent && isPlaying -> Icons.Rounded.GraphicEq to "Hraje"
                isCurrent -> Icons.Rounded.PlayArrow to "Pokračovat"
                canResume && !isFinished -> Icons.Rounded.PlayArrow to "Pokračovat"
                isFinished -> Icons.Rounded.Headphones to "Přehrát znovu"
                else -> Icons.Rounded.Headphones to "Přehrát"
            }
            FilledTonalButton(onClick = onPlayAudio, modifier = Modifier.weight(1f)) {
                Icon(playIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(playLabel, Modifier.padding(start = 6.dp))
            }
            if (item.video != null && showVideo) {
                OutlinedButton(onClick = onPlayVideo, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.OndemandVideo, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Video", Modifier.padding(start = 6.dp))
                }
            }
            if (canResume && !isFinished && onEndListening != null) {
                EndListeningButton(onConfirm = onEndListening)
            }
            IconButton(onClick = onMore) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Další akce", modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** ms → "m:ss" / "h:mm:ss". */
private fun formatMergedClock(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** sekundy → "m:ss" / "h:mm:ss". */
private fun formatMergedDuration(sec: Double): String {
    val total = sec.toLong()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Datum epizody čitelně přes sjednocený parser (RFC822 / ISO / YYYYMMDD) → "d. M. yyyy". */
private fun formatMergedDate(date: String?): String? {
    val ms = com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel.parseEpisodeDate(date) ?: return null
    return java.text.SimpleDateFormat("d. M. yyyy", java.util.Locale("cs")).format(java.util.Date(ms))
}

/** Očistí popis od HTML tagů a nadbytečných bílých znaků. */
private fun cleanMergedDescription(raw: String): String =
    raw.replace(Regex("<[^>]*>"), " ")
        .replace(Regex("&nbsp;", RegexOption.IGNORE_CASE), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace(Regex("\\s+"), " ")
        .trim()
