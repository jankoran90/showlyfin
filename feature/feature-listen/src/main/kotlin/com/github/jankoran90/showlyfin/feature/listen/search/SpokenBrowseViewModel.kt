package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategory
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseFacet
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.uploaderHttpStatusOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Hledat › Procházet (user 2026-12-14 18:43: „hledání by mohlo být rovnou seznam kategorií … vyhledávací lišta
 * nahoře funguje zároveň jako fulltext té kategorie nebo podkategorie“). Kategorie mluveného slova z Českého
 * rozhlasu (`/api/prochazet`), uvnitř kategorie filtry žánr / téma / herec, řazení a hledání jen v ní (server `q`).
 */
@HiltViewModel
class SpokenBrowseViewModel @Inject constructor(
    private val repo: PodcastSourcesRepository,
    private val owned: com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaOwnedFilter,
) : ViewModel() {

    data class Home(
        val loading: Boolean = false,
        val failed: Boolean = false,
        val categories: List<BrowseCategory> = emptyList(),
        val actors: List<BrowseFacet> = emptyList(),
        /** Server ještě dotahuje díla z YouTube (ověřená katalogem Mluveného Panáčka). */
        val loadingMore: Boolean = false,
    )

    data class Actors(val query: String = "", val loading: Boolean = false, val failed: Boolean = false,
                      val actors: List<BrowseFacet> = emptyList())

    data class Category(
        val id: String? = null,
        val title: String = "",
        val genre: String? = null,
        /** Téma (nahradilo „Pořad“, user 2026-12-16). */
        val topic: String? = null,
        /** Desetiletí nahrávky „1980–89“. */
        val decade: String? = null,
        /** Konkrétní rok (od = do) nebo rozsah let (user 09:30 „konkrétně a rozsah“); vylučuje [decade]. */
        val yearFrom: Int? = null,
        val yearTo: Int? = null,
        val actor: String? = null,
        /** U herce: zvolená kategorie (Rozhlasové hry, Četba…). */
        val kind: String? = null,
        /** Přepínač Maty (dřív „Pro děti“, user 2026-12-17, katalog #20 MA2) — kombinuje se s žánry; [forKidsCount] = kolik děl by ukázal. */
        val forKids: Boolean = false,
        val forKidsCount: Int = 0,
        val query: String = "",
        val sort: BrowseSort = BrowseSort.NEW,
        val loading: Boolean = false,
        val failed: Boolean = false,
        val genres: List<BrowseFacet> = emptyList(),
        val topics: List<BrowseFacet> = emptyList(),
        val decades: List<BrowseFacet> = emptyList(),
        val actors: List<BrowseFacet> = emptyList(),
        val kinds: List<BrowseFacet> = emptyList(),
        val results: List<SourceSearchResult> = emptyList(),
        /** Stránka herce / autora: jeho knihy v Audiotéce. */
        val audioteka: List<com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook> = emptyList(),
        /** Herec nemá v katalogu vlastní stránku (server 404) → stránka hledá jeho jméno ve všech dílech. */
        val searchFallback: Boolean = false,
        /** Původní id herce, kterého hledání jména nahradilo (revize: návrat ani „Vše“ se s ním nesmí plést). */
        val fallbackFor: String? = null,
    )

    private val _home = MutableStateFlow(Home())
    val home: StateFlow<Home> = _home.asStateFlow()
    private val _category = MutableStateFlow(Category())
    val category: StateFlow<Category> = _category.asStateFlow()
    private val _actors = MutableStateFlow(Actors())
    val actors: StateFlow<Actors> = _actors.asStateFlow()
    private var actorsJob: Job? = null
    private var homeJob: Job? = null
    private var morePolls = 0
    private var catJob: Job? = null
    /** Dětský profil: jen Pohádky (user 2026-12-14), bez herců a Audioteky. */
    var kids: Boolean = false
        set(v) {
            if (field == v) return
            field = v
            // Revize P1: přepnutí profilu zahodí katalog načtený pro jiný profil (dítě nesmí vidět katalog dospělých).
            homeJob?.cancel(); catJob?.cancel(); actorsJob?.cancel()
            morePolls = 0
            _home.value = Home()
            _category.value = Category()
            _actors.value = Actors()
        }

    /** Kategorie s ukázkou; podruhé jen když se minule nepovedly (server drží index 6 h). */
    fun loadHome(force: Boolean = false) {
        val h = _home.value
        if (h.loading || (!force && h.categories.isNotEmpty())) return
        homeJob?.cancel()
        _home.value = h.copy(loading = true, failed = false)
        homeJob = viewModelScope.launch {
            _home.value = try {
                // Katalog #25 RC1: Rozhlasové hry (cesta = Knihy › Dramatizace) a Humor (žánr) v úvodu Procházet ne
                // — server je už neposílá, tohle drží i se starším serverem.
                repo.browseSpokenCategories(kids).let { r ->
                    Home(categories = r.categories.filterNot { it.id in HIDDEN_HOME }, actors = r.actors, loadingMore = r.loadingMore)
                }
                    .also { fresh ->
                        // Server ještě doplňuje (YouTube, Panáček) → za půl minuty znovu, nejvýš 20× (revize P2)
                        if (fresh.loadingMore && morePolls < MAX_MORE_POLLS) viewModelScope.launch {
                            delay(MORE_POLL_MS); morePolls++; loadHome(force = true)
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[PROCHAZET] kategorie selhaly")
                Home(failed = true, categories = h.categories, actors = h.actors)
            }
        }
    }

    /** Otevře kategorii nebo herce (`herec:<jméno>`); titulek z police, po obnově procesu ho doplní server. */
    fun open(id: String, title: String? = null) {
        val cur = _category.value
        // Náhradní hledání herce má id `vse`: návrat na stránku herce ho nespouští znovu (filtry zůstanou),
        // ale skutečné „Vše“ se otevře čistě (revize 2.0.3).
        if (if (cur.searchFallback) cur.fallbackFor == id else cur.id == id) return
        _category.value = Category(
            id = id,
            title = title ?: id.substringAfter(':').takeIf { id.startsWith(ACTOR_PREFIX) || id.startsWith(AUTHOR_PREFIX) }
                ?: _home.value.categories.firstOrNull { it.id == id }?.title.orEmpty(),
        )
        reload(0)
    }

    /** Rejstřík herců (lišta hledá ve jménech na serveru). */
    fun loadActors(query: String = _actors.value.query, debounceMs: Long = 0) {
        actorsJob?.cancel()
        _actors.update { it.copy(query = query) }
        actorsJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            _actors.update { it.copy(loading = true, failed = false) }
            try {
                val list = repo.browseSpokenActors(query.trim().takeIf { it.length >= 2 })
                _actors.update { it.copy(loading = false, actors = list) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[PROCHAZET] herci selhali")
                _actors.update { it.copy(loading = false, failed = true, actors = emptyList()) }
            }
        }
    }

    fun setActorQuery(q: String) = loadActors(q, DEBOUNCE_MS)

    fun close() {
        catJob?.cancel()
        _category.value = Category()
    }

    fun setQuery(q: String) {
        _category.update { it.copy(query = q) }
        reload(DEBOUNCE_MS)
    }

    fun retry() = reload(0)

    /**
     * Katalog #20 FL1/Z2: jednotná lišta ([SpokenBrowseBar] nad SlovoFilterBar) nastaví všechny filtry naráz
     * (i ty zapamatované při otevření); beze změny nic nenačítá. [query] null = hledání řídí jiné pole (Hledat).
     */
    fun applyFilters(f: BrowseFilters, query: String?) {
        val cur = _category.value
        val next = cur.copy(
            genre = f.genre, topic = f.topic, decade = f.decade, yearFrom = f.yearFrom, yearTo = f.yearTo,
            actor = f.actor, kind = f.kind, forKids = f.forKids, sort = f.sort, query = query ?: cur.query,
        )
        if (next == cur) return
        _category.value = next
        // Psaní v hledání s prodlevou, klep na čip hned.
        reload(if (next.copy(query = cur.query) == cur) DEBOUNCE_MS else 0)
    }

    private fun reload(debounceMs: Long) {
        catJob?.cancel()
        val id = _category.value.id ?: return
        catJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            _category.update { it.copy(loading = true, failed = false) }
            val c = _category.value
            try {
                val r = repo.browseSpokenCategory(
                    id = id, genre = c.genre, topic = c.topic,
                    query = c.query.trim().takeIf { it.length >= 2 }, sort = c.sort.server,
                    actor = c.actor, category = c.kind, kids = kids, decade = c.decade,
                    yearFrom = c.yearFrom, yearTo = c.yearTo, forKids = c.forKids && !kids,
                )
                // „V knihovně“ jen u knih, které profil opravdu otevře (jako Hledat; tester 22. 12. prázdná karta).
                val atBooks = if (kids) emptyList() else owned.apply(r.audioteka.map { b -> b.toAtBook() })
                _category.update {
                    if (it.id != id) it else it.copy(
                        loading = false, title = if (it.searchFallback) it.title else r.title.ifBlank { it.title },
                        genres = r.genres, topics = r.topics, decades = r.decades, actors = r.actors, results = r.results,
                        // Tester 2.0.3: server posílá kategorie jen při víc než jedné → po zapnutí Maty (zbyla jedna)
                        // čip Kategorie z lišty zmizel. Jednou nabídnuté kategorie téže stránky zůstávají.
                        kinds = r.categories.ifEmpty { it.kinds },
                        forKidsCount = r.forKidsCount,
                        audioteka = atBooks,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id.startsWith(ACTOR_PREFIX) && e.uploaderHttpStatusOrNull() == 404) {
                    // Herec bez vlastní stránky (např. „Namluvil“ z přehrávače u ABS knihy, tester P2): místo
                    // chyby hledej jeho jméno ve všech dílech Procházet (`vse` + q) — výsledek nebo prázdný stav.
                    Timber.i("[PROCHAZET] %s nemá stránku → hledám jméno ve všech dílech", id)
                    _category.update {
                        if (it.id != id) it else Category(
                            id = ALL_ID, title = it.title, query = id.removePrefix(ACTOR_PREFIX), searchFallback = true, fallbackFor = id,
                        )
                    }
                    reload(0)
                    return@launch
                }
                Timber.w(e, "[PROCHAZET] kategorie %s selhala", id)
                // Staré výsledky by neodpovídaly novému filtru → pryč, ukáže se chyba se „Zkusit znovu“ (revize P2).
                _category.update { if (it.id != id) it else it.copy(loading = false, failed = true, results = emptyList()) }
            }
        }
    }

    companion object {
        private const val DEBOUNCE_MS = 400L
        private const val MORE_POLL_MS = 30_000L
        private const val MAX_MORE_POLLS = 20
        /** Katalog #25 RC1: kategorie, které úvod Procházet nenabízí (druh, ne žánr). */
        private val HIDDEN_HOME = setOf(SavedWorksStore.KAT_HRY, SavedWorksStore.KAT_HUMOR)
        const val ACTOR_PREFIX = "herec:"
        const val AUTHOR_PREFIX = "autor:"
        /** Pseudo-kategorie: rejstřík herců. */
        const val ACTORS_ID = "herci"
        /** Všechna díla Procházet (hlavní Hledat, server `vse`). */
        const val ALL_ID = "vse"
    }
}

/** Řazení děl v kategorii (server `razeni`). */
enum class BrowseSort(val label: String, val server: String) {
    // Pořadí a názvy podle toho, co katalog umí (user 2026-12-16 09:30): přidání, rok nahrávky, název, délka.
    NEW("Nově přidané", "nove"), YEAR_NEW("Nejnovější nahrávky", "rok_novy"), YEAR_OLD("Nejstarší nahrávky", "rok_stary"),
    ABC("A–Z", "abc"), SHORT("Nejkratší", "kratke"), LONG("Nejdelší", "dlouhe"),
}
