package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.core.domain.AbsCreds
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
@HiltViewModel
class KnihyViewModel @Inject constructor(
    private val repo: AbsRepository,
    private val profiles: ProfileRepository,
    private val knihyDb: KnihyDbRepository,
    private val accountProgress: AbsAccountProgress,
) : ViewModel() {
    /** Knihy z Matyho knihoven (průběh dospělého) — základ, přes který se kreslí Matyho průběh. */
    private var matyBase: List<Audiobook> = emptyList()
    /** Poslední přečtený Matyho průběh; null = zatím nepřečten (nebo nemá vlastní účet). */
    private var matyProgress: Map<String, AbsMediaProgress>? = null
    /** Děti mají vlastní ABS účet → průběh dospělého na jejich knihách neukazovat nikdy. */
    private var matyOwnAccount = false
    private var progressJob: Job? = null
    private val _matyBooks = MutableStateFlow<List<Audiobook>>(emptyList())
    val matyBooks: StateFlow<List<Audiobook>> = _matyBooks.asStateFlow()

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
                val kids = profiles.getAll().filterNot { it.isAdmin }.map { ProfileConfig.fromJson(it.configJson) }
                val ids = kids.flatMap { it.absLibraryWhitelist.orEmpty() }.distinct()
                val creds = matyCreds(kids)
                matyOwnAccount = creds != null
                val progress = async { creds?.let { accountProgress.bookProgress(it) } }
                // Jedna nedostupná knihovna nesmí shodit ostatní (revize vzor reloadBooksQuietly).
                val parts = ids.map { id ->
                    async { runCatching { repo.getAudiobooks(id) }.onFailure { Timber.w(it, "[Knihy] Matyho knihovna %s", id) }.getOrNull() }
                }.awaitAll()
                // Všechny selhaly (offline) → nechat, co už je, ne vyprázdnit polici.
                if (parts.any { it != null } || ids.isEmpty()) matyBase = parts.filterNotNull().flatten()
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
            val kids = profiles.getAll().filterNot { it.isAdmin }.map { ProfileConfig.fromJson(it.configJson) }
            val fresh = matyCreds(kids)?.let { accountProgress.bookProgress(it) } ?: return@launch
            if (fresh == matyProgress) return@launch
            matyProgress = fresh
            publishMaty()
        }
    }

    /** Vlastní ABS účet dětského profilu; null = Děti sdílí účet přihlášeného (průběh už sedí). */
    private fun matyCreds(kids: List<ProfileConfig>): AbsCreds? =
        kids.mapNotNull { it.credentials.abs }
            .firstOrNull { it.username.isNotBlank() && !accountProgress.isActiveAccount(it) }

    private fun publishMaty() {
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

    // ── FOLIANT F5: čip Vše dostupné = i knihy, které nemám, ale server je spároval na fóru ─────────────
    private val _available = MutableStateFlow<List<SourceSearchResult>>(emptyList())
    val available: StateFlow<List<SourceSearchResult>> = _available.asStateFlow()
    private var availableJob: Job? = null

    fun loadAvailable() {
        if (availableJob?.isActive == true) return
        availableJob = viewModelScope.launch { knihyDb.available()?.let { _available.value = it } }
    }
}
