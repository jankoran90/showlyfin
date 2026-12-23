package com.github.jankoran90.showlyfin.feature.listen.books.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager
import com.github.jankoran90.showlyfin.data.abs.model.AudiobookDetail
import com.github.jankoran90.showlyfin.data.abs.model.toAudiobookDetail
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.warforum.WarforumRepository
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaDruh
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaVerze
import com.github.jankoran90.showlyfin.feature.listen.books.anotace
import com.github.jankoran90.showlyfin.feature.listen.books.autor
import com.github.jankoran90.showlyfin.feature.listen.books.druh
import com.github.jankoran90.showlyfin.feature.listen.books.isCompleteYtBook
import com.github.jankoran90.showlyfin.feature.listen.books.matches
import com.github.jankoran90.showlyfin.feature.listen.books.rankVerze
import com.github.jankoran90.showlyfin.feature.listen.books.toVerze
import com.github.jankoran90.showlyfin.feature.listen.books.zanry
import com.github.jankoran90.showlyfin.feature.listen.search.SavedWorksStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * FOLIANT F4 / KD1 — detail knihy: posbírá verze téže knihy ze všech zdrojů (knihovna, uložená díla, Rozhlas
 * a YouTube z katalogu, fórum) a seřadí je ([rankVerze]). Zdroje přibývají postupně; chyba zdroje = ten zdroj chybí.
 */
