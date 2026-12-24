package com.github.jankoran90.showlyfin.feature.listen.books

import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import java.text.Normalizer
import java.util.Locale

/**
 * FOLIANT (SHW-125) F4 / KD1 — kniha = jedno dílo, zdroj (knihovna, fórum, Rozhlas, YouTube…) je jen „verze“
 * uvnitř (user 13:01 „ve frontend UI to chci vidět jednoduše a čistě“). Logika bez UI: párování verzí k dílu
 * a pořadí doporučené verze (Velín #205).
 */

/** Odkud verze je; [speed] = jak rychle se rozehraje (0 = hned, fórum se musí stáhnout a rozbalit). */
enum class VerzeZdroj(val label: String, val speed: Int) {
    KNIHOVNA("v knihovně", 0),
    ROZHLAS("Rozhlas", 1),
    YOUTUBE("YouTube", 1),
    FORUM("fórum", 2),
}

/** Čím se kniha otevřela: knihou z knihovny, dílem z Procházet, nahrávkou z fóra, nebo jen názvem (bibliografie). */
data class KnihaSeed(
    val title: String,
    val author: String?,
    val bookId: String? = null,
    val work: SourceSearchResult? = null,
    val forum: WfRecording? = null,
    val cover: String? = null,
    val year: Int? = null,
    /** FOLIANT F5: stálé ID knihy z Databáze knih (`dk-kniha:…`) — verze se stejným ID patří k ní bez hádání. */
    val knihaId: String? = null,
    /** Otevřít a rovnou pustit doporučenou verzi (Přehrát u dílu série); čas ťuku, 0 = jen otevřít. */
    val autoPlay: Long = 0L,
) {
    /** Druh, který user otevřel (dramatizace z Procházet → nejdřív dramatizace); null = neví se. */
    val druh: KnihaDruh?
        get() = when {
            work != null -> work.druh().takeIf { it != KnihaDruh.NEZNAMY }
            forum != null -> if (forum.kind == "dramatizace") KnihaDruh.DRAMA else KnihaDruh.AUDIO
            else -> null
        }

    companion object {
        fun of(b: Audiobook) = KnihaSeed(b.title, b.author, bookId = b.id, cover = b.coverUrl)
        fun of(w: SourceSearchResult) = KnihaSeed(w.title, w.autor(), work = w, cover = w.thumbnail)
        // Katalog #25 RD3: rok nahrávky z fóra (O myších a lidech 1995) NENÍ rok díla (1937) → do semínka ne,
        // patří jen k verzi („nahráno 1995“).
        fun of(r: WfRecording) = KnihaSeed(r.bookTitle ?: r.title, r.author, forum = r, cover = r.bookCover ?: r.cover,
            knihaId = r.kniha)
    }
}

data class KnihaVerze(
    val key: String,
    val druh: KnihaDruh,
    val zdroj: VerzeZdroj,
    /** Čte (audiokniha) / hrají (dramatizace); null = nevíme. */
    val people: String?,
    val year: String?,
    val durationSec: Double?,
    val progress: Double = 0.0,
    val finished: Boolean = false,
    val cover: String? = null,
    val description: String? = null,
    /** Celá kniha (ne úryvek / ukázka / výběr). */
    val complete: Boolean = true,
    /** Název i autor sedí přesně (ne jen „začíná stejně“). */
    val exact: Boolean = false,
    val book: Audiobook? = null,
    val work: SourceSearchResult? = null,
    val forum: WfRecording? = null,
) {
    val inProgress: Boolean get() = progress > 0.0 && !finished
    val inLibrary: Boolean get() = zdroj == VerzeZdroj.KNIHOVNA
}

// ── párování ─────────────────────────────────────────────────────────────────

// Tester 2.0.19 (Čapek 6–11 s, GC každou sekundu): párování běží v O(n·m) smyčkách karty autora → regexy
// jen jednou, ne při každém porovnání; složení názvu se pamatuje (malá LRU).
private val MARKS = Regex("\\p{Mn}+")
private val WORD = Regex("[0-9a-z]+")
private val BRACKETS = Regex("\\([^)]*\\)|\\[[^]]*]")
private val SUBTITLE = Regex("\\s+aneb\\s+|:|\\s[–-]\\s", RegexOption.IGNORE_CASE)
private val CS = Locale("cs")
private val TITLE_CACHE = object : LinkedHashMap<String, List<String>>(256, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > 2048
}

private fun fold(s: String): String =
    Normalizer.normalize(s.lowercase(CS), Normalizer.Form.NFD).replace(MARKS, "")

