package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Chapter
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState

/*
 * Katalog #25 OP2 (PR1, Smart AudioBook Player): jedna řada čipů pod ovládáním přehrávače —
 * 1,2× · Spánek · Kapitoly · Záložka · Verze. Čipy skládá [PlayerExtrasRow]; volby v Nastavení › Přehrávač.
 */

/** Čip rychlosti: ukazuje platnou rychlost („1,2×“), zvýrazněný mimo 1×; ťuk = nabídka rychlostí. */
@Composable
internal fun SpeedChip(state: PlayerState, viewModel: AudiobookPlayerViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = kotlin.math.abs(state.speed - 1f) >= 0.01f,
            onClick = { open = true },
            label = { Text("${trimSpeed(state.speed)}×") },
            leadingIcon = { Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SPEEDS.forEach { sp ->
                DropdownMenuItem(
                    text = { Text("${trimSpeed(sp)}×") },
                    onClick = { viewModel.setSpeed(sp); open = false },
                    trailingIcon = if (kotlin.math.abs(sp - state.speed) < 0.01f) ({ Icon(Icons.Rounded.Check, contentDescription = "Zvoleno") }) else null,
                )
            }
        }
    }
}

/** Čip spánku: „Spánek“, běžící časovač „Spánek · 15 min“ / „Spánek · do konce“; ťuk = nabídka. */
@Composable
internal fun SleepChip(state: PlayerState, viewModel: AudiobookPlayerViewModel) {
    var open by remember { mutableStateOf(false) }
    val label = when {
        state.sleepAtEnd -> "Spánek · do konce"
        state.sleepMinutesLeft != null -> "Spánek · ${state.sleepMinutesLeft} min"
        else -> "Spánek"
    }
    Box {
        FilterChip(
            selected = state.sleepAtEnd || state.sleepMinutesLeft != null,
            onClick = { open = true },
            label = { Text(label) },
            leadingIcon = { Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SLEEP_OPTIONS.forEach { min ->
                DropdownMenuItem(text = { Text("$min min") }, onClick = { viewModel.setSleepTimer(min); open = false })
            }
            DropdownMenuItem(
                text = { Text(if (state.isPodcastEpisode) "Do konce epizody" else "Do konce kapitoly") },
                onClick = { viewModel.setSleepEndOfCurrent(); open = false },
            )
            DropdownMenuItem(text = { Text("Vypnout") }, onClick = { viewModel.setSleepTimer(null); open = false })
        }
    }
}

/** Čip Kapitoly: panel se seznamem kapitol, hraná zvýrazněná; ťuk na kapitolu = skok a zavřít. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChaptersChip(state: PlayerState, chapters: List<Chapter>, viewModel: AudiobookPlayerViewModel) {
    var open by remember { mutableStateOf(false) }
    FilterChip(
        selected = false,
        onClick = { open = true },
        label = { Text("Kapitoly") },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.List, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
    )
    if (open) {
        ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            InlineChapterList(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(CHAPTER_SHEET_HEIGHT).navigationBarsPadding().padding(horizontal = Spacing.s),
                chapters = chapters,
                currentIndex = state.currentChapterIndex,
                onSeek = { viewModel.seekToChapter(it); open = false },
            )
        }
    }
}

/** Čip Verze: „Verze · Moje knihovna ›“ → karta knihy s jinými nahrávkami (pozice se nepřenáší). */
@Composable
internal fun VersionsChip(source: String, onClick: () -> Unit) {
    FilterChip(
        selected = false,
        onClick = onClick,
        label = { Text(if (source.isBlank()) "Verze" else "Verze · $source") },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.LibraryBooks, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
        // N101 (tester 2.0.35): čip vede na kartu knihy — šipka to řekne (ostatní čipy otevírají nabídku na místě).
        trailingIcon = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
    )
}

/** Značky začátků kapitol pod časovou osou (první kapitola na nule se nekreslí). Odsazení jako [BookmarkMarks]. */
@Composable
internal fun ChapterMarks(chapters: List<Chapter>, durationMs: Long, modifier: Modifier = Modifier) {
    if (chapters.size < 2 || durationMs <= 0L) return
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.fillMaxWidth().height(Spacing.xs).padding(horizontal = 10.dp)) {
        val w = 1.dp.toPx()
        chapters.forEach { ch ->
            val ms = ch.startSec * 1000
            if (ms <= 0.0 || ms >= durationMs) return@forEach
            val x = (ms / durationMs).toFloat() * size.width
            drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = w)
        }
    }
}

/** Zdroj nahrávky pro čip Verze („Moje knihovna“, „YouTube“, „Z fóra“…), bez série. */
internal fun playerSourceOnly(state: PlayerState, fromForum: Boolean): String = when {
    fromForum -> "Z fóra"
    state.currentItemId == null -> ""
    state.currentEpisodeId?.startsWith("yt:") == true -> "YouTube"
    state.isOfflineCopy || state.currentItemId == "offline" -> "Staženo v telefonu"
    else -> "Moje knihovna"
}

/** Výška panelu kapitol po vytažení. */
private const val CHAPTER_SHEET_HEIGHT = 0.85f
