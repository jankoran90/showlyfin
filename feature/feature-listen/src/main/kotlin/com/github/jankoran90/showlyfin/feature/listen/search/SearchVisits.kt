package com.github.jankoran90.showlyfin.feature.listen.search

import com.github.jankoran90.showlyfin.feature.listen.books.titleExact
import com.github.jankoran90.showlyfin.feature.listen.books.authorMatches
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * FOLIANT F7 (vzor Roon Audioman HL3): prázdné Hledat = „Naposledy otevřené“ z hledání (kniha, dílo, autor,
 * herec, série) s ✕ a Vymazat a pod tím „Zkus“ (autoři a žánry z knihovny). Ukládá se jen se zapnutou
 * historií (Nastavení › Hledat › Pamatovat hledání).
 */
data class SearchVisit(
    /** [KNIHA] = kniha z knihovny (id), [DILO] = dílo / kniha z katalogu, [AUTOR], [CLOVEK], [SERIE]. */
    val kind: String,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val image: String? = null,
    /** Jen u [DILO]: typ, kategorie, autor, rok — aby se otevřelo stejně jako z výsledků. */
    val type: String? = null,
    val kat: String? = null,
    val author: String? = null,
    val year: String? = null,
    /** Jen u [DILO], revize F7: popis, obsazení, čte, počet epizod, puštěno dětem — detail dostane plný seed. */
    val summary: String? = null,
    val about: String? = null,
    val cast: String? = null,
    val reader: String? = null,
    val episodeCount: Int? = null,
    val kidsVisible: Boolean? = null,
    /** Podtitulek pro řádek v Naposledy otevřené (u díla autor); [subtitle] = původní podtitulek díla. */
    val line: String? = null,
) {
    val key: String get() = "$kind:$id"

    fun asWork() = SourceSearchResult(type = type ?: "rss", ref = id, title = title, subtitle = subtitle,
        thumbnail = image, summary = summary, episodeCount = episodeCount, kat = kat, about = about,
        kidsVisible = kidsVisible, author = author, cast = cast, reader = reader, year = year)

    /** Druhý řádek v Naposledy otevřené. */
    val shownLine: String? get() = line ?: subtitle

    companion object {
        const val KNIHA = "kniha"
        const val DILO = "dilo"
        const val AUTOR = "autor"
        const val CLOVEK = "clovek"
        const val SERIE = "serie"

        fun of(w: SourceSearchResult) = SearchVisit(DILO, w.ref, w.title, w.subtitle, w.thumbnail,
            w.type, w.kat, w.author, w.year, w.summary, w.about, w.cast, w.reader, w.episodeCount, w.kidsVisible,
            line = w.author ?: w.subtitle)

        fun of(b: Audiobook) = SearchVisit(KNIHA, b.id, b.title, b.author, b.coverUrl)
    }
}

object SearchVisits {
    private const val PREFS = "slovo_search"
    private const val KEY = "visits"
    private const val MAX = 12
    // Tester 2.0.6 (P2): per profil (klíč `visits@<profil>`, převzetí společné viz [SearchPrefs.historyKey]).
    // Tok drží seznam profilu, který se naposledy četl; zápis do jiného profilu tok nezmění.
    private var scope: String? = null
    private val _visits = MutableStateFlow<List<SearchVisit>?>(null)

    @Synchronized
    fun visits(ctx: Context, profile: String): StateFlow<List<SearchVisit>?> {
        if (scope != profile || _visits.value == null) {
            scope = profile
            _visits.value = read(ctx, profile)
        }
        return _visits.asStateFlow()
    }

    fun add(ctx: Context, profile: String, v: SearchVisit) {
        if (!SearchPrefs.rememberRecent(ctx)) return
        save(ctx, profile, (listOf(v) + current(ctx, profile).filterNot { it.key == v.key || sameBook(it, v) }).take(MAX))
    }

    /** Tester 2.0.37 (P3: Babička 2× se stejným obalem): jiná verze téže knihy (jiný ref) nahradí starší řádek. */
    private fun sameBook(a: SearchVisit, b: SearchVisit): Boolean {
        val books = setOf(SearchVisit.KNIHA, SearchVisit.DILO)
        if (a.kind !in books || b.kind !in books || !titleExact(a.title, b.title)) return false  // revize: celý název, ne zkrácený
        val (x, y) = a.autor() to b.autor()
        return if (x == null && y == null) a.image != null && a.image == b.image else authorMatches(x, y)
    }

    private fun SearchVisit.autor() = if (kind == SearchVisit.KNIHA) subtitle else author

    fun remove(ctx: Context, profile: String, key: String) = save(ctx, profile, current(ctx, profile).filterNot { it.key == key })

    fun clear(ctx: Context, profile: String) = save(ctx, profile, emptyList())

