package com.github.jankoran90.showlyfin.feature.listen.books

import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseFacet
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.feature.listen.kit.splitPeople
import com.github.jankoran90.showlyfin.feature.listen.search.SavedWorksStore
import com.github.jankoran90.showlyfin.feature.listen.ui.BookFilter
import com.github.jankoran90.showlyfin.feature.listen.ui.BookShelfItem
import com.github.jankoran90.showlyfin.feature.listen.ui.BookSort
import com.github.jankoran90.showlyfin.feature.listen.ui.filteredBy
import com.github.jankoran90.showlyfin.feature.listen.ui.groupBooksBySeries
import com.github.jankoran90.showlyfin.feature.listen.ui.orderShelf
import com.github.jankoran90.showlyfin.feature.listen.ui.sortedForShelf
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * FOLIANT (SHW-125) F3 / KN1 + Z1 + MA2 — logika police Knihy bez UI: audioknihy z knihovny (ABS) a uložená
 * díla (rozhlasové hry, humor) v JEDNÉ mřížce, přepínač Vše · Audioknihy · Dramatizace, čipy Autor · Žánr ·
 * Stav · Maty, řazení a seskupení Kniha · Série · Autor.
 */

/** Druh nahrávky. Dramatizace jen se spolehlivým signálem (user 12:18 „vskutku přesně“), jinak jen ve Vše. */
enum class KnihaDruh { AUDIO, DRAMA, NEZNAMY }

enum class KnihyGroup(val key: String, val label: String) {
    KNIHA("kniha", "Kniha"),
    SERIE("serie", "Série"),
    AUTOR("autor", "Autor"),
}

/** Klíče čipů lišty (paměť `knihy` v [com.github.jankoran90.showlyfin.feature.listen.kit.FilterMemoryPrefs]). */
object KnihyKeys {
    const val SCREEN = "knihy"
    const val DRUH = "druh"
    const val AUTOR = "autor"
    const val ZANR = "zanr"
    const val STAV = "stav"
    const val MATY = "maty"
    const val DOSTUPNE = "dostupne"
    const val KNIHOVNA = "knihovna"
    const val GROUP = "seskupit"
    const val DRUH_AUDIO = "audio"
    const val DRUH_DRAMA = "drama"
}

/** ABS žánr, který spolehlivě znamená dramatizaci (rozhlasová hra, dramatizace, audiohra). */
private val DRAMA_GENRE = Regex("dramatiz|rozhlasov[áé] hr|audiohr", RegexOption.IGNORE_CASE)

/** ABS „žánry“, které nic neříkají (výchozí štítky stahovačů metadat) — do čipu Žánr nepatří. */
private val JUNK_GENRES = setOf("audiobook", "audiobooks", "audiokniha", "speech", "pop", "unknown", "other", "mluvené slovo", "spoken word")

const val HUMOR = "Humor"

/** Název, který sám říká „hra“: „… (dramatizace)“, „rozhlasová hra“, „Ignis fatuus - hra“, „(hra)“. */
private val DRAMA_TITLE = Regex("dramatiz|rozhlasov[áé] hr|audiohr|[-–(]\\s*hra\\s*\\)?\\s*$", RegexOption.IGNORE_CASE)

/**
 * Katalog #20 KN1 — druh knihy z knihovny spolehlivě (user 12:18 „vskutku přesně … musí to být spolehlivé“).
 * Nezávislé signály, nikdy jeden sám (poučení: fuzzy shoda bez 2. signálu dřív zničila data):
 *  - výslovný: žánr ABS (dramatizace / rozhlasová hra / audiohra), název („(dramatizace)“, „– hra“);
 *  - podpůrný: obsazení ≥ 3 skutečných jmen (bez autora), délka do 4 h (dramatizace bývají krátké).
 * DRAMA = aspoň jeden výslovný + ještě jeden další signál a žádné veto. Veto = jediný skutečný čtenář
 * (jiný než autor) nebo délka nad 8 h — to je čtená kniha. Výslovný signál bez potvrzení = NEZNAMY
 * (jen ve Vše, bez odznaku); bez výslovného signálu = audiokniha. Délka nikdy nerozhoduje sama.
 */
