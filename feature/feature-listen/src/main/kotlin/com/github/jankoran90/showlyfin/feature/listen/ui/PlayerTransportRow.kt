package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.jankoran90.showlyfin.data.abs.model.Chapter
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode

internal val SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 2f, 3f)
internal val SLEEP_OPTIONS = listOf(5, 15, 30, 45, 60, 90, 120)

/** Řada ovládání přehrávače (z [AudiobookPlayerScreen], úklid 2026-12-19): rychlost · ◀ · −seek · play · +seek · ▶ · časovač. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlayerTransportRow(
    state: PlayerState,
    chapters: List<Chapter>,
    queue: List<QueuedEpisode>,
    viewModel: AudiobookPlayerViewModel,
) {
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    // Katalog #25 OP2 (PR1): rychlost a spánek jsou čipy pod ovládáním (PlayerChips.kt) — tady jen bez řady čipů.
    val chipRow = viewModel.playerPrefs.chipRow
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.showSpeedButton && !chipRow) {
            Box {
                IconButton(onClick = { speedMenu = true }, modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        // Tester 2.0.4: číslo přes ručičku tachometru zanikalo → jiná rychlost než 1× jen jako text.
                        if (kotlin.math.abs(state.speed - 1f) < 0.01f) {
                            Icon(Icons.Rounded.Speed, contentDescription = "Rychlost", tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(24.dp))
                        } else {
                            Text("${trimSpeed(state.speed)}×", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                }
                DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                    SPEEDS.forEach { sp ->
                        DropdownMenuItem(
                            text = { Text("${trimSpeed(sp)}×") },
                            onClick = { viewModel.setSpeed(sp); speedMenu = false },
                            // Tester 2.0.4: nabídka ukazuje, která rychlost právě platí.
                            trailingIcon = if (kotlin.math.abs(sp - state.speed) < 0.01f) ({ Icon(Icons.Rounded.Check, contentDescription = "Zvoleno") }) else null,
                        )
                    }
                }
            }
        }

        // Kniha bez kapitol: Předchozí/Další kapitola nemají kam skočit → neaktivní (tester P3).
        // N11: díl z YouTube s kapitolami (časové značky) skáče po kapitolách; za poslední kapitolou další díl fronty.
        val byChapters = chapters.isNotEmpty()
        val canSkipPrev = state.isPodcastEpisode || byChapters
        // Na začátku 1. kapitoly jen když ve frontě předchozí díl je (tester 2.0.28: jinak ⏮ = začátek, uložený).
        val atStart = (state.currentChapterIndex ?: 0) == 0 && state.positionMs <= 3_000L
        val prevToQueue = state.isPodcastEpisode && atStart && queue.indexOfFirst { it.episodeId == state.currentEpisodeId } > 0
        IconButton(
            // Revize N11 (P2): na začátku první kapitoly dílu z fronty ◀ vrací na předchozí díl jako dřív.
            onClick = {
                if (byChapters && !prevToQueue) viewModel.prevChapter() else viewModel.playPrevInQueue()
            },
            enabled = canSkipPrev,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(
                Icons.Rounded.SkipPrevious,
                contentDescription = if (byChapters && !prevToQueue) "Předchozí kapitola" else "Předchozí epizoda z fronty",
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (canSkipPrev) 1f else 0.3f),
                modifier = Modifier.size(28.dp),
            )
        }

        SeekButton(seconds = state.skipSeconds, forward = false) { viewModel.seekBy(-state.skipSeconds * 1000L) }

        FilledIconButton(
            onClick = { viewModel.playPause() },
            modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (state.isPlaying) "Pauza" else "Přehrát",
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.onPrimary,
            )
        }

        SeekButton(seconds = state.skipSeconds, forward = true) { viewModel.seekBy(state.skipSeconds * 1000L) }

        // Prohlídka 2026-12-19: hraný díl poslední ve frontě → ▶▶ nemá kam (playNextInQueue nic neudělá).
        val queueIdx = queue.indexOfFirst { it.episodeId == state.currentEpisodeId }
        val nextInQueue = if (queueIdx >= 0) queueIdx < queue.lastIndex else queue.isNotEmpty()
        val nextChapter = byChapters && (!state.isPodcastEpisode || (state.currentChapterIndex ?: -1) < chapters.lastIndex)
        val canSkipNext = nextChapter || (state.isPodcastEpisode && nextInQueue)
        IconButton(
            onClick = { if (nextChapter) viewModel.nextChapter() else viewModel.playNextInQueue() },
            enabled = canSkipNext,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(
                Icons.Rounded.SkipNext,
                contentDescription = if (nextChapter) "Další kapitola" else "Další epizoda z fronty",
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (canSkipNext) 1f else 0.3f),
                modifier = Modifier.size(28.dp),
            )
        }

        val sleepActive = state.sleepAtEnd || state.sleepMinutesLeft != null
        // User 19. 12. 22:00: Záložka se přestěhovala vlevo k názvu (PlayerBookmarkButton), sem se vrátil měsíček.
        if (!chipRow && (state.showSleepButton || sleepActive)) {
            Box {
                // Tester 2.0.7: zbývající minuty VEDLE měsíčku (přes ikonu ve stejné barvě splývaly — „15“ jako „5“).
                Row(
                    Modifier
                        .height(40.dp)
                        .widthIn(min = 40.dp)
                        .clickable(onClickLabel = "Časovač spánku") { sleepMenu = true },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.Bedtime,
                        contentDescription = "Časovač spánku",
                        tint = if (sleepActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(24.dp),
                    )
                    state.sleepMinutesLeft?.let {
                        Text("$it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onBackground)
                    }
                }
                DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                    SLEEP_OPTIONS.forEach { min ->
                        DropdownMenuItem(text = { Text("$min min") }, onClick = { viewModel.setSleepTimer(min); sleepMenu = false })
                    }
                    DropdownMenuItem(
                        text = { Text(if (state.isPodcastEpisode) "Do konce epizody" else "Do konce kapitoly") },
                        onClick = { viewModel.setSleepEndOfCurrent(); sleepMenu = false },
                    )
                    DropdownMenuItem(text = { Text("Vypnout") }, onClick = { viewModel.setSleepTimer(null); sleepMenu = false })
                }
            }
        }
    }
}

internal fun trimSpeed(s: Float): String =
    if (s == s.toLong().toFloat()) s.toLong().toString() else s.toString().replace('.', ',')
