package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode

/**
 * Oblíbené díly ve Frontě (user 2026-12-14 19:26: „sekci, kde uvidím, co jsou moje oblíbené“): ▶ = přehrát,
 * srdíčko vpravo = odebrat z oblíbených. Tester 2.0.3 / user 18. 12. 20:02: ťuk otevře kartu pořadu se
 * zvýrazněným dílem ([onOpen]; když zdroj odvodit nejde, volající přehraje).
 */
internal fun LazyListScope.favoritesSection(
    items: List<QueuedEpisode>,
    onPlay: (QueuedEpisode) -> Unit,
    onOpen: (QueuedEpisode) -> Unit,
    onRemove: (QueuedEpisode) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "favorites_header") {
        Text(
            "Oblíbené díly",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = Spacing.l, top = Spacing.l, bottom = Spacing.xs),
        )
    }
    items(items, key = { "favorite_" + it.episodeId }) { ep ->
        SlovoMediaRow(
            model = SlovoMediaModel(
                title = ep.title,
                subtitle = ep.podcastTitle ?: ep.direct?.author,
                coverUrl = ep.coverUrl,
                placeholder = Icons.Rounded.Headphones,
            ),
            onClick = { onOpen(ep) },
            trailing = {
                Row {
                    IconButton(onClick = { onPlay(ep) }) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Přehrát", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onRemove(ep) }) {
                        Icon(Icons.Rounded.Favorite, contentDescription = "Odebrat z oblíbených", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            },
        )
    }
}
