package com.github.jankoran90.showlyfin.feature.listen

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.uploader.AudiobookUploadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * DROPSHIP F2c — úprava metadata + cover u STÁVAJÍCÍ audioknihy (z long press / detailu).
 * „Uložit" → AbsRepository.updateItemMedia (PATCH ABS title/author).
 * „Dohledat z Audiolibrix" → uploader backend /api/audiobook/match (cz_book_lookup + PATCH + cover).
 * Cover picker → AbsRepository.uploadCover (POST ABS cover z bytů).
 */
@HiltViewModel
class AudiobookEditViewModel @Inject constructor(
    private val absRepo: AbsRepository,
    private val uploaderRepo: AudiobookUploadRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    data class UiState(
        val itemId: String = "",
        val title: String = "",
        val author: String = "",
        val isWorking: Boolean = false,
        val message: String? = null,
        // EXCISE (2026-08-19) — grid kandidátů obálky k ručnímu výběru ("vyhledat obrázek online").
        val coverCandidates: List<com.github.jankoran90.showlyfin.data.uploader.model.AudiobookCoverCandidate> = emptyList(),
        val coverSearchOpen: Boolean = false,
        /** Pořadí otevření editace — výsledek akce z dřívějšího otevření (i téže knihy) se zahodí. */
        val session: Int = 0,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    fun init(itemId: String, title: String, author: String?) {
        // Prohlídka 2026-12-19: VM sdílený pro aktivitu → editace jiné knihy začíná čistá a výsledky akcí
        // předchozí knihy se do ní nezapíšou ([updateFor]) — jinak by dohledání A přepsalo pole B a Uložit je zapsal.
        _state.update { UiState(itemId = itemId, title = title, author = author.orEmpty(), session = it.session + 1) }
    }

    /** Výsledek jen pro knihu, pro kterou se akce spustila. */
    private inline fun updateFor(started: UiState, f: (UiState) -> UiState) {
        _state.update { if (it.itemId == started.itemId && it.session == started.session) f(it) else it }
    }


    fun onTitleChange(v: String) = _state.update { it.copy(title = v) }
    fun onAuthorChange(v: String) = _state.update { it.copy(author = v) }

    /** Uloží title/author (PATCH ABS). */
    fun save(onDone: () -> Unit) {
        val s = _state.value
        if (s.itemId.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(isWorking = true, message = null) }
            val authors = s.author.ifBlank { null }?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            // Repo vrací Result — vnější runCatching by failure spolkl jako úspěch (Codex sweep 2026-10-12).
            absRepo.updateItemMedia(s.itemId, s.title.ifBlank { null }, authors)
                .onSuccess { updateFor(s) { it.copy(isWorking = false, message = "Uloženo") }; if (_state.value.let { it.itemId == s.itemId && it.session == s.session }) onDone() }
                .onFailure { e -> Timber.w(e, "[DROPSHIP] save metadata"); updateFor(s) { it.copy(isWorking = false, message = "Chyba: ${e.message ?: e.localizedMessage ?: "neznámá"}") } }
        }
    }

    /** Dohledá CZ metadata + cover z Audiolibrix (backend match → PATCH ABS). */
    fun doMatch() {
        val s = _state.value
        if (s.itemId.isBlank()) return
        viewModelScope.launch {
            updateFor(s) { it.copy(isWorking = true, message = null) }
            runCatching { uploaderRepo.match(s.itemId, s.title.ifBlank { s.itemId }, s.author.ifBlank { null }) }
                .onSuccess { r ->
                    if (r.matched) {
                        updateFor(s) {
                            it.copy(
                                isWorking = false,
                                title = r.title ?: s.title,
                                author = r.authors?.joinToString(", ") ?: s.author,
                                message = "Dohledáno z Audiolibrix (včetně obálky a popisu)",
                            )
                        }
                    } else {
                        val msg = if (r.error.isNullOrBlank()) "Audiolibrix knihu nenašel" else r.error
                        updateFor(s) { it.copy(isWorking = false, message = msg) }
                    }
                }
                .onFailure { e -> Timber.w(e, "[DROPSHIP] match"); updateFor(s) { it.copy(isWorking = false, message = "Chyba: ${e.message ?: e.localizedMessage ?: "neznámá"}") } }
        }
    }

    /** Nahraje user cover (POST ABS cover z Uri). */
    fun uploadCover(uri: Uri) {
        val s = _state.value
        if (s.itemId.isBlank()) return
        viewModelScope.launch {
            updateFor(s) { it.copy(isWorking = true, message = null) }
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Obálku nelze načíst")
                absRepo.uploadCover(s.itemId, bytes).getOrThrow()
            }.onSuccess { updateFor(s) { it.copy(isWorking = false, message = "Obálka nahrána") } }
                .onFailure { e -> Timber.w(e, "[DROPSHIP] upload cover"); updateFor(s) { it.copy(isWorking = false, message = "Chyba: ${e.message ?: e.localizedMessage ?: "neznámá"}") } }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    /** EXCISE (2026-08-19) — vyhledá VÍC kandidátů obálky (CZ+Audible), nic nepatchuje. */
    fun searchCovers() {
        val s = _state.value
        if (s.title.isBlank()) return
        viewModelScope.launch {
            updateFor(s) { it.copy(isWorking = true, message = null) }
            runCatching { uploaderRepo.searchCovers(s.title, s.author.ifBlank { null }) }
                .onSuccess { list ->
                    updateFor(s) {
                        it.copy(
                            isWorking = false,
                            coverCandidates = list,
                            coverSearchOpen = true,
                            message = if (list.isEmpty()) "Žádná obálka nenalezena" else null,
                        )
                    }
                }
                .onFailure { e -> Timber.w(e, "[EXCISE] cover_search"); updateFor(s) { it.copy(isWorking = false, message = "Chyba: ${e.message ?: e.localizedMessage ?: "neznámá"}") } }
        }
    }

    fun dismissCoverSearch() = _state.update { it.copy(coverSearchOpen = false) }

    /** EXCISE (2026-08-19) — aplikuje vybranou obálku z gridu. */
    fun applyCover(url: String) {
        val s = _state.value
        if (s.itemId.isBlank()) return
        viewModelScope.launch {
            updateFor(s) { it.copy(isWorking = true, coverSearchOpen = false, message = null) }
            runCatching { uploaderRepo.setCover(s.itemId, url) }
                .onSuccess { updateFor(s) { it.copy(isWorking = false, message = "Obálka nastavena") } }
                .onFailure { e -> Timber.w(e, "[EXCISE] set_cover"); updateFor(s) { it.copy(isWorking = false, message = "Chyba: ${e.message ?: e.localizedMessage ?: "neznámá"}") } }
        }
    }
}
