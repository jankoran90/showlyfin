package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Hlavní Hledat prohledává i díla z Procházet — rozhlasové hry, humor, četbu, povídky, pohádky (user 2026-12-15
 * 14:20 „nehledá to tu rozhlasové hry“). Server `/api/prochazet/vse?q=…`; dětský profil jen to, co vidí v Procházet.
 */
@HiltViewModel
class SpokenSearchViewModel @Inject constructor(private val repo: PodcastSourcesRepository) : ViewModel() {
    data class State(val loading: Boolean = false, val results: List<SourceSearchResult> = emptyList())

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null
    private var last: Pair<String, Boolean>? = null   // dotaz + dětský profil posledního hotového / běžícího hledání

    fun setQuery(q: String, kids: Boolean) {
        val query = q.trim()
        // Tester 2.0.33 (P1): návrat z karty volá setQuery znovu se stejným dotazem → výsledky se smazaly, řádek
        // „Hry a četba“ na chvíli zmizel a seznam se ukotvil o sekci dál (+695 px). Stejný dotaz = nic nedělat.
        if (last == (query to kids) && (job?.isActive == true || _state.value.results.isNotEmpty())) return
        last = query to kids
        job?.cancel()
        if (query.length < 2) {
            _state.value = State()
            return
        }
        // Revize P2: staré výsledky hned pryč, ať se pod novým dotazem neotevře nesouvisející dílo
        _state.value = State(loading = true)
        job = viewModelScope.launch {
            delay(400)
            val res = try {
                repo.browseSpokenCategory("vse", query = query, kids = kids).results
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[HLEDAT] mluvené slovo selhalo")
                emptyList()
            }
            _state.value = State(results = res)
        }
    }
}
