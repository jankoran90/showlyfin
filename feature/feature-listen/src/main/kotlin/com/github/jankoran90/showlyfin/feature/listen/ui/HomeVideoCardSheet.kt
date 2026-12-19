package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.core.ui.CoverCardShape

/**
 * Karta videa z NESLEDOVANÉHO YouTube kanálu (dozor za usera 2026-12-18 22:45, volba 1): ťuk v Pokračovat
 * otevře jen tohle video — kanál nahrává různé věci, celý by byl k ničemu. Přehrát / otevřít kanál /
 * ukončit poslech jsou tlačítka, ťuk sám nic nepouští (pravidlo usera 18. 12. 20:02).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeVideoCardSheet(
    title: String,
    channel: String,
    imageUrl: String?,
    description: String?,
    progress: Float,
    remaining: String?,
    onPlay: () -> Unit,
    onOpenChannel: () -> Unit,
    onEndListening: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Prohlídka 2026-12-19: ukončení maže pozici nevratně → potvrdit jako všude jinde (EndListeningButton).
    var confirmEnd by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (confirmEnd) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("Ukončit poslech?") },
            text = { Text("Smaže se uložená pozice videa a zmizí z řady Pokračovat na Domů.") },
            confirmButton = { TextButton(onClick = { confirmEnd = false; onDismiss(); onEndListening() }) { Text("Ukončit") } },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Zrušit") } },
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(CoverCardShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (imageUrl != null) {
                    AsyncImage(model = imageUrl, contentDescription = title, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Rounded.Podcasts, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                }
            }
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(channel.takeIf { it.isNotBlank() }, remaining).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (progress > 0f) LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { onDismiss(); onPlay() }) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text(if (progress > 0f) "Pokračovat" else "Přehrát", Modifier.padding(start = 6.dp))
                }
                OutlinedButton(onClick = { onDismiss(); onOpenChannel() }) {
                    Icon(Icons.Rounded.VideoLibrary, null)
                    Text("Kanál", Modifier.padding(start = 6.dp))
                }
            }
            if (!description.isNullOrBlank()) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                )
            }
            TextButton(onClick = { confirmEnd = true }) {
                Icon(Icons.Rounded.Close, null)
                Text("Ukončit poslech", Modifier.padding(start = 6.dp))
            }
        }
    }
}