fun Audiobook.druh(): KnihaDruh {
    val inGenre = genres.any { DRAMA_GENRE.containsMatchIn(it) }
    val inTitle = DRAMA_TITLE.containsMatchIn(title)
    if (!inGenre && !inTitle) return KnihaDruh.AUDIO
    val cast = narrator?.let(::realPeople)?.let(::splitPeople).orEmpty().filterNot { authorMatches(author, it) }
    val hours = durationSec / 3600.0
    val veto = cast.size == 1 || hours > 8.0
    val support = listOf(inGenre, inTitle, cast.size >= 3, durationSec > 0 && hours <= 4.0).count { it }
    return if (!veto && support >= 2) KnihaDruh.DRAMA else KnihaDruh.NEZNAMY
}

/** Hry (i uložené pohádky z Rozhlasových her) = dramatizace, četba = audiokniha, humor a ostatní nevíme. */
fun SourceSearchResult.druh(): KnihaDruh = when (kat) {
    SavedWorksStore.KAT_HRY, SavedWorksStore.KAT_POHADKY -> KnihaDruh.DRAMA
    "cetba" -> KnihaDruh.AUDIO
    else -> KnihaDruh.NEZNAMY
}

fun Audiobook.zanry(): List<String> = genres.filter { it.lowercase(Locale("cs")) !in JUNK_GENRES }

fun SourceSearchResult.zanry(): List<String> = buildList {
    category?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.let(::addAll)
    if (kat == SavedWorksStore.KAT_HUMOR && none { it.equals(HUMOR, ignoreCase = true) }) add(HUMOR)
}

/** Autor díla = první část podtitulku (u her bez autora první dva herci — tak to skládá server). */
fun SourceSearchResult.autor(): String? =
    // Tester HP: YouTube kniha bez autora má podtitul „Audiokniha · 1 díl · 10 h“ → „autor Audiokniha“ a žádná shoda.
    if (author != null || cast != null || reader != null || ref.startsWith("ytkniha:")) author?.trim()?.takeIf { it.isNotEmpty() }
    // Starší karty bez polí (uložené dřív): první část podtitulku (u her bez autora to jsou herci).
    else subtitle?.substringBefore(" · ")?.trim()?.takeIf { it.isNotEmpty() }

fun Audiobook.autori(): List<String> = splitPeople(author)
fun SourceSearchResult.autori(): List<String> = splitPeople(autor())

/** Položka mřížky / seznamu Knih. */
sealed interface KnihyItem {
    val key: String

    data class Shelf(val item: BookShelfItem) : KnihyItem {
        override val key get() = item.itemKey
    }

    /** [own] = moje uložené dílo (jde odebrat), false = z Matyho police (jen otevřít). */
    data class Work(val work: SourceSearchResult, val own: Boolean) : KnihyItem {
        override val key get() = "work_${work.ref}"
    }

    /** Autor jako karta s obalem jeho první knihy (user: „opravdové obaly knih radši než obaly autorů“). */
    data class Author(val name: String, val coverUrl: String?, val books: Int) : KnihyItem {
        override val key get() = "author_$name"
    }
}

data class KnihyFilter(
    val druh: String? = null,
    val autori: Set<String> = emptySet(),
    val zanry: Set<String> = emptySet(),
    val stav: BookFilter = BookFilter.ALL,
    val query: String = "",
    val sort: BookSort = BookSort.RECENT,
    val group: KnihyGroup = KnihyGroup.SERIE,
)

data class KnihyShelf(
    val items: List<KnihyItem>,
    /** Počet knih a děl (ne karet sérií / autorů). */
    val count: Int,
    val autorFacets: List<BrowseFacet>,
    val zanrFacets: List<BrowseFacet>,
    val hasDrama: Boolean,
)

