package com.github.jankoran90.showlyfin.feature.listen.books.serie

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed

/**
 * Série v detailu knihy (user 2026-12-18 14:30 „u dílu nabídka dalších dílů od nejstaršího po nejnovější nebo
 * aspoň následující díl“): „Série Harry Potter · 2. díl ze 7 ›“ (karta série), tlačítko Následující díl a pás
 * všech dílů v pořadí; tahle kniha je vybraná, díly z knihovny mají tečku.
 */
@Composable
fun KnihaSerieBlock(
    serie: Serie,
    n: Int?,
    library: List<Audiobook>,
    onOpenSerie: (id: String, nazev: String) -> Unit,
    onOpenKniha: (KnihaSeed) -> Unit,
) {
    val dily = serie.dily
    val idx = dily.indexOfFirst { it.n == n }
    val next = dily.getOrNull(idx + 1).takeIf { idx >= 0 }
    Column(Modifier.fillMaxWidth().padding(top = Spacing.s)) {
        Row(
            Modifier.fillMaxWidth().clickable { onOpenSerie(serie.id, serie.nazev) }
                .padding(horizontal = Spacing.l, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Série ${serie.nazev}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(n?.let { "$it. díl · ${dilu(dily.size)}" } ?: dilu(dily.size), "upravená".takeIf { serie.upraveno || serie.userSerie })
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Celá série")
        }
        next?.let { d ->
            OutlinedButton(
                onClick = { onOpenKniha(seedOf(d.nazev, d.autor ?: serie.autor, d.inLibrary(serie.nazev, library))) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.xs),
            ) {
                Text(
                    "Následující díl: ${d.n}. ${shortDil(d.nazev, serie.nazev)}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val listState = rememberLazyListState()
        LaunchedEffect(idx) { if (idx > 1) listState.scrollToItem(idx - 1) }
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            itemsIndexed(dily, key = { i, d -> "$i|${d.nazev}" }) { i, d ->
                val own = d.inLibrary(serie.nazev, library)
                FilterChip(
                    selected = i == idx,
                    onClick = { if (i != idx) onOpenKniha(seedOf(d.nazev, d.autor ?: serie.autor, own)) },
                    label = {
                        Text(
                            "${d.n}. ${shortDil(d.nazev, serie.nazev)}" + if (own != null) " •" else "",
                            maxLines = 1,
                        )
                    },
                )
            }
        }
    }
}

/** Díl → detail knihy; je-li v knihovně, rovnou s ní (verze z knihovny se najde jistě). */
internal fun seedOf(title: String, author: String?, book: Audiobook?): KnihaSeed =
    book?.let { KnihaSeed.of(it) } ?: KnihaSeed(title, author)

/** Řádek série v Hledat › Série (pod nadpisem „Série“ → název bez předpony, tester: „Série X“ dvakrát); s obalem. */
@Composable
fun SerieResultRow(serie: Serie, cover: String?, onClick: () -> Unit) {
    com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow(
        model = com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel(
            title = serie.nazev,
            coverUrl = cover,
            subtitle = listOfNotNull(serie.autor, dilu(serie.pocet), "tvoje úprava".takeIf { serie.upraveno || serie.userSerie })
                .joinToString(" · "),
            placeholder = androidx.compose.material.icons.Icons.Rounded.LibraryBooks,
        ),
        onClick = onClick,
    )
}
