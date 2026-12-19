package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BookmarkAdd
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.Bookmark
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.formatBookmarkTime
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

private val SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 2f, 3f)
private val SLEEP_OPTIONS = listOf(5, 15, 30, 45, 60, 90, 120)

/** Řada ovládání přehrávače (z [AudiobookPlayerScreen], úklid 2026-12-19): rychlost · ◀ · −seek · play · +seek · ▶ · časovač. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlayerTransportRow(
    state: PlayerState,
    chapters: List<Chapter>,
    queue: List<QueuedEpisode>,
    viewModel: AudiobookPlayerViewModel,
    canBookmark: Boolean = true,
) {
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.showSpeedButton) {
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
        val canSkipPrev = state.isPodcastEpisode || chapters.isNotEmpty()
        IconButton(
            onClick = { if (state.isPodcastEpisode) viewModel.playPrevInQueue() else viewModel.prevChapter() },
            enabled = canSkipPrev,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(
                Icons.Rounded.SkipPrevious,
                contentDescription = if (state.isPodcastEpisode) "Předchozí epizoda z fronty" else "Předchozí kapitola",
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
        val canSkipNext = if (state.isPodcastEpisode) {
            if (queueIdx >= 0) queueIdx < queue.lastIndex else queue.isNotEmpty()
        } else chapters.isNotEmpty()
        IconButton(
            onClick = { if (state.isPodcastEpisode) viewModel.playNextInQueue() else viewModel.nextChapter() },
            enabled = canSkipNext,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(
                Icons.Rounded.SkipNext,
                contentDescription = if (state.isPodcastEpisode) "Další epizoda z fronty" else "Další kapitola",
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (canSkipNext) 1f else 0.3f),
                modifier = Modifier.size(28.dp),
            )
        }

        val sleepActive = state.sleepAtEnd || state.sleepMinutesLeft != null
        // User 19. 12.: místo měsíčku Záložka (Nastavení › Záložky); běžící časovač se ukáže dál, ať jde vypnout.
        // Revize 2.0.7: časovač zůstává dostupný podržením Záložky; Záložka drží nastavení „Zeptat se na poznámku“.
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val showBookmark = canBookmark && viewModel.playerPrefs.transportBookmark && !sleepActive
        var noteFor by remember { mutableStateOf<Bookmark?>(null) }
        noteFor?.let { b ->
            BookmarkNoteDialog(
                initial = b.note, time = formatBookmarkTime(b.posMs),
                onSave = { viewModel.updateBookmarkNote(b.id, it); noteFor = null },
                // N56 (user 19. 12.): Zrušit u čerstvé záložky = žádná záložka (ne uložená bez poznámky).
                onDismiss = { viewModel.deleteBookmark(b.id); noteFor = null },
            )
        }
        if (showBookmark || state.showSleepButton || sleepActive) {
            Box {
                if (showBookmark) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .combinedClickable(
                                onClickLabel = "Uložit záložku",
                                onLongClickLabel = "Časovač spánku",
                                onClick = {
                                    val b = viewModel.addBookmark()
                                    if (b != null && viewModel.playerPrefs.bookmarkAskNote) noteFor = b
                                    else android.widget.Toast.makeText(
                                        ctx,
                                        if (b != null) "Záložka uložena v ${formatBookmarkTime(b.posMs)}" else "Tady záložku uložit nejde",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                onLongClick = { sleepMenu = true },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.BookmarkAdd,
                            contentDescription = "Záložka (podržením časovač spánku)",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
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

private fun trimSpeed(s: Float): String =
    if (s == s.toLong().toFloat()) s.toLong().toString() else s.toString().replace('.', ',')
