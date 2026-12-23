package com.github.jankoran90.showlyfin.data.uploader.hledat

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.api.UploaderAuthInterceptor
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * FOLIANT F7 Hledat všude (katalog HL1, user 2026-12-18 17:14 „aby vyběhl autor … karta autora“): server
 * `/api/hledat?q=` vrátí nejlepší shodu a skupiny Autoři (Databáze knih + autoři děl z Procházet, přechýlení
 * a bez diakritiky), Knihy k poslechu (obraz Databáze knih), Čtou a hrají. null = dotaz selhal.
 */
@Singleton
class HledatRepository @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(UploaderAuthInterceptor(prefs))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun search(query: String): HledatResult? = withContext(Dispatchers.IO) {
        val base = prefs.getString("uploader_base_url", "").orEmpty().trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val cookie = prefs.getString("uploader_session_cookie", "").orEmpty()
        runCatching {
            val req = Request.Builder().url("$base/api/hledat?q=" + URLEncoder.encode(query, "UTF-8"))
                .apply { if (cookie.isNotBlank()) header("Cookie", "session=$cookie") }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                resp.body?.string()?.takeIf { it.isNotBlank() }?.let { parse(JSONObject(it)) }
            }
        }.onFailure { Timber.w(it, "[HLEDAT] /api/hledat selhalo") }.getOrNull()
    }

    private fun parse(o: JSONObject): HledatResult = HledatResult(
        top = o.optJSONObject("top")?.let(::parseTop),
        autori = o.optJSONArray("autori").objects().mapNotNull(::parseAutor),
        knihy = o.optJSONArray("knihy").objects().mapNotNull(::parseKniha),
        lide = o.optJSONArray("interpreti").objects().mapNotNull { p ->
            p.str("jmeno")?.let { HledatClovek(it, p.optInt("pocet")) }
        },
    )

    private fun parseTop(o: JSONObject): HledatTop? = when (o.str("typ")) {
        "autor" -> parseAutor(o)?.let { HledatTop.Autor(it) }
        "kniha" -> parseKniha(o)?.let { HledatTop.Kniha(it) }
        "interpret" -> o.str("jmeno")?.let { HledatTop.Clovek(HledatClovek(it, o.optInt("pocet"))) }
        "serie" -> {
            val id = o.str("id")
            val nazev = o.str("nazev")
            if (id != null && nazev != null) HledatTop.Serie(id, nazev, o.str("autor"), o.optInt("dilu")) else null
        }
        else -> null
    }

    private fun parseAutor(o: JSONObject): HledatAutor? = o.str("jmeno")?.let {
        HledatAutor(
            it, o.str("autor_id"), o.str("foto")?.https(), o.str("roky"), o.optInt("pocet"), o.optInt("del"),
            kPoslechu = if (o.has("k_poslechu") && !o.isNull("k_poslechu")) o.optInt("k_poslechu") else null,
        )
    }

    private fun parseKniha(o: JSONObject): SourceSearchResult? {
        val ref = o.str("ref") ?: return null
        val title = o.str("title") ?: return null
        return SourceSearchResult(
            type = o.str("type") ?: "rss", ref = ref, title = title, subtitle = o.str("subtitle"),
            thumbnail = o.str("thumbnail")?.https(), author = o.str("autor"), year = o.str("rok"),
            episodeCount = o.optInt("pocet").takeIf { it > 0 },
        )
    }

    private fun String.https() = replace("http://", "https://")

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}

data class HledatResult(
    val top: HledatTop?,
    val autori: List<HledatAutor>,
    /** Knihy k poslechu (ref `dk-kniha:` → detail knihy), episodeCount = počet nahrávek. */
    val knihy: List<SourceSearchResult>,
    val lide: List<HledatClovek>,
)

/**
 * Autor; [pocet] = knih k poslechu (Databáze knih), [del] = děl v Procházet (rozhlas, Panáček).
 * [kPoslechu] = katalog #25 OP6: jedno číslo „knih k poslechu“ stejné jako stránka autora (server ho počítá jednou);
 * null = starší server (pak [pocet] a [del]).
 */
data class HledatAutor(
    val jmeno: String,
    val autorId: String?,
    val foto: String?,
    val roky: String?,
    val pocet: Int,
    val del: Int,
    val kPoslechu: Int? = null,
) {
    val celkem: Int get() = pocet + del
}

/** Herec nebo čtenář s počtem děl. */
data class HledatClovek(val jmeno: String, val pocet: Int)

sealed interface HledatTop {
    data class Autor(val autor: HledatAutor) : HledatTop
    data class Kniha(val kniha: SourceSearchResult) : HledatTop
    data class Clovek(val clovek: HledatClovek) : HledatTop
    data class Serie(val id: String, val nazev: String, val autor: String?, val dilu: Int) : HledatTop
}
