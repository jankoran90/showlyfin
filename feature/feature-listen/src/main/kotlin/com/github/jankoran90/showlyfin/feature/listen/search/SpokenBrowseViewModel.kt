package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategory
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseFacet
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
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
 * rozhlasu (`/api/prochazet`), uvnitř kategorie podsekce žánr / pořad, řazení a hledání jen v ní (server `q`).
 */
@HiltViewModel
class SpokenBrowseViewModel @Inject constructor(
    private val repo: PodcastSourcesRepository,
) : ViewModel() {

    data class Home(
        val loading: Boolean = false,
        val failed: Boolean = false,
        val categories: List<BrowseCategory> = emptyList(),
    )

    data class Category(
        val id: String? = null,
        val title: String = "",
        val genre: String? = null,
        val show: String? = null,
        val query: String = "",
        val sort: BrowseSort = BrowseSort.NEW,
        val loading: Boolean = false,
        val failed: Boolean = false,
        val genres: List<BrowseFacet> = emptyList(),
        val shows: List<BrowseFacet> = emptyList(),
        val results: List<SourceSearchResult> = emptyList(),
    )

    private val _home = MutableStateFlow(Home())
    val home: StateFlow<Home> = _home.asStateFlow()
    private val _category = MutableStateFlow(Category())
    val category: StateFlow<Category> = _category.asStateFlow()
    private var homeJob: Job? = null
    private var catJob: Job? = null

    /** Kategorie s ukázkou; podruhé jen když se minule nepovedly (server drží index 6 h). */
    fun loadHome(force: Boolean = false) {
        val h = _home.value
        if (h.loading || (!force && h.categories.isNotEmpty())) return
        homeJob?.cancel()
        _home.value = h.copy(loading = true, failed = false)
        homeJob = viewModelScope.launch {
            _home.value = try {
                Home(categories = repo.browseSpokenCategories())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[PROCHAZET] kategorie selhaly")
                Home(failed = true, categories = h.categories)
            }
        }
    }

    /** Otevře kategorii (titulek z police; po obnově procesu ho doplní server). */
    fun open(id: String, title: String? = null) {
        if (_category.value.id == id) return
        _category.value = Category(id = id, title = title ?: _home.value.categories.firstOrNull { it.id == id }?.title.orEmpty())
        reload(0)
    }

    fun close() {
        catJob?.cancel()
        _category.value = Category()
    }

    fun setQuery(q: String) {
        _category.update { it.copy(query = q) }
        reload(DEBOUNCE_MS)
    }

    fun setGenre(g: String?) { _category.update { it.copy(genre = g) }; reload(0) }
    fun setShow(s: String?) { _category.update { it.copy(show = s) }; reload(0) }
    fun setSort(s: BrowseSort) { _category.update { it.copy(sort = s) }; reload(0) }
    fun retry() = reload(0)

    private fun reload(debounceMs: Long) {
        catJob?.cancel()
        val id = _category.value.id ?: return
        catJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            _category.update { it.copy(loading = true, failed = false) }
            val c = _category.value
            try {
                val r = repo.browseSpokenCategory(
                    id = id, genre = c.genre, show = c.show,
                    query = c.query.trim().takeIf { it.length >= 2 }, sort = c.sort.server,
                )
                _category.update {
                    if (it.id != id) it else it.copy(
                        loading = false, title = r.title.ifBlank { it.title },
                        genres = r.genres, shows = r.shows, results = r.results,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[PROCHAZET] kategorie %s selhala", id)
                // Staré výsledky by neodpovídaly novému filtru → pryč, ukáže se chyba se „Zkusit znovu“ (revize P2).
                _category.update { if (it.id != id) it else it.copy(loading = false, failed = true, results = emptyList()) }
            }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 400L
    }
}

/** Řazení děl v kategorii (server `razeni`). */
enum class BrowseSort(val label: String, val server: String) {
    NEW("Nejnovější", "nove"), ABC("A–Z", "abc"), SHORT("Nejkratší", "kratke"),
}