/** Text bez diakritiky a malými písmeny — hledání „vychod“ najde „Na východ od ráje“ (tester 2.0.3, karta autora). */
internal fun bezDiakritiky(s: String): String = fold(s)

private fun words(s: String?): List<String> = WORD.findAll(fold(s.orEmpty())).map { it.value }.toList()

/** Název bez závorek, podtitulu za „aneb“ / dvojtečkou / pomlčkou a čísla dílu („1/6“). */
private fun titleWords(t: String): List<String> =
    synchronized(TITLE_CACHE) { TITLE_CACHE[t] } ?: titleWordsRaw(t).also { synchronized(TITLE_CACHE) { TITLE_CACHE[t] = it } }

private fun titleWordsRaw(t: String): List<String> {
    // Tester ZD3: „Muž z Brna #1 - Muž z Brna“ (série #díl - název) → název knihy za pomlčkou.
    val book = SERIES_PART.find(t)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: t
    val cut = book.replace(BRACKETS, " ")
        .split(SUBTITLE).first()
    return words(cut)
}

/** Stejná kniha podle názvu: stejná slova, nebo jeden název = druhý + podtitul („Hobit“ ~ „Hobit aneb Cesta…“). */
fun titleMatches(a: String, b: String): Boolean {
    val x = titleWords(a)
    val y = titleWords(b)
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y
}

fun titleExact(a: String, b: String): Boolean = words(a) == words(b)

private val TRAILING_PART = Regex("\\s+0?\\d{1,2}\\.?\\s*$")

/** N100: „Pláň Tortilla 01“, „Byla kdysi válka 2“ → název bez čísla na konci; bez čísla null. */
fun titleWithoutTrailingNumber(t: String): String? =
    TRAILING_PART.find(t)?.let { t.substring(0, it.range.first).trim() }?.takeIf { words(it).isNotEmpty() }

private val SERIES_PART = Regex("^.*?#\\s*\\d+\\s*[-–:]\\s*(.+)$")

/**
 * Jméno sedí, i s českým přechýlením („Rowlingová“ ~ „J. K. Rowling“). Bez autora na jedné straně false.
 * Každé delší slovo (≥ 4 znaky) KRATŠÍHO jména musí mít protějšek v delším — tester ZD3: dřív stačilo jedno
 * slovo, takže „Petr Hugo Šilík“ prošel jako „Petra Klabouchová“ (petr ~ petra). [minLen] 3 = počítají se i krátká
 * příjmení (stránka autora, tester 2.0.3: „Karel May“ s Vinnetou prošel jako „Karel Čapek“, „May“ se přeskočilo).
 */
fun authorMatches(a: String?, b: String?, minLen: Int = 4): Boolean {
    val mine = words(a).filter { it.length >= minLen }
    val theirs = words(b).filter { it.length >= minLen }
    if (mine.isEmpty() || theirs.isEmpty()) return false
    val (short, long) = if (mine.size <= theirs.size) mine to theirs else theirs to mine
    return short.all { m -> long.any { t -> m.startsWith(t) || t.startsWith(m) } }
}

/**
 * Je [title] / [author] táž kniha jako [seed]? Dva nezávislé signály (poučení z falešných shod CZ enrich):
 * název A autor. Jen když jedna strana autora nemá (rozhlasová hra bez autora), stačí PŘESNĚ stejný název.
 */
fun KnihaSeed.matches(title: String, author: String?): Boolean {
    if (!titleMatches(this.title, title)) return false
    return when {
        this.author.isNullOrBlank() || author.isNullOrBlank() -> titleExact(this.title, title)
        else -> authorMatches(this.author, author)
    }
}

private val PARTIAL = Regex("úryvek|ukázka|ukázky|výběr z|zkráceno|zkrácená", RegexOption.IGNORE_CASE)
private val YT_MISSING_PARTS = Regex("\\d+\\s+díl\\S*\\s+z\\s+\\d+")   // \\S: „dílů“ (\\w nebere ů, revize)

/**
 * Audiokniha z YouTube složená z dílů (`ytkniha:`) je CELÁ: žádný chybějící díl („3 díly z 5“) ani ukázka.
 * User 2026-12-18 14:53: „kniha musí být celá, nejen ukázka nebo chybějící části, z YouTube pozor“.
 */
fun SourceSearchResult.isCompleteYtBook(): Boolean =
    ref.startsWith("ytkniha:") && !YT_MISSING_PARTS.containsMatchIn(subtitle.orEmpty()) &&
        !PARTIAL.containsMatchIn("$title ${subtitle.orEmpty()}")

