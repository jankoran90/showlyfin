package com.github.jankoran90.showlyfin.data.abs.api

import com.github.jankoran90.showlyfin.data.abs.AbsPreferences
import org.json.JSONObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import timber.log.Timber

/**
 * Když ABS vrátí 401 (vypršelý token), zkus se znovu přihlásit uloženým jménem/heslem,
 * ulož nový token a požadavek zopakuj s novým Bearer. Analogie UploaderAuthInterceptoru.
 */
internal class AbsAuthInterceptor(
    private val prefs: AbsPreferences,
) : Interceptor {

    private val loginClient by lazy { OkHttpClient() }
    private val lock = Any()
    /** Poslední obnova tokenu reloginem (starý → nový, vždy tentýž účet) — souběžné 401 se starým tokenem ho použijí. */
    @Volatile private var lastRefresh: Pair<String, String>? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        // F8: cizí účet (Matyho token) — bez reloginu, jinak by se po 401 vrátila data dospělého.
        if (original.header(AbsService.NO_RELOGIN) != null) {
            return chain.proceed(original.newBuilder().removeHeader(AbsService.NO_RELOGIN).build())
        }
        // Prohlídka 19. 12. (P1): účet, pod kterým požadavek odešel — po přepnutí profilu během požadavku
        // se nesmí přihlásit nový účet a původní požadavek zopakovat pod ním (zápis pozice cizímu člověku).
        val account = prefs.accountKey()
        val response = chain.proceed(original)
        if (response.code != 401) return response

        val base = prefs.baseUrl.takeIf { it.isNotBlank() } ?: return response
        val user = prefs.username.takeIf { it.isNotBlank() } ?: return response
        // Token požadavku už není token přihlášeného účtu → požadavek sestavil jiný (předchozí) účet, nebo token
        // mezitím obnovil souběžný požadavek. Relogin by ho zopakoval pod cizím účtem → nechat 401 (revize ověření);
        // periodické zápisy pozice se zopakují samy.
        // Prázdný token (profil jen s url/jménem/heslem) odejde jako „Bearer “ a OkHttp hodnotu ořízne na „Bearer“
        // → prázdný/chybějící token = „smí se přihlásit znovu“, ne cizí účet (revize 2.0.5).
        val sentToken = original.header("Authorization")?.removePrefix("Bearer")?.trim()?.takeIf { it.isNotEmpty() }
        if (prefs.accountKey() != account) {
            Timber.w("[AbsAuth] 401 po přepnutí účtu → bez reloginu")
            return response
        }
        if (sentToken != null && sentToken != prefs.token) {
            // Výjimka: token obnovil souběžný požadavek TÉHOŽ účtu (zaznamenaná dvojice starý → nový) → zopakovat
            // s ním; jinak token patří jinému účtu → nechat 401 (revize ověření).
            val current = prefs.token
            if (lastRefresh != (sentToken to current)) {
                Timber.w("[AbsAuth] 401 s tokenem jiného účtu → bez reloginu")
                return response
            }
            response.close()
            return chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $current").build())
        }
        val pass = prefs.password.takeIf { it.isNotBlank() } ?: run {
            Timber.w("[AbsAuth] 401 a chybí uložené heslo → nelze auto-relogin")
            return response
        }

        val newToken = synchronized(lock) {
            // Souběžný požadavek téhož účtu token obnovil, zatímco tenhle čekal na zámek → použít ho, ne druhý relogin.
            if (sentToken != null && lastRefresh == (sentToken to prefs.token)) return@synchronized prefs.token
            relogin(base, user, pass)?.takeIf { prefs.accountKey() == account }?.also { fresh ->
                prefs.token = fresh
                if (sentToken != null) lastRefresh = sentToken to fresh
            }
        } ?: run {
            Timber.w("[AbsAuth] auto-relogin selhal (nebo se mezitím přepnul účet)")
            return response
        }
        Timber.i("[AbsAuth] 401 → auto-relogin OK, opakuji požadavek")

        response.close()
        val retried = chain.request().newBuilder()
            .header("Authorization", "Bearer $newToken")
            .build()
        return chain.proceed(retried)
    }

    private fun relogin(base: String, user: String, pass: String): String? = runCatching {
        val payload = JSONObject().put("username", user).put("password", pass).toString()
        val req = Request.Builder()
            .url("${base.trimEnd('/')}/login")
            .header("x-return-tokens", "true")
            .post(payload.toRequestBody(JSON))
            .build()
        loginClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body?.string() ?: return@use null
            val u = JSONObject(body).optJSONObject("user") ?: return@use null
            u.optString("token").takeIf { it.isNotBlank() }
                ?: u.optString("accessToken").takeIf { it.isNotBlank() }
        }
    }.getOrNull()

    companion object {
        private val JSON = "application/json".toMediaType()
    }
}