@HiltViewModel
class KnihaDetailViewModel @Inject constructor(
    private val abs: AbsRepository,
    private val sources: PodcastSourcesRepository,
    private val forum: WarforumRepository,
    private val savedWorks: SavedWorksStore,
    private val forumSaved: com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSave,
    private val downloads: AudiobookDownloadManager,
    private val knihyDb: com.github.jankoran90.showlyfin.data.uploader.kniha.KnihyDbRepository,
    private val autorRepo: com.github.jankoran90.showlyfin.data.uploader.autor.AutorRepository,
) : ViewModel() {

    data class State(
        val title: String = "",
        val author: String? = null,
        val cover: String? = null,
        val year: String? = null,
        val genres: List<String> = emptyList(),
        val description: String? = null,
        val versions: List<KnihaVerze> = emptyList(),
        /** Ještě se hledá v dalších zdrojích (Rozhlas, YouTube, fórum). */
        val searching: Boolean = true,
        /** Katalog #20 KD1: detail knihy z knihovny (kapitoly, čtenář, série); offline ze stažené knihy. */
        val book: AudiobookDetail? = null,
        /**
         * Tester 2.0.3: kniha otevřená bez ID (Hledat, katalog, fórum), jejíž verze je v knihovně — ID té knihy,
         * ať karta nabídne Sdílet, Upravit, Stáhnout a kapitoly stejně jako z Knih. Null = seed ID nese sám.
         */
        val libraryBookId: String? = null,
        /** Fáze DK: hodnocení čtenářů Databáze knih (0–5) a jejich počet; null = kniha v katalogu není. */
        val rating: Double? = null,
        val ratingCount: Int? = null,
        /** Původní název cizí knihy a světová série z Wikidat (přes náš katalog); null = není. */
        val originalTitle: String? = null,
        val worldSeries: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var loaded: KnihaSeed? = null
    private var seed: KnihaSeed? = null
    private val found = LinkedHashMap<String, KnihaVerze>()
    private var loadJob: kotlinx.coroutines.Job? = null
    /**
     * Odkud je popis (menší = lepší): 0 vlastní knihovna, 1 anotace díla z katalogu, 2 Databáze knih (naše db),
     * 3 fórum, 4 některá z verzí. Popis z horšího zdroje lepší nepřepíše, ať dorazí v jakémkoli pořadí.
     */
    private var descRank = Int.MAX_VALUE
    private var libraryDetailJob: kotlinx.coroutines.Job? = null
    /** [KnihaSeed.autoPlay] už spuštěný (Přehrát u dílu série) — po návratu z přehrávače se znovu nepouští. */
    var autoPlayed: Long = 0L

    fun load(seed: KnihaSeed, library: List<Audiobook>) {
        lastLibrary = library
        if (loaded == seed) {
            refreshLibrary(library)
            return
        }
        loaded = seed
        this.seed = seed
        found.clear()
        absYears.clear()
        descRank = Int.MAX_VALUE
        loadedDetailBook = null
        libraryDetailJob?.cancel()
        libraryDetailJob = null
        _state.value = State(title = seed.title, author = seed.author, cover = seed.cover, year = seed.year?.toString())
        loadJob?.cancel()   // revize P2: dotazy předchozí knihy už nesmí přidávat verze
        // Katalog #20 KD1: kniha mimo načtenou knihovnu (dětská knihovna, Fronta, Stažené) přijde jen s ID →
        // název a autora dodá detail z ABS, teprve pak se hledají další verze (prázdným názvem nic).
        if (seed.title.isBlank() && seed.bookId != null) {
            loadJob = viewModelScope.launch {
                loadBookDetail(seed.bookId, seed)
                val b = loadedDetailBook
                val s = if (b != null) seed.copy(title = b.title, author = b.author, cover = seed.cover ?: b.coverUrl) else seed
                this@KnihaDetailViewModel.seed = s
                _state.update { it.copy(title = s.title, author = s.author, cover = it.cover ?: s.cover) }
                if (s.title.isBlank()) {
                    _state.update { it.copy(searching = false) }
                    return@launch
                }
                seedLocal(s, lastLibrary)
                searchAll(s, withDetail = false)
            }
            return
        }
        seedLocal(seed, library)
        loadJob = viewModelScope.launch { searchAll(seed, withDetail = true) }
    }

    private var lastLibrary: List<Audiobook> = emptyList()

    /** Verze, které appka zná bez sítě (knihovna, uložená díla, otevřené dílo / nahrávka). */
    private fun seedLocal(seed: KnihaSeed, library: List<Audiobook>) {
        refreshLibrary(library)
        savedWorks.works.value.filter { seed.matches(it.title, it.autor()) }.forEach { add(it.toVerze(seed)) }
        seed.work?.let { w -> add(w.toVerze(seed)); describe(anotace(w.about) ?: anotace(w.summary), w.zanry(), rank = 1) }
        seed.forum?.let { r -> add(r.toVerze(seed)); describe(r.description, listOfNotNull(r.genre), rank = 3) }
        publish()
    }

    private suspend fun searchAll(seed: KnihaSeed, withDetail: Boolean) = coroutineScope {
        listOf(
            async { if (withDetail) seed.bookId?.let { loadBookDetail(it, seed) } },
            async { loadCatalog(seed) },
            async { loadForum(seed) },
            async { loadYoutubeBooks(seed) },
        ).also {
            launch { loadKatalogMeta(seed) }   // revize P2: pomalý katalog nesmí zdržet „hledá se“ ani autoplay dílu série
        }.awaitAll()
        _state.update { it.copy(searching = false) }
    }

    /** Knihy z knihovny se párují z toho, co má appka načtené (průběh se po návratu z přehrávače obnoví). */
    private fun refreshLibrary(library: List<Audiobook>) {
        val s = seed ?: return
        found.keys.filter { it.startsWith("abs:") }.forEach { found.remove(it) }
        library.filter { it.id == s.bookId || s.matches(it.title, it.author) }.forEach { add(it.toVerze(s)) }
        if (s.bookId != null && found.keys.none { it == "abs:${s.bookId}" }) loadedDetailBook?.let { add(it.toVerze(s)) }
        publish()
    }

    private var loadedDetailBook: Audiobook? = null
    /** Katalog #25 RD3: rok z ABS (`publishedYear`) = rok NAHRÁVKY → jen u verze („nahráno 1995“), ne v hlavičce. */
    private val absYears = HashMap<String, String>()

    private suspend fun loadBookDetail(itemId: String, seed: KnihaSeed) {
        // Plan CASTAWAY (převzato ze starého detailu): offline / chyba serveru → detail ze stažené knihy.
        val d = safe("detail") { abs.getAudiobookDetail(itemId) } ?: downloads.downloadRecord(itemId)?.toAudiobookDetail() ?: return
        loadedDetailBook = d.book
        d.publishedYear?.takeIf { it.isNotBlank() }?.let { y -> absYears[itemId] = y.take(4) }
        // Verze z knihovny už může být (ze seznamu) bez roku → znovu přidat, ať řádek verze dostane „nahráno …“.
        found["abs:$itemId"]?.let { add(it) } ?: add(d.book.toVerze(seed))
        describe(d.description, emptyList(), rank = 0)
        _state.update { st ->
            st.copy(
                // Katalog #25 RD3: hlavička nese rok DÍLA (katalog / bibliografie), rok z ABS je rok nahrávky → ne sem.
                genres = st.genres.ifEmpty { d.book.copy(genres = d.genres).zanry() },
                cover = st.cover ?: d.book.coverUrl,
                book = d,
            )
        }
        publish()
    }

    private suspend fun loadCatalog(seed: KnihaSeed) {
        val r = safe("katalog") { sources.browseRelated(seed.title, seed.author, ref = seed.work?.ref) } ?: return
        (r.free + listOfNotNull(r.work)).filter { it.ref == seed.work?.ref || seed.matches(it.title, it.autor()) }
            .forEach { add(it.toVerze(seed)) }
        publish()
    }

    /**
     * Tester ZD3 (P2): Hledat našlo audioknihy z YouTube (složené z dílů, `ytkniha:`), detail je neznal
     * („zatím nikde k poslechu“) — katalog Procházet má jen YouTube ověřené Panáčkem.
     */
    private suspend fun loadYoutubeBooks(seed: KnihaSeed) {
        val hits = safe("YouTube") { sources.search(seed.title, "books") } ?: return
        // Dozor 22. 12.: jiné nahrávky téže knihy (album jich ukazovalo 6, karta knihy jen hlavní) jsou taky verze.
        // Server je skládá podle názvu a autora hlavní karty → stačí, že sedí hlavní karta (jiné bývají bez autora).
        hits.filter { seed.matches(it.title, it.autor()) }
            .flatMap { listOf(it) + it.alternatives.orEmpty() }
            .filter { it.isCompleteYtBook() }
            .forEach { add(it.toVerze(seed)) }
        publish()
    }

    private suspend fun loadForum(seed: KnihaSeed) {
        // Fórum: téma = autor → hledá se příjmením (vrátí všechny jeho nahrávky), bez autora názvem.
        val surname = seed.author?.split(",")?.first()?.trim()?.split(Regex("\\s+"))?.lastOrNull()?.takeIf { it.length >= 3 }
        val recs = safe("fórum") { forum.search(surname ?: seed.title) } ?: return
        // Se známým ID knihy rozhoduje ID (server páruje jen jisté shody); bez něj název + autor jako dřív.
        recs.filter { r ->
            r.id == seed.forum?.id || when {
                seed.knihaId != null && r.kniha != null -> r.kniha == seed.knihaId
                else -> seed.matches(r.title, r.author)
            }
        }.forEach { add(it.toVerze(seed)) }
        publish()
    }

    private fun describe(text: String?, genres: List<String>, rank: Int) {
        val t = text?.takeIf { it.isNotBlank() }
        val better = t != null && rank < descRank
        if (better) descRank = rank
        _state.update { st -> st.copy(description = if (better) t else st.description, genres = st.genres.ifEmpty { genres }) }
    }

    /**
     * Fáze DK (user 21. 12. „beru 1“): popis, žánry, rok díla a hodnocení z katalogu Databáze knih v naší db —
     * bez čekání na cizí web. Rok díla má přednost před rokem nahrávky z knihovny, ne před rokem ze seznamu (seed).
     */
    private suspend fun loadKatalogMeta(seed: KnihaSeed) {
        if (seed.title.isBlank()) return
        val m = safe("katalog knih") { knihyDb.meta(seed.title, seed.author, seed.knihaId) }
        // RD3: bez roku z katalogu rok díla z bibliografie autora (stejný zdroj jako stránka autora, 1937).
        if (seed.year == null && m?.rok == null) bibliographyYear(seed)?.let { y -> _state.update { it.copy(year = y) } }
        m ?: return
        val zanry = m.zanry.filterNot { it.startsWith("Literatura ") }.ifEmpty { m.zanry }
        describe(m.popis, zanry, rank = 2)
        _state.update { st ->
            st.copy(
                year = seed.year?.toString() ?: m.rok ?: st.year,
                rating = m.hodnoceni?.takeIf { (m.hodnoceniPocet ?: 0) >= MIN_RATINGS },
                ratingCount = m.hodnoceniPocet,
                originalTitle = m.puvodniNazev?.takeIf { !it.equals(st.title, ignoreCase = true) },
                worldSeries = m.svetovaSerie,
            )
        }
    }

    private suspend fun bibliographyYear(seed: KnihaSeed): String? {
        val name = seed.author?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val books = safe("bibliografie") { autorRepo.author(name) }?.books ?: return null
        val b = seed.knihaId?.let { id -> books.firstOrNull { it.id == id } }
            ?: books.filter { com.github.jankoran90.showlyfin.feature.listen.books.titleMatches(it.title, seed.title) }.minByOrNull { it.year ?: Int.MAX_VALUE }
        return b?.year?.toString()
    }

    private fun add(v0: KnihaVerze) {
        val v = if (v0.book != null && v0.year == null) absYears[v0.book.id]?.let { v0.copy(year = it) } ?: v0 else v0
        // Tester 2.0.3 (Boží trest „Audiokniha“ i „Dramatizace · YouTube“ podle cesty): totéž dílo přijde z katalogu
        // (s kategorií) i z hledání YouTube (bez ní) souběžně — dřív vyhrál ten poslední. Známý druh ze serveru
        // se neztratí: verze bez kategorie nepřepíše druh verze, která ho zná.
        val old = found[v.key]
        found[v.key] = if (old != null && v.work != null && v.work.druh() == KnihaDruh.NEZNAMY && old.work != null &&
            old.work.druh() != KnihaDruh.NEZNAMY
        ) v.copy(druh = old.druh, work = v.work.copy(kat = old.work.kat)) else v
    }

    /**
     * Druh, který má Pustit nabídnout první — jeden zdroj pravdy bez ohledu na cestu (Knihy, Hledat, historie):
     * kniha z knihovny = [Audiobook.druh] (jako odznak v mřížce Knih), dílo / nahrávka = druh ze serveru
     * (sloučená verze, ne kopie v historii), jinak druh knihy z knihovny, která k dílu patří.
     */
    private fun preferDruh(): KnihaDruh? {
        val s = seed ?: return null
        fun KnihaVerze.known(): KnihaDruh? = when {
            book != null -> book.druh()
            work != null -> work.druh()
            else -> druh
        }.takeIf { it != KnihaDruh.NEZNAMY }
        val own = (s.bookId ?: _state.value.libraryBookId)?.let { found["abs:$it"] }
            ?: s.work?.let { found["work:${it.ref}"] } ?: s.forum?.let { found["wf:${it.id}"] }
        return own?.known() ?: s.druh ?: found.values.firstNotNullOfOrNull { v -> v.book?.let { v.known() } }
    }

    private fun publish() {
        // Tester ZD3 (P2): nahrávka z fóra už přidaná do knihovny se ukazovala 2× (🎧 2) — zůstane jen knihovní kniha.
        val all = found.values.filterNot { v ->
            v.forum?.let { r -> forumSaved.libraryItemOf(r.id)?.let { "abs:$it" in found } } == true
        }
        val ranked = rankVerze(all, preferDruh())
        adoptLibraryBook(ranked)
        describe(ranked.firstNotNullOfOrNull { it.description?.takeIf(String::isNotBlank) }, emptyList(), rank = 4)
        _state.update { st -> st.copy(versions = ranked, cover = st.cover ?: ranked.firstNotNullOfOrNull { it.cover }) }
    }

    /**
     * Seed bez ID knihy: první (doporučená) verze z knihovny se stane „tou knihou“ karty — jednou za otevření,
     * ať se karta nepřepíná, když dorazí další verze; detail (kapitoly, popis, stažení) se dočte z ABS.
     */
    private fun adoptLibraryBook(ranked: List<KnihaVerze>) {
        val s = seed ?: return
        if (s.bookId != null || _state.value.libraryBookId != null) return
        val id = ranked.firstNotNullOfOrNull { it.book?.id } ?: return
        _state.update { it.copy(libraryBookId = id) }
        libraryDetailJob = viewModelScope.launch { loadBookDetail(id, s) }
    }

    private companion object {
        /** Hodnocení z méně čtenářů nic neřekne (jedno nadšené hodnocení = 100 %). */
        const val MIN_RATINGS = 5
    }

    private suspend fun <T> safe(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "[KNIHA] %s: %s selhalo", seed?.title, what)
        null
    }
}
