package com.github.jankoran90.showlyfin.feature.listen.books.serie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie
import com.github.jankoran90.showlyfin.data.uploader.serie.SerieRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Hledat › Série (tester HP P1: „Harry Potter“ neukázal kartu série): uložené série + Wikidata na serveru. */
@HiltViewModel
class SerieSearchViewModel @Inject constructor(
    private val repo: SerieRepository,
) : ViewModel() {
    private val _results = MutableStateFlow<List<Serie>>(emptyList())
    val results: StateFlow<List<Serie>> = _results.asStateFlow()
    private var job: Job? = null

    fun setQuery(q: String) {
        job?.cancel()
        _results.value = emptyList()
        if (q.trim().length < 3) return
        job = viewModelScope.launch {
            delay(600)
            _results.value = repo.search(q.trim()).orEmpty()
        }
    }
}
