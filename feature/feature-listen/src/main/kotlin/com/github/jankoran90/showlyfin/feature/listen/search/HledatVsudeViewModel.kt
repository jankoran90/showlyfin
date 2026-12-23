package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatRepository
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * FOLIANT F7 Hledat všude: nejlepší shoda + Autoři / Knihy k poslechu / Čtou a hrají ze serveru `/api/hledat`.
 * Hledá se při psaní od 2 znaků po pauze (Nastavení › Hledat), novější dotaz zruší starší a pozdní odpověď
 * staršího dotazu výsledky nepřepíše (vzor Roon Audioman BrowseViewModel).
 */
@HiltViewModel
class HledatVsudeViewModel @Inject constructor(private val repo: HledatRepository) : ViewModel() {
    data class State(
        val query: String = "",
        val loading: Boolean = false,
        val result: HledatResult? = null,
        val failed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun setQuery(q: String, pauseMs: Long) {
        val query = q.trim()
        if (query == _state.value.query && (_state.value.loading || _state.value.result != null)) return
        job?.cancel()
        if (query.length < 2) {
            _state.value = State(query = query)
            return
        }
        // Staré výsledky hned pryč (jinak by šlo ťuknout na nejlepší shodu předchozího dotazu).
        _state.value = State(query = query, loading = true)
        job = viewModelScope.launch {
            delay(pauseMs)
            // Katalog #25 OP6 (tester: „Autoři, knihy a lidé se teď nenačetli“ při prvním hledání): první dotaz po
            // startu narazí na studený server / síť → jednou tiše znovu, teprve pak hláška se Zkusit znovu.
            val res = repo.search(query) ?: run { delay(RETRY_MS); repo.search(query) }
            if (_state.value.query == query) _state.value = State(query = query, result = res, failed = res == null)
        }
    }

    private companion object {
        const val RETRY_MS = 1_500L
    }

    /** Revize F7: po chybě (bez sítě, 5xx) znovu týž dotaz bez pauzy. */
    fun retry() {
        val query = _state.value.query
        if (!_state.value.failed) return
        _state.value = State()
        setQuery(query, 0)
    }

    /** Jiný profil (dítě → dospělý): týž text hledat znovu, staré výsledky nejsou jeho. */
    fun refresh(q: String) {
        job?.cancel()
        _state.value = State()
        setQuery(q, 0)
    }
}
