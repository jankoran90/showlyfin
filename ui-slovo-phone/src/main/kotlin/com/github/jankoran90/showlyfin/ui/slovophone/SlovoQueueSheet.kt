package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.ui.QueueScreen

/**
 * Katalog #25 OP3 (FS1, Pocket Casts „Up Next“): Fronta jako panel vysunutý z mini přehrávače místo celé
 * obrazovky. Obsah je stejná [QueueScreen] (souhrn, akce, tažení, gesta); prokliky panel zavřou.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SlovoQueueSheet(
    onDismiss: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenSourceEpisode: (sourceType: String, ref: String, title: String, episodeKey: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(QUEUE_SHEET_HEIGHT)) {
            Text(
                "Fronta",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs),
            )
            QueueScreen(
                onOpenPlayer = { onDismiss(); onOpenPlayer() },
                onOpenBook = { onDismiss(); onOpenBook(it) },
                onOpenSourceEpisode = { type, ref, title, key -> onDismiss(); onOpenSourceEpisode(type, ref, title, key) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

/** Výška panelu po plném vytažení (zbytek nechá tušit obsah pod ním). */
private const val QUEUE_SHEET_HEIGHT = 0.92f
