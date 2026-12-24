package com.github.jankoran90.showlyfin.feature.listen.books.autor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.autor.AutorInfo
import com.github.jankoran90.showlyfin.data.uploader.autor.AutorRepository
import com.github.jankoran90.showlyfin.data.uploader.warforum.WarforumRepository
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaDruh
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.authorMatches
import com.github.jankoran90.showlyfin.feature.listen.books.autor
import com.github.jankoran90.showlyfin.feature.listen.books.isCompleteYtBook
import com.github.jankoran90.showlyfin.feature.listen.books.druh
import com.github.jankoran90.showlyfin.feature.listen.books.titleMatches
import com.github.jankoran90.showlyfin.feature.listen.books.titleWithoutTrailingNumber
import com.github.jankoran90.showlyfin.feature.listen.search.SavedWorksStore
import com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowseViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject

/** Kniha autora: z bibliografie (Databáze knih) a/nebo z nahrávek; [seed] = čím se otevře detail knihy. */
data class AutorKniha(
    val title: String,
    val year: Int?,
    val cover: String?,
    val audio: Int,
    val drama: Int,
    val seed: KnihaSeed,
) {
    val available: Boolean get() = audio + drama > 0
}

/**
 * FOLIANT F4 / AU1 — stránka autora jako interpret v hudební knihovně: kdo to je (Databáze knih) a jeho knihy.
 * Dostupnost knihy = verze v knihovně, uložených dílech, katalogu (Rozhlas, YouTube) nebo na fóru.
 */