    /** Vypnutí historie v Nastavení: všechny profily zařízení. */
    @Synchronized
    fun clearAll(ctx: Context) {
        val e = p(ctx).edit()
        p(ctx).all.keys.filter { it == KEY || it.startsWith("$KEY@") }.forEach { e.remove(it) }
        e.apply()
        if (scope != null) _visits.value = emptyList()
    }

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(ctx: Context, profile: String) = decode(p(ctx).getString(SearchPrefs.historyKey(ctx, KEY, profile), null))

    @Synchronized
    private fun current(ctx: Context, profile: String) =
        (if (scope == profile) _visits.value else null) ?: read(ctx, profile)

    @Synchronized
    private fun save(ctx: Context, profile: String, list: List<SearchVisit>) {
        if (scope == profile) _visits.value = list
        p(ctx).edit().putString(SearchPrefs.historyKey(ctx, KEY, profile), JSONArray().apply {
            list.forEach { v ->
                put(JSONObject().put("kind", v.kind).put("id", v.id).put("title", v.title).put("subtitle", v.subtitle)
                    .put("image", v.image).put("type", v.type).put("kat", v.kat).put("author", v.author).put("year", v.year)
                    .put("summary", v.summary).put("about", v.about).put("cast", v.cast).put("reader", v.reader)
                    .put("episodeCount", v.episodeCount).put("kidsVisible", v.kidsVisible).put("line", v.line))
            }
        }.toString()).apply()
    }

    private fun decode(raw: String?): List<SearchVisit> = runCatching {
        val a = JSONArray(raw ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            fun s(k: String) = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotBlank() }
            SearchVisit(s("kind") ?: return@mapNotNull null, s("id") ?: return@mapNotNull null, s("title") ?: return@mapNotNull null,
                s("subtitle"), s("image"), s("type"), s("kat"), s("author"), s("year"), s("summary"), s("about"),
                s("cast"), s("reader"), if (o.has("episodeCount") && !o.isNull("episodeCount")) o.optInt("episodeCount") else null,
                if (o.has("kidsVisible") && !o.isNull("kidsVisible")) o.optBoolean("kidsVisible") else null, s("line"))
        }
    }.getOrDefault(emptyList())
}

/** „Zkus“: nejčastější autoři a žánry tvé knihovny (ťuk = hledání). */
internal fun tryChips(books: List<Audiobook>): List<String> {
    val authors = books.mapNotNull { it.author?.substringBefore(',')?.trim()?.takeIf { a -> a.length > 2 } }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6).map { it.key }
    // Tester 2.0.1 P3: anglické štítky z metadat (Audiobook, Pop, Speech…) nejsou žánry k hledání
    val genres = books.flatMap { it.genres }.filter { it.length > 2 && it.lowercase() !in NOT_GENRES }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).map { it.key }
    return (authors + genres).distinct()
}

/** Naposledy otevřené + Zkus jako položky LazyColumn (nad procházením katalogu). */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.searchStartItems(
    visits: List<SearchVisit>,
    tryList: List<String>,
    onVisit: (SearchVisit) -> Unit,
    onRemove: (SearchVisit) -> Unit,
    onClear: () -> Unit,
    onTry: (String) -> Unit,
) {
    if (visits.isNotEmpty()) {
        item(key = "visits-h") {
            Row(
                Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.s, top = Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Naposledy otevřené", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onClear) { Text("Vymazat") }
            }
        }
        items(visits, key = { "v-" + it.key }) { v -> VisitRow(v, { onVisit(v) }) { onRemove(v) } }
    }
    if (tryList.isNotEmpty()) {
        item(key = "try-h") {
            Text("Zkus", style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = Spacing.l, top = Spacing.m, bottom = Spacing.xs))
        }
        item(key = "try") {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = Spacing.l), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                tryList.forEach { t -> AssistChip(onClick = { onTry(t) }, label = { Text(t) }) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VisitRow(v: SearchVisit, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = Spacing.l, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val person = v.kind == SearchVisit.AUTOR || v.kind == SearchVisit.CLOVEK
        SearchThumb(
            v.image, circle = person,
            placeholder = when (v.kind) {
                SearchVisit.AUTOR -> Icons.Rounded.Person
                SearchVisit.CLOVEK -> Icons.Rounded.RecordVoiceOver
                SearchVisit.SERIE -> Icons.Rounded.CollectionsBookmark
                else -> Icons.AutoMirrored.Rounded.LibraryBooks
            },
        )
        Column(Modifier.weight(1f).padding(horizontal = Spacing.m)) {
            Text(v.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(visitKindLabel(v.kind), v.shownLine?.takeIf { !person }).joinToString(" · ")
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.Close, contentDescription = "Odebrat z historie", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun visitKindLabel(kind: String) = when (kind) {
    SearchVisit.KNIHA -> "V knihovně"
    SearchVisit.AUTOR -> "Autor"
    SearchVisit.CLOVEK -> "Čte a hraje"
    SearchVisit.SERIE -> "Série"
    else -> null
}

private val NOT_GENRES = setOf("audiobook", "audiobooks", "audiokniha", "audioknihy", "pop", "speech", "spoken word",
    "spoken", "podcast", "books", "book", "fiction", "nonfiction", "non-fiction", "music", "other", "general", "unknown")
