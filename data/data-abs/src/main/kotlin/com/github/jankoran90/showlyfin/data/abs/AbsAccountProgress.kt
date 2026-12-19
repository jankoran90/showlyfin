package com.github.jankoran90.showlyfin.data.abs

import com.github.jankoran90.showlyfin.core.domain.AbsCreds
import com.github.jankoran90.showlyfin.data.abs.api.AbsService
import com.github.jankoran90.showlyfin.data.abs.model.AbsDeviceInfo
import com.github.jankoran90.showlyfin.data.abs.model.AbsLoginRequest
import com.github.jankoran90.showlyfin.data.abs.model.AbsMediaProgress
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlayRequest
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlayback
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
    /** Server + token účtu, který play session otevřel (sync/close musí jít stejným účtem a serverem). */
    data class SessionAccount(val baseUrl: String, val token: String)

    /** id play session → účet, který ji otevřel. */
    private val sessions = ConcurrentHashMap<String, SessionAccount>()

    /** Cizí účet pro session [sessionId]; null = session dospělého (běžný token a server). */
    fun sessionAccount(sessionId: String): SessionAccount? = sessions[sessionId]

    /**
     * F8 krok 2 — otevře play session audioknihy POD ÚČTEM [creds] (Matyho): začne od jeho pozice
     * a přehrávač pak synchronizuje průběh jemu (přes [sessionAccount]). null = nejde (offline,
     * špatné přihlášení) — volající rozhodne o náhradě, nikdy tiše nespustí účet dospělého.
     */
    suspend fun startPlaybackAs(itemId: String, creds: AbsCreds): AbsPlayback? {
        val base = baseOf(creds) ?: return null
        val req = AbsPlayRequest(deviceInfo = AbsDeviceInfo(deviceId = prefs.deviceId))
        val url = "$base/api/items/$itemId/play"
        var used: String? = null
        suspend fun attempt(token: String): AbsPlayback {
            used = token
            return service.playAs(url, "Bearer $token", req).toPlayback(base, token, coverUrl(base, itemId, token))
        }
        val cached = tokenOf(creds)
        val pb = runCatching { cached?.let { attempt(it) } }
            .getOrElse { e ->
                if (e !is HttpException || e.code() != 401) {
                    Timber.w(e, "[Maty] přehrání pod účtem %s selhalo", creds.username)
                    return null
                }
                null
            }
            ?: relogin(base, creds)?.let { fresh ->
                runCatching { attempt(fresh) }.onFailure { Timber.w(it, "[Maty] přehrání po přihlášení") }.getOrNull()
            }
            ?: return null
        used?.let { sessions[pb.sessionId] = SessionAccount(base, it) }
        return pb
    }

    private fun baseOf(creds: AbsCreds): String? =
        creds.url.ifBlank { prefs.baseUrl }.trimEnd('/').takeIf { it.isNotBlank() }

    private fun tokenOf(creds: AbsCreds): String? =
        freshTokens[tokenKey(creds)] ?: creds.token?.takeIf { it.isNotBlank() && !it.startsWith("enc:") }

    /** Klíč obnoveného tokenu: jméno i server (stejné jméno na jiném serveru je jiný účet — prohlídka 19. 12.). */
    private fun tokenKey(creds: AbsCreds): String = "${creds.username.lowercase()}|${baseOf(creds).orEmpty().lowercase()}"

    private fun coverUrl(base: String, itemId: String, token: String) = "$base/api/items/$itemId/cover?token=$token"

    /** Účet je ten, pod kterým je appka přihlášená → jeho průběh už nese běžný seznam knih. */
    fun isActiveAccount(creds: AbsCreds): Boolean =
        creds.username.isNotBlank() && creds.username.equals(prefs.username, ignoreCase = true) &&
            // Revize 2.0.2 P1: stejné jméno na jiném serveru je jiný účet.
            baseOf(creds).equals(prefs.baseUrl.trimEnd('/'), ignoreCase = true)

    /**
     * Průběh audioknih účtu [creds] (klíč = libraryItemId, bez epizod podcastů).
     * null = nejde přečíst (offline, špatné heslo, chybí přihlášení) — volající nechá poslední známý stav.
     */
    suspend fun bookProgress(creds: AbsCreds): Map<String, AbsMediaProgress>? {
        val base = baseOf(creds) ?: return null
        val token = tokenOf(creds)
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
            ?.also { freshTokens[tokenKey(creds)] = it }
    }
}
