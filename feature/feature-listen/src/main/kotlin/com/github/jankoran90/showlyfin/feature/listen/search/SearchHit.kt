package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.padding
import com.github.jankoran90.showlyfin.core.domain.normalizeForSearch
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaDruh
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.authorMatches
import com.github.jankoran90.showlyfin.feature.listen.books.autor
import com.github.jankoran90.showlyfin.feature.listen.books.delkaLabel
import com.github.jankoran90.showlyfin.feature.listen.books.druh
import com.github.jankoran90.showlyfin.feature.listen.books.parseForumDuration
import com.github.jankoran90.showlyfin.feature.listen.books.prubeh
import com.github.jankoran90.showlyfin.feature.listen.books.realPeople
import com.github.jankoran90.showlyfin.feature.listen.books.shortPeople
import com.github.jankoran90.showlyfin.feature.listen.books.titleMatches
import com.github.jankoran90.showlyfin.feature.listen.books.toVerze
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow

/**
 * Katalog #25 RB1 (user 23. 12.): výsledky Hledat všude STEJNÝM řádkem — obal, název, „Autor · čte X“ (dramatizace
 * „Hrají: …“), štítek zdroje a délka, vpravo ▶ (Ke koupi cena). Ťuk = karta, ▶ = přehrát (dohoda 18. 12.).
 * Dřív čtyři podoby: řádky fóra s ▶ a +, karty YouTube s +, karty Audiotéky s cenou, kruh autora.
 */
internal class SearchHit(
    val key: String,
    val title: String,
    val author: String?,
    /** Čte (audiokniha) / hrají (dramatizace); null = nevíme. */
    val people: String?,
    val drama: Boolean,
    /** Štítek zdroje: „fórum“, „YouTube“, „Rozhlas“, „v knihovně“, „Audiotéka“, „3 nahrávky“… */
    val source: String,
    val durationSec: Double? = null,
    val cover: String? = null,
    val progress: Float? = null,
    /** Ke koupi: cena místo ▶. */
    val price: String? = null,
    val placeholder: ImageVector = Icons.Rounded.Headphones,
    val onOpen: () -> Unit,
    /** null = nejde přehrát rovnou (jen karta). */
    val onPlay: (() -> Unit)? = null,
    val onLongPress: (() -> Unit)? = null,
) {
    /** Klíč díla pro seskupení verzí téže knihy pod sebe (bez diakritiky, bez čísla dílu na konci). */
    val workKey: String = workKeyOf(title)

    fun subtitle(): String? {
        val who = people?.let(::realPeople)?.let { shortPeople(it) }?.let { if (drama) "Hrají: $it" else "čte $it" }
        return listOfNotNull(author?.takeIf { it.isNotBlank() }, who).joinToString(" · ").ifBlank { null }
    }

    fun meta(): String = listOfNotNull(source.takeIf { it.isNotBlank() }, durationSec?.takeIf { it > 0 }?.let(::delkaLabel))
        .joinToString(" · ")
}

private val PART_TAIL = Regex("\\s+\\d{1,3}$")
private val LEAD_JUNK = Regex("^[^\\p{L}\\p{N}]+")

internal fun workKeyOf(title: String): String =
    title.normalizeForSearch().replace(LEAD_JUNK, "").replace(PART_TAIL, "").trim()

@Composable
internal fun SearchHitRow(hit: SearchHit, modifier: Modifier = Modifier) {
    SlovoMediaRow(
        model = SlovoMediaModel(
            title = hit.title,
            subtitle = hit.subtitle(),
            coverUrl = hit.cover,
            meta = hit.meta().ifBlank { null },
            progress = hit.progress,
            placeholder = hit.placeholder,
        ),
        onClick = hit.onOpen,
        onLongClick = hit.onLongPress,
        modifier = modifier,
        trailing = {
            when {
                hit.price != null -> Text(
                    hit.price,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(start = Spacing.s),
                )
                hit.onPlay != null -> IconButton(onClick = hit.onPlay) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Přehrát")
                }
            }
        },
    )
}

// ── převody zdrojů na jeden řádek ───────────────────────────────────────────────────────────────

internal fun Audiobook.toHit(onOpen: () -> Unit, onPlay: (() -> Unit)?) = SearchHit(
    key = "b$id",
    title = title,
    author = author,
    people = narrator?.takeIf { it.isNotBlank() && !authorMatches(author, it) },
    drama = druh() == KnihaDruh.DRAMA,
    source = "v knihovně",
    durationSec = durationSec.takeIf { it > 0 },
    cover = coverUrl,
    progress = prubeh().toFloat().takeIf { it > 0f },
    placeholder = Icons.AutoMirrored.Rounded.LibraryBooks,
    onOpen = onOpen,
    onPlay = onPlay,
)