private fun norm(s: String): String =
    Normalizer.normalize(s.lowercase(Locale("cs")), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

private fun matchesQuery(q: String, vararg fields: String?): Boolean =
    q.isBlank() || fields.any { it != null && norm(it).contains(q) }

private fun facets(values: List<List<String>>): List<BrowseFacet> {
    val collator = Collator.getInstance(Locale("cs"))
    return values.flatMap { it.distinct() }.groupingBy { it }.eachCount()
        .map { (k, n) -> BrowseFacet(k, n) }
        .sortedWith(compareByDescending<BrowseFacet> { it.count }.thenBy(collator) { it.title })
}

/**
 * Sestaví polici: [books] a [works] už jsou výběr rozsahu (moje knihovna + uložená díla, nebo Matyho police).
 * Počty u čipů Autor / Žánr počítá z výběru po druhu a stavu (ne po sobě samých), ať čip neukazuje nuly.
 */
fun buildKnihyShelf(books: List<Audiobook>, works: List<SourceSearchResult>, ownWorkRefs: Set<String>, f: KnihyFilter): KnihyShelf {
    val q = norm(f.query.trim())
    val hasDrama = books.any { it.druh() == KnihaDruh.DRAMA } || works.any { it.druh() == KnihaDruh.DRAMA }
    val druh: (KnihaDruh) -> Boolean = { d ->
        when (f.druh) {
            KnihyKeys.DRUH_AUDIO -> d == KnihaDruh.AUDIO
            KnihyKeys.DRUH_DRAMA -> d == KnihaDruh.DRAMA
            else -> true
        }
    }
    // Rozsah → druh → stav (díla nemají průběh, při filtru stavu vypadnou) → hledaný text.
    val b0 = books.filter { druh(it.druh()) }.filteredBy(f.stav)
        .filter { matchesQuery(q, it.title, it.author, it.narrator, it.seriesName) }
    val w0 = if (f.stav != BookFilter.ALL) emptyList() else works.filter { druh(it.druh()) && matchesQuery(q, it.title, it.subtitle) }

    val autorFacets = facets(b0.map { it.autori() } + w0.map { it.autori() })
    val zanrFacets = facets(b0.map { it.zanry() } + w0.map { it.zanry() })

    val pick: (List<String>, Set<String>) -> Boolean = { have, want -> want.isEmpty() || have.any { it in want } }
    val b = b0.filter { pick(it.autori(), f.autori) && pick(it.zanry(), f.zanry) }
    val w = w0.filter { pick(it.autori(), f.autori) && pick(it.zanry(), f.zanry) }

    // Seskupení podle autora; jakmile je autor vybraný, ukážou se rovnou jeho knihy (série jako jinak).
    val group = if (f.group == KnihyGroup.AUTOR && f.autori.isNotEmpty()) KnihyGroup.SERIE else f.group
    val items = if (group == KnihyGroup.AUTOR) authorCards(b, w, ownWorkRefs) else mergeWorks(shelfOf(b, f.sort, group), w, ownWorkRefs, f.sort)
    return KnihyShelf(items, b.size + w.size, autorFacets, zanrFacets, hasDrama)
}

private fun shelfOf(books: List<Audiobook>, sort: BookSort, group: KnihyGroup): List<BookShelfItem> {
    val sorted = books.sortedForShelf(sort)
    return if (group == KnihyGroup.KNIHA) sorted.map { BookShelfItem.Standalone(it) }
    else orderShelf(groupBooksBySeries(sorted), sorted, sort)
}

/**
 * Díla zařadí mezi knihy: Název a Autor abecedně spolu, ostatní řazení (poslech, přidáno, délka) díla
 * nemají → za knihy v pořadí uložení (naposled uložené první).
 */
private fun mergeWorks(shelf: List<BookShelfItem>, works: List<SourceSearchResult>, own: Set<String>, sort: BookSort): List<KnihyItem> {
    val shelfItems = shelf.map { KnihyItem.Shelf(it) }
    val workItems = works.map { KnihyItem.Work(it, it.ref in own) }
    if (sort != BookSort.TITLE && sort != BookSort.AUTHOR) return shelfItems + workItems
    val collator = Collator.getInstance(Locale("cs"))
    fun titleOf(i: KnihyItem): String = when (i) {
        is KnihyItem.Shelf -> when (val s = i.item) {
            is BookShelfItem.Standalone -> s.book.title
            is BookShelfItem.SeriesGroup -> s.seriesName
        }
        is KnihyItem.Work -> i.work.title
        is KnihyItem.Author -> i.name
    }
    fun authorOf(i: KnihyItem): String = when (i) {
        is KnihyItem.Shelf -> when (val s = i.item) {
            is BookShelfItem.Standalone -> s.book.author.orEmpty()
            is BookShelfItem.SeriesGroup -> s.books.firstOrNull()?.author.orEmpty()
        }
        is KnihyItem.Work -> i.work.autor().orEmpty()
        is KnihyItem.Author -> i.name
    }
    val cmp = if (sort == BookSort.AUTHOR) compareBy<KnihyItem, String>(collator, ::authorOf).thenBy(collator, ::titleOf)
    else compareBy(collator, ::titleOf)
    return (shelfItems + workItems).sortedWith(cmp)
}

/**
 * Katalog #25 OP4 (KN1): uložená díla z Rozhlasu mají jako obrázek často fotku autora (Jan Drda u „A pak že
 * nejsou hastrmani“) → obal knihy z katalogu Databáze knih („Vše dostupné“), když sedí název I autor (dva
 * nezávislé signály, bez autora obal neměníme). Index podle prvního slova názvu, ať se neprochází 2000× vše.
 */
fun withBookCovers(works: List<SourceSearchResult>, catalog: List<SourceSearchResult>): List<SourceSearchResult> {
    if (works.isEmpty() || catalog.isEmpty()) return works
    fun firstWord(t: String) = bezDiakritiky(t).split(NON_WORD).firstOrNull { it.isNotEmpty() }.orEmpty()
    val index = catalog.filter { !it.thumbnail.isNullOrBlank() }.groupBy { firstWord(it.title) }
    return works.map { w ->
        val author = w.autor() ?: return@map w
        val hit = index[firstWord(w.title)]?.firstOrNull { titleMatches(it.title, w.title) && authorMatches(it.author, author) }
        if (hit != null && hit.thumbnail != w.thumbnail) w.copy(thumbnail = hit.thumbnail) else w
    }
}

private val NON_WORD = Regex("[^0-9a-z]+")

/** Autoři A–Z; obal = první kniha s obalem (knihy z knihovny mají přednost před díly z rozhlasu). */
private fun authorCards(books: List<Audiobook>, works: List<SourceSearchResult>, own: Set<String>): List<KnihyItem> {
    val collator = Collator.getInstance(Locale("cs"))
    val covers = LinkedHashMap<String, String?>()
    val counts = HashMap<String, Int>()
    fun add(names: List<String>, cover: String?) = names.forEach { a ->
        counts[a] = (counts[a] ?: 0) + 1
        if (covers[a] == null) covers[a] = cover
    }
    books.forEach { add(it.autori(), it.coverUrl) }
    works.forEach { add(it.autori(), it.thumbnail) }
    val cards = counts.keys.sortedWith(collator).map { KnihyItem.Author(it, covers[it], counts[it] ?: 0) }
    // Knihy bez autora nesmí z police zmizet (revize P2) → na konci jednotlivě.
    val orphans = books.filter { it.autori().isEmpty() }.map { KnihyItem.Shelf(BookShelfItem.Standalone(it)) } +
        works.filter { it.autori().isEmpty() }.map { KnihyItem.Work(it, it.ref in own) }
    return cards + orphans
}
