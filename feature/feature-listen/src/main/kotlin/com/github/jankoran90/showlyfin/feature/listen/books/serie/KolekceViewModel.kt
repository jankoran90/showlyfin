package com.github.jankoran90.showlyfin.feature.listen.books.serie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.serie.Kolekce
import com.github.jankoran90.showlyfin.data.uploader.serie.KolekceKniha
import com.github.jankoran90.showlyfin.data.uploader.serie.SerieRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Userovy kolekce (user 2026-12-18 15:06 „kolekce čistě user“): seznam, založit, přejmenovat, smazat, odebrat knihu. */
@HiltViewModel
class KolekceViewModel @Inject constructor(
    private val repo: SerieRepository,
) : ViewModel() {

    val kolekce: StateFlow<List<Kolekce>?> = repo.kolekce
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun load() {
        viewModelScope.launch { _failed.value = repo.loadKolekce() == null }
    }

    fun create(nazev: String) {
        if (nazev.isBlank()) return
        viewModelScope.launch { if (repo.createKolekce(nazev.trim(), null) == null) _message.value = "Kolekci se nepodařilo založit" }
    }

    fun rename(k: Kolekce, nazev: String) {
        if (nazev.isBlank()) return
        viewModelScope.launch { if (repo.saveKolekce(k.id, nazev.trim(), null) == null) _message.value = "Nepodařilo se přejmenovat" }
    }

    fun delete(k: Kolekce) {
        viewModelScope.launch { _message.value = if (repo.deleteKolekce(k.id)) "Kolekce „${k.nazev}“ smazána" else "Nepodařilo se smazat" }
    }

    fun remove(k: Kolekce, kniha: KolekceKniha) {
        viewModelScope.launch { if (repo.setMember(k.id, kniha, false) == null) _message.value = "Nepodařilo se odebrat" }
    }

    fun move(k: Kolekce, index: Int, by: Int) {
        val to = index + by
        if (to !in k.knihy.indices) return
        val knihy = k.knihy.toMutableList().apply { add(to, removeAt(index)) }
        viewModelScope.launch { if (repo.saveKolekce(k.id, null, knihy) == null) _message.value = "Pořadí se nepodařilo uložit" }
    }

    fun consumeMessage() { _message.value = null }
}
