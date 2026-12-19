package com.github.jankoran90.showlyfin.feature.listen.books.serie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.serie.Kolekce
import com.github.jankoran90.showlyfin.data.uploader.serie.KolekceKniha
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie
import com.github.jankoran90.showlyfin.data.uploader.serie.SerieDil
import com.github.jankoran90.showlyfin.data.uploader.serie.SerieRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Série a kolekce u detailu knihy: ve které sérii kniha je (pás dílů, „Následující díl“) a nabídky
 * „Zařadit do série…“ / „Přidat do kolekce…“ (user 2026-12-18 14:30–15:06).
 */
@HiltViewModel
class KnihaSerieViewModel @Inject constructor(
    private val repo: SerieRepository,
) : ViewModel() {

    data class State(
        val serie: Serie? = null,
        /** Pořadí této knihy v sérii. */
        val n: Int? = null,
        val loading: Boolean = false,
        /** Výsledky hledání série v dialogu „Zařadit do série…“. */
        val found: List<Serie> = emptyList(),
        val searching: Boolean = false,
        /** Krátká hláška po akci (Toast). */
        val message: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    val kolekce: StateFlow<List<Kolekce>?> = repo.kolekce
    private var loadedFor: String? = null
    private var query: Triple<String, String?, String?>? = null
    private var searchJob: Job? = null

    init {
        // Revize P2: série upravená jinde (karta série) → detail ukáže nový pás dílů a následující díl.
        viewModelScope.launch { repo.changes.drop(1).collect { query?.let { (t, a, h) -> fetch(t, a, h) } } }
    }

    fun load(title: String, author: String?, hint: String?) {
        val key = "$title|$author|$hint"
        if (loadedFor == key) return
        loadedFor = key
        query = Triple(title, author, hint)
        // Jiná kniha → série předchozí se neukazuje ani při výpadku (prohlídka 19. 12.).
        _state.update { it.copy(serie = null, n = null) }
        fetch(title, author, hint)
    }

    private var fetchJob: Job? = null

    private fun fetch(title: String, author: String?, hint: String?) {
        fetchJob?.cancel()   // revize P2: starší dotaz nesmí přepsat novější
        _state.update { it.copy(loading = true) }
        fetchJob = viewModelScope.launch {
            val hit = repo.forBook(title, author, hint)
            if (hit == null) loadedFor = null   // výpadek → příští load to zkusí znovu (revize P2)
            _state.update { if (hit == null) it.copy(loading = false) else it.copy(serie = hit.serie, n = hit.n, loading = false) }
        }
    }

    fun loadKolekce() {
        viewModelScope.launch { repo.loadKolekce() }
    }

    fun setInKolekce(k: Kolekce, kniha: KolekceKniha, member: Boolean) {
        viewModelScope.launch {
            val ok = repo.setMember(k.id, kniha, member) != null
            say(if (!ok) "Kolekci se nepodařilo uložit" else if (member) "Přidáno do „${k.nazev}“" else "Odebráno z „${k.nazev}“")
        }
    }

    fun newKolekce(nazev: String, kniha: KolekceKniha) {
        viewModelScope.launch {
            val k = repo.createKolekce(nazev.trim(), kniha)
            say(if (k != null) "Kolekce „${k.nazev}“ založena" else "Kolekci se nepodařilo založit")
        }
    }

    fun searchSerie(q: String) {
        searchJob?.cancel()
        if (q.trim().length < 3) {
            _state.update { it.copy(found = emptyList(), searching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(500)
            _state.update { it.copy(searching = true) }
            val res = repo.search(q.trim()).orEmpty()
            _state.update { it.copy(found = res, searching = false) }
        }
    }

    /** Vloží knihu do série na pozici [position] (1…); kniha už v sérii → jen přesun; z jiné série se vyřadí. */
    fun addToSerie(target: Serie, position: Int, title: String, author: String?) {
        viewModelScope.launch {
            val old = _state.value.serie?.takeIf { it.id != target.id }
            val oldN = _state.value.n
            val full = repo.detail(target.id) ?: return@launch say("Sérii se nepodařilo načíst")
            // Přesun v téže sérii: knihu najít i podle čísla dílu (název nemusí sedět), jinak by byla dvakrát.
            val sameN = _state.value.n.takeIf { _state.value.serie?.id == target.id }
            val rest = withoutBook(full, title, author, sameN) ?: full.dily
            val at = (position - 1).coerceIn(0, rest.size)
            val dily = rest.take(at) + SerieDil(0, title, author) + rest.drop(at)
            val saved = repo.saveEdit(full.id, null, dily) ?: return@launch say("Sérii se nepodařilo uložit")
            // Přesun: z původní série až po úspěšném zařazení (revize P2: výpadek nesmí knihu vyřadit ze všech).
            val leftOld = old == null || leaveSerie(old.id, title, author, oldN)
            _state.update { it.copy(serie = saved, n = at + 1) }
            say("Zařazeno do „${saved.nazev}“ jako ${at + 1}. díl" + if (leftOld) "" else ", z „${old?.nazev}“ se vyřadit nepodařilo")
        }
    }

    fun newSerie(nazev: String, title: String, author: String?) {
        viewModelScope.launch {
            val old = _state.value.serie
            val oldN = _state.value.n
            val s = repo.create(nazev.trim(), author, listOf(SerieDil(1, title, author)))
                ?: return@launch say("Sérii se nepodařilo založit")
            // Tester P1: přesun do nově založené série = vyřadit i z původní (prohlídka 19. 12.: neúspěch nahlásit).
            val leftOld = old == null || leaveSerie(old.id, title, author, oldN)
            _state.update { it.copy(serie = s, n = 1) }
            say("Série „${s.nazev}“ založena" + if (leftOld) "" else ", z „${old?.nazev}“ se vyřadit nepodařilo")
        }
    }

    /** Vyřadit knihu ze série (úprava série userem). */
    fun removeFromSerie(title: String, author: String?) {
        val s = _state.value.serie ?: return
        viewModelScope.launch {
            val full = repo.detail(s.id) ?: return@launch say("Sérii se nepodařilo načíst")
            val dily = withoutBook(full, title, author, _state.value.n)
                ?: return@launch say("Knihu jsem v sérii „${full.nazev}“ nenašel, nic se nezměnilo")
            val saved = repo.saveEdit(full.id, null, dily) ?: return@launch say("Sérii se nepodařilo uložit")
            _state.update { it.copy(serie = null, n = null) }
            say("Vyřazeno ze série „${saved.nazev}“")
        }
    }

    /**
     * Díly série bez knihy: podle názvu; když název nesedí (server knihu přiřadil přes název série z knihovny),
     * podle pořadí [n], které vrátil server. null = knihu v sérii nenajde — dřív se uložil nezměněný seznam
     * a hlásil se úspěch (prohlídka 19. 12.).
     */
    private fun withoutBook(src: Serie, title: String, author: String?, n: Int?): List<SerieDil>? {
        val byName = src.dily.filterNot { dilMatches(it, src.nazev, title, author) }
        if (byName.size < src.dily.size) return byName
        // `n` je číslo dílu (u sérií z Databáze knih i s mezerami 1, 2, 4…), ne index (revize ověření P1).
        // Dva díly se stejným číslem (dvě vydání, jazyky) = nejednoznačné → radši nic, než vyřadit oba nebo cizí (revize 2.0.5).
        if (n == null || src.dily.count { it.n == n } != 1) return null
        return src.dily.filterNot { it.n == n }
    }

    /** Vyřadí knihu ze série [serieId]; true = vyřazena (nebo tam už není), false = výpadek. */
    private suspend fun leaveSerie(serieId: String, title: String, author: String?, n: Int?): Boolean {
        val src = repo.detail(serieId) ?: return false
        val dily = withoutBook(src, title, author, n) ?: return true
        return repo.saveEdit(src.id, null, dily) != null
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun say(msg: String) = _state.update { it.copy(message = msg) }
}
