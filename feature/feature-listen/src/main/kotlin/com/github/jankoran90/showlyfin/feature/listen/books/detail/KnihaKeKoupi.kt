package com.github.jankoran90.showlyfin.feature.listen.books.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AtLoad
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaSuggestionsViewModel
import com.github.jankoran90.showlyfin.feature.listen.books.delkaLabel
import com.github.jankoran90.showlyfin.feature.listen.books.shortPeople

/**
 * Katalog #25 OP7 (Z4) — Audiotéka u knihy jako zdroj „Ke koupi“ (s cenou), oddělená od verzí k poslechu.
 * Sdílí ViewModel s policí „Z Audioteky“ níž (stejný klíč) → jeden dotaz. Knihu, kterou už máme, neukazuje.
 */
@Composable
internal fun KeKoupiBlock(
    title: String,
    author: String?,
    onOpen: (AtBook) -> Unit,
    viewModel: AudiotekaSuggestionsViewModel = hiltViewModel(key = "at-sugg-$title|$author"),
) {
    LaunchedEffect(title, author) { viewModel.load(title, author) }
    val st by viewModel.state.collectAsStateWithLifecycle()
    val book = (st as? AtLoad.Ready)?.data?.detail?.book?.takeIf { !it.isSeries && it.inLibrary == null } ?: return
    val price = book.price ?: if (book.free) "zdarma" else null
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Ke koupi",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.m),
        )
        Row(
            Modifier.fillMaxWidth().clickable { onOpen(book) }.padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.ShoppingCart,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(Spacing.xl),
            )
            Column(Modifier.weight(1f).padding(start = Spacing.m)) {
                Text("Audiokniha · Audiotéka", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        book.lectors.takeIf { it.isNotEmpty() }?.let { "čte " + shortPeople(it.joinToString(", ")) },
                        book.minutes?.let { delkaLabel(it * 60.0) },
                        "v Klubu".takeIf { book.inClub },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            price?.let {
                Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = Spacing.s))
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
