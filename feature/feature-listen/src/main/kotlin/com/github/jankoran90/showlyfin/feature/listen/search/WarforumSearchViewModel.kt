package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
    private val ownLibrary: com.github.jankoran90.showlyfin.feature.listen.OwnAudiobookLibrary,
    private val autoSave: com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSave,
) : ViewModel() {

    data class State(val loading: Boolean = false, val failed: Boolean = false, val results: List<WfRecording> = emptyList())

    /** Nahrávka, která se právě připravuje k otevření; [error] = příprava selhala. */
    data class Prep(val rec: WfRecording, val state: String = "stahuji", val progress: Int = 0, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val _prep = MutableStateFlow<Prep?>(null)
    val prep: StateFlow<Prep?> = _prep.asStateFlow()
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

    /**
     * Přidá nahrávku do knihovny přihlášeného profilu, bez výběru knihovny (user 21. 12. 06:25 „Nedávej vůbec
     * na výběr! Patří do knihovny tomu, kdo je přihlášen“). Majitel = přihlášený profil; neznámý → neukládat.
     */
    fun addToOwnLibrary(rec: WfRecording) {
        viewModelScope.launch {
            val target = ownLibrary.resolve()
                ?: run { _message.value = "Do knihovny teď přidat nejde (není spojení nebo profil bez knihovny)."; return@launch }
            val ok = repo.addToLibrary(rec.id, target.library.id, target.owner)
            if (!ok) { _message.value = "Přidání do knihovny se nepodařilo."; return@launch }
            // ZD3: ručně uložená se automaticky neukládá podruhé.
            // Server ukládá na pozadí → výsledek (konec i chybu) hlídá a ohlásí ForumAutoSave i po odchodu z Hledat.
            autoSave.watchManualSave(rec.id, rec.title, target.library.name)
            _message.value = "„${rec.title}“ se stahuje do tvé knihovny, objeví se za pár minut."
        }
    }

    fun consumeMessage() { _message.value = null }
}
