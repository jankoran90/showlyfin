package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.search.SavedPerson

/**
 * N58 (user 20. 12.): autoři a čtenáři uložení do Knihovny — řada nad knihami, ťuk = jejich karta,
 * dlouhý stisk = odebrat (stejně jako záložka na kartě). Katalog #25 RA3: kruhy (lidé), ne čtverce jako obaly.
 */
@Composable
internal fun LideRow(
    people: List<SavedPerson>,
    onOpen: (SavedPerson) -> Unit,
    onRemove: (SavedPerson) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.s)) {
        Text(
            "Autoři a čtenáři",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = Spacing.s, vertical = Spacing.xs),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            items(people, key = { "lide_" + it.cid }) { p -> PersonCircle(p, { onOpen(p) }, { onRemove(p) }) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonCircle(p: SavedPerson, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier.width(CoverSize.card * 0.7f).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(CoverSize.card * 0.6f).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!p.photo.isNullOrBlank()) AsyncImage(
                model = p.photo,
                contentDescription = p.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        Text(
            p.name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        Text(
            if (p.isAuthor) "autor" else "čte a hraje",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
