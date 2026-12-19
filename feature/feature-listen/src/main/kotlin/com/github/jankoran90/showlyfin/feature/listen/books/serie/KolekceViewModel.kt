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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
        // Čekající přesun nesmí knihu vrátit: odebrat ji i z lokálního pořadí a zapsat až po něm (revize ověření).
        val filtered = localOrder[k.id]?.filterNot { it == kniha }?.also { localOrder[k.id] = it }
        viewModelScope.launch {
            if (writeLock.withLock { repo.setMember(k.id, kniha, false) } == null) _message.value = "Nepodařilo se odebrat"
            // Přesun dokončený mezi tím už své pořadí nepozná (nahradilo ho tohle) → uvolnit tady.
            if (filtered != null && localOrder[k.id] === filtered) localOrder.remove(k.id)
        }
    }

    /** Pořadí odeslané, ale ještě nepotvrzené obnovou ze serveru — další přesun staví na něm (prohlídka 19. 12.). */
    private val localOrder = mutableMapOf<Any, List<KolekceKniha>>()
    private val writeLock = Mutex()

    /**
     * Prohlídka 19. 12. (P1): rychlé přesuny dřív posílaly souběžně celé seznamy z neaktualizovaného [k] — starší
     * mohl doběhnout poslední a přesun se ztratil. Teď: knihu najde podle identity v posledním odeslaném pořadí
     * a zápisy jdou jeden po druhém.
     */
    fun move(k: Kolekce, index: Int, by: Int) {
        val kniha = k.knihy.getOrNull(index) ?: return
        val base = localOrder[k.id] ?: k.knihy
        val from = base.indexOf(kniha).takeIf { it >= 0 } ?: return
        val to = from + by
        if (to !in base.indices) return
        val knihy = base.toMutableList().apply { add(to, removeAt(from)) }
        localOrder[k.id] = knihy
        viewModelScope.launch {
            val ok = writeLock.withLock { repo.saveKolekce(k.id, null, knihy) != null }
            if (!ok) _message.value = "Pořadí se nepodařilo uložit"
            // Jen pořadí tohoto požadavku — novější čekající přesun zůstane (revize ověření).
            if (localOrder[k.id] === knihy) localOrder.remove(k.id)
        }
    }

    fun consumeMessage() { _message.value = null }
}
