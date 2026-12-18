package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * DP1 (katalog #20, 2026-12-18): JEDEN řádek dílu pro všechny detaily pořadu (RSS, YouTube, ČT,
 * sloučený). Dřív 4 kopie (PodcastEpisodeRow, YoutubeEpisodeRow, CtvProgramScreen.EpisodeRow,
 * MergedEpisodeRow) se stejnou stavbou a jen jiným poměrem obrázku a pořadím tlačítek.
 * Stejné ovládání všude: hlavní tlačítko = poslech (Poslech / Pokračovat / Hraje / Přehrát znovu),
 * vedle Video jen u dílu s video verzí, ⋮ i dlouhý stisk = menu dílu.
 *
 * [meta] = předformátovaný řádek „datum · délka" (každý zdroj má jiný formát dat), zbývající čas
 * se připojí sám.
 */
@Composable
internal fun ShowEpisodeRow(
    title: String,
    image: String?,
    meta: String?,
    description: String?,
    downloaded: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    progress: Float?,
    canResume: Boolean,
    remainingLabel: String?,
    highlighted: Boolean,
    hasVideo: Boolean,
    onAudio: () -> Unit,
    onVideo: () -> Unit,
    onMore: () -> Unit,
    wideImage: Boolean = false,
    isFinished: Boolean = false,
    /** Viditelné „ukončit poslech" (user 2026-08-16); null = nezobrazí se. */
    onEndListening: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val currentOnMore by rememberUpdatedState(onMore)
    val accent = MaterialTheme.colorScheme.primary
    // NAVIGATE: zvýrazni hraný díl (isCurrent) i ten, ze kterého se uživatel proklikl (highlighted).
    val emphasized = isCurrent || highlighted
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (emphasized) accent.copy(alpha = 0.12f) else Color.Transparent)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { currentOnMore() }) }
            .padding(if (emphasized) 6.dp else 0.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(if (wideImage) 120.dp else 72.dp)
                    .height(if (wideImage) 68.dp else 72.dp)
                    .clip(MaterialTheme.shapes.small),
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (emphasized) accent else MaterialTheme.colorScheme.onBackground,
                )
                val line = listOfNotNull(meta?.takeIf { it.isNotBlank() }, remainingLabel).joinToString(" · ")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (downloaded) StatusIcon(Icons.Rounded.DownloadDone, "Staženo do telefonu")
                    if (isFinished) StatusIcon(Icons.Rounded.CheckCircle, "Poslechnuto")
                    if (line.isNotBlank()) {
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (progress != null && !isFinished) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp).padding(top = 6.dp),
                        color = accent,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        }
        if (!description.isNullOrBlank()) {
            // Tester 2.0.2: zkrácený popis s prázdnými řádky končil samotným „…“ na novém řádku →
            // sbalený popis bez zalomení (souvislý text), rozbalený v původní podobě.
            val collapsed = remember(description) { description.trim().replace(WHITESPACE_RUN, " ") }
            Text(
                if (expanded) description.trim() else collapsed,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clickable { expanded = !expanded },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (playIcon, playLabel) = when {
                isCurrent && isPlaying -> Icons.Rounded.GraphicEq to "Hraje"
                isCurrent -> Icons.Rounded.PlayArrow to "Pokračovat"
                canResume && !isFinished -> Icons.Rounded.PlayArrow to "Pokračovat"
                isFinished -> Icons.Rounded.Headphones to "Přehrát znovu"
                else -> Icons.Rounded.Headphones to "Poslech"
            }
            // Tester 2.0.3: velké písmo zalomilo „Pokračov/at“ → jeden řádek, užší okraje, širší místo pro poslech.
            val btnPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            FilledTonalButton(onClick = onAudio, modifier = Modifier.weight(1.3f), contentPadding = btnPadding) {
                Icon(playIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(playLabel, Modifier.padding(start = 6.dp), maxLines = 1, softWrap = false,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (hasVideo) {
                OutlinedButton(onClick = onVideo, modifier = Modifier.weight(1f), contentPadding = btnPadding) {
                    Icon(Icons.Rounded.OndemandVideo, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Video", Modifier.padding(start = 6.dp), maxLines = 1, softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            if (canResume && !isFinished && onEndListening != null) {
                EndListeningButton(onConfirm = onEndListening)
            }
            IconButton(onClick = onMore) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Další akce", modifier = Modifier.size(20.dp))
            }
        }
    }
}

private val WHITESPACE_RUN = Regex("\\s+")

@Composable
private fun StatusIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Icon(
        icon,
        contentDescription = label,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(16.dp).padding(end = 4.dp),
    )
}
