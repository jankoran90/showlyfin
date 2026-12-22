package com.github.jankoran90.showlyfin.data.uploader

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.api.UploaderAuthInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/** Díl uloženého díla: klíč epizody v appce (`yt:…` / `rss:…`) a délka staženého souboru v sekundách. */
data class ZdrojDil(val key: String, val durationSec: Double)

/**
 * Stav přidání díla do knihovny ABS. [state] null = server o díle neví (nic neběží ani není hotové),
 * jinak „ceka“ / „stahuju“ / „ukladam“ / „hotovo“ / „chyba“.
 */
data class ZdrojStav(
    val state: String?,
    val itemId: String? = null,
    val error: String? = null,
    val parts: List<ZdrojDil> = emptyList(),
    /** Název knihy v knihovně (pro stažení do telefonu). */
    val title: String? = null,
)

/**
 * N85 (user 18. 12. 14:14 „ať to funguje vždy, nejen z fóra“): audiokniha z YouTube (`ytkniha:`) nebo dílo Rozhlasu
 * (`cro:`) do knihovny ABS — server `/api/zdroj/knihovna` díly sám stáhne a uloží. null = dotaz selhal (bez signálu).
 */
@Singleton
class ZdrojKnihovnaRepository @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(UploaderAuthInterceptor(prefs))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun add(ref: String, libraryId: String, addedBy: String?): ZdrojStav? {
        val body = JSONObject().put("ref", ref).put("library_id", libraryId).apply { addedBy?.let { put("added_by", it) } }
        return call("/api/zdroj/knihovna", body)
    }

    suspend fun status(ref: String, libraryId: String): ZdrojStav? =
        call("/api/zdroj/knihovna?ref=${enc(ref)}&library_id=${enc(libraryId)}", null)

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private suspend fun call(path: String, body: JSONObject?): ZdrojStav? = withContext(Dispatchers.IO) {
        val base = prefs.getString("uploader_base_url", "").orEmpty().trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        runCatching {
            val cookie = prefs.getString("uploader_session_cookie", "").orEmpty()
            val req = Request.Builder().url(base + path)
                .apply { if (cookie.isNotBlank()) header("Cookie", "session=$cookie") }
                .apply { body?.let { post(it.toString().toRequestBody("application/json".toMediaType())) } }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                parse(JSONObject(resp.body?.string().orEmpty()))
            }
        }.onFailure { Timber.w(it, "[ZDROJ-KNIHOVNA] %s", path) }.getOrNull()
    }

    private fun parse(o: JSONObject): ZdrojStav {
        val arr = o.optJSONArray("parts")
        val parts = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val p = arr?.optJSONObject(i) ?: return@mapNotNull null
            ZdrojDil(p.optString("key"), p.optDouble("duration", 0.0)).takeIf { it.key.isNotBlank() }
        }
        fun str(k: String) = o.optString(k).takeIf { o.has(k) && !o.isNull(k) && it.isNotBlank() }
        return ZdrojStav(state = str("state"), itemId = str("item_id"), error = str("error"), parts = parts, title = str("title"))
    }
}
