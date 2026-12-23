package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.data.abs.AbsAccountProgress
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.model.AbsMediaProgress
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.kniha.KnihyDbRepository
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * FOLIANT F3 / MA2 — audioknihy z Matyho knihovny (ABS knihovny dětských profilů) pro čip Maty v Knihách
 * a polici Pokračovat děti na Domů. Načítá se až při potřebě. F8: průběh je MATYHO (jeho vlastní ABS účet
 * z profilu Děti), ne dospělého; [refreshMatyProgress] ho obnovuje, dokud je Domů vidět.
 */
/**
 * F8 / KO1: „›“ u police Pokračovat děti otevře Knihy rovnou s čipem Maty (celý Matyho obsah).
 * Jednorázový požadavek přes přepnutí sekce; Knihy ho při zobrazení spotřebují.
 */
object KnihyOpenRequest {
    @Volatile var maty: Boolean = false
}

@HiltViewModel
class KnihyViewModel @Inject constructor(
    private val repo: AbsRepository,
    private val profiles: ProfileRepository,
    private val knihyDb: KnihyDbRepository,
    private val accountProgress: AbsAccountProgress,
    private val kidAccount: KidAbsAccount,
    private val kidEpisodes: KidEpisodeProgress,
) : ViewModel() {
    /** Knihy z Matyho knihoven (průběh dospělého) — základ, přes který se kreslí Matyho průběh. */
    private var matyBase: List<Audiobook> = emptyList()
    /** Poslední přečtený Matyho průběh; null = zatím nepřečten (nebo nemá vlastní účet). */
    private var matyProgress: Map<String, AbsMediaProgress>? = null
    /** Děti mají vlastní ABS účet → průběh dospělého na jejich knihách neukazovat nikdy. */
    private val _matyOwnAccount = MutableStateFlow(false)
    /** Tester 2.0.3: jen s vlastním účtem je „dohráno“ v [matyBooks] Matyho průběh (jinak dospělého). */
    val matyOwnAccountFlow: StateFlow<Boolean> = _matyOwnAccount.asStateFlow()
    private var matyOwnAccount: Boolean
        get() = _matyOwnAccount.value
        set(v) { _matyOwnAccount.value = v }
    private var progressJob: Job? = null
    private val _matyBooks = MutableStateFlow<List<Audiobook>>(emptyList())
    val matyBooks: StateFlow<List<Audiobook>> = _matyBooks.asStateFlow()
    private val _kidsLibrary = MutableStateFlow<List<Audiobook>>(emptyList())
    /** Knihy dětských knihoven s průběhem DOSPĚLÉHO — karta knihy / série v nich hledá verze „Moje knihovna“
     *  (tester 2.0.3: Harry Potter je v knihovně děti, Knihy dospělého ho ukazují, karta série ne). */
    val kidsLibrary: StateFlow<List<Audiobook>> = _kidsLibrary.asStateFlow()
    private var kidsLibraryFor: String? = null

    /** Revize: ViewModel přežije přepnutí profilu (recreate) → dětskou knihovnu načti znovu pro každý profil, jednou. */
    fun ensureKidsLibrary(profileKey: String?) {
        if (kidsLibraryFor == profileKey) return
        kidsLibraryFor = profileKey
        _kidsLibrary.value = emptyList()
        loadMaty()
    }

    // Hraje jinde: Maty právě teď poslouchá na svém telefonu (user 18. 12. 19:58).
    private val _matyLiveIds = MutableStateFlow<Set<String>>(emptySet())
    /** Id knih, jejichž Matyho průběh se změnil před méně než [MATY_LIVE_MS] a nejsou dohrané. */
    val matyLiveIds: StateFlow<Set<String>> = _matyLiveIds.asStateFlow()

    private val _matyLoading = MutableStateFlow(false)
    val matyLoading: StateFlow<Boolean> = _matyLoading.asStateFlow()

    private val _matyLoaded = MutableStateFlow(false)
    /** Aspoň jedno načtení doběhlo (i neúspěšné) → prázdná police je opravdu prázdná. */
    val matyLoaded: StateFlow<Boolean> = _matyLoaded.asStateFlow()

    fun loadMaty() {
        if (_matyLoading.value) return
        _matyLoading.value = true
        viewModelScope.launch {
            try {
                val kids = kidAccount.kidConfigs()
                val ids = kids.flatMap { it.absLibraryWhitelist.orEmpty() }.distinct()
                val creds = kidAccount.credsOf(kids)
                matyOwnAccount = creds != null
                val progress = async { creds?.let { accountProgress.bookProgress(it) } }
                // Jedna nedostupná knihovna nesmí shodit ostatní (revize vzor reloadBooksQuietly).
                val parts = ids.map { id ->
                    async { runCatching { repo.getAudiobooks(id) }.onFailure { Timber.w(it, "[Knihy] Matyho knihovna %s", id) }.getOrNull() }
                }.awaitAll()
                // Všechny selhaly (offline) → nechat, co už je, ne vyprázdnit polici.
                if (parts.any { it != null } || ids.isEmpty()) {
                    matyBase = parts.filterNotNull().flatten()
                    _kidsLibrary.value = matyBase
                }
                progress.await()?.let { matyProgress = it }
                publishMaty()
            } finally {
                _matyLoaded.value = true
                _matyLoading.value = false
            }
        }
    }

    /** F8: jen Matyho průběh (lehké `/api/me`), knihy zůstávají — volá Domů každých 30 s. */
    fun refreshMatyProgress() {
        if (_matyLoading.value || progressJob?.isActive == true || matyBase.isEmpty()) return
        progressJob = viewModelScope.launch {
            // Beze změny (nebo nečitelné) se „hraje teď“ přepočítá aspoň časem → pulz po pauze zhasne.
            val fresh = kidAccount.creds()?.let { accountProgress.bookProgress(it) } ?: run { publishLive(); return@launch }
            if (fresh == matyProgress) { publishLive(); return@launch }
            matyProgress = fresh
            publishMaty()
        }
    }

    private fun publishMaty() {
        publishLive()
        if (!matyOwnAccount) { _matyBooks.value = matyBase; return }
        // Nepřečtený Matyho průběh = knihy bez průběhu (ne průběh dospělého). progressId zůstává
        // dospělého: akce (Ukončit poslech) jdou zatím pod jeho účtem.
        val p = matyProgress.orEmpty()
        _matyBooks.value = matyBase.map { b ->
            val m = p[b.id]
            b.copy(
                progress = m?.progress ?: 0.0,
                currentTimeSec = m?.currentTime ?: 0.0,
                isFinished = m?.isFinished ?: false,
                lastUpdate = m?.lastUpdate,
            )
        }
    }

    /** Matyho telefon syncuje průběh během hraní; Domů obnovuje po 30 s → okno 90 s. */
    private fun publishLive() {
        val p = matyProgress
        if (!matyOwnAccount || p == null) { _matyLiveIds.value = emptySet(); return }
        val since = System.currentTimeMillis() - MATY_LIVE_MS
        _matyLiveIds.value = p.values
            .filter { !it.isFinished && (it.lastUpdate ?: 0L) >= since }
            .mapNotNullTo(HashSet()) { it.libraryItemId }
    }

    // ── Katalog #20 KO1 (dozor 21:21): Matyho rozposlouchané díly (Hry a četba, YouTube, podcasty) ──────────
    private val _matyEpisodes = MutableStateFlow<List<KidEpisodeProgress.KidEpisode>>(emptyList())
    /** Díly, které Maty rozposlouchal v dětském profilu — pozice ze serveru (profil Děti), jen ke čtení. */
    val matyEpisodes: StateFlow<List<KidEpisodeProgress.KidEpisode>> = _matyEpisodes.asStateFlow()
    private var episodesJob: Job? = null
    private var episodesFullAt = 0L

    /** Volá Domů s obnovou Matyho průběhu (30 s); feedy zdrojů (názvy dílů) jen poprvé a pak po [EPISODES_FULL_MS]. */
    fun refreshMatyEpisodes() {
        if (episodesJob?.isActive == true) return
        episodesJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val full = now - episodesFullAt > EPISODES_FULL_MS
            runCatching { kidEpisodes.load(full) }
                .onFailure { Timber.w(it, "[Knihy] Matyho díly") }
                .getOrNull()
                ?.let { _matyEpisodes.value = it; if (full) episodesFullAt = now }
        }
    }

    // ── FOLIANT F5: čip Vše dostupné = i knihy, které nemám, ale server je spároval na fóru ─────────────
    private val _available = MutableStateFlow<List<SourceSearchResult>>(emptyList())
    val available: StateFlow<List<SourceSearchResult>> = _available.asStateFlow()
    private var availableJob: Job? = null
    private val _availableState = MutableStateFlow(AvailableState.IDLE)
    /**
     * Katalog #25 OP4: stav načítání „Vše dostupné“. Dřív bez něj — první ťuk ukázal „0“ bez spinneru, dokud
     * server (~2000 knih) neodpověděl, a selhání (null) zůstalo prázdnem, dokud se čip nepřepnul znovu.
     */
    val availableState: StateFlow<AvailableState> = _availableState.asStateFlow()

    /** [force] = znovu i po úspěchu (Zkusit znovu po chybě jde vždy). */
    fun loadAvailable(force: Boolean = false) {
        if (availableJob?.isActive == true) return
        if (!force && _availableState.value == AvailableState.READY) return
        _availableState.value = AvailableState.LOADING
        availableJob = viewModelScope.launch {
            val list = knihyDb.available()
            if (list != null) _available.value = list
            _availableState.value = if (list != null) AvailableState.READY else AvailableState.FAILED
        }
    }
}

enum class AvailableState { IDLE, LOADING, READY, FAILED }

private const val MATY_LIVE_MS = 90_000L
private const val EPISODES_FULL_MS = 10 * 60_000L
