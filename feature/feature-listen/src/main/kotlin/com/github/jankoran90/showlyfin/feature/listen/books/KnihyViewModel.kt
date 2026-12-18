package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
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
 * FOLIANT F3 / MA2 — audioknihy z Matyho knihovny (ABS knihovny dětských profilů) pro čip Maty v Knihách.
 * Načítá se až při zapnutí čipu; průběh je zatím ten dospělého (živá Matyho pozice = F8).
 */
@HiltViewModel
class KnihyViewModel @Inject constructor(
    private val repo: AbsRepository,
    private val profiles: ProfileRepository,
    private val knihyDb: KnihyDbRepository,
) : ViewModel() {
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
                val ids = profiles.getAll().filterNot { it.isAdmin }
                    .flatMap { ProfileConfig.fromJson(it.configJson).absLibraryWhitelist.orEmpty() }
                    .distinct()
                // Jedna nedostupná knihovna nesmí shodit ostatní (revize vzor reloadBooksQuietly).
                val parts = ids.map { id ->
                    async { runCatching { repo.getAudiobooks(id) }.onFailure { Timber.w(it, "[Knihy] Matyho knihovna %s", id) }.getOrNull() }
                }.awaitAll()
                // Všechny selhaly (offline) → nechat, co už je, ne vyprázdnit polici.
                if (parts.any { it != null } || ids.isEmpty()) _matyBooks.value = parts.filterNotNull().flatten()
            } finally {
                _matyLoaded.value = true
                _matyLoading.value = false
            }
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
