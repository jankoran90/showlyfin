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
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import com.github.jankoran90.showlyfin.feature.listen.kit.splitPeople
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState

/**
 * F9 přehrávač (katalog #20 PR1): pod názvem knihy „Autor › · čte X ›“ (katalog #25 OP2: jeden řádek)
 * a štítek „díl N · série · zdroj“. Jména jsou proklik na stránku člověka. U epizod pořadů se nekreslí
 * (tam je host / pořad).
 */
@Composable
internal fun PlayerBookCredits(
    state: PlayerState,
    onOpenPerson: ((String, String) -> Unit)?,
    /** Ťuk na štítek = karta knihy s Jinými verzemi (jiný čtenář / nahrávka téže knihy). */
    onOpenVersions: (() -> Unit)? = null,
    /** Kniha z fóra hraje jako díly feedu (isPodcastEpisode) — autor a čtenář pak ze serveru (user 20. 12.). */
    forum: WfRecording? = null,
    /** Zdroj nese čip Verze (řada čipů PR1) → ve štítku jen série. */
    sourceInChip: Boolean = false,
) {
    // N96: audiokniha z YouTube hraje jako díl, ale autora a čtenáře má (z alba knihy).
    if (state.isPodcastEpisode && forum == null && state.book == null) return
    AuthorReaderLine(
        authors = splitPeople(forum?.author ?: state.author),
        readers = splitPeople(forum?.interpret ?: state.narrator),
        onOpenPerson = onOpenPerson,
        readersLabel = if (forum == null && state.book?.drama == true) "hrají " else "čte ",
    )
    val tag = when {
        sourceInChip -> playerSeriesTag(state).orEmpty()
        forum != null -> "Z fóra"
        else -> playerSourceTag(state)
    }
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

/**
 * Katalog #25 OP2: „John Steinbeck › · čte Jan Pivec ›“ v jednom řádku, každé jméno proklik na stránku
 * člověka (autor / čtenář); bez [onOpenPerson] (dětský profil) jen text.
 */
@Composable
private fun AuthorReaderLine(authors: List<String>, readers: List<String>, onOpenPerson: ((String, String) -> Unit)?, readersLabel: String = "čte ") {
    if (authors.isEmpty() && readers.isEmpty()) return
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.onSurface))
    val text = buildAnnotatedString {
        fun people(role: CreditRole, names: List<String>) = names.forEachIndexed { i, name ->
            if (i > 0) append(", ")
            if (onOpenPerson != null) {
                withLink(LinkAnnotation.Clickable(tag = role.prefix + name, styles = link) { onOpenPerson(role.prefix + name, name) }) {
                    append(name)
                }
                append(" ›")
            } else append(name)
        }
        people(CreditRole.AUTHOR, authors)
        if (readers.isNotEmpty()) {
            if (authors.isNotEmpty()) append(" · ")
            append(readersLabel)
            people(CreditRole.READS, readers)
        }
    }
    Text(
        text,
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** „Díl 3 · Harry Potter“ — null, když série není známa. */
internal fun playerSeriesTag(state: PlayerState): String? = state.seriesName?.let { name ->
    state.seriesSequence?.let { "Díl $it · $name" } ?: name
}

/** „Díl 3 · Harry Potter · Moje knihovna“ — série jen je-li známa, zdroj vždy. */
internal fun playerSourceTag(state: PlayerState): String {
    val series = playerSeriesTag(state)
    val source = when {
        state.currentItemId == null -> null
        state.currentEpisodeId?.startsWith("yt:") == true -> "YouTube"
        state.isOfflineCopy || state.currentItemId == "offline" -> "Staženo v telefonu"
        else -> "Moje knihovna"
    }
    return listOfNotNull(series, source).joinToString(" · ")
}
