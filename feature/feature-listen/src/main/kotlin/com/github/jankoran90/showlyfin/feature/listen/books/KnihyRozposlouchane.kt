package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookCard
import com.github.jankoran90.showlyfin.feature.listen.ui.BookFilter

/**
 * Katalog #20 KN1 — odznak druhu na obalu (🎧 audiokniha / 🎭 dramatizace) a řada „Rozposlouchané“ nahoře
 * v Knihách. Odznak jen u jistého druhu ([KnihaDruh.NEZNAMY] bez odznaku — nehádáme).
 */
@Composable
fun BoxScope.DruhBadge(druh: KnihaDruh) {
    val icon = when (druh) {
        KnihaDruh.AUDIO -> Icons.Rounded.Headphones
        KnihaDruh.DRAMA -> Icons.Rounded.TheaterComedy
        KnihaDruh.NEZNAMY -> return
    }
    Icon(
        imageVector = icon,
        contentDescription = if (druh == KnihaDruh.DRAMA) "Dramatizace" else "Audiokniha",
        tint = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(Spacing.s)
            .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
            .padding(Spacing.xxs)
            .size(Spacing.l),
    )
}

/**
 * Rozposlouchané knihy (naposled poslouchané první) — jen bez filtrů (kromě druhu), ať se neplete s výběrem.
 * Prázdný seznam = řada se nezobrazí.
 */
fun rozposlouchane(books: List<Audiobook>, f: KnihyFilter): List<Audiobook> {
    if (f.query.isNotBlank() || f.autori.isNotEmpty() || f.zanry.isNotEmpty() || f.stav != BookFilter.ALL) return emptyList()
    return books.filter { it.progress > 0.001 && !it.isFinished }
        .filter { b ->
            when (f.druh) {
                KnihyKeys.DRUH_AUDIO -> b.druh() == KnihaDruh.AUDIO
                KnihyKeys.DRUH_DRAMA -> b.druh() == KnihaDruh.DRAMA
                else -> true
            }
        }
        .sortedByDescending { it.lastUpdate ?: 0L }
}

internal fun rozposlouchaneLabel(b: Audiobook): String {
    val p = b.prubeh()
    val left = if (b.durationSec > 0) (b.durationSec * (1 - p)).takeIf { it >= 60 }?.let { "zbývá " + delkaLabel(it) } else null
    return listOfNotNull("${(p * 100).toInt()}\u00A0%", left).joinToString(" · ")
}

@Composable
internal fun RozposlouchaneRow(
    books: List<Audiobook>,
    downloaded: Set<String>,
    playingId: String?,
    showDruh: Boolean,
    onOpenBook: (String) -> Unit,
    onBookActions: (Audiobook) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.s)) {
        Text(
            "Rozposlouchané",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = Spacing.s, vertical = Spacing.xs),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            items(books, key = { "roz_" + it.id }) { b ->
                Column(Modifier.width(CoverSize.card)) {
                    AudiobookCard(
                        book = b,
                        onClick = { onOpenBook(b.id) },
                        downloaded = b.id in downloaded,
                        isPlaying = b.id == playingId,
                        onLongClick = { onBookActions(b) },
                        badge = if (showDruh) ({ DruhBadge(b.druh()) }) else null,
                    )
                    // Katalog #25 RA3: kolik je poslechnuto a kolik zbývá („44 % · zbývá 2 h 10 min“).
                    Text(
                        rozposlouchaneLabel(b),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = Spacing.xs),
                    )
                }
            }
        }
    }
}
