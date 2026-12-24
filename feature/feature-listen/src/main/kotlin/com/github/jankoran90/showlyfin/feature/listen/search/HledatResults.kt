package com.github.jankoran90.showlyfin.feature.listen.search

import com.github.jankoran90.showlyfin.feature.listen.books.autor.AutorPocty
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatAutor
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatClovek
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatTop

/**
 * FOLIANT F7 Hledat všude (vzor Roon Audioman SearchTop / SearchResultsList): nejlepší shoda nahoře, police
 * autorů s fotkou a „N knih k poslechu“, herci a čtenáři. Ťuk na autora = karta autora, na herce = jeho díla.
 */

/** Malý náhled: kruh u lidí, jinak zaoblený čtverec; bez obrázku ikona. */
@Composable
internal fun SearchThumb(url: String?, circle: Boolean, placeholder: ImageVector, size: Dp = CoverSize.thumb) {
    val shape = if (circle) CircleShape else MaterialTheme.shapes.small
    Box(
        Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(placeholder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
    }
}

internal fun czCount(n: Int, one: String, few: String, many: String) =
    "$n " + when { n == 1 -> one; n in 2..4 -> few; else -> many }

/**
 * Podtitul autora: „11 knih k poslechu“ — katalog #25 OP6: totéž číslo jako na stránce autora (server [HledatAutor.kPoslechu]);
 * starší server: „4 knihy k poslechu · 19 her a četby“ (nuly vynechá).
 */
// Tester 2.0.37 (P2): po návštěvě stránky autora její počet z karet (AutorPocty), jinak serverový.
internal fun HledatAutor.countLine(): String = (AutorPocty.get(jmeno) ?: kPoslechu)?.let { n ->
    if (n > 0) czCount(n, "kniha k poslechu", "knihy k poslechu", "knih k poslechu") else roky ?: "Autor"
} ?: listOfNotNull(
    pocet.takeIf { it > 0 }?.let { czCount(it, "kniha k poslechu", "knihy k poslechu", "knih k poslechu") },
    del.takeIf { it > 0 }?.let { czCount(it, "hra a četba", "hry a četba", "her a četby") },
).joinToString(" · ").ifBlank { roky ?: "Autor" }

/** Nejlepší shoda: velká karta nahoře. [inLibrary] = kniha je v tvé knihovně (otevře se tvoje). */
@Composable
internal fun TopMatchCard(top: HledatTop, inLibrary: Boolean, serieCover: String? = null, onClick: () -> Unit) {
    val (label, title, sub) = when (top) {
        is HledatTop.Autor -> Triple("Autor", top.autor.jmeno, top.autor.countLine())
        is HledatTop.Kniha -> Triple(
            if (inLibrary) "Kniha · v tvé knihovně" else "Kniha",
            top.kniha.title,
            listOfNotNull(top.kniha.author, top.kniha.year?.take(4)).joinToString(" · "),
        )
        is HledatTop.Clovek -> Triple("Čte a hraje", top.clovek.jmeno, czCount(top.clovek.pocet, "dílo", "díla", "děl"))
        is HledatTop.Serie -> Triple(
            "Série", top.nazev,
            listOfNotNull(top.autor, top.dilu.takeIf { it > 0 }?.let { czCount(it, "díl", "díly", "dílů") }).joinToString(" · "),
        )
    }
    val image = when (top) {
        is HledatTop.Autor -> top.autor.foto
        is HledatTop.Kniha -> top.kniha.thumbnail
        is HledatTop.Serie -> serieCover
        else -> null
    }
    val person = top is HledatTop.Autor || top is HledatTop.Clovek
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
    ) {
        Row(Modifier.padding(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            SearchThumb(
                image, circle = person, size = CoverSize.row + CoverSize.thumb,
                placeholder = when (top) {
                    is HledatTop.Autor -> Icons.Rounded.Person
                    is HledatTop.Clovek -> Icons.Rounded.RecordVoiceOver
                    is HledatTop.Serie -> Icons.Rounded.CollectionsBookmark
                    is HledatTop.Kniha -> Icons.AutoMirrored.Rounded.LibraryBooks
                },
            )
            Column(Modifier.weight(1f).padding(start = Spacing.m)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sub.isNotBlank()) {
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * Police autorů (kruhové fotky) do „Vše“. Katalog #25 RB1: autoři a čtenáři zůstávají jako MENŠÍ kruhy nahoře
 * (dohoda 18. 12.: menší na výšku), knihy a nahrávky jsou pod nimi řádky.
 */
@Composable
internal fun AuthorShelf(authors: List<HledatAutor>, onOpen: (HledatAutor) -> Unit) =
    PersonCircles(authors, key = { "au-" + it.jmeno }, photo = { it.foto }, name = { it.jmeno },
        sub = { it.countLine().substringBefore(" · ") }, placeholder = Icons.Rounded.Person, onOpen = onOpen)

/** Čtou a hrají jako kruhy (Vše); celá skupina po čipu je seznam [PeopleRow]. */
@Composable
internal fun PeopleShelf(people: List<HledatClovek>, onOpen: (HledatClovek) -> Unit) =
    PersonCircles(people, key = { "pe-" + it.jmeno }, photo = { null }, name = { it.jmeno },
        sub = { czCount(it.pocet, "dílo", "díla", "děl") }, placeholder = Icons.Rounded.RecordVoiceOver, onOpen = onOpen)

@Composable
private fun <T> PersonCircles(
    items: List<T>,
    key: (T) -> String,
    photo: (T) -> String?,
    name: (T) -> String,
    sub: (T) -> String,
    placeholder: ImageVector,
    onOpen: (T) -> Unit,
) {
    val size = CoverSize.row + Spacing.l
    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.l), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        items(items, key = key) { p ->
            Column(
                Modifier.width(size + Spacing.xl).clickable { onOpen(p) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SearchThumb(photo(p), circle = true, placeholder = placeholder, size = size)
                Text(name(p), style = MaterialTheme.typography.bodySmall, maxLines = 2, textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = Spacing.xs))
                Text(sub(p), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Řádek autora (celá skupina po čipu „Autoři“). */
@Composable
internal fun AuthorRow(a: HledatAutor, onOpen: () -> Unit) = PersonRow(a.foto, a.jmeno, a.countLine(), Icons.Rounded.Person, onOpen)

@Composable
internal fun PeopleRow(p: HledatClovek, onOpen: () -> Unit) =
    PersonRow(null, p.jmeno, czCount(p.pocet, "dílo", "díla", "děl"), Icons.Rounded.RecordVoiceOver, onOpen)

@Composable
private fun PersonRow(photo: String?, name: String, sub: String, icon: ImageVector, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchThumb(photo, circle = true, placeholder = icon, size = CoverSize.row)
        Column(Modifier.weight(1f).padding(start = Spacing.m)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Revize F7: stav hledání ze serveru nad výsledky — chyba (bez sítě, výpadek) se Zkusit znovu, jinak proužek načítání. */
@Composable
internal fun HledatStatusRow(
    failed: Boolean,
    onRetry: () -> Unit,
    text: String = "Autoři, knihy a lidé se teď nenačetli (bez připojení nebo výpadek serveru).",
) {
    if (!failed) {
        androidx.compose.material3.LinearProgressIndicator(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.s, top = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.TextButton(onClick = onRetry) { Text("Zkusit znovu") }
    }
}
