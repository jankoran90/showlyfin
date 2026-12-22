package com.github.jankoran90.showlyfin.data.uploader.kniha

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.api.UploaderAuthInterceptor
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * FOLIANT F5 / ID1 — vlastní obraz databáze knih na serveru (`knihy.sqlite3`): knihy dostupné na fóru (čip
 * Vše dostupné) a fronta K potvrzení (nejisté párování nahrávky ke knize). null = dotaz selhal.
 */
@Singleton
class KnihyDbRepository @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(UploaderAuthInterceptor(prefs))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** Knihy s jistě spárovanou nahrávkou na fóru jako karty děl; ref = `dk-kniha:…` (otevře detail knihy). */
    suspend fun available(): List<SourceSearchResult>? = call("/api/knihy/dostupne", null)?.let { o ->
        val arr = o.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).mapNotNull { i ->
            val b = arr.optJSONObject(i) ?: return@mapNotNull null
            val druhy = b.optJSONArray("druhy")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            SourceSearchResult(
                type = "kniha",
                ref = b.str("kniha") ?: return@mapNotNull null,
                title = b.str("title") ?: return@mapNotNull null,
                subtitle = b.str("author"),
                thumbnail = b.str("cover")?.replace("http://", "https://"),
                // jen dramatizace = hra, jinak četba (druh se nikdy neodhaduje z délky)
                kat = if (druhy.isNotEmpty() && druhy.all { it == "dramatizace" }) "hry" else "cetba",
                author = b.str("author"),
                year = b.str("year"),
            )
        }
    }

    suspend fun queue(): List<KPotvrzeni>? = call("/api/parovani/fronta", null)?.let { o ->
        val arr = o.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            val c = r.optJSONArray("kandidati") ?: JSONArray()
            KPotvrzeni(
                id = r.str("id") ?: return@mapNotNull null,
                title = r.str("title").orEmpty(),
                author = r.str("author"),
                interpret = r.str("interpret"),
                kind = r.str("kind"),
                year = r.str("year"),
                candidates = (0 until c.length()).mapNotNull { j ->
                    c.optJSONObject(j)?.let { k ->
                        Kandidat(k.str("kniha") ?: return@let null, k.str("title").orEmpty(), k.str("year"),
                            k.str("cover")?.replace("http://", "https://"))
                    }
                },
            )
        }
    }

    /**
     * Fáze DK (user 21. 12. „beru 1“): popis, žánry, rok, dětské a hodnocení knihy z katalogu Databáze knih v naší db.
     * Podle ID (`dk-kniha:…`), jinak server najde knihu jistou shodou autor + název. null = selhalo nebo kniha v katalogu není.
     */
    suspend fun meta(title: String, author: String?, knihaId: String?): KnihaMeta? {
        val q = "title=" + enc(title) + "&author=" + enc(author.orEmpty()) + "&id=" + enc(knihaId.orEmpty())
        val o = call("/api/kniha/meta?$q", null) ?: return null
        val id = o.str("kniha") ?: return null
        val zanry = o.optJSONArray("zanry")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } }
        return KnihaMeta(
            knihaId = id,
            popis = o.str("popis"),
            zanry = zanry.orEmpty(),
            rok = o.str("rok"),
            detske = o.optBoolean("detske", false),
            hodnoceni = if (o.isNull("hodnoceni")) null else o.optDouble("hodnoceni").takeIf { !it.isNaN() && it > 0 },
            hodnoceniPocet = if (o.isNull("hodnoceni_pocet")) null else o.optInt("hodnoceni_pocet").takeIf { it > 0 },
            puvodniNazev = o.str("puvodni_nazev"),
            svetovaSerie = o.str("svetova_serie"),
        )
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    /** [kniha] = vybraný kandidát, null = nahrávka nepatří k žádné knize. */
    suspend fun confirm(id: String, kniha: String?): Boolean =
        call("/api/parovani/potvrdit", JSONObject().put("id", id).put("kniha", kniha ?: JSONObject.NULL)) != null

    private suspend fun call(path: String, body: JSONObject?): JSONObject? = withContext(Dispatchers.IO) {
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
                resp.body?.string()?.takeIf { it.isNotBlank() }?.let(::JSONObject)
            }
        }.onFailure { Timber.w(it, "[KNIHY-DB] %s", path) }.getOrNull()
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}

/** Nahrávka z fóra, u které server neví jistě, ke které knize patří. */
data class KPotvrzeni(
    val id: String,
    val title: String,
    val author: String?,
    val interpret: String?,
    val kind: String?,
    val year: String?,
    val candidates: List<Kandidat>,
)

data class Kandidat(val kniha: String, val title: String, val year: String?, val cover: String?)

/** Kniha v katalogu Databáze knih (naše db): hodnocení 0–5 (průměr čtenářů), počet hodnocení. */
data class KnihaMeta(
    val knihaId: String,
    val popis: String?,
    val zanry: List<String>,
    val rok: String?,
    val detske: Boolean,
    val hodnoceni: Double?,
    val hodnoceniPocet: Int?,
    /** Původní název cizí knihy a světová série z Wikidat (server N77); null = není nebo je stejný jako český. */
    val puvodniNazev: String? = null,
    val svetovaSerie: String? = null,
)