@HiltViewModel
class AutorViewModel @Inject constructor(
    private val autorRepo: AutorRepository,
    private val sources: PodcastSourcesRepository,
    private val forum: WarforumRepository,
    private val savedWorks: SavedWorksStore,
    private val forumSaved: com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSave,
) : ViewModel() {

    data class State(
        val info: AutorInfo? = null,
        val books: List<AutorKniha> = emptyList(),
        val loading: Boolean = true,
        /** Fórum neodpovědělo (síť, server) → místo „Nic k poslechu“ hláška se Zkusit znovu (N57). */
        val forumFailed: Boolean = false,
        val forumLoading: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var loadedName: String? = null
    private var job: Job? = null

    /** Nahrávky a profil právě otevřeného autora; mění se jen na hlavním vlákně (viewModelScope). */
    private val recs = mutableListOf<Rec>()
    private var info: AutorInfo? = null

    /** Nahrávka autora před seskupením do knih. */
    private data class Rec(val title: String, val druh: KnihaDruh, val cover: String?, val seed: KnihaSeed, val rank: Int)

    /** Pořadí publikací: výsledek starší publikace (nebo předchozího autora) nepřepíše novější. */
    private var pubGen = 0
    private var forumFailedNow = false
    /** ID knih z knihovny v seznamu právě načteného autora (nahrávka z fóra přidaná do knihovny se nepočítá dvakrát). */
    private var libraryIds: Set<String> = emptySet()

    /**
     * Tester 2.0.19 (P1, Čapek 12 s, „Skipped 531 frames“): seskupení stovek nahrávek (titleMatches O(n²)) běželo
     * na hlavním vlákně při každém zdroji → počítá se na Default nad snímkem [recs], stav se zapíše na hlavním.
     */
    private fun publish(loading: Boolean, forumFailed: Boolean = forumFailedNow, forumLoading: Boolean = false): Job {
        val gen = ++pubGen
        forumFailedNow = forumFailed
        val snap = recs.toList()
        val inf = info
        return viewModelScope.launch {
            val books = withContext(Dispatchers.Default) { group(snap, inf) }
            if (gen == pubGen) {
                _state.value = State(info = inf, books = books, loading = loading, forumFailed = forumFailed, forumLoading = forumLoading)
            }
        }
    }

    /**
     * N57 (user 19. 12. po Steinbeckovi s 0 knihami): každý zdroj se ukáže hned, jak odpoví, ne až po nejpomalejším;
     * proužek načítání drží, dokud neodpoví všechny.
     */
    fun load(name: String, library: List<Audiobook>) {
        if (loadedName == name) return
        loadedName = name
        job?.cancel()
        // Tester 2.0.3: nic z předchozího autora (kniha, počet, portrét) do prvních výsledků nového.
        recs.clear()
        libraryIds = emptySet()
        info = null
        pubGen++
        forumFailedNow = false
        _state.value = State()
        job = viewModelScope.launch {
            val saved = savedWorks.works.value
            recs += withContext(Dispatchers.Default) {
                library.filter { autorSedi(name, it.author) }.map { Rec(it.title, it.druh(), it.coverUrl, KnihaSeed.of(it), 0) } +
                    saved.filter { autorSedi(name, it.autor()) }.map { Rec(it.title, it.druh().orAudio(), it.thumbnail, KnihaSeed.of(it), 1) }
            }
            // jen knihy tohoto autora v seznamu (knihovní kniha jiného autora nesmí schovat nahrávku z fóra)
            libraryIds = recs.mapNotNullTo(HashSet()) { it.seed.bookId }
            // Tester 2.0.19 (P2): seznam se po ~3,5 s přeskládal (roky a bibliografie z Databáze knih dorazily
            // později) a ťuk otevřel jinou knihu → zdroje se ukážou až s profilem autora (viz níž).
            // Čapek pod 3 s (měření 2.0.20, c2): první publish jen s knihovnou ukázal 4 knihy a za 0,4 s 21 →
            // dvě těžká překreslení a přeskládání. Nově první zobrazení počká na všechny zdroje, nejdéle
            // [FIRST_WAIT_MS]; zdroj, který přijde později, se doplní sám (vše běží na hlavním vlákně, bez souběhu).
            var shown = false
            var forumOk = true
            fun later() { if (shown) publish(loading = true, forumFailed = !forumOk) }
            val infoJob = launch { info = safe { autorRepo.author(name) }; later() }
            val parts = listOf(
                infoJob,
                launch {
                    safe { sources.browseSpokenCategory(SpokenBrowseViewModel.AUTHOR_PREFIX + name).results }
                        ?.let { r -> withContext(Dispatchers.Default) { r.filter { autorSedi(name, it.autor()) } } }
                        ?.forEach { recs += Rec(it.title, it.druh().orAudio(), it.thumbnail, KnihaSeed.of(it), 1) }
                    later()
                },
                // Tester ZD3 (P2): audioknihy z YouTube (Prameny Vltavy) chyběly → „zatím nikde k poslechu“.
                launch {
                    // N105: všechny uložené YouTube knihy autora (dřív jen 12 z hledání jména → Čapkovi chyběl Krakatit);
                    // tentýž seznam počítá server pro „knih k poslechu“ v Hledat.
                    safe { sources.search(name, "books", author = true) }
                        ?.let { r -> withContext(Dispatchers.Default) { r.filter { it.isCompleteYtBook() && autorSedi(name, it.autor()) } } }
                        ?.forEach { recs += Rec(it.title, KnihaDruh.AUDIO, it.thumbnail, KnihaSeed.of(it), 1) }
                    later()
                },
                launch { forumOk = loadForum(name); later() },
            )
            val allIn = withTimeoutOrNull(FIRST_WAIT_MS) { parts.joinAll() } != null
            shown = true
            if (!allIn) publish(loading = true, forumFailed = !forumOk)
            parts.joinAll()
            publish(loading = false, forumFailed = !forumOk).join()
            prefetchBooks()
        }
    }

    /**
     * Karty 2026-12-21 (user „karty do 3 s“, vzor audioman: předehřátí z hledání): karta knihy čeká hlavně na
     * YouTube hledání názvu (za studena 3–13 s). Po doběhnutí autora se postupně (ne naráz) nahřeje pro prvních
     * [PREFETCH_BOOKS] dostupných knih ve výchozím řazení (rok) — sdílená paměť v repu ([PodcastSourcesRepository.search])
     * pak kartu knihy obslouží hotovým nebo už běžícím dotazem. Stav karty autora se nemění; odchod z karty
     * nahřívání ukončí.
     */
    private suspend fun prefetchBooks() {
        _state.value.books.filter { it.available }
            .sortedBy { it.year ?: Int.MAX_VALUE }
            .take(PREFETCH_BOOKS)
            .forEach { k -> if (k.seed.title.isNotBlank()) safe { sources.search(k.seed.title, "books") } }
    }

    private companion object {
        const val PREFETCH_BOOKS = 3
        const val FIRST_WAIT_MS = 2_500L
    }

    /** N57: Zkusit znovu jen fórum (ostatní zdroje už odpověděly). */
    fun retryForum() {
        val name = loadedName ?: return
        if (_state.value.loading || _state.value.forumLoading || !_state.value.forumFailed) return
        publish(loading = false, forumFailed = false, forumLoading = true)
        job = viewModelScope.launch { publish(loading = false, forumFailed = !loadForum(name)) }
    }

    /** Nahrávky z fóra do [recs]; false = fórum neodpovědělo. */
    private suspend fun loadForum(name: String): Boolean {
        val surname = name.split(Regex("\\s+")).lastOrNull { it.length >= 3 } ?: name
        val found = safe { forum.search(surname) } ?: return false
        // N72 (tester 2.0.19 P3: 🎧 2 v seznamu, 1 v detailu): nahrávka z fóra už přidaná do knihovny = jen ta
        // knihovní kniha, stejně jako v detailu knihy (KnihaDetailViewModel.publish).
        withContext(Dispatchers.Default) {
            found.filter { autorSedi(name, it.author) && forumSaved.libraryItemOf(it.id) !in libraryIds }
        }.forEach { r ->
            recs += Rec(r.bookTitle ?: r.title, if (r.kind == "dramatizace") KnihaDruh.DRAMA else KnihaDruh.AUDIO,
                r.cover ?: r.bookCover, KnihaSeed.of(r), 2)
        }
        return true
    }

    /** Stránka autora: i krátké příjmení musí sedět („Karel May“ není „Karel Čapek“). */
    private fun autorSedi(name: String, other: String?) = authorMatches(name, other, minLen = 3)

    private fun minYear(a: Int?, b: Int?): Int? = listOfNotNull(a, b).minOrNull()

    private fun KnihaDruh.orAudio() = if (this == KnihaDruh.NEZNAMY) KnihaDruh.AUDIO else this

    /** Nahrávky → knihy (stejný název = jedna kniha), k nim bibliografie; obal nahrávky má přednost před obalem z Databáze knih. */
    private fun group(recs: List<Rec>, info: AutorInfo?): List<AutorKniha> {
        val groups = mutableListOf<MutableList<Rec>>()
        val dk = info?.books.orEmpty()
        // N100 (user 24. 12., Steinbeck): „Pláň Tortilla 01“, „* * Byla kdysi válka 2“ z YouTube = kus knihy
        // z bibliografie (název bez čísla na konci je kniha autora, s číslem ne) → neukazovat; YouTube kniha
        // má být celá (user 18. 12.). Jen zobrazení; bez bibliografie zůstává, jak byla.
        fun ytPart(r: Rec): Boolean {
            if (r.seed.work?.ref?.startsWith("ytkniha:") != true || dk.any { titleMatches(it.title, r.title) }) return false
            val base = titleWithoutTrailingNumber(r.title) ?: return false
            return dk.any { titleMatches(it.title, base) }
        }
        // Tester F4: totéž dílo uložené i v katalogu se počítalo dvakrát (🎭 2 u autora, 1 v detailu).
        recs.filterNot(::ytPart).sortedBy { it.rank }.distinctBy { it.seed.bookId ?: it.seed.work?.ref ?: it.seed.forum?.id ?: "${it.title}#${it.rank}" }.forEach { r ->
            val id = r.seed.knihaId
            groups.firstOrNull { g ->
                val gid = g.firstNotNullOfOrNull { it.seed.knihaId }
                if (id != null && gid != null) id == gid else titleMatches(g.first().title, r.title)
            }?.add(r) ?: groups.add(mutableListOf(r))
        }
        val usedDk = mutableSetOf<Int>()
        val available = groups.map { g ->
            val best = g.first()
            val gid = g.firstNotNullOfOrNull { it.seed.knihaId }
            // ID knihy ze serveru má přednost před shodou názvu (FOLIANT F5)
            val idx = (gid?.let { id -> dk.indexOfFirst { it.id == id } }?.takeIf { it >= 0 })
                ?: dk.indexOfFirst { titleMatches(it.title, best.title) }.takeIf { it >= 0 }
            idx?.let(usedDk::add)
            val b = idx?.let { dk[it] }
            // User 20. 12. (Pláň Tortilla „proč dva obaly“): obal nahrávky z knihovny / fóra; obal z Databáze knih
            // až před náhledem z YouTube / katalogu (rank 1). Stejný obal dostane i detail knihy (seed níž).
            val cover = g.firstOrNull { it.rank != 1 && it.cover != null }?.cover ?: b?.cover ?: g.firstNotNullOfOrNull { it.cover }
            AutorKniha(
                title = b?.title ?: best.title,
                // Rok díla z bibliografie; bez ní aspoň rok nahrávky z fóra (jen v seznamu autora, ne v semínku — RD3).
                year = b?.year ?: best.seed.year ?: g.firstNotNullOfOrNull { it.seed.forum?.year?.take(4)?.toIntOrNull() },
                cover = cover,
                audio = g.count { it.druh != KnihaDruh.DRAMA },
                drama = g.count { it.druh == KnihaDruh.DRAMA },
                seed = best.seed.copy(cover = cover ?: best.seed.cover, year = b?.year ?: best.seed.year,
                    knihaId = gid ?: b?.id),
            )
        }
        // Katalog #20 AU1: Databáze knih vede vydání jako samostatné knihy („(ilustrované vydání)“, „(MinaLima)“)
        // → stejný název po normalizaci = jedna položka; vydání dostupné knihy se mezi nedostupnými neopakuje.
        val missing = mutableListOf<AutorKniha>()
        dk.filterIndexed { i, _ -> i !in usedDk }
            .filter { b -> available.none { titleMatches(it.title, b.title) } }
            .forEach { b ->
                val k = AutorKniha(b.title, b.year, b.cover, 0, 0, KnihaSeed(b.title, info?.name, cover = b.cover, year = b.year, knihaId = b.id))
                val i = missing.indexOfFirst { titleMatches(it.title, b.title) }
                when {
                    i < 0 -> missing += k
                    // Přednost má vydání bez přívlastku v závorce (původní), jinak starší.
                    '(' in missing[i].title && '(' !in b.title -> missing[i] = k.copy(year = minYear(missing[i].year, b.year))
                    else -> missing[i] = missing[i].copy(year = minYear(missing[i].year, b.year))
                }
            }
        return available + missing
    }

    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "[AUTOR] %s", loadedName)
        null
    }
}
