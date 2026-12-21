package com.github.jankoran90.showlyfin.data.uploader.warforum

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.api.UploaderAuthInterceptor
import com.github.jankoran90.showlyfin.data.uploader.CARD_MEMO_TTL_MS
import com.github.jankoran90.showlyfin.data.uploader.RequestMemo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.withLock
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
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * war-forum „Mluvené slovo“ jako zdroj Slova (prototyp, user 2026-12-18 11:56: „hledání přes war-forum …
 * přehrát z linku nebo stáhnout do telefonu nebo přidat do knihovny“). Server (`/api/warforum/…`) hledá
 * na fóru, nahrávku stáhne z Webshare a rozbalí; přehrává se jako RSS feed `wf:<id>` (RssPodcastScreen).
 * null = dotaz selhal (síť, server).
 */
@Singleton
class WarforumRepository @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {

    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(UploaderAuthInterceptor(prefs))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)   // první hledání po startu serveru staví rejstřík autorů
            .build()
    }

    private fun base(): String = prefs.getString("uploader_base_url", "").orEmpty().trim().trimEnd('/')
    private fun cookie(): String = prefs.getString("uploader_session_cookie", "").orEmpty()

    /**
     * Karty 2026-12-21: karta autora a z ní otevřená karta knihy hledají totéž příjmení → jeden dotaz a výsledek
     * na [CARD_MEMO_TTL_MS] ([RequestMemo]); selhání (null) se nepamatuje.
     */
    suspend fun search(query: String): List<WfRecording>? =
        searchMemo.get("${base()}|${query.trim().lowercase()}", keep = { it != null }) {
            call("/api/warforum/search?q=${enc(query)}", null)?.let { o ->
                val arr = o.optJSONArray("items") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::parseRecording) }
            }
        }

    private val searchMemo = RequestMemo<List<WfRecording>?>(CoroutineScope(SupervisorJob() + Dispatchers.IO), CARD_MEMO_TTL_MS)

    /**
     * Jedna nahrávka podle `wf:…` (user 20. 12. „vše musí být s vazbou, jako album pod umělcem“): autor, čtenář
     * a kniha pro přehrávač. Paměť procesu na 10 min (spárování s Databází knih se může doplnit — revize 2.0.13 P2),
     * chyba se nekešuje.
     */
    suspend fun item(id: String): WfRecording? {
        itemCache[id]?.takeIf { System.currentTimeMillis() - it.first < ITEM_TTL_MS }?.let { return it.second }
        return call("/api/warforum/item?id=${enc(id)}", null)?.let(::parseRecording)
            ?.also { itemCache[id] = System.currentTimeMillis() to it }
    }

    private val itemCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, WfRecording>>()
    private companion object {
        const val ITEM_TTL_MS = 10 * 60_000L
        const val KEY_SERVER_OFFSET = "slovo_server_clock_offset_ms"
    }

    /**
     * P209 / N62: novinky uložených autorů a čtenářů — díla Procházet a nahrávky z fóra, které server poprvé viděl
     * po [people] `cid → since` (ms, kdy user naposled otevřel kartu). null = dotaz selhal.
     */
    suspend fun peopleNews(people: Map<String, Long>): List<PersonNews>? {
        val arr = JSONArray()
        people.forEach { (cid, since) -> arr.put(JSONObject().put("cid", cid).put("since", since)) }
        return call("/api/prochazet/novinky", JSONObject().put("people", arr))?.let { o ->
            noteServerNow(o.optLong("now"))
            val items = o.optJSONArray("items") ?: JSONArray()
            (0 until items.length()).mapNotNull { i ->
                val it = items.optJSONObject(i) ?: return@mapNotNull null
                val work = it.optJSONObject("work")?.let { w ->
                    runCatching { gson.fromJson(w.toString(), SourceSearchResult::class.java) }.getOrNull()
                        ?.let { r -> r.copy(thumbnail = r.thumbnail?.replace("http://", "https://")) }
                }
                val forum = it.optJSONObject("forum")?.let(::parseRecording)
                if (work == null && forum == null) return@mapNotNull null
                PersonNews(
                    cid = it.str("cid") ?: return@mapNotNull null,
                    name = it.str("name").orEmpty(),
                    at = it.optLong("at"),
                    work = work,
                    forum = forum,
                )
            }
        }
    }

    private val gson by lazy { com.google.gson.Gson() }

    /**
     * Posun hodin serveru proti telefonu; „viděno“ i LWW razítka uložených lidí jsou v čase serveru (revize P209).
     * Pamatuje se mezi starty (revize kolo 5 P1: po studeném startu byl 0 = hodiny telefonu), v běhu ho upřesní
     * každá odpověď novinek nebo [ensureServerClock].
     */
    @Volatile private var serverOffsetMs = prefs.getLong(KEY_SERVER_OFFSET, 0L)
    /** Čas serveru z posledního dotazu + monotónní hodiny od té chvíle (změna hodin telefonu ho nerozhodí — kolo 6). */
    /** Dvojice (čas serveru, elapsedRealtime) jako jedna hodnota — čtení nikdy nesmíchá starou a novou (kolo 7 P2). */
    private class Anchor(val serverMs: Long, val elapsedMs: Long)
    @Volatile private var anchor: Anchor? = null
    @Volatile private var lastClockTry = 0L
    private val clockMutex = kotlinx.coroutines.sync.Mutex()
    fun serverNowMs(): Long =
        anchor?.let { it.serverMs + (android.os.SystemClock.elapsedRealtime() - it.elapsedMs) }
            ?: (System.currentTimeMillis() + serverOffsetMs)

    private fun noteServerNow(now: Long) {
        if (now <= 0) return
        anchor = Anchor(now, android.os.SystemClock.elapsedRealtime())
        serverOffsetMs = now - System.currentTimeMillis()
        prefs.edit().putLong(KEY_SERVER_OFFSET, serverOffsetMs).apply()
    }

    /**
     * Před razítkem pro synchronizaci: v tomhle běhu ještě posun nepřišel → jeden krátký dotaz na čas serveru
     * (nejvýš jednou za minutu, do 5 s). Souběžní volající počkají na probíhající dotaz (kolo 7 P2). Bez sítě
     * zůstane posun z minulého běhu.
     */
    suspend fun ensureServerClock() {
        if (anchor != null) return
        clockMutex.withLock {
            if (anchor != null || System.currentTimeMillis() - lastClockTry < 60_000L) return
            lastClockTry = System.currentTimeMillis()
            call("/api/prochazet/novinky", JSONObject().put("people", JSONArray()), clockClient)
                ?.let { noteServerNow(it.optLong("now")) }
        }
    }

    /** Stav přípravy nahrávky na serveru; [start] = rozjet stažení a rozbalení, pokud ještě neběží. */
    suspend fun status(id: String, start: Boolean): WfStatus? =
        call("/api/warforum/status?id=${enc(id)}&start=${if (start) 1 else 0}", null)?.let { o ->
            val lib = o.optJSONObject("library")
            WfStatus(
                state = o.optString("state"),
                progress = o.optInt("progress"),
                error = o.str("error"),
                tracks = o.optInt("tracks"),
                libraryState = lib?.str("state"),
                libraryError = lib?.str("error"),
                libraryItemId = lib?.str("item_id"),
            )
        }

    /** Přidat do knihovny ABS (server na pozadí stáhne, rozbalí a uloží; stav v [status]). */
    suspend fun addToLibrary(id: String, libraryId: String, addedBy: String?): Boolean {
        val body = JSONObject().put("id", id).put("library_id", libraryId).apply { addedBy?.let { put("added_by", it) } }
        return call("/api/warforum/library", body) != null
    }

    /** Dotaz na čas serveru: celé volání nejvýš 5 s (withTimeout blokující execute() nepřeruší — revize kolo 6). */
    private val clockClient by lazy { client.newBuilder().callTimeout(5, TimeUnit.SECONDS).build() }

    private suspend fun call(path: String, body: JSONObject?, http: OkHttpClient = client): JSONObject? = withContext(Dispatchers.IO) {
        val base = base()
        if (base.isBlank()) return@withContext null
        runCatching {
            val req = Request.Builder().url(base + path)
                .apply { if (cookie().isNotBlank()) header("Cookie", "session=${cookie()}") }
                .apply { body?.let { post(it.toString().toRequestBody("application/json".toMediaType())) } }
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                resp.body?.string()?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
            }
        }.onFailure { Timber.w(it, "[WARFORUM] dotaz %s selhal", path) }.getOrNull()
    }

    private fun parseRecording(o: JSONObject): WfRecording? {
        val id = o.str("id") ?: return null
        return WfRecording(
            id = id,
            title = o.str("title") ?: return null,
            author = o.str("author"),
            year = o.str("year"),
            interpret = o.str("interpret"),
            duration = o.str("duration"),
            format = o.str("format"),
            genre = o.str("genre"),
            kind = o.str("kind") ?: "audiokniha",
            cover = o.str("cover"),
            description = o.str("description"),
            kniha = o.str("kniha"),
            autorId = o.str("autor_id"),
            bookTitle = o.str("kniha_nazev"),
            bookCover = o.str("kniha_obal")?.replace("http://", "https://"),
        )
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

/** Nahrávka z fóra; [id] = `wf:<téma>.<příspěvek>.<pořadí>` = zároveň adresa RSS feedu ve Slově. */
data class WfRecording(
    val id: String,
    val title: String,
    val author: String?,
    val year: String?,
    val interpret: String?,
    val duration: String?,
    val format: String?,
    val genre: String?,
    /** „audiokniha“ | „dramatizace“ (odhad z popisu příspěvku). */
    val kind: String,
    val cover: String?,
    val description: String?,
    /** FOLIANT F5: stálé ID knihy `dk-kniha:…` (jen jisté párování na serveru), autora `dk-autor:…`. */
    val kniha: String? = null,
    val autorId: String? = null,
    /** Název a obal knihy z Databáze knih (hezčí než náhled z příspěvku). */
    val bookTitle: String? = null,
    val bookCover: String? = null,
)

/** [state]: nic | stahuji | rozbaluji | hotovo | chyba; [libraryState]: ceka | ukladam | hotovo | chyba. */
data class WfStatus(
    val state: String,
    val progress: Int,
    val error: String?,
    val tracks: Int,
    val libraryState: String?,
    val libraryError: String?,
    /** Položka v ABS po uložení (FOLIANT ZD3: převzetí pozice). */
    val libraryItemId: String? = null,
)

/** Novinka uloženého autora / čtenáře ([cid]): dílo z Procházet ([work]) nebo nahrávka z fóra ([forum]). */
data class PersonNews(
    val cid: String,
    val name: String,
    /** Kdy ji server poprvé viděl (ms). */
    val at: Long,
    val work: SourceSearchResult? = null,
    val forum: WfRecording? = null,
) {
    val key: String get() = cid + "|" + (work?.ref ?: forum?.id)
}
