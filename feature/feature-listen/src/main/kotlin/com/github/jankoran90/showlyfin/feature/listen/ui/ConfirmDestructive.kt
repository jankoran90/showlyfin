package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Prohlídka 19. 12. (P2): potvrzení hromadného mazání (stažené díly, fronta) — jeden omylem ťuk nic nesmaže. */
@Composable
internal fun ConfirmDestructive(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}
