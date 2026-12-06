package com.github.jankoran90.showlyfin.feature.listen.share

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Tenká vrstva nad [EpisodeSharer] (scope přežije zavření nabídky dílu). */
@HiltViewModel
class EpisodeShareViewModel @Inject constructor(
    private val sharer: EpisodeSharer,
) : ViewModel() {
    val pending: StateFlow<EpisodeShareTarget?> = sharer.pending

    fun ask(target: EpisodeShareTarget) = sharer.ask(target)
    fun dismiss() = sharer.ask(null)

    fun shareFile(target: EpisodeShareTarget, onMessage: (String) -> Unit) {
        dismiss()
        onMessage("Připravuji soubor ke sdílení…")
        viewModelScope.launch { sharer.shareFile(target)?.let(onMessage) }
    }

    fun shareLink(target: EpisodeShareTarget, onMessage: (String) -> Unit) {
        dismiss()
        viewModelScope.launch { sharer.shareLink(target)?.let(onMessage) }
    }
}

/**
 * Jedna položka „Sdílet“ do nabídky dílu (user 11:31 „sdílet odkaz a soubor plete se, proč dva“) — po ťuknutí
 * [EpisodeShareDialogHost] nabídne Odkaz / Soubor s vysvětlením. Host žije v shellu, nabídka dílu se mezitím zavře.
 */
@Composable
fun rememberEpisodeShareActions(): (EpisodeShareTarget) -> List<ListenEpisodeAction> {
    val vm: EpisodeShareViewModel = hiltViewModel()
    val context = LocalContext.current
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    // User 11:50 „odkaz ke stažení s kartami a popisky stačí, netřeba přímo soubor“ → Sdílet = rovnou odkaz
    // (stránka s obrázkem, popiskem, přehrávačem a Stáhnout). Volba Odkaz/Soubor ([EpisodeShareDialogHost]) zůstává
    // v kódu nevyužitá, kdyby se soubor vracel.
    return { target ->
        if (target.audioUrl != null || target.youtubeVideoId != null) {
            listOf(ListenEpisodeAction(Icons.Rounded.Share, "Sdílet") { vm.shareLink(target, toast) })
        } else emptyList()
    }
}

/** Volba „jak sdílet“ — vložená jednou do shellu Slova, reaguje na [EpisodeSharer.pending]. */
@Composable
fun EpisodeShareDialogHost() {
    val vm: EpisodeShareViewModel = hiltViewModel()
    // Volba otevřená při odchodu z appky se po návratu nesmí ukázat znovu (pending žije v singletonu, revize P3).
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.dismiss() } }
    val target by vm.pending.collectAsState()
    val t = target ?: return
    val context = LocalContext.current
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    val canLink = t.audioUrl != null || t.youtubeVideoId != null
    val canFile = t.audioUrl != null || t.offlineKey != null
    AlertDialog(
        onDismissRequest = vm::dismiss,
        title = { Text("Sdílet díl") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t.displayTitle(), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                if (canLink) {
                    ShareChoice(
                        Icons.Rounded.Link, "Odkaz",
                        "Krátká zpráva s obrázkem a popiskem, přehraje se v prohlížeči. Jde i přes SMS.",
                    ) { vm.shareLink(t, toast) }
                }
                if (canFile) {
                    ShareChoice(
                        Icons.Rounded.AudioFile, "Soubor",
                        "Celý zvuk (často desítky MB) s obalem a popiskem — do WhatsAppu nebo e-mailu, ne přes SMS.",
                    ) { vm.shareFile(t, toast) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = vm::dismiss) { Text("Zrušit") } },
    )
}

@Composable
private fun ShareChoice(icon: ImageVector, label: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
