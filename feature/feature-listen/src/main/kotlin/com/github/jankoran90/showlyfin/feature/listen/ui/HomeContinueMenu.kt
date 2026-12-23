package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable

/**
 * Katalog #25 OP9 / JD1 (2026-12-23): jedna karta obalu na Domů — ⋮ pod názvem i podržení otevřou TUTO
 * nabídku (dřív ✕ přes obal a podržení = rovnou Sdílet). ▶ na obalu zůstává jen v Pokračovat.
 */
@Composable
internal fun HomeContinueMenu(
    title: String,
    playing: Boolean,
    started: Boolean,
    openLabel: String,
    onPlayPause: () -> Unit,
    onOpen: (() -> Unit)?,
    onEndListening: () -> Unit,
    onShare: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    ListenEpisodeActionSheet(
        title = title,
        actions = listOfNotNull(
            if (playing) ListenEpisodeAction(Icons.Rounded.Pause, "Pozastavit", onClick = onPlayPause)
            else ListenEpisodeAction(Icons.Rounded.PlayArrow, "Pustit", onClick = onPlayPause),
            onOpen?.let { ListenEpisodeAction(Icons.AutoMirrored.Rounded.OpenInNew, openLabel, onClick = it) },
            if (started) ListenEpisodeAction(
                Icons.Rounded.Close, "Ukončit poslech",
                confirmMessage = "Ukončit poslech? Zmizí z Pokračovat a příště se začne od začátku.",
                onClick = onEndListening,
            ) else null,
            onShare?.let { ListenEpisodeAction(Icons.Rounded.PersonAdd, "Sdílet s…", onClick = it) },
        ),
        onDismiss = onDismiss,
    )
}
