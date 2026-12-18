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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * RESONANCE (SHW-81): kanonický řádek epizody podcastu — JEDEN zdroj vzhledu pro online detail
 * pořadu ([RssPodcastScreen]) i offline detail ([OfflinePodcastDetailScreen]). Bezstavový:
 * obrázek epizody + název + `datum·délka` + popis (3ř. rozklik) + [Poslech/Pokračovat] + volitelně
 * [Video] + [⋮]. `date`/`duration` jsou syrové řetězce z feedu (offline předá ISO datum/délku).
 */
@Composable
internal fun PodcastEpisodeRow(
    title: String,
    image: String?,
    date: String?,
    duration: String?,
    description: String?,
    downloaded: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    progress: Float?,
    canResume: Boolean,
    remainingLabel: String?,
    hasVideo: Boolean,
    highlighted: Boolean,
    /** User (2026-08-16, „doposlouchané epizody ať se označí jako poslechnuté, znak vidět všude") —
     * dohraná epizoda (DirectResumeStore.Mark.isFinished): checkmark místo progress baru, tlačítko
     * nabídne přehrání OD ZAČÁTKU (ne pokračování na konci). */
    isFinished: Boolean = false,
    onPlay: () -> Unit,
    onVideo: () -> Unit,
    onMore: () -> Unit,
    /** User (2026-08-16, „ikonu ukončit poslech přímo na kartě/v detailu") — viditelné tlačítko v
     *  řádku akcí, ne jen schované v „⋮" menu. null = nezobrazí se (žádná rozdělaná pozice). */
    onEndListening: (() -> Unit)? = null,
) {
    // DP1: jeden řádek dílu pro všechny zdroje (ShowEpisodeRow).
    ShowEpisodeRow(
        title = title, image = image,
        meta = listOfNotNull(formatRssDate(date), formatRssDuration(duration)).joinToString(" · "),
        description = description, downloaded = downloaded, isCurrent = isCurrent, isPlaying = isPlaying,
        progress = progress, canResume = canResume, remainingLabel = remainingLabel, highlighted = highlighted,
        hasVideo = hasVideo, onAudio = onPlay, onVideo = onVideo, onMore = onMore,
        isFinished = isFinished, onEndListening = onEndListening,
    )
}

/** "YYYY-MM-DD" → "D. M. YYYY"; jinak vrať vstup zkrácený (RFC822 pubDate). */
internal fun formatRssDate(d: String?): String? {
    if (d.isNullOrBlank()) return null
    val p = d.take(10).split("-")
    if (p.size == 3) {
        val day = p[2].toIntOrNull()
        val mon = p[1].toIntOrNull()
        val year = p[0].toIntOrNull()
        if (day != null && mon != null && year != null) return "$day. $mon. $year"
    }
    return d.take(16)
}

/** itunes:duration → čitelně. "1:02:03"/"02:03" nech, čisté sekundy zformátuj. */
internal fun formatRssDuration(d: String?): String? {
    val t = d?.trim().orEmpty()
    if (t.isEmpty()) return null
    if (":" in t) return t
    val sec = t.toLongOrNull() ?: return null
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
