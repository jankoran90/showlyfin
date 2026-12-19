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
        val sentToken = original.header("Authorization")?.removePrefix("Bearer ")
        if (prefs.accountKey() != account || (sentToken != null && sentToken != prefs.token)) {
            Timber.w("[AbsAuth] 401 s tokenem jiného účtu nebo po přepnutí → bez reloginu")
            return response
        }
        val pass = prefs.password.takeIf { it.isNotBlank() } ?: run {
            Timber.w("[AbsAuth] 401 a chybí uložené heslo → nelze auto-relogin")
            return response
        }

        val newToken = synchronized(lock) {
            relogin(base, user, pass)?.takeIf { prefs.accountKey() == account }?.also { prefs.token = it }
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
