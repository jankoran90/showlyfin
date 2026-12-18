package com.github.jankoran90.showlyfin.data.uploader.serie

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.api.UploaderAuthInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Série a kolekce Slova (server `/api/serie…`, `/api/kolekce`; user 2026-12-18 15:04–15:06): série z databáze
 * (Wikidata) s userovou úpravou, která má přednost; kolekce čistě userovy (Oddech, Medvídek Pú…), rodinné.
 * null = dotaz selhal (síť, server).
 */
@Singleton
class SerieRepository @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(UploaderAuthInterceptor(prefs))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)   // první dotaz na sérii jde na Wikidata
            .build()
    }

    private val _kolekce = MutableStateFlow<List<Kolekce>?>(null)
    /** Poslední načtené kolekce (null = ještě nenačteno) — detail knihy i obrazovka kolekcí z nich čtou naráz. */
    val kolekce: StateFlow<List<Kolekce>?> = _kolekce.asStateFlow()

    private val _changes = MutableStateFlow(0)
    /** Stoupne po každé úpravě série (uložení, nová, vrácení) → otevřené detaily se znovu načtou. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private fun <T : Any> T?.changed(): T? = this?.also { _changes.value++ }

    /** Série, ve které kniha je, a pořadí dílu; [hint] = název série z knihovny („Harry Potter #2“). */
    suspend fun forBook(title: String, author: String?, hint: String?): SerieHit? =
        call("GET", "/api/serie/ke-knize?title=${enc(title)}&author=${enc(author.orEmpty())}&hint=${enc(hint.orEmpty())}")
            ?.let { o -> SerieHit(o.optJSONObject("serie")?.let(::parseSerie), o.optInt("n").takeIf { it > 0 }) }

    suspend fun search(query: String): List<Serie>? =
        call("GET", "/api/serie/hledat?q=${enc(query)}")?.let { o -> o.optJSONArray("items").objects().mapNotNull(::parseSerie) }

    suspend fun detail(id: String): Serie? = call("GET", "/api/serie?id=${enc(id)}")?.let(::parseSerie)

    /** Userova úprava: celý seznam dílů v pořadí (má přednost před databází). */
    suspend fun saveEdit(id: String, nazev: String?, dily: List<SerieDil>): Serie? =
        call("PUT", "/api/serie", JSONObject().put("id", id).put("nazev", nazev).put("dily", dily.toJson()))?.let(::parseSerie).changed()

    suspend fun create(nazev: String, autor: String?, dily: List<SerieDil>): Serie? =
        call("POST", "/api/serie", JSONObject().put("nazev", nazev).put("autor", autor).put("dily", dily.toJson()))?.let(::parseSerie).changed()

    /** Série z databáze → bez úpravy (vrátí ji); userova série → smazaná (vrátí [Serie] = null v [ResetResult]). */
    suspend fun reset(id: String): ResetResult? =
        call("DELETE", "/api/serie?id=${enc(id)}")?.let { o -> ResetResult(o.optJSONObject("serie")?.let(::parseSerie)) }.changed()

    // ── kolekce ─────────────────────────────────────────────────────────────
    suspend fun loadKolekce(): List<Kolekce>? =
        call("GET", "/api/kolekce")?.let { o -> o.optJSONArray("items").objects().mapNotNull(::parseKolekce) }
            ?.also { _kolekce.value = it }

    suspend fun createKolekce(nazev: String, prvni: KolekceKniha?): Kolekce? =
        call("POST", "/api/kolekce", JSONObject().put("nazev", nazev)
            .put("knihy", JSONArray().apply { prvni?.let { put(it.toJson()) } }))?.let(::parseKolekce)?.also(::replace)

    suspend fun setMember(id: String, kniha: KolekceKniha, member: Boolean): Kolekce? =
        call("PUT", "/api/kolekce", JSONObject().put("id", id).put("kniha", kniha.toJson()).put("member", member))
            ?.let(::parseKolekce)?.also(::replace)

    suspend fun saveKolekce(id: String, nazev: String?, knihy: List<KolekceKniha>?): Kolekce? =
        call("PUT", "/api/kolekce", JSONObject().put("id", id).put("nazev", nazev)
            .apply { knihy?.let { put("knihy", JSONArray().apply { it.forEach { k -> put(k.toJson()) } }) } })
            ?.let(::parseKolekce)?.also(::replace)

    suspend fun deleteKolekce(id: String): Boolean =
        (call("DELETE", "/api/kolekce?id=${enc(id)}")?.optBoolean("ok") == true).also { ok ->
            if (ok) _kolekce.value = _kolekce.value?.filterNot { it.id == id }
        }

    private fun replace(k: Kolekce) {
        val cur = _kolekce.value ?: return
        _kolekce.value = if (cur.any { it.id == k.id }) cur.map { if (it.id == k.id) k else it } else cur + k
    }

    private suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject? = withContext(Dispatchers.IO) {
        val base = prefs.getString("uploader_base_url", "").orEmpty().trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val cookie = prefs.getString("uploader_session_cookie", "").orEmpty()
        runCatching {
            val rb = body?.toString()?.toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url(base + path)
                .apply { if (cookie.isNotBlank()) header("Cookie", "session=$cookie") }
                .method(method, rb)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                resp.body?.string()?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
            }
        }.onFailure { Timber.w(it, "[SERIE] %s %s selhalo", method, path) }.getOrNull()
    }

    private fun parseSerie(o: JSONObject): Serie? {
        val id = o.str("id") ?: return null
        val dily = o.optJSONArray("dily").objects().mapNotNull { d ->
            SerieDil(
                n = d.optInt("n"),
                nazev = d.str("nazev") ?: return@mapNotNull null,
                autor = d.str("autor"),
                forum = d.optInt("forum"),
                youtube = d.optBoolean("youtube"),
                obal = d.str("obal")?.replace("http://", "https://"),
            )
        }
        return Serie(
            id = id,
            nazev = o.str("nazev") ?: return null,
            autor = o.str("autor"),
            userSerie = o.str("zdroj") == "user",
            upraveno = o.optBoolean("upraveno"),
            pocet = o.optInt("pocet", dily.size),
            dily = dily,
            obal = o.str("obal")?.replace("http://", "https://"),
        )
    }

    private fun parseKolekce(o: JSONObject): Kolekce? = Kolekce(
        id = o.str("id") ?: return null,
        nazev = o.str("nazev") ?: "Kolekce",
        knihy = o.optJSONArray("knihy").objects().mapNotNull { k ->
            KolekceKniha(
                nazev = k.str("nazev") ?: return@mapNotNull null,
                autor = k.str("autor"),
                obal = k.str("obal"),
                knihaId = k.str("kniha_id"),
                bookId = k.str("book_id"),
            )
        },
    )

    private fun List<SerieDil>.toJson() = JSONArray().apply {
        forEach { put(JSONObject().put("nazev", it.nazev).put("autor", it.autor)) }
    }

    private fun KolekceKniha.toJson() = JSONObject().put("nazev", nazev).put("autor", autor).put("obal", obal)
        .put("kniha_id", knihaId).put("book_id", bookId)

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

data class SerieHit(val serie: Serie?, val n: Int?)

data class ResetResult(val serie: Serie?)

data class Serie(
    val id: String,
    val nazev: String,
    val autor: String?,
    /** Založená userem (jinak z databáze). */
    val userSerie: Boolean,
    /** User sérii z databáze upravil (jeho podoba má přednost). */
    val upraveno: Boolean,
    val pocet: Int,
    val dily: List<SerieDil>,
    /** Obal série (prvního dílu, který obal má) — server ho posílá i v seznamu bez dílů (`/api/serie/hledat`). */
    val obal: String? = null,
)

/** Díl série; [forum] = kolik nahrávek je na fóru, [youtube] = je složený na YouTube (jen z hotové cache serveru). */
data class SerieDil(
    val n: Int,
    val nazev: String,
    val autor: String?,
    val forum: Int = 0,
    val youtube: Boolean = false,
    val obal: String? = null,
)

data class Kolekce(val id: String, val nazev: String, val knihy: List<KolekceKniha>)

data class KolekceKniha(
    val nazev: String,
    val autor: String?,
    val obal: String? = null,
    val knihaId: String? = null,
    /** Kniha z knihovny (ABS id). */
    val bookId: String? = null,
)
