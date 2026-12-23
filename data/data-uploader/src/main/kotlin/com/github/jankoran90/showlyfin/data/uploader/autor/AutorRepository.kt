package com.github.jankoran90.showlyfin.data.uploader.autor

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.api.UploaderAuthInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * FOLIANT F4 / AU1 — stránka autora: foto, roky, životopis a bibliografie z Databáze knih (`/api/autor`).
 * null = dotaz selhal (síť, server); [AutorInfo.found] = false = Databáze knih autora nezná.
 */
@Singleton
class AutorRepository @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(UploaderAuthInterceptor(prefs))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)   // první dotaz na autora čte 3–7 stránek Databáze knih
            .build()
    }
    private val cache = ConcurrentHashMap<String, AutorInfo>()

    suspend fun author(name: String): AutorInfo? {
        val key = name.trim().lowercase()
        if (key.isEmpty()) return null
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            val base = prefs.getString("uploader_base_url", "").orEmpty().trim().trimEnd('/')
            if (base.isBlank()) return@withContext null
            runCatching {
                val cookie = prefs.getString("uploader_session_cookie", "").orEmpty()
                val req = Request.Builder().url("$base/api/autor?name=${URLEncoder.encode(name.trim(), "UTF-8")}")
                    .apply { if (cookie.isNotBlank()) header("Cookie", "session=$cookie") }
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    resp.body?.string()?.takeIf { it.isNotBlank() }?.let { parse(JSONObject(it), name) }
                }
            }.onFailure { Timber.w(it, "[AUTOR] %s selhalo", name) }.getOrNull()
        }?.also { cache[key] = it }
    }

    private fun parse(o: JSONObject, fallbackName: String): AutorInfo {
        val arr = o.optJSONArray("books")
        val books = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            arr?.optJSONObject(i)?.let { b ->
                val title = b.str("title") ?: return@let null
                AutorBook(title = title, year = b.str("year")?.toIntOrNull(), cover = b.str("cover")?.replace("http://", "https://"),
                    id = b.str("dk")?.let { "dk-kniha:$it" })
            }
        }
        return AutorInfo(
            found = o.optBoolean("found"),
            name = o.str("name") ?: fallbackName,
            photo = o.str("photo")?.replace("http://", "https://"),
            nation = o.str("nation"),
            years = o.str("years"),
            bio = o.str("bio"),
            books = books,
            id = o.str("id"),
            recordings = o.optJSONObject("nahravky")?.let { n ->
                n.keys().asSequence().associateWith { k ->
                    n.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } }.orEmpty()
                }
            }.orEmpty(),
            playableCount = if (o.has("k_poslechu") && !o.isNull("k_poslechu")) o.optInt("k_poslechu") else null,
        )
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}

data class AutorInfo(
    val found: Boolean,
    val name: String,
    val photo: String?,
    val nation: String?,
    /** „1902 - 1968“ nebo jen rok narození. */
    val years: String?,
    val bio: String?,
    val books: List<AutorBook>,
    /** `dk-autor:…`; null = Databáze knih autora nezná. */
    val id: String? = null,
    /** FOLIANT F5: ID knihy → ID nahrávek z fóra, které k ní server jistě spároval. */
    val recordings: Map<String, List<String>> = emptyMap(),
    /** Katalog #25 OP6: „N knih k poslechu“ ze serveru — týž výpočet jako autor v Hledat; null = starší server. */
    val playableCount: Int? = null,
)

/** Kniha z bibliografie; [year] = rok prvního vydání originálu. */
data class AutorBook(val title: String, val year: Int?, val cover: String?, val id: String? = null)
