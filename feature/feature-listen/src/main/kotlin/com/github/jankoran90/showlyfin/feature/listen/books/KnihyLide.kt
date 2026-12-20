package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.compose.foundation.layout.Arrangement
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
import com.github.jankoran90.showlyfin.core.ui.CoverCard
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.search.SavedPerson

/**
 * N58 (user 20. 12.): autoři a čtenáři uložení do Knihovny — řada nad knihami, ťuk = jejich karta,
 * dlouhý stisk = odebrat (stejně jako záložka na kartě).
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
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            items(people, key = { "lide_" + it.cid }) { p ->
                CoverCard(
                    title = p.name,
                    subtitle = if (p.isAuthor) "autor" else "čte a hraje",
                    imageUrl = p.photo,
                    onClick = { onOpen(p) },
                    onLongClick = { onRemove(p) },
                    placeholder = Icons.Rounded.Person,
                    modifier = Modifier.width(CoverSize.card),
                )
            }
        }
    }
}
