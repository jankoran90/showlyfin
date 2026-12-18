package com.github.jankoran90.showlyfin.feature.listen.books.serie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie
import com.github.jankoran90.showlyfin.data.uploader.serie.SerieDil
import com.github.jankoran90.showlyfin.data.uploader.serie.SerieRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Karta série: díly v pořadí s tím, kde jsou k poslechu, a userova úprava (název, pořadí, přidat, vyřadit) —
 * uložená úprava má přednost před databází, „Vrátit podle databáze“ ji zahodí (user 2026-12-18 15:04).
 */
@HiltViewModel
class SerieViewModel @Inject constructor(
    private val repo: SerieRepository,
) : ViewModel() {

    data class State(
        val serie: Serie? = null,
        val loading: Boolean = true,
        val failed: Boolean = false,
        /** Rozpracovaná úprava (null = prohlížení). */
        val edit: Edit? = null,
        val saving: Boolean = false,
        /** Userova série smazána → zavřít kartu. */
        val deleted: Boolean = false,
        val message: String? = null,
    )

    data class Edit(val nazev: String, val dily: List<SerieDil>)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var loadedId: String? = null

    fun load(id: String, force: Boolean = false) {
        if (loadedId == id && !force) return
        loadedId = id
        _state.update { it.copy(loading = true, failed = false) }
        viewModelScope.launch {
            val s = repo.detail(id)
            _state.update { it.copy(serie = s ?: it.serie, loading = false, failed = s == null) }
        }
    }

    fun startEdit() {
        val s = _state.value.serie ?: return
        _state.update { it.copy(edit = Edit(s.nazev, s.dily)) }
    }

    fun cancelEdit() = _state.update { it.copy(edit = null) }

    fun rename(nazev: String) = editing { it.copy(nazev = nazev) }

    fun move(index: Int, by: Int) = editing { e ->
        val to = index + by
        if (to !in e.dily.indices) e
        else e.copy(dily = e.dily.toMutableList().apply { add(to, removeAt(index)) })
    }

    fun remove(index: Int) = editing { e -> e.copy(dily = e.dily.filterIndexed { i, _ -> i != index }) }

    fun add(nazev: String) {
        if (nazev.isBlank()) return
        editing { e -> e.copy(dily = e.dily + SerieDil(0, nazev.trim(), _state.value.serie?.autor)) }
    }

    fun save() {
        val s = _state.value.serie ?: return
        val e = _state.value.edit ?: return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val saved = repo.saveEdit(s.id, e.nazev.trim().ifBlank { null }, e.dily)
            _state.update {
                if (saved != null) it.copy(serie = saved, edit = null, saving = false, message = "Série uložena")
                else it.copy(saving = false, message = "Sérii se nepodařilo uložit")
            }
        }
    }

    /** Série z databáze → zpět bez úprav; userova série → smazat. */
    fun reset() {
        val s = _state.value.serie ?: return
        viewModelScope.launch {
            val r = repo.reset(s.id)
            _state.update {
                when {
                    r == null -> it.copy(message = "Nepodařilo se")
                    r.serie == null -> it.copy(deleted = true, message = "Série smazána")
                    else -> it.copy(serie = r.serie, edit = null, message = "Vráceno podle databáze")
                }
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun editing(f: (Edit) -> Edit) = _state.update { st -> st.edit?.let { st.copy(edit = f(it)) } ?: st }
}