/** Dílo z Procházet (Rozhlas, YouTube ověřené Panáčkem) nebo audiokniha z YouTube (`ytkniha:`). */
internal fun SourceSearchResult.toWorkHit(onOpen: () -> Unit, onPlay: (() -> Unit)?): SearchHit {
    val v = toVerze(KnihaSeed(title, autor()))
    return SearchHit(
        key = "w$type$ref",
        title = title,
        author = autor(),
        people = v.people,
        drama = v.druh == KnihaDruh.DRAMA,
        source = v.zdroj.label,
        durationSec = v.durationSec,
        cover = thumbnail,
        onOpen = onOpen,
        onPlay = onPlay,
    )
}

/** Kniha z katalogu (`dk-kniha:`) — všechny její nahrávky; [SourceSearchResult.episodeCount] = počet nahrávek. */
internal fun SourceSearchResult.toCatalogHit(onOpen: () -> Unit, onPlay: (() -> Unit)?): SearchHit {
    val count = episodeCount ?: 0
    val onlyCatalog = count == 0 || subtitle?.contains("jen v katalogu") == true
    return SearchHit(
        key = "k$ref",
        title = title,
        author = author,
        people = null,
        drama = false,
        source = if (onlyCatalog) "jen v katalogu" else czCount(count, "nahrávka", "nahrávky", "nahrávek"),
        cover = thumbnail,
        placeholder = Icons.AutoMirrored.Rounded.LibraryBooks,
        onOpen = onOpen,
        onPlay = onPlay.takeUnless { onlyCatalog },
    )
}

internal fun WfRecording.toHit(onOpen: () -> Unit, onPlay: (() -> Unit)?, onLongPress: (() -> Unit)?) = SearchHit(
    key = "f$id",
    title = bookTitle ?: title,
    author = author,
    people = interpret,
    drama = kind == "dramatizace",
    source = "fórum",
    durationSec = parseForumDuration(duration),
    // Obal knihy z Databáze knih (jisté párování) má přednost před náhledem z příspěvku.
    cover = bookCover ?: cover,
    placeholder = Icons.Rounded.Forum,
    onOpen = onOpen,
    onPlay = onPlay,
    onLongPress = onLongPress,
)

internal fun AtBook.toHit(onOpen: () -> Unit) = SearchHit(
    key = (if (isSeries) "as" else "ab") + id,
    title = title,
    author = authors.joinToString(", ").ifBlank { null },
    people = lectors.joinToString(", ").ifBlank { null },
    drama = false,
    source = listOfNotNull("Audiotéka", "série".takeIf { isSeries }, "máš".takeIf { inLibrary != null }).joinToString(" · "),
    durationSec = minutes?.takeIf { it > 0 }?.times(60.0),
    cover = imageUrl,
    price = when {
        free -> "zdarma"
        inLibrary != null -> null
        else -> price
    },
    placeholder = Icons.Rounded.ShoppingCart,
    onOpen = onOpen,
)

/**
 * Skupina Knihy (katalog #25 OP6): knihovna, katalog, Procházet, fórum a YouTube v JEDNOM seznamu. Verze téže knihy
 * stojí pod sebou (pořadí podle první verze, tedy podle relevance zdroje); kniha z katalogu se schová, když je
 * v seznamu její nahrávka (karta knihy ukáže všechny verze tak jako tak).
 */
internal fun mergeBookHits(
    mine: List<SearchHit>,
    catalog: List<SearchHit>,
    recordings: List<SearchHit>,
    /** N97: normalizovaný dotaz — kniha s přesně tímhle názvem první („Babička“ před „Babička na útěku“). */
    norm: String = "",
): List<SearchHit> {
    val rest = catalog.filterNot { c ->
        (mine + recordings).any { r -> titleMatches(r.title, c.title) && (c.author == null || r.author == null || authorMatches(c.author, r.author)) }
    }
    val groups = LinkedHashMap<String, MutableList<SearchHit>>()
    for (h in mine + rest + recordings) groups.getOrPut(h.workKey.ifBlank { h.key }) { mutableListOf() } += h
    val q = workKeyOf(norm)
    // Stabilní řazení: přesný název → název začíná dotazem → zbytek v pořadí relevance zdrojů.
    val ordered = if (q.isBlank()) groups.entries.toList() else groups.entries.sortedBy { (k, _) ->
        when {
            k == q -> 0
            k.startsWith("$q ") -> 1
            else -> 2
        }
    }
    return ordered.flatMap { it.value }.distinctBy { it.key }
}
