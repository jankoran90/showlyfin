package com.github.jankoran90.showlyfin.feature.listen.ui

import com.github.jankoran90.showlyfin.feature.listen.share.EpisodeShareTarget
import com.github.jankoran90.showlyfin.feature.listen.share.rememberEpisodeShareActions
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.data.offline.OfflineStatus
import com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * AGORA (Timeline): chronologický feed nových epizod ze všech sledovaných zdrojů, bucketovaný po čase
 * (Dnes / Tento týden / Minulý týden / po týdnech a měsících). User (2026-08-16 18:23, „Poslech čisté
 * jako Domů") — karta je ČISTÁ: obálka, **tučný název pořadu** + datum, název epizody, žádná viditelná
 * tlačítka. Klik = otevři zdroj, dlouhý stisk = akce (Přehrát/fronta/stáhnout/skrýt), stejný vzor jako
 * karty na Domů. Vše čte z [MaterialTheme] tokenů (UNISON).
 *
 * [refreshKey] = libovolná hodnota, jejíž změna vynutí refresh.
 */
@Composable
fun PodcastTimelineSection(
    onOpenDiscover: () -> Unit,
    /** Klik na řádek → otevři obsah zdroje + zvýrazni tuto epizodu; dlouhý stisk = akce (menu). */
    onOpenSource: (PodcastTimelineViewModel.TimelineItem) -> Unit,
    modifier: Modifier = Modifier,
    refreshKey: Any? = null,
    viewModel: PodcastTimelineViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val player by viewModel.playerState.collectAsStateWithLifecycle()
    val offlineStates by viewModel.offlineStates.collectAsStateWithLifecycle()

    androidx.compose.runtime.LaunchedEffect(refreshKey) {
        if (refreshKey != null) viewModel.refresh()
    }

    when {
        state.loading && state.buckets.isEmpty() ->
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

        state.error != null && state.buckets.isEmpty() ->
            TimelineMessage(modifier, state.error!!)

        state.noSources ->
            TimelineMessage(
                modifier,
                "Zatím nesleduješ žádné zdroje.\nPřidej podcast nebo YouTube kanál v záložce Objev.",
                actionLabel = "Přejít na Objev",
                onAction = onOpenDiscover,
            )

        state.empty ->
            TimelineMessage(modifier, "Zatím žádné nové epizody.")

        else -> LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.buckets.forEach { bucket ->
                item(key = "h:${bucket.label}") {
                    Text(
                        bucket.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp),
                    )
                }
                items(bucket.items, key = { "e:${it.key}" }) { item ->
                    val thisKey = item.key
                    val offlineStatus = offlineStates[thisKey]?.status ?: OfflineStatus.NONE
                    TimelineRow(
                        item = item,
                        display = state.display,
                        groupLabel = bucket.label,
                        isPlaying = player.isActive && player.currentEpisodeId == thisKey,
                        offlineStatus = offlineStatus,
                        onOpenSource = { onOpenSource(item) },
                        onPlay = { viewModel.play(item) },
                        onEnqueueNext = { viewModel.enqueue(item, atFront = true) },
                        onEnqueueEnd = { viewModel.enqueue(item, atFront = false) },
                        onDownload = { viewModel.download(item) },
                        onDelete = { viewModel.deleteOffline(item) },
                        onHideTimeline = { viewModel.setSourceHidden(item, timeline = true) },
                        onHideFollowing = { viewModel.setSourceHidden(item, timeline = false) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineRow(
    item: PodcastTimelineViewModel.TimelineItem,
    display: PodcastTimelineViewModel.DisplayPrefs,
    /** Nadpis skupiny nad řádkem; datum shodné s ním („Dnes“, „Včera“) se v řádku neopakuje (tester 2.0.2). */
    groupLabel: String?,
    isPlaying: Boolean,
    offlineStatus: OfflineStatus,
    onOpenSource: () -> Unit,
    onPlay: () -> Unit,
    onEnqueueNext: () -> Unit,
    onEnqueueEnd: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onHideTimeline: () -> Unit,
    onHideFollowing: () -> Unit,
) {
    val ep = item.episode
    var showMenu by remember { mutableStateOf(false) }
    val dateLabel = remember(ep.date, groupLabel) {
        if (display.showDate) formatEpisodeDate(item.timestampMs).takeIf { it != groupLabel } else null
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isPlaying) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.surface,
            )
            // User (2026-08-16 18:23, „Poslech čisté jako Domů") — karta bez viditelných tlačítek:
            // klik = otevři zdroj (jako dřív), dlouhý stisk = akce (Přehrát/fronta/stáhnout/skrýt),
            // stejný vzor jako AudiobookCard/CoverCard na Domů.
            .combinedClickable(onClick = onOpenSource, onLongClick = { showMenu = true })
            .padding(vertical = 10.dp, horizontal = 8.dp)
            .animateContentSize(),
    ) {
        // ── Hlavička: obálka · (tučný pořad + datum) + název epizody · indikátor hraje ──
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (ep.imageUrl != null) {
                    AsyncImage(
                        model = ep.imageUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        if (item.sourceType == "youtube") Icons.Rounded.PlayArrow else Icons.Rounded.Podcasts,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                // Tučný název pořadu (host/pořad) + datum vpravo — v mergnutém feedu = odkud epizoda je.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.sourceTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (dateLabel != null) {
                        Text(
                            dateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                Text(
                    ep.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (isPlaying) {
                Icon(
                    Icons.Rounded.GraphicEq,
                    contentDescription = "Právě hraje",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp).padding(start = 4.dp),
                )
            }
            // AMPHORA AK1: viditelné ⋮ se stejnou nabídkou jako dlouhý stisk (Přehrát, fronta, stáhnout, skrýt).
            androidx.compose.material3.IconButton(onClick = { showMenu = true }, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = "Další akce",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    if (showMenu) {
        val shareActions = rememberEpisodeShareActions()
        ListenEpisodeActionSheet(
            title = ep.title,
            actions = listOf(
                ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát") { onPlay() },
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "Přidat do fronty (další)") { onEnqueueNext() },
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Přidat do fronty (na konec)") { onEnqueueEnd() },
                offlineDownloadAction(
                    status = offlineStatus,
                    progress = 0f,
                    onDownload = onDownload,
                    onDelete = onDelete,
                ),
            ) + shareActions(
                EpisodeShareTarget(
                    title = ep.title.ifBlank { item.sourceTitle },
                    show = item.sourceTitle,
                    audioUrl = ep.streamUrl.takeIf { it.isNotBlank() },
                    offlineKey = item.key,
                    youtubeVideoId = ep.id.takeIf { item.sourceType == "youtube" },
                    imageUrl = ep.imageUrl,
                    description = ep.description,
                    pageLink = ep.link,
                ),
            ) + listOf(
                // WEFT (SHW-75/W5): per-profil skrytí pořadu (dvě nezávislé dimenze).
                ListenEpisodeAction(Icons.Rounded.VisibilityOff, "Skrýt pořad na časové ose") { onHideTimeline() },
                ListenEpisodeAction(Icons.Rounded.VisibilityOff, "Skrýt pořad ve Sledovaných") { onHideFollowing() },
            ),
            onDismiss = { showMenu = false },
        )
    }
}

@Composable
private fun TimelineMessage(
    modifier: Modifier,
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            if (actionLabel != null && onAction != null) {
                androidx.compose.material3.TextButton(
                    onClick = onAction,
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(actionLabel) }
            }
        }
    }
}

// ───────────────────────── Pomocné formátování ─────────────────────────

/** Datum epizody čitelně: „Dnes" / „Včera" / „25. 6." (letos) / „25. 6. 2025" (jiný rok). */
private fun formatEpisodeDate(timestampMs: Long): String {
    val now = Calendar.getInstance()
    val day = Calendar.getInstance().apply { timeInMillis = timestampMs }
    fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        sameDay(day, now) -> "Dnes"
        sameDay(day, yesterday) -> "Včera"
        day.get(Calendar.YEAR) == now.get(Calendar.YEAR) ->
            SimpleDateFormat("d. M.", Locale("cs")).format(Date(timestampMs))
        else -> SimpleDateFormat("d. M. yyyy", Locale("cs")).format(Date(timestampMs))
    }
}
