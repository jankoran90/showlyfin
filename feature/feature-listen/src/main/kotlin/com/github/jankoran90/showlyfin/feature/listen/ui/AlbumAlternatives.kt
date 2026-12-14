package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.data.uploader.model.YtAlbumAlternative

/**
 * Slovo 2026-12-14 (user 17:11 ANO „Jiné nahrávky téže knihy na kartě alba"; dřív 13:34 „díly duplicitně …
 * obsah nevím, který je kvalitnější"): pod kapitolami audioknihy z YouTube další nahrávky stejného titulu —
 * kdo nahrál, kdo čte, počet dílů a délka; klepnutí otevře tu nahrávku jako vlastní album.
 */
internal fun LazyListScope.albumAlternatives(
    alternatives: List<YtAlbumAlternative>,
    onOpen: (ref: String, title: String) -> Unit,
) {
    item(key = "alternativesTitle") {
        Text(
            "Jiné nahrávky",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 26.dp, bottom = 4.dp),
        )
    }
    items(alternatives, key = { "alt:" + it.ref }) { alt ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpen(alt.ref, alt.title) }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = alt.thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(56.dp).clip(MaterialTheme.shapes.small),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    alt.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (alt.subtitle.isNotBlank()) Text(
                    alt.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    }
}
