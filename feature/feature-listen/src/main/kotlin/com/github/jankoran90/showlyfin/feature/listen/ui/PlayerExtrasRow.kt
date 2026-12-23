package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Box
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.Bookmark
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.formatBookmarkTime
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Jak dlouho visí potvrzení uložené záložky. */
private const val BANNER_MS = 10_000L
/** Po zmizení potvrzení chvíli nebrat ťuky na pilulky (ťuk mířil na Poznámku, test F8). */
private const val TAP_GUARD_MS = 800L

/** Úroveň „Zesílit hlas“ pro pořad / knihu (DRC Silná). */
private const val BOOST_LEVEL = 3

/**
 * AMPHORA (SHW-124) F4 / PR1 — pilulky pod ovládáním přehrávače: „Zesílit hlas“ jen pro tento pořad /
 * knihu a „Ticho pryč“ (přeskočení ticha, platí všude). Nad nimi případná nabídka po spánku.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerExtrasRow(
    state: PlayerState,
    viewModel: AudiobookPlayerViewModel,
    canBookmark: Boolean = true,
    /** Katalog #25 OP2 (PR1): kapitoly pro čip Kapitoly. */
    chapters: List<com.github.jankoran90.showlyfin.data.abs.model.Chapter> = emptyList(),
    /** Čip Verze: zdroj nahrávky a proklik na kartu knihy s jinými verzemi; null = bez čipu. */
    versions: Pair<String, () -> Unit>? = null,
) {
    var skipSilence by remember { mutableStateOf(viewModel.playerPrefs.skipSilence) }
    // AMPHORA F5 / PR2: právě uložená záložka (potvrzení) a dialog poznámky.
    var saved by remember { mutableStateOf<Bookmark?>(null) }
    var noteFor by remember { mutableStateOf<Bookmark?>(null) }
    // Revize 2.0.8: Zrušit maže jen čerstvou záložku (dialog hned po přidání), ne potvrzenou z proužku.
    var noteFresh by remember { mutableStateOf(false) }
    var guardUntil by remember { mutableStateOf(0L) }
    LaunchedEffect(saved) {
        if (saved != null) { delay(BANNER_MS); saved = null; guardUntil = android.os.SystemClock.uptimeMillis() + TAP_GUARD_MS }
    }
    val tapOk = { android.os.SystemClock.uptimeMillis() >= guardUntil }
    Column(Modifier.fillMaxWidth()) {
        noteFor?.let { b ->
            BookmarkNoteDialog(
                initial = b.note, time = formatBookmarkTime(b.posMs),
                onSave = { viewModel.updateBookmarkNote(b.id, it); noteFor = null },
                // N56 (user 19. 12.): Zrušit u čerstvé záložky = žádná záložka (ne uložená bez poznámky).
                onDismiss = { if (noteFresh) viewModel.deleteBookmark(b.id); noteFor = null },
            )
        }
        state.wakeOffer?.let { mark ->
            WakeBanner(
                atMs = mark.atMs,
                posMs = mark.posMs,
                onReturn = viewModel::returnToWakeMark,
                onDismiss = viewModel::dismissWakeMark,
            )
        }
        // Potvrzení záložky leží PŘES pilulky (ne nad nimi) → po zmizení nic neodskočí (test F8 P2).
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // FlowRow: na užším telefonu se pilulky zalomí na další řádek místo uříznutí „Ticho p…“ (tester P3).
        FlowRow(
            Modifier.fillMaxWidth().alpha(if (saved != null) 0f else 1f).padding(vertical = Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
        ) {
            // User 19. 12.: pilulky jen zapnuté v Nastavení › Záložky a přehrávač (výchozí vypnuté).
            val pp = viewModel.playerPrefs
            // Katalog #25 OP2 (PR1): řada 1,2× · Spánek · Kapitoly · Záložka · Verze (Nastavení › Přehrávač).
            if (pp.chipRow) {
                if (state.showSpeedButton) SpeedChip(state, viewModel)
                if (state.showSleepButton || state.sleepAtEnd || state.sleepMinutesLeft != null) SleepChip(state, viewModel)
                if (pp.chipChapters && chapters.size > 1) ChaptersChip(state, chapters, viewModel)
            }
            // V řadě čipů je Záložka čipem místo tlačítka u názvu (stejná volba „Tlačítko Záložka“).
            if (canBookmark && (pp.chipBookmark || (pp.chipRow && pp.transportBookmark))) {
                FilterChip(
                    selected = false,
                    onClick = {
                        if (tapOk() && saved == null) viewModel.addBookmark()?.let { b -> if (viewModel.playerPrefs.bookmarkAskNote) { noteFresh = true; noteFor = b } else saved = b }
                    },
                    label = { Text("Záložka") },
                    leadingIcon = { BookmarkChipIcon() },
                )
            }
            if (pp.chipRow && pp.chipVersions) versions?.let { (source, open) -> VersionsChip(source) { if (tapOk() && saved == null) open() } }
            val boosted = (state.showBoost ?: 0) > 0
            if (pp.chipBoost || boosted) FilterChip(
                selected = boosted,
                onClick = { if (tapOk() && saved == null) viewModel.setShowBoost(if (boosted) null else BOOST_LEVEL) },
                label = { Text(if (state.isPodcastEpisode) "Zesílit hlas · tento pořad" else "Zesílit hlas · tato kniha") },
                leadingIcon = { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
            )
            if (pp.chipSilence || skipSilence) FilterChip(
                selected = skipSilence,
                onClick = { if (tapOk() && saved == null) { skipSilence = !skipSilence; viewModel.setSkipSilence(skipSilence) } },
                label = { Text("Ticho pryč") },
                leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
            )
        }
        saved?.let { b -> BookmarkSavedBanner(b, onNote = { noteFresh = false; noteFor = b; saved = null }, onDismiss = { saved = null }) }
        }
    }
}

@Composable
private fun WakeBanner(atMs: Long, posMs: Long, onReturn: () -> Unit, onDismiss: () -> Unit) {
    val time = remember(atMs) { SimpleDateFormat("H:mm", Locale("cs")).format(Date(atMs)) }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
    ) {
        Row(Modifier.padding(start = Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                "Usnul jsi asi v $time. Vrátit na ${fmt(posMs)}?",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.s),
            )
            TextButton(onClick = onReturn) { Text("Vrátit") }
            TextButton(onClick = onDismiss) { Text("Ne") }
        }
    }
}