/** „3 h 47“, „1 h 13 min“, „42 min“ z podtitulku karty díla. */
internal fun parseDurationLabel(s: String?): Double? {
    s ?: return null
    Regex("(\\d+)\\s*h(?:\\s*(\\d+))?").find(s)?.let { m ->
        return m.groupValues[1].toDouble() * 3600 + (m.groupValues[2].toDoubleOrNull() ?: 0.0) * 60
    }
    return Regex("(\\d+)\\s*min").find(s)?.groupValues?.get(1)?.toDouble()?.times(60)
}

/** „3:47:33“ / „3 h 47 min“ / „227 min“ z fóra. */
internal fun parseForumDuration(s: String?): Double? {
    s ?: return null
    Regex("(\\d+):(\\d{2}):(\\d{2})").find(s)?.let { m ->
        val (h, mm, ss) = m.destructured
        return h.toDouble() * 3600 + mm.toDouble() * 60 + ss.toDouble()
    }
    // Tester ZD3: „9:47 h“ se četlo jako 47 h (vzor „47 h“). H:MM = hodiny a minuty; bez „h“ jen do 23 (jinak MM:SS).
    Regex("(\\d+):(\\d{2})(?!\\d)(\\s*h)?").find(s)?.let { m ->
        val a = m.groupValues[1].toDouble()
        val b = m.groupValues[2].toDouble()
        return if (m.groupValues[3].isNotEmpty() || a < 24) a * 3600 + b * 60 else a * 60 + b
    }
    return parseDurationLabel(s)
}

private fun yearOf(s: String?): String? = s?.let { Regex("\\b(19|20)\\d{2}\\b").find(it)?.value }

/**
 * Tester 2.0.3 (Maty, Kámen mudrců): ABS hlásilo progress 0,5, ale pozici 27 868 s z 34 998 s — police Pokračovat
 * počítá z pozice („zbývá 1 h 58“), karta z pole progress („50 %“). Jeden zdroj: pozice / délka, když jsou obě známé.
 */
fun Audiobook.prubeh(): Double =
    if (currentTimeSec > 0.0 && durationSec > 0.0) (currentTimeSec / durationSec).coerceIn(0.0, 1.0) else progress

fun Audiobook.toVerze(seed: KnihaSeed) = KnihaVerze(
    key = "abs:$id",
    druh = druh(),
    zdroj = VerzeZdroj.KNIHOVNA,
    // Tester F4: ABS kniha, kde čtenář = autor, hlásila „hrají Arthur Ransome“.
    people = narrator?.takeIf { it.isNotBlank() && !authorMatches(author, it) },
    year = null,
    durationSec = durationSec.takeIf { it > 0 },
    progress = prubeh(),
    finished = isFinished,
    cover = coverUrl,
    exact = titleExact(seed.title, title) && authorMatches(seed.author, author),
    book = this,
)

fun SourceSearchResult.toVerze(seed: KnihaSeed): KnihaVerze {
    val bits = subtitle?.split(" · ").orEmpty()
    // Podtitulek karty: autor · pořad nebo rok · díly · délka; bez autora jsou vpředu dva herci.
    // Jen když první část zjevně NENÍ autor knihy, jsou to herci (u autora by „hrají Steinbeck“ lhalo).
    val people = if (seed.author == null || authorMatches(seed.author, autor())) null else bits.firstOrNull()
    return KnihaVerze(
        key = "work:$ref",
        druh = druh().takeIf { it != KnihaDruh.NEZNAMY } ?: KnihaDruh.AUDIO,
        zdroj = if (type == "youtube" || ref.startsWith("ytkniha:")) VerzeZdroj.YOUTUBE else VerzeZdroj.ROZHLAS,
        people = (cast ?: reader ?: people)?.takeIf { it.isNotBlank() && yearOf(it) == null },
        year = year ?: yearOf(subtitle),
        // Dozor 22. 12. (Babička 53 min před 10 h): poslední část bývá „+6 nahrávek“ → délka = poslední, co se dá přečíst.
        // Délka ze serveru (sekundy); jen starší karty bez ní se čtou z textu podtitulku (dozor 22. 12.: křehké).
        durationSec = durationSec?.takeIf { it > 0 } ?: bits.asReversed().firstNotNullOfOrNull(::parseDurationLabel),
        cover = thumbnail,
        description = anotace(about) ?: anotace(summary),
        complete = !PARTIAL.containsMatchIn("$title ${summary.orEmpty()}"),
        exact = titleExact(seed.title, title) && (seed.author == null || authorMatches(seed.author, autor())),
        work = this,
    )
}

