package com.github.jankoran90.showlyfin.data.abs

import com.github.jankoran90.showlyfin.core.domain.AbsCreds
import com.github.jankoran90.showlyfin.data.abs.api.AbsService
import com.github.jankoran90.showlyfin.data.abs.model.AbsLoginRequest
import com.github.jankoran90.showlyfin.data.abs.model.AbsMediaProgress
import retrofit2.HttpException
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FOLIANT F8 — průběh poslechu JINÉHO ABS účtu, než je přihlášený (Matyho živá pozice v polici
 * Pokračovat děti). Dětský profil má v ABS vlastní účet (profil › credentials.abs); appka dospělého
 * čte jeho `/api/me` jeho tokenem. Vypršelý token → jednou přihlášení jeho jménem a heslem
 * (čerstvý token drží jen v paměti, profil nepřepisuje). Nikdy nespadne na účet dospělého.
 */
@Singleton
class AbsAccountProgress @Inject constructor(
    private val service: AbsService,
    private val prefs: AbsPreferences,
) {
    /** username (malá písmena) → čerstvý token z přihlášení v téhle běžící appce. */
    private val freshTokens = ConcurrentHashMap<String, String>()

    /** Účet je ten, pod kterým je appka přihlášená → jeho průběh už nese běžný seznam knih. */
    fun isActiveAccount(creds: AbsCreds): Boolean =
        creds.username.isNotBlank() && creds.username.equals(prefs.username, ignoreCase = true)

    /**
     * Průběh audioknih účtu [creds] (klíč = libraryItemId, bez epizod podcastů).
     * null = nejde přečíst (offline, špatné heslo, chybí přihlášení) — volající nechá poslední známý stav.
     */
    suspend fun bookProgress(creds: AbsCreds): Map<String, AbsMediaProgress>? {
        val base = creds.url.ifBlank { prefs.baseUrl }.trimEnd('/').takeIf { it.isNotBlank() } ?: return null
        val key = creds.username.lowercase()
        val token = freshTokens[key] ?: creds.token?.takeIf { it.isNotBlank() && !it.startsWith("enc:") }
        val me = runCatching { token?.let { service.getMeAs("$base/api/me", "Bearer $it") } }
            .getOrElse { e ->
                if (e !is HttpException || e.code() != 401) {
                    Timber.w(e, "[Maty] průběh účtu %s nejde přečíst", creds.username)
                    return null
                }
                null
            }
            ?: relogin(base, creds)?.let { fresh ->
                runCatching { service.getMeAs("$base/api/me", "Bearer $fresh") }
                    .onFailure { Timber.w(it, "[Maty] průběh po přihlášení %s", creds.username) }
                    .getOrNull()
            }
            ?: return null
        return me.mediaProgress
            .filter { it.episodeId == null && it.libraryItemId != null }
            .associateBy { it.libraryItemId!! }
    }

    private suspend fun relogin(base: String, creds: AbsCreds): String? {
        if (creds.username.isBlank() || creds.password.isBlank()) return null
        return runCatching { service.loginAs("$base/login", AbsLoginRequest(creds.username, creds.password)).user?.bearerToken }
            .onFailure { Timber.w(it, "[Maty] přihlášení účtu %s selhalo", creds.username) }
            .getOrNull()
            ?.also { freshTokens[creds.username.lowercase()] = it }
    }
}
