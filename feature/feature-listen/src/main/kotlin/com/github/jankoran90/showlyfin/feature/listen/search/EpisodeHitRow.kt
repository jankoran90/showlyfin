package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.data.offline.OfflineStatus
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import com.github.jankoran90.showlyfin.feature.listen.PodcastSearchViewModel
import com.github.jankoran90.showlyfin.feature.listen.books.delkaLabel
import com.github.jankoran90.showlyfin.feature.listen.parseEpisodeDateMs
import com.github.jankoran90.showlyfin.feature.listen.player.choosePlaybackResume
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeAction
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeActionSheet
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow
import com.github.jankoran90.showlyfin.feature.listen.ui.offlineDownloadAction

/**
 * N97 (user 24. 12. Ano, katalog #25 RB1): díl v Hledat STEJNÝM řádkem jako knihy — obal, název, pořad, datum
 * a délka (zbývá), vpravo ▶. Ťuk = karta dílu (popis a akce: Poslech, Video, Do fronty, Stáhnout, Otevřít pořad),
 * ▶ = přehrát (dohoda 18. 12.: ťuk nikdy nepouští). Dřív velká karta s popisem a řadou tlačítek.
 */
@Composable
internal fun EpisodeHitRow(
    ep: SourceEpisode,
    viewModel: PodcastSearchViewModel,
    audioOnly: Boolean,
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit,
    onBeforeAction: () -> Unit,
    /** Pořad dílu, když ho appka zná (sledovaný zdroj); null = položka se v kartě nenabídne. */
    onOpenShow: (() -> Unit)?,
) {
    val player by viewModel.playerState.collectAsStateWithLifecycle()
    val offlineStates by viewModel.offlineStates.collectAsStateWithLifecycle()
    val resumeMarks by viewModel.resumeMarks.collectAsStateWithLifecycle()
    val videoResumeMarks by viewModel.videoResumeMarks.collectAsStateWithLifecycle()
    var card by remember { mutableStateOf(false) }
    val key = ep.resumeKey ?: ep.id
    val isCurrent = player.currentEpisodeId == key
    val isPlaying = isCurrent && player.isPlaying
    // Vyhrává pokročilejší pozice (audio i video), parita s [EpisodeSearchResult].
    val mark = resumeMarks[key]
    val videoMark = videoResumeMarks[key]
    val choice = choosePlaybackResume(mark?.posMs, mark?.durMs, mark?.isFinished == true, videoMark?.posMs, videoMark?.durMs, mark?.updatedAt ?: 0L, videoMark?.updatedAt ?: 0L)
    val finished = choice?.isFinished == true
    val posMs = choice?.posMs
    val durMs = choice?.durMs
    val progress = if (!isCurrent && posMs != null && durMs != null && durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else null
    val remaining = if (progress != null && !finished && durMs != null) "zbývá " + delkaLabel(((durMs - posMs!!).coerceAtLeast(0L) / 1000.0).coerceAtLeast(60.0)) else null
    val offline = offlineStates[key]
    val play = { onBeforeAction(); viewModel.play(ep) }
    val wide = key.startsWith("yt:") || key.startsWith("ctv:")
    SlovoMediaRow(
        model = SlovoMediaModel(
            title = ep.title,
            subtitle = ep.subtitle?.takeIf { it.isNotBlank() },
            coverUrl = ep.imageUrl,
            progress = progress,
            meta = listOfNotNull(episodeDate(ep.date), remaining ?: ep.durationSec.takeIf { it > 0 }?.let(::delkaLabel))
                .joinToString(" · ").ifBlank { null },
            finished = finished,
            wide = wide,
            playing = isCurrent,
            placeholder = Icons.Rounded.Podcasts,
        ),
        onClick = { card = true },
        onLongClick = { card = true },
        trailing = {
            IconButton(onClick = play) {
                Icon(
                    if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Hraje" else "Přehrát",
                    tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
    if (card) {
        val videoUrl = if (audioOnly) null else viewModel.videoUrl(ep)
        ListenEpisodeActionSheet(
            title = ep.title,
            infoLine = listOfNotNull(ep.subtitle?.takeIf { it.isNotBlank() }, ep.description?.trim()?.takeIf { it.isNotEmpty() }?.let(::shortDescription))
                .joinToString("\n").ifBlank { null },
            actions = listOfNotNull(
                ListenEpisodeAction(
                    Icons.Rounded.Headphones,
                    when {
                        isPlaying -> "Hraje"
                        isCurrent || (posMs != null && !finished) -> "Pokračovat v poslechu"
                        finished -> "Přehrát znovu"
                        else -> "Poslech"
                    },
                    onClick = play,
                ),
                videoUrl?.let { url ->
                    ListenEpisodeAction(Icons.Rounded.OndemandVideo, "Video") {
                        onBeforeAction(); viewModel.onVideoTap(ep); onPlayVideo(url, ep.title, ep.imageUrl)
                    }
                },
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Do fronty") { onBeforeAction(); viewModel.enqueue(ep) },
                offlineDownloadAction(
                    status = offline?.status ?: OfflineStatus.NONE,
                    progress = offline?.progress ?: 0f,
                    onDownload = { onBeforeAction(); viewModel.download(ep) },
                    onDelete = { viewModel.deleteOffline(ep) },
                ),
                onOpenShow?.let { open -> ListenEpisodeAction(Icons.Rounded.Podcasts, "Otevřít pořad") { onBeforeAction(); open() } },
            ),
            onDismiss = { card = false },
        )
    }
}

/** Popis do karty dílu: nejvýš ~6 řádků (celý popis má pořad). */
private fun shortDescription(s: String): String = if (s.length <= DESC_MAX) s else s.take(DESC_MAX).substringBeforeLast(' ') + "…"

private const val DESC_MAX = 420

/** „12. 3. 2025“ z YouTube „YYYYMMDD“ / RSS „YYYY-MM-DD“ / RFC822. */
private fun episodeDate(raw: String?): String? {
    val ms = parseEpisodeDateMs(raw) ?: return null
    return runCatching { java.text.SimpleDateFormat("d. M. yyyy", java.util.Locale("cs")).format(java.util.Date(ms)) }.getOrNull()
}