fun WfRecording.toVerze(seed: KnihaSeed) = KnihaVerze(
    key = "wf:$id",
    druh = if (kind == "dramatizace") KnihaDruh.DRAMA else KnihaDruh.AUDIO,
    zdroj = VerzeZdroj.FORUM,
    people = interpret,
    year = year?.take(4),
    durationSec = parseForumDuration(duration),
    cover = cover,
    description = description,
    complete = !PARTIAL.containsMatchIn("$title ${description.orEmpty()}"),
    exact = titleExact(seed.title, title) && authorMatches(seed.author, author),
    forum = this,
)

// ── pořadí (Velín #205) ──────────────────────────────────────────────────────

/**
 * Doporučená verze první: 1. kde už posloucháš → 2. tvoje knihovna → 3. celá kniha → 4. přesná shoda →
 * 5. kvalita zvuku (zatím neznáme) → 6. rychlost spuštění. Druh se NIKDY neodhaduje z délky; délka rozhoduje
 * jen mezi verzemi stejného druhu (delší = spíš nezkrácená). Verze druhu, který user otevřel, jdou první
 * (otevřel-li dramatizaci, Pustit hraje dramatizaci).
 */
fun rankVerze(all: List<KnihaVerze>, preferDruh: KnihaDruh?): List<KnihaVerze> {
    val first = preferDruh ?: all.firstOrNull { it.inProgress }?.druh ?: KnihaDruh.AUDIO
    return all.distinctBy { it.key }.sortedWith(
        compareByDescending<KnihaVerze> { it.druh == first }
            .thenByDescending { it.inProgress }
            .thenByDescending { it.inLibrary }
            .thenByDescending { it.complete }
            .thenByDescending { it.exact }
            .thenBy { it.zdroj.speed }
            .thenByDescending { it.durationSec ?: 0.0 },
    )
}

/**
 * „čte Vladimír Čech“ / „hrají …“ — kdo nahrávku čte, u každé verze (katalog #25 KD1: „Čte“ všude, slovník
 * z 18. 12.); null = zdroj to neuvádí.
 */
fun KnihaVerze.peopleLabel(): String? = people?.let(::realPeople)?.let {
    (if (druh == KnihaDruh.DRAMA) "hrají " else "čte ") + shortPeople(it)
}

/** Skutečná jména čtenářů / herců verze (bez „Audiokniha“, „YouTube“…), pro klikací řádek Čte / Hrají. */
fun KnihaVerze.peopleNames(): List<String> = people?.let(::realPeople)?.split(", ")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()

/** Tester 2.0.3: YouTube dával jako čtenáře typ nahrávky („čte Audiokniha“) → jen skutečná jména. */
private val NOT_PEOPLE = setOf("audiokniha", "audioknihy", "kniha", "cetba", "četba", "rozhlas", "cesky rozhlas", "český rozhlas",
    "mluvene slovo", "mluvené slovo", "neznamy", "neznámý", "unknown", "various", "ruzni", "různí", "youtube")

internal fun realPeople(people: String): String? =
    people.split(", ").map { it.trim() }.filter { it.isNotBlank() && it.lowercase() !in NOT_PEOPLE }
        .joinToString(", ").ifBlank { null }

/** Tester F4 (Boží trest): dlouhý výčet herců zabral 4 řádky → první tři a „a další“; celé obsazení je v kartě verze. */
fun shortPeople(people: String, max: Int = 3): String {
    val names = people.split(", ").filter { it.isNotBlank() }
    return if (names.size <= max) people else names.take(max).joinToString(", ") + " a další"
}

/**
 * Tester 2.0.3 (stránka herce): anotace končila „… pro celou rodinu. a další.“ — server z popisu Radiotéky vyřadí
 * větu s obsazením, ale zkratka ve výčtu jmen („ml.“, iniciála) ji rozdělí a zbytek „a další.“ zůstane jako věta.
 * Osiřelý dovětek bez jmen pryč; null = prázdná anotace.
 */
fun anotace(text: String?): String? =
    text?.replace(ORPHAN_TAIL, "")?.trim()?.takeIf { it.isNotBlank() }

private val ORPHAN_TAIL = Regex("(?<=[.!?…])\\s+a\\s+další(ch)?\\s*[.…]*\\s*$", RegexOption.IGNORE_CASE)

fun delkaLabel(sec: Double): String {
    // Dozor 22. 12.: „10 h 0“ → „10 h“, jinak „9 h 47 min“.
    val min = (sec / 60).toInt()
    return when {
        min < 60 -> "$min min"
        min % 60 == 0 -> "${min / 60} h"
        else -> "${min / 60} h ${min % 60} min"
    }
}
