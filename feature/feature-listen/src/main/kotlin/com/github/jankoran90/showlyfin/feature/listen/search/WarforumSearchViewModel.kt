package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.model.AbsLibrary
import com.github.jankoran90.showlyfin.data.uploader.warforum.WarforumRepository
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hledat › police „Z fóra“ (war-forum, prototyp user 2026-12-18): hledání nahrávek, příprava nahrávky
 * na serveru (stažení z Webshare + rozbalení, s procenty) před otevřením a přidání do knihovny ABS.
 */
@HiltViewModel
class WarforumSearchViewModel @Inject constructor(
    private val repo: WarforumRepository,
    private val absRepo: AbsRepository,
    private val profileRepository: ProfileRepository,
    private val autoSave: com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSave,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    data class State(val loading: Boolean = false, val failed: Boolean = false, val results: List<WfRecording> = emptyList())

    /** Nahrávka, která se právě připravuje k otevření; [error] = příprava selhala. */
    data class Prep(val rec: WfRecording, val state: String = "stahuji", val progress: Int = 0, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val _prep = MutableStateFlow<Prep?>(null)
    val prep: StateFlow<Prep?> = _prep.asStateFlow()
    private val _libraries = MutableStateFlow<List<AbsLibrary>>(emptyList())
    val libraries: StateFlow<List<AbsLibrary>> = _libraries.asStateFlow()
    /** Tester 2.0.7: načítání doběhlo (i bez výsledku) → dialog místo věčného „Načítám…“ řekne, že knihovny nejsou. */
    private val _librariesLoaded = MutableStateFlow(false)
    val librariesLoaded: StateFlow<Boolean> = _librariesLoaded.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var searchJob: Job? = null
    private var prepJob: Job? = null

    fun setQuery(q: String) {
        searchJob?.cancel()
        val t = q.trim()
        if (t.length < 3) {
            _state.value = State()
            return
        }
        // Prohlídka P2: pod novým dotazem nezůstávají nahrávky starého (ťuk by otevřel nesouvisející).
        _state.value = State(loading = true)
        searchJob = viewModelScope.launch {
            delay(600)
            val found = repo.search(t)
            _state.value = State(failed = found == null, results = found.orEmpty())
        }
    }

    /** Připraví nahrávku na serveru (procenta v [prep]) a po dokončení zavolá [onReady]. */
    fun open(rec: WfRecording, onReady: (WfRecording) -> Unit) {
        prepJob?.cancel()
        _prep.value = Prep(rec)
        prepJob = viewModelScope.launch {
            var start = true
            var misses = 0
            while (true) {
                val st = repo.status(rec.id, start)
                // start platí, dokud server požadavek opravdu nepřijal (revize P2: výpadek prvního dotazu)
                start = st == null || st.state == "nic"
                if (st == null) {
                    if (++misses >= 5) { _prep.value = Prep(rec, error = "Server neodpovídá."); return@launch }
                } else {
                    misses = 0
                    when (st.state) {
                        "hotovo" -> { _prep.value = null; onReady(rec); return@launch }
                        "chyba" -> { _prep.value = Prep(rec, error = st.error ?: "Příprava selhala."); return@launch }
                        else -> _prep.value = Prep(rec, st.state, st.progress)
                    }
                }
                delay(1000)
            }
        }
    }

    fun cancelPrep() {
        prepJob?.cancel()
        _prep.value = null
    }

    fun loadLibraries() {
        if (_libraries.value.isNotEmpty()) return
        _librariesLoaded.value = false
        viewModelScope.launch {
            _libraries.value = runCatching { absRepo.getAudiobookLibraries() }.getOrDefault(emptyList())
            _librariesLoaded.value = true
            if (_libraries.value.isEmpty()) _message.value = "Knihovny se nepodařilo načíst."
        }
    }

    fun addToLibrary(rec: WfRecording, library: AbsLibrary) {
        viewModelScope.launch {
            val ok = repo.addToLibrary(rec.id, library.id, profileRepository.activeProfile.value?.profileUuid)
            if (!ok) { _message.value = "Přidání do knihovny se nepodařilo."; return@launch }
            // ZD3: ručně uložená se automaticky neukládá podruhé; automat pak ukládá do stejné knihovny.
            // Server ukládá na pozadí → výsledek (konec i chybu) hlídá a ohlásí ForumAutoSave i po odchodu z Hledat.
            autoSave.watchManualSave(rec.id, rec.title, library.name)
            com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSavePrefs.setLibraryId(appContext, library.id)
            _message.value = "„${rec.title}“ se stahuje do knihovny ${library.name}, objeví se za pár minut."
        }
    }

    fun consumeMessage() { _message.value = null }
}
