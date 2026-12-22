package com.github.jankoran90.showlyfin.data.uploader

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.api.UploaderAuthInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/** Kapitola dlouhého videa z YouTube (sekundy od začátku videa). */
data class YtKapitola(val title: String, val startSec: Double, val endSec: Double)

/**
 * N11 (dozor 22. 12.): kapitoly audioknihy z YouTube podle časových značek v popisu videa (server
 * `/api/yt/kapitoly`, ten značky kontroluje — radši žádné než špatné). null = dotaz selhal, prázdno = nejsou.
 */
@Singleton
class YtKapitolyRepository @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(UploaderAuthInterceptor(prefs))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<YtKapitola>>()

    suspend fun kapitoly(videoId: String): List<YtKapitola>? {
        cache[videoId]?.let { return it }
        return withContext(Dispatchers.IO) {
            val base = prefs.getString("uploader_base_url", "").orEmpty().trim().trimEnd('/')
            if (base.isBlank()) return@withContext null
            runCatching {
                val cookie = prefs.getString("uploader_session_cookie", "").orEmpty()
                val req = Request.Builder()
                    .url(base + "/api/yt/kapitoly?video_id=" + java.net.URLEncoder.encode(videoId, "UTF-8"))
                    .apply { if (cookie.isNotBlank()) header("Cookie", "session=$cookie") }
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("kapitoly") ?: return@runCatching null
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        YtKapitola(o.optString("title"), o.optDouble("start", -1.0), o.optDouble("end", -1.0))
                            .takeIf { it.startSec >= 0 && it.endSec > it.startSec }
                    }
                }
            }.onFailure { Timber.w(it, "[YT-KAPITOLY] %s", videoId) }.getOrNull()?.also { cache[videoId] = it }
        }
    }
}
