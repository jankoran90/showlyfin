package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.JellyfinCreds
import com.github.jankoran90.showlyfin.data.jellyfin.JellyfinAuthService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Slovo (user 2026-09-17): appka neměla ŽÁDNOU Jellyfin přihlašovací obrazovku, takže cast na TV
 * z YouTube kanálů nešel spustit vůbec — `feature-listen` (CastTargetViewModel a spol.) čte
 * "jellyfin_server_url"/"jellyfin_token" ze SharedPreferences, ale nic je nikdy nezapisovalo (jen
 * Filmy appka tenhle formulář měla). Zrcadlí `FilmyJellyfinLoginViewModel` (ui-filmy-phone), jen
 * BEZ výběru knihoven (Slovo JF knihovny nebrowsuje, jen potřebuje token, aby šlo poslat titulky
 * na Jellyfin session přes cast). Údaje jdou jen do configu profilu; [ProfileRepository.updateConfig] je
 * promítne do STEJNÝCH flat prefs klíčů, které `feature-listen` čte.
 */
@HiltViewModel
class SlovoJellyfinLoginViewModel @Inject constructor(
    private val authService: JellyfinAuthService,
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    data class State(
        val loading: Boolean = false,
        val error: String? = null,
        /** Non-null = přihlášeno (URL serveru), null = nepřihlášeno. */
        val connectedServer: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        profileRepository.activeConfig
            .onEach { cfg ->
                val url = cfg.credentials.jellyfin?.url?.takeIf { it.isNotBlank() }
                _state.update { it.copy(connectedServer = url) }
            }
            .launchIn(viewModelScope)
    }

    fun connect(rawUrl: String, username: String, password: String, rememberPassword: Boolean = true) {
        val url = normalizeUrl(rawUrl)
        if (url.isBlank()) {
            _state.update { it.copy(error = "Zadej URL serveru") }
            return
        }
        if (username.isBlank()) {
            _state.update { it.copy(error = "Zadej uživatelské jméno") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val outcome = authService.authenticate(url, username, password)) {
                is JellyfinAuthService.AuthOutcome.Success -> {
                    val login = outcome.login
                    val active = profileRepository.activeProfile.value
                    if (active == null) {
                        _state.update { it.copy(loading = false, error = "Není aktivní profil") }
                        return@launch
                    }
                    // Prohlídka 19. 12. (P1): ID uživatele Jellyfinu jen do údajů v configu (odtud ho applier dá do prefs
                    // pro cast). `jellyfinUserId` profilu je klíč jeho záznamu na serveru (`slovo-adult` / `slovo-nel`) —
                    // přepsání by profil Slova přesunulo na záznam Filmů téhož účtu a převzalo cizí nastavení i ABS účet.
                    // P2: úprava přes updateConfig (zámek úprav, odeslání na server, promítnutí do prefs), ne celý upsert.
                    val creds = JellyfinCreds(
                        url = url,
                        userId = login.userId,
                        token = login.token,
                        username = login.userName,
                        password = if (rememberPassword) password else null,
                    )
                    profileRepository.updateConfig(active.id) { cfg ->
                        cfg.copy(credentials = cfg.credentials.copy(jellyfin = creds))
                    }
                    _state.update { it.copy(loading = false, error = null, connectedServer = url) }
                }
                is JellyfinAuthService.AuthOutcome.Rejected ->
                    _state.update { it.copy(loading = false, error = "Špatné jméno nebo heslo") }
                is JellyfinAuthService.AuthOutcome.Unavailable ->
                    _state.update {
                        it.copy(loading = false, error = "Server nedostupný: ${outcome.message.orEmpty()}")
                    }
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            val active = profileRepository.activeProfile.value ?: return@launch
            profileRepository.updateConfig(active.id) { cfg -> cfg.copy(credentials = cfg.credentials.copy(jellyfin = null)) }
            // Revize 19. 12.: přihlášení ≤ 2.0.4 psalo URL a token i do sloupců profilu — z nich by config údaje znovu
            // sestavil (effectiveConfigFor) a odpojení by neproběhlo.
            profileRepository.getAll().firstOrNull { it.id == active.id }
                ?.takeIf { it.serverUrl.isNotBlank() || it.jellyfinToken.isNotBlank() }
                ?.let {
                    profileRepository.editProfile(active.id) { cur -> cur.copy(serverUrl = "", jellyfinToken = "") }
                    // Jen je-li profil pořád aktivní — jinak by vrátil souběžné přepnutí (revize Codex).
                    if (profileRepository.activeProfile.value?.id == active.id) profileRepository.setActive(active.id)
                }
            _state.update { it.copy(connectedServer = null, error = null) }
        }
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return "https://$trimmed"
        return trimmed
    }
}
