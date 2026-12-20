package com.github.jankoran90.showlyfin.feature.listen.ui

import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditRole
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditsLine
import com.github.jankoran90.showlyfin.feature.listen.kit.splitPeople
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState

/**
 * F9 přehrávač (katalog #20 PR1): pod názvem knihy autor ›, čte ›, a štítek „díl N · série · zdroj“.
 * Jména jsou proklik na stránku člověka. U epizod pořadů se nekreslí (tam je host / pořad).
 */
@Composable
internal fun PlayerBookCredits(
    state: PlayerState,
    onOpenPerson: ((String, String) -> Unit)?,
    /** Ťuk na štítek = karta knihy s Jinými verzemi (jiný čtenář / nahrávka téže knihy). */
    onOpenVersions: (() -> Unit)? = null,
    /** Kniha z fóra hraje jako díly feedu (isPodcastEpisode) — autor a čtenář pak ze serveru (user 20. 12.). */
    forum: WfRecording? = null,
) {
    if (state.isPodcastEpisode && forum == null) return
    CreditsLine(
        CreditRole.AUTHOR, splitPeople(forum?.author ?: state.author), onOpenPerson,
        modifier = Modifier.fillMaxWidth(), showLabel = false, textAlign = TextAlign.Center, maxLines = 1,
    )
    CreditsLine(
        CreditRole.READS, splitPeople(forum?.interpret ?: state.narrator), onOpenPerson,
        modifier = Modifier.fillMaxWidth(), showLabel = true, textAlign = TextAlign.Center, maxLines = 1,
        style = MaterialTheme.typography.bodySmall,
    )
    val tag = if (forum != null) "Z fóra" else playerSourceTag(state)
    if (tag.isNotBlank()) Text(
        if (onOpenVersions != null) "$tag · Verze ›" else tag,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
            .then(if (onOpenVersions != null) Modifier.clickable(onClick = onOpenVersions) else Modifier)
            .padding(top = 2.dp),
    )
}

/** „Díl 3 · Harry Potter · Moje knihovna“ — série jen je-li známa, zdroj vždy. */
internal fun playerSourceTag(state: PlayerState): String {
    val series = state.seriesName?.let { name ->
        state.seriesSequence?.let { "Díl $it · $name" } ?: name
    }
    val source = when {
        state.currentItemId == null -> null
        state.currentEpisodeId?.startsWith("yt:") == true -> "YouTube"
        state.isOfflineCopy || state.currentItemId == "offline" -> "Staženo v telefonu"
        else -> "Moje knihovna"
    }
    return listOfNotNull(series, source).joinToString(" · ")
}
