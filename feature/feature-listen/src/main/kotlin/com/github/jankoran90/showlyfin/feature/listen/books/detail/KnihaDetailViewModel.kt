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
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaVerze
import com.github.jankoran90.showlyfin.feature.listen.books.autor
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
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var loaded: KnihaSeed? = null
    private var seed: KnihaSeed? = null
    private val found = LinkedHashMap<String, KnihaVerze>()
    private var loadJob: kotlinx.coroutines.Job? = null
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
        loadedDetailBook = null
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
        seed.work?.let { w -> add(w.toVerze(seed)); describe(w.about ?: w.summary, w.zanry()) }
        seed.forum?.let { r -> add(r.toVerze(seed)); describe(r.description, listOfNotNull(r.genre)) }
        publish()
    }

    private suspend fun searchAll(seed: KnihaSeed, withDetail: Boolean) = coroutineScope {
        listOf(
            async { if (withDetail) seed.bookId?.let { loadBookDetail(it, seed) } },
            async { loadCatalog(seed) },
            async { loadForum(seed) },
            async { loadYoutubeBooks(seed) },
        ).awaitAll()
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

    private suspend fun loadBookDetail(itemId: String, seed: KnihaSeed) {
        // Plan CASTAWAY (převzato ze starého detailu): offline / chyba serveru → detail ze stažené knihy.
        val d = safe("detail") { abs.getAudiobookDetail(itemId) } ?: downloads.downloadRecord(itemId)?.toAudiobookDetail() ?: return
        loadedDetailBook = d.book
        if (found.keys.none { it == "abs:$itemId" }) add(d.book.toVerze(seed))
        _state.update { st ->
            st.copy(
                description = d.description?.takeIf { it.isNotBlank() } ?: st.description,
                year = d.publishedYear ?: st.year,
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
        hits.filter { it.isCompleteYtBook() && seed.matches(it.title, it.autor()) }.forEach { add(it.toVerze(seed)) }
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

    private fun describe(text: String?, genres: List<String>) {
        _state.update { st ->
            st.copy(description = st.description ?: text?.takeIf { it.isNotBlank() }, genres = st.genres.ifEmpty { genres })
        }
    }

    private fun add(v: KnihaVerze) {
        found[v.key] = v
    }

    private fun publish() {
        // Tester ZD3 (P2): nahrávka z fóra už přidaná do knihovny se ukazovala 2× (🎧 2) — zůstane jen knihovní kniha.
        val all = found.values.filterNot { v ->
            v.forum?.let { r -> forumSaved.libraryItemOf(r.id)?.let { "abs:$it" in found } } == true
        }
        val ranked = rankVerze(all, seed?.druh)
        _state.update { st ->
            st.copy(
                versions = ranked,
                cover = st.cover ?: ranked.firstNotNullOfOrNull { it.cover },
                description = st.description ?: ranked.firstNotNullOfOrNull { it.description?.takeIf(String::isNotBlank) },
            )
        }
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
