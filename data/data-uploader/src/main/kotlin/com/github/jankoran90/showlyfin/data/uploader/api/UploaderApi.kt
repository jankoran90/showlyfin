package com.github.jankoran90.showlyfin.data.uploader.api

import com.github.jankoran90.showlyfin.data.uploader.UploaderRemoteDataSource
import com.github.jankoran90.showlyfin.data.uploader.model.*
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import timber.log.Timber
import java.net.URLEncoder

internal class UploaderApi(
    private val service: UploaderService,
    // AMFITEÁTR F2: kopie AI překladů v zařízení (dvojí uložení se serverem, offline záloha).
    private val aiSubtitles: com.github.jankoran90.showlyfin.data.uploader.subtitle.AiSubtitleLocalStore? = null,
) : UploaderRemoteDataSource {

    override suspend fun getStreams(baseUrl: String, sessionCookie: String, mediaType: String, imdbId: String, season: Int?, episode: Int?, strict: Boolean?, link: String?, wideLastResort: Boolean?): List<UploaderStream> {
        val base = baseUrl.trimEnd('/')
        var url = "$base/api/stremio/streams/$mediaType/$imdbId"
        val params = buildList {
            if (season != null && episode != null) { add("season=$season"); add("episode=$episode") }
            if (strict != null) add("strict=$strict")
            if (!link.isNullOrBlank()) add("link=$link")
            if (wideLastResort != null) add("wideLastResort=$wideLastResort")
        }
        if (params.isNotEmpty()) url += "?" + params.joinToString("&")
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getStreams(url, cookie).streams
    }

    private fun UploaderResolveContext?.toQuality(): UploaderResolveQuality? =
        this?.let { if (it.resolution == null && it.sizeGB == null) null else UploaderResolveQuality(it.resolution, it.sizeGB) }

    // Plan WINNOW (item 1): HTTP 451 z backendu = DMCA → přehoď na doménovou výjimku, ať feature
    // vrstva pozná „blokováno" bez závislosti na retrofitu.
    private suspend fun <T> mapBlocked(block: suspend () -> T): T = try {
        block()
    } catch (e: HttpException) {
        if (e.code() == 451) throw StreamBlockedException() else throw e
    }

    override suspend fun getProbedStreams(baseUrl: String, sessionCookie: String, mediaType: String, imdbId: String, season: Int?, episode: Int?): List<UploaderStream> {
        val base = baseUrl.trimEnd('/')
        var url = "$base/api/stremio/streams_probe/$mediaType/$imdbId"
        if (season != null && episode != null) url += "?season=$season&episode=$episode"
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getStreams(url, cookie).streams
    }

    override suspend fun resolveStream(baseUrl: String, sessionCookie: String, infoHash: String, fileIdx: Int, ctx: UploaderResolveContext?): String {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = mapBlocked { service.resolveStream("$base/api/stremio/resolve", cookie, UploaderResolveRequest(
            infoHash = infoHash, fileIdx = fileIdx,
            imdb = ctx?.imdb, mediaType = ctx?.mediaType, season = ctx?.season, episode = ctx?.episode, quality = ctx.toQuality(),
        )) }
        return resp.url ?: throw IllegalStateException(resp.error ?: "RD resolve nevrátil URL")
    }

    override suspend fun resolveCometStream(baseUrl: String, sessionCookie: String, cometPath: String, ctx: UploaderResolveContext?): String {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = mapBlocked { service.resolveStream("$base/api/stremio/resolve", cookie, UploaderResolveRequest(
            cometPath = cometPath,
            imdb = ctx?.imdb, mediaType = ctx?.mediaType, season = ctx?.season, episode = ctx?.episode, quality = ctx.toQuality(),
        )) }
        return resp.url ?: throw IllegalStateException(resp.error ?: "RD resolve nevrátil URL")
    }

    override suspend fun rdAdd(baseUrl: String, sessionCookie: String, infoHash: String?, fileIdx: Int, cometPath: String?): UploaderRdAddResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return mapBlocked { service.rdAdd("$base/api/stremio/rd/add", cookie, UploaderRdAddRequest(infoHash = infoHash, fileIdx = fileIdx, cometPath = cometPath)) }
    }

    override suspend fun rdCleanup(baseUrl: String, sessionCookie: String, keepHash: String?, hashes: List<String>): Int {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.rdCleanup("$base/api/stremio/rd/cleanup", cookie, UploaderRdCleanupRequest(keep = keepHash, hashes = hashes)).deleted
    }

    override suspend fun rdList(baseUrl: String, sessionCookie: String, force: Boolean): List<UploaderRdSavedItem> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.rdList("$base/api/stremio/rd/list?force=$force", cookie).items
    }

    override suspend fun rdDelete(baseUrl: String, sessionCookie: String, hashes: List<String>): Int {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.rdDelete("$base/api/stremio/rd/delete", cookie, UploaderRdDeleteRequest(hashes = hashes)).deleted
    }

    override suspend fun rdPurgeOrphans(baseUrl: String, sessionCookie: String): Int {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.rdPurgeOrphans("$base/api/stremio/rd/purge-orphans", cookie).deleted
    }

    override suspend fun rdProgress(baseUrl: String, sessionCookie: String, torrentId: String, fileIdx: Int): UploaderRdProgressResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.rdProgress("$base/api/stremio/rd/progress/$torrentId?fileIdx=$fileIdx", cookie)
    }

    override suspend fun rdCached(baseUrl: String, sessionCookie: String, infoHash: String): Boolean {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val h = infoHash.trim().lowercase()
        if (h.isBlank()) return true  // bez hashe nelze rozhodnout → fail-safe „cached" (nesesazuj naslepo)
        // FAIL-SAFE: chyba sítě/backendu → vrať true (STÁLE cached). Falešné sesazení dobrého zdroje
        // (zbytečný re-download + lživá badge) je horší než minutí evikce (to pokryje RELAY při přehrávání).
        return runCatching { service.rdCached("$base/api/stremio/rd/cached?hash=$h", cookie).cached }
            .getOrDefault(true)
    }

    override suspend fun rdSearch(baseUrl: String, sessionCookie: String, title: String, year: Int?): List<UploaderStream> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = buildString {
            append("?title=${java.net.URLEncoder.encode(title, "UTF-8")}")
            if (year != null) append("&year=$year")
        }
        return service.rdSearch("$base/api/stremio/rd/search$q", cookie).streams
    }

    override suspend fun getCsfdPlot(baseUrl: String, sessionCookie: String, csfdId: Long): CsfdPlotResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getCsfdPlot("$base/api/csfd/plot?csfd_id=$csfdId", cookie)
    }

    override suspend fun getShareText(
        baseUrl: String, sessionCookie: String, isShow: Boolean, imdbId: String,
        title: String, year: Int, warm: Boolean,
    ): ShareTextResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val kind = if (isShow) "show" else "movie"
        val q = buildString {
            append("?title=").append(java.net.URLEncoder.encode(title, "UTF-8"))
            if (year > 0) append("&year=").append(year)
            if (warm) append("&warm=1")
        }
        return service.getShareText("$base/api/sharetext/$kind/$imdbId$q", cookie)
    }

    // SEJF (FLM-03): vlastní filmotéka na dellhome — ruční ukládání, LAN přehrání, veřejní sdílení.
    override suspend fun sejfArchive(baseUrl: String, sessionCookie: String, request: SejfArchiveRequest): SejfArchiveResponse {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.sejfArchive("${baseUrl.trimEnd('/')}/api/sejf/archive", cookie, request)
    }

    override suspend fun sejfStatus(baseUrl: String, sessionCookie: String, jobId: String): SejfJobResponse {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.sejfStatus("${baseUrl.trimEnd('/')}/api/sejf/status?id=$jobId", cookie)
    }

    override suspend fun sejfStream(baseUrl: String, sessionCookie: String, title: String, year: Int,
                                   imdb: String, tmdb: String): SejfStreamResponse {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = "?title=" + java.net.URLEncoder.encode(title, "UTF-8") +
            (if (year > 0) "&year=$year" else "") +
            (if (imdb.isNotBlank()) "&imdb=" + java.net.URLEncoder.encode(imdb, "UTF-8") else "") +
            (if (tmdb.isNotBlank()) "&tmdb=" + java.net.URLEncoder.encode(tmdb, "UTF-8") else "")
        return service.sejfStream("${baseUrl.trimEnd('/')}/api/sejf/stream$q", cookie)
    }

    override suspend fun sejfShareLink(baseUrl: String, sessionCookie: String, title: String, year: Int): SejfStreamResponse {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = "?title=" + java.net.URLEncoder.encode(title, "UTF-8") + if (year > 0) "&year=$year" else ""
        return service.sejfShareLink("${baseUrl.trimEnd('/')}/api/sejf/share-link$q", cookie)
    }

    override suspend fun sejfActive(baseUrl: String, sessionCookie: String, title: String, year: Int): SejfJobResponse {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = "?title=" + java.net.URLEncoder.encode(title, "UTF-8") + if (year > 0) "&year=$year" else ""
        return service.sejfActive("${baseUrl.trimEnd('/')}/api/sejf/active$q", cookie)
    }

    override suspend fun sejfItems(baseUrl: String, sessionCookie: String): List<String> {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching { service.sejfItems("${baseUrl.trimEnd('/')}/api/sejf/items", cookie).items.map { it.dir } }
            .getOrDefault(emptyList())
    }

    override suspend fun getCsfdReviews(baseUrl: String, sessionCookie: String, csfdId: Long): List<CsfdReviewItem> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getCsfdReviews("$base/api/csfd/reviews?csfd_id=$csfdId", cookie).reviews
    }

    override suspend fun getCsfdGallery(baseUrl: String, sessionCookie: String, csfdId: Long): List<String> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getCsfdGallery("$base/api/csfd/gallery?csfd_id=$csfdId", cookie).urls
    }

    override suspend fun rdMatch(baseUrl: String, sessionCookie: String, items: List<RdMatchItem>): List<Int> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.rdMatch("$base/api/stremio/rd/match", cookie, RdMatchRequest(items)).matched
    }

    override suspend fun getRdLibrary(baseUrl: String, sessionCookie: String): RdLibraryResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getRdLibrary("$base/api/stremio/rd/library", cookie)
    }

    override suspend fun getStreamFilter(baseUrl: String, sessionCookie: String): StreamFilterPrefs {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getStreamFilter("$base/api/stremio/prefs/stream-filter", cookie)
    }

    override suspend fun putStreamFilter(baseUrl: String, sessionCookie: String, prefs: StreamFilterPrefs) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.putStreamFilter("$base/api/stremio/prefs/stream-filter", cookie, prefs)
    }

    override suspend fun capture(baseUrl: String, sessionCookie: String, request: UploaderCaptureRequest): UploaderCaptureResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.capture("$base/api/stremio/capture", cookie, request)
    }

    override suspend fun login(baseUrl: String, password: String): String {
        val base = baseUrl.trimEnd('/')
        val response = service.login("$base/api/login", UploaderLoginRequest(password))
        if (!response.isSuccessful) throw HttpException(response)
        val setCookie = response.headers()["Set-Cookie"]
            ?: throw IllegalStateException("Login failed: missing Set-Cookie header")
        return setCookie.substringAfter("session=").substringBefore(";")
    }

    // Plan PROFILES Fáze 2 — config balík per profil (raw JSON)

    override suspend fun getProfileConfig(baseUrl: String, sessionCookie: String, key: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getProfileConfig("$base/api/profiles/${enc(key)}/config", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun putProfileConfig(baseUrl: String, sessionCookie: String, key: String, json: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.putProfileConfig("$base/api/profiles/${enc(key)}/config", cookie, body)
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    override suspend fun getProfileFavorites(baseUrl: String, sessionCookie: String, key: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getProfileFavorites("$base/api/profiles/${enc(key)}/favorites", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun putProfileFavorites(baseUrl: String, sessionCookie: String, key: String, json: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.putProfileFavorites("$base/api/profiles/${enc(key)}/favorites", cookie, body)
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    override suspend fun getProfileRecommendations(baseUrl: String, sessionCookie: String, key: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getProfileRecommendations("$base/api/profiles/${enc(key)}/recommendations", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun putProfileRecommendations(baseUrl: String, sessionCookie: String, key: String, json: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.putProfileRecommendations("$base/api/profiles/${enc(key)}/recommendations", cookie, body)
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    override suspend fun getProfileRatings(baseUrl: String, sessionCookie: String, key: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getProfileRatings("$base/api/profiles/${enc(key)}/ratings", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun putProfileRatings(baseUrl: String, sessionCookie: String, key: String, json: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.putProfileRatings("$base/api/profiles/${enc(key)}/ratings", cookie, body)
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    override suspend fun getProfileWorkingSources(baseUrl: String, sessionCookie: String, key: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getProfileWorkingSources("$base/api/profiles/${enc(key)}/working-sources", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    // AUTEUR (SHW-91) — kurátorský mozek
    override suspend fun curatorRecommend(baseUrl: String, sessionCookie: String, json: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.curatorRecommend("$base/curator/recommend", cookie, body)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    /** „Protože jsi viděl X" — endpoint existuje od AUTEURa, appka ho začala volat až 2026-07-31. */
    override suspend fun curatorSimilar(baseUrl: String, sessionCookie: String, json: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.curatorSimilar("$base/curator/similar", cookie, body)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    // FILMYCAST — cast telefon→TV do Filmy appky (fronta příkazů). Profil = jellyfinUserId (query `?profile=`).
    override suspend fun castCommand(baseUrl: String, sessionCookie: String, profile: String, bodyJson: String): Boolean {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            service.castCommand("$base/api/cast/command?profile=${enc(profile)}", cookie, body).isSuccessful
        }.getOrDefault(false)
    }

    override suspend fun castCommandSend(baseUrl: String, sessionCookie: String, profile: String, bodyJson: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            val resp = service.castCommand("$base/api/cast/command?profile=${enc(profile)}", cookie, body)
            if (!resp.isSuccessful) null
            else runCatching { org.json.JSONObject(resp.body()?.string().orEmpty()).optString("id") }.getOrDefault("")
        }.getOrNull()
    }

    override suspend fun castState(baseUrl: String, sessionCookie: String, commandId: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching {
            val resp = service.castStatus("$base/api/cast/status?id=${enc(commandId)}", cookie)
            if (resp.isSuccessful) org.json.JSONObject(resp.body()?.string().orEmpty()).optString("state").ifBlank { null } else null
        }.getOrNull()
    }

    override suspend fun castCommandGet(baseUrl: String, sessionCookie: String, profile: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching {
            val resp = service.castCommandGet("$base/api/cast/command?profile=${enc(profile)}", cookie)
            if (resp.isSuccessful) resp.body()?.string() else null
        }.getOrNull()
    }

    // LAPIDARY (SHW-96) — vzácné klenoty
    override suspend fun gemsCacheOne(baseUrl: String, sessionCookie: String, imdb: String, tmdb: Long, profile: String, policy: String, title: String, year: Int?) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = buildList {
            add("imdb=${enc(imdb)}")
            if (tmdb > 0) add("tmdb=$tmdb")
            if (profile.isNotBlank()) add("profile=${enc(profile)}")
            add("policy=${enc(policy)}")
            if (title.isNotBlank()) add("title=${enc(title)}")
            if (year != null) add("year=$year")
        }.joinToString("&")
        val body = "".toRequestBody("application/json; charset=utf-8".toMediaType())
        // fire-and-forget: backend nacachuje na pozadí + zapíše WorkingSource; chybu spolkni (trigger je best-effort)
        runCatching { service.gemsCacheOne("$base/gems/cache-one?$q", cookie, body) }
    }

    override suspend fun gemsCacheSeason(
        baseUrl: String, sessionCookie: String, imdb: String, tmdb: Long,
        profile: String, policy: String, title: String, year: Int?, season: Int,
    ) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = buildList {
            add("imdb=${enc(imdb)}")
            if (tmdb > 0) add("tmdb=$tmdb")
            if (profile.isNotBlank()) add("profile=${enc(profile)}")
            add("policy=${enc(policy)}")
            if (title.isNotBlank()) add("title=${enc(title)}")
            if (year != null) add("year=$year")
            add("season=$season")
        }.joinToString("&")
        val body = "".toRequestBody("application/json; charset=utf-8".toMediaType())
        // SEZONA (SHW-113) f3: server najde zdroj pro CELOU sezónu (přednostně cached balík) a zapíše ho
        // do profilu pod `epKey = s<N>`; appka si ho stáhne běžným syncem. Fire-and-forget jako cache-one.
        runCatching { service.gemsCacheOne("$base/gems/cache-season?$q", cookie, body) }
    }

    // CATALOGUE (SHW-98) — dávkové zařazení watchlistu do serverové fronty backfillu; vrací počet nově zařazených.
    override suspend fun gemsCacheBatch(baseUrl: String, sessionCookie: String, bodyJson: String): Int {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            val resp = service.gemsCacheBatch("$base/gems/cache-batch", cookie, body)
            val s = resp.body()?.string() ?: return 0
            org.json.JSONObject(s).optInt("queued", 0)
        }.getOrDefault(0)
    }

    override suspend fun gemsCacheStatus(baseUrl: String, sessionCookie: String, profile: String): Int? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching {
            val resp = service.gemsCacheStatus("$base/gems/cache-status?profile=${enc(profile)}", cookie)
            val s = resp.body()?.string() ?: return null
            org.json.JSONObject(s).optInt("queued", 0)
        }.getOrNull()
    }

    // ── REPACK (SEZONA f3e) — přebal nehratelného releasu na serveru ──────────────
    private fun parseRepack(raw: String?): RepackJob? = raw?.let {
        runCatching {
            val o = org.json.JSONObject(it)
            RepackJob(
                jobId = o.optString("job_id"),
                status = o.optString("status", "unknown"),
                pct = o.optInt("pct", 0),
                file = o.optString("file").takeIf { f -> f.isNotBlank() && f != "null" },
                error = o.optString("error").takeIf { e -> e.isNotBlank() && e != "null" },
            )
        }.getOrNull()
    }

    override suspend fun repackStart(baseUrl: String, sessionCookie: String, srcUrl: String,
                                     stableId: String?): RepackJob? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        // `id` = identita OBSAHU (imdb:epKey:otisk). Bez ní se job klíčoval podepsanou playback adresou,
        // která se po re-resolve mění → týž díl se přebaloval pokaždé znovu, i když hotový soubor existoval.
        val idParam = stableId?.takeIf { it.isNotBlank() }?.let { "&id=${enc(it)}" }.orEmpty()
        return runCatching {
            val resp = service.repackStart("$base/api/repack/start?src=${enc(srcUrl)}$idParam", cookie)
            parseRepack(resp.body()?.string())
        }.getOrNull()
    }

    override suspend fun repackStatus(baseUrl: String, sessionCookie: String, jobId: String): RepackJob? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching {
            val resp = service.repackStatus("$base/api/repack/status/${enc(jobId)}", cookie)
            parseRepack(resp.body()?.string())
        }.getOrNull()
    }

    override suspend fun gemsCatalog(baseUrl: String, sessionCookie: String, country: String, status: String, sort: String?): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = buildList {
            add("country=${enc(country)}")
            if (status.isNotBlank()) add("status=${enc(status)}")
            if (!sort.isNullOrBlank()) add("sort=${enc(sort)}")
        }.joinToString("&")
        val resp = service.gemsCatalog("$base/gems/catalog?$q", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun putProfileWorkingSources(baseUrl: String, sessionCookie: String, key: String, json: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.putProfileWorkingSources("$base/api/profiles/${enc(key)}/working-sources", cookie, body)
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    // SUBSTRATE (SHW-99) F2b — generický delta sync (stejný auth/cookie mechanismus jako full-blob výše).
    override suspend fun getProfileDelta(baseUrl: String, sessionCookie: String, key: String, domain: String, since: Long): DeltaResponse? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching {
            service.getProfileDelta("$base/api/profiles/${enc(key)}/${enc(domain)}/delta?since=$since", cookie)
        }.getOrNull()
    }

    override suspend fun postProfileDelta(baseUrl: String, sessionCookie: String, key: String, domain: String, rows: List<DeltaRow>): DeltaPushResponse? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching {
            service.postProfileDelta("$base/api/profiles/${enc(key)}/${enc(domain)}/delta", cookie, DeltaPushBody(rows))
        }.getOrNull()
    }

    // SUBSTRATE F2c KROK 2 — po Trakt loginu kopni server mirror (server hned natáhne Trakt vkus).
    override suspend fun mirrorWatchlist(baseUrl: String, sessionCookie: String, key: String): MirrorReadResponse? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return runCatching {
            service.profileMirrorRead("$base/api/profiles/${enc(key)}/mirror/watchlist", cookie)
        }.onFailure { Timber.w(it, "[MIRROR] čtení zrcadla watchlistu selhalo") }.getOrNull()
    }

    override suspend fun showProgress(
        baseUrl: String, sessionCookie: String, key: String, imdb: String?, tmdb: Long?, fresh: Boolean,
    ): ShowProgressResponse? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        // Server bere imdb NEBO tmdb; imdb je přímá cesta (Trakt ho žere rovnou), tmdb se překládá searchem.
        val q = when {
            !imdb.isNullOrBlank() -> "imdb=${enc(imdb)}"
            tmdb != null && tmdb > 0L -> "tmdb=$tmdb"
            else -> return null
        }
        val freshQ = if (fresh) "&fresh=1" else ""
        return runCatching {
            service.profileShowProgress("$base/api/profiles/${enc(key)}/trakt/show-progress?$q$freshQ", cookie)
        }.onFailure { Timber.w(it, "[SEZONA] sledovanost dílů ze serveru selhala") }.getOrNull()
    }

    override suspend fun mirrorRefresh(baseUrl: String, sessionCookie: String, key: String): MirrorRefreshResponse? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = "".toRequestBody("application/json; charset=utf-8".toMediaType())
        return runCatching {
            service.profileMirrorRefresh("$base/api/profiles/${enc(key)}/mirror/refresh", cookie, body)
        }.getOrNull()
    }

    override suspend fun putProfile(baseUrl: String, sessionCookie: String, key: String, name: String, isAdmin: Boolean, jellyfinUserId: String, templateUuid: String?, loginPinHash: String?, maxAgeRating: String?) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.putProfile("$base/api/profiles/${enc(key)}", cookie, ProfileMetaRequest(name, isAdmin, jellyfinUserId, templateUuid, loginPinHash, maxAgeRating))
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    override suspend fun putTemplate(baseUrl: String, sessionCookie: String, uuid: String, name: String, ageRating: String?, configJson: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        // config musí jít jako JSON objekt (backend ho Fernet-šifruje), ne string → vlož raw configJson.
        val obj = JsonObject().apply {
            addProperty("name", name)
            if (ageRating != null) addProperty("ageRating", ageRating) else add("ageRating", JsonNull.INSTANCE)
            add("config", runCatching { JsonParser.parseString(configJson) }.getOrDefault(JsonObject()))
        }
        val body = obj.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.putTemplate("$base/api/templates/${enc(uuid)}", cookie, body)
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    override suspend fun deleteTemplate(baseUrl: String, sessionCookie: String, uuid: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.deleteTemplate("$base/api/templates/${enc(uuid)}", cookie)
        if (!resp.isSuccessful) throw HttpException(resp)
    }

    // Plan WARDEN W3c — raw JSON pole (parsuje gateway přes Gson JsonParser)

    override suspend fun getTemplates(baseUrl: String, sessionCookie: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getTemplates("$base/api/templates", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun getProfilesMeta(baseUrl: String, sessionCookie: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getProfilesMeta("$base/api/profiles", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    // Plan HELM — admin parity (raw JSON parsuje gateway přes Gson)

    override suspend fun getJellyfinLibraries(baseUrl: String, sessionCookie: String, userId: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val url = "$base/api/jellyfin/libraries" + if (userId.isNotBlank()) "?user_id=${enc(userId)}" else ""
        val resp = service.getJellyfinLibraries(url, cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun getTmdbGenres(baseUrl: String, sessionCookie: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.getTmdbGenres("$base/api/tmdb/genres", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun exportProfiles(baseUrl: String, sessionCookie: String): String? {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val resp = service.exportProfiles("$base/api/profiles/export", cookie)
        return if (resp.isSuccessful) resp.body()?.string() else null
    }

    override suspend fun importProfiles(baseUrl: String, sessionCookie: String, json: String): Boolean {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val resp = service.importProfiles("$base/api/profiles/import", cookie, body)
        return resp.isSuccessful
    }

    override suspend fun getSdillejStreams(baseUrl: String, sessionCookie: String, mediaType: String, imdbId: String, title: String, titleCs: String, year: Int?, season: Int?, episode: Int?, origTitle: String): List<UploaderStream> {
        val base = baseUrl.trimEnd('/')
        val params = buildString {
            append("?title=${java.net.URLEncoder.encode(title, "UTF-8")}")
            if (titleCs.isNotBlank()) append("&title_cs=${java.net.URLEncoder.encode(titleCs, "UTF-8")}")
            // PASSPORT (SHW-93) A2 — originální/romanizovaný název jako další kandidát hledání (asijské klenoty).
            if (origTitle.isNotBlank() && origTitle != title && origTitle != titleCs) append("&orig_title=${java.net.URLEncoder.encode(origTitle, "UTF-8")}")
            if (year != null) append("&year=$year")
            if (season != null && episode != null) append("&season=$season&episode=$episode")
        }
        val url = "$base/api/sdilej/search/$mediaType/$imdbId$params"
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getStreams(url, cookie).streams
    }

    override suspend fun captureSdillej(baseUrl: String, sessionCookie: String, request: UploaderCaptureRequest): UploaderCaptureResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.capture("$base/api/sdilej/capture", cookie, request)
    }

    // TMM Pipeline

    override suspend fun getTmmSession(baseUrl: String, sessionCookie: String, sid: String): TmmSession {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getTmmSession("$base/api/tmm/session/$sid", cookie)
    }

    override suspend fun tmmSearch(baseUrl: String, sessionCookie: String, sid: String, fid: String, query: String, year: Int?): List<TmmCandidate> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.tmmSearch("$base/api/tmm/session/$sid/file/$fid/search", cookie, TmmSearchRequest(query, year)).candidates
    }

    override suspend fun tmmConfirm(baseUrl: String, sessionCookie: String, sid: String, fid: String, tmdbId: Int): TmmMatch {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.tmmConfirm("$base/api/tmm/session/$sid/file/$fid/confirm", cookie, TmmConfirmRequest(tmdbId)).match
            ?: throw IllegalStateException("Confirm response missing match")
    }

    override suspend fun tmmProcess(baseUrl: String, sessionCookie: String, sid: String): TmmProcessResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.tmmProcess("$base/api/tmm/session/$sid/process", cookie, TmmProcessRequest())
    }

    override suspend fun tmmMove(baseUrl: String, sessionCookie: String, sid: String, library: String): TmmMoveResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.tmmMove("$base/api/tmm/session/$sid/move", cookie, TmmMoveRequest(library))
    }

    // Libraries

    override suspend fun getLibraries(baseUrl: String, sessionCookie: String): List<String> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getLibraries("$base/api/libraries", cookie)
    }

    override suspend fun scanLibrary(baseUrl: String, sessionCookie: String, lib: String): List<LibraryItem> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val libEnc = java.net.URLEncoder.encode(lib, "UTF-8")
        return service.scanLibrary("$base/api/storagebox/scan?lib=$libEnc", cookie).items
    }

    override suspend fun updateUserdata(baseUrl: String, sessionCookie: String, library: String, folder: String, watched: Boolean?, favorite: Boolean?, jfItemId: String?) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.updateUserdata("$base/api/storagebox/userdata", cookie, StorageboxUserdataRequest(library, folder, watched, favorite, jfItemId))
    }

    // Probe + Remux

    override suspend fun probeStreams(baseUrl: String, sessionCookie: String, library: String, folder: String): ProbeResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val libEnc = java.net.URLEncoder.encode(library, "UTF-8")
        val folderEnc = java.net.URLEncoder.encode(folder, "UTF-8")
        return service.probeStreams("$base/api/storagebox/probe?library=$libEnc&folder=$folderEnc", cookie)
    }

    override suspend fun startRemux(baseUrl: String, sessionCookie: String, library: String, folder: String, keepIndices: List<Int>, totalDurMs: Long): String {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.startRemux("$base/api/storagebox/remux", cookie, RemuxStartRequest(library, folder, keepIndices, totalDurMs)).jobId
    }

    override suspend fun getRemuxStatus(baseUrl: String, sessionCookie: String, jobId: String): RemuxJob {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getRemuxStatus("$base/api/storagebox/remux/$jobId", cookie)
    }

    // Smart Pair

    override suspend fun startPair(baseUrl: String, sessionCookie: String, videoFid: String, audioFid: String, sid: String): PairResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.startPair("$base/api/pair", cookie, PairRequest(videoFid, audioFid, sid))
    }

    override suspend fun getPairStatus(baseUrl: String, sessionCookie: String, jobId: String): PairJob {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getPairStatus("$base/api/pair/$jobId", cookie)
    }

    override suspend fun selectPairTracks(baseUrl: String, sessionCookie: String, jobId: String, videoIndices: List<Int>, audioIndices: List<Int>, overrideOffsetS: Double?, applyOverride: Boolean, applyAtempo: Boolean) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.selectPairTracks("$base/api/pair/$jobId/select-tracks", cookie, PairMergeRequest(videoIndices, audioIndices, overrideOffsetS, applyOverride, applyAtempo))
    }

    override suspend fun cancelPair(baseUrl: String, sessionCookie: String, jobId: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.cancelPair("$base/api/pair/$jobId", cookie)
    }

    override suspend fun getPairPreviewBytes(baseUrl: String, sessionCookie: String, jobId: String, t: Double, dur: Int, offsetS: Double): okhttp3.ResponseBody {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getPairPreview("$base/api/pair/$jobId/preview?t=$t&dur=$dur&offset_s=$offsetS", cookie)
    }

    // Android log upload

    override suspend fun uploadLog(baseUrl: String, sessionCookie: String, logBytes: ByteArray) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val body = logBytes.toRequestBody("text/plain; charset=utf-8".toMediaType())
        service.uploadLog("$base/api/logs", cookie, body)
    }

    // AIRWAVE II Fáze C — nahrání snapshotu stažených filmů/epizod pro profil (nahrazuje seznam profilu).
    override suspend fun reportDownloads(baseUrl: String, sessionCookie: String, profileKey: String, jsonBytes: ByteArray) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val key = URLEncoder.encode(profileKey, "UTF-8")
        val body = jsonBytes.toRequestBody("application/json; charset=utf-8".toMediaType())
        service.reportDownloads("$base/api/showlyfin/downloads?profile_key=$key", cookie, body)
    }

    // Remux History

    override suspend fun getRemuxHistory(baseUrl: String, sessionCookie: String): List<RemuxSession> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getRemuxHistory("$base/api/remux/history", cookie).sessions
    }

    override suspend fun getRemuxSessionDetail(baseUrl: String, sessionCookie: String, rsid: String): RemuxSession {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getRemuxSession("$base/api/remux/session/$rsid", cookie)
    }

    override suspend fun deleteRemuxSession(baseUrl: String, sessionCookie: String, rsid: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.deleteRemuxSession("$base/api/remux/session/$rsid", cookie)
    }

    override suspend fun reDetectRemuxSession(baseUrl: String, sessionCookie: String, rsid: String): RemuxReDetectResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.reDetectRemuxSession("$base/api/remux/session/$rsid/re-detect", cookie)
    }

    // TMDB detail

    override suspend fun getTmdbDetail(baseUrl: String, sessionCookie: String, tmdbId: Int, mediaType: String): TmdbDetail {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val endpoint = if (mediaType == "tv") "tv" else "movie"
        return service.getTmdbDetail("$base/api/tmdb/$endpoint/$tmdbId", cookie)
    }

    // Storagebox detail operations

    override suspend fun storageboxSearch(baseUrl: String, sessionCookie: String, library: String, folder: String, query: String, mediaType: String): List<TmmCandidate> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.storageboxSearch("$base/api/storagebox/search", cookie, StorageboxSearchRequest(library, folder, query, mediaType = mediaType)).candidates
    }

    override suspend fun storageboxConfirm(baseUrl: String, sessionCookie: String, library: String, folder: String, tmdbId: Int, mediaType: String, posterUrl: String?, backdropUrl: String?, logoUrl: String?, jfItemId: String?): StorageboxConfirmResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.storageboxConfirm("$base/api/storagebox/confirm", cookie, StorageboxConfirmRequest(library, folder, tmdbId, mediaType, posterUrl, backdropUrl, logoUrl, jfItemId))
    }

    override suspend fun setArtwork(baseUrl: String, sessionCookie: String, library: String, folder: String, type: String, url: String, jfItemId: String?) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.setArtwork("$base/api/storagebox/artwork", cookie, StorageboxArtworkRequest(library, folder, type, url, jfItemId))
    }

    override suspend fun setCollection(baseUrl: String, sessionCookie: String, library: String, folder: String, collection: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.setCollection("$base/api/storagebox/set-collection", cookie, StorageboxCollectionRequest(library, folder, collection))
    }

    override suspend fun getCollections(baseUrl: String, sessionCookie: String, library: String): List<String> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val libEnc = java.net.URLEncoder.encode(library, "UTF-8")
        return service.getCollections("$base/api/storagebox/collections?library=$libEnc", cookie).collections
    }

    override suspend fun setDateAdded(baseUrl: String, sessionCookie: String, library: String, folder: String, date: String, jfItemId: String?) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.setDateAdded("$base/api/storagebox/dateadded", cookie, StorageboxDateAddedRequest(library, folder, date, jfItemId))
    }

    override suspend fun deleteFolder(baseUrl: String, sessionCookie: String, library: String, folder: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val libEnc = java.net.URLEncoder.encode(library, "UTF-8")
        val nameEnc = java.net.URLEncoder.encode(folder, "UTF-8")
        service.deleteFolder("$base/api/storagebox/folder?library=$libEnc&name=$nameEnc", cookie)
    }

    // Fix Audio Delay

    override suspend fun startFixAudioDelay(baseUrl: String, sessionCookie: String, library: String, folder: String, offsetS: Double): String {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.startFixAudioDelay("$base/api/storagebox/fix-audio-delay", cookie, FixAudioDelayRequest(library, folder, offsetS)).jobId
    }

    override suspend fun getFixAudioDelayStatus(baseUrl: String, sessionCookie: String, jobId: String): FixAudioDelayJob {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getFixAudioDelayStatus("$base/api/storagebox/fix-audio-delay/$jobId", cookie)
    }

    override suspend fun deleteFixAudioDelayBackup(baseUrl: String, sessionCookie: String, jobId: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        service.deleteFixAudioDelayBackup("$base/api/storagebox/fix-audio-delay/$jobId/backup", cookie)
    }

    // Library presence

    override suspend fun checkLibraryPresence(baseUrl: String, sessionCookie: String, imdbIds: List<String>): Map<String, Boolean> {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val ids = java.net.URLEncoder.encode(imdbIds.joinToString(","), "UTF-8")
        return service.checkLibraryPresence("$base/api/library/check?imdb_ids=$ids", cookie)
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    override suspend fun getSubtitles(
        baseUrl: String, sessionCookie: String, imdbId: String,
        title: String, origTitle: String, year: Int?,
        season: Int?, episode: Int?, release: String?, fps: Double?,
    ): SubtitlesResponse {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val params = buildList {
            add("lang=cs")
            if (title.isNotBlank()) add("title=${enc(title)}")
            if (origTitle.isNotBlank()) add("origTitle=${enc(origTitle)}")
            if (year != null) add("year=$year")
            if (season != null && episode != null) { add("season=$season"); add("episode=$episode") }
            if (!release.isNullOrBlank()) add("release=${enc(release)}")
            if (fps != null && fps > 0.0) add("fps=$fps")
        }
        // Prázdné imdb (cast z doporučení, kde se imdb dohledá z TMDB až později) → placeholder, ať
        // route `/api/subtitles/{imdb}` matchne; backend pak hledá podle title/origTitle/year (any_imdb=false).
        val imdbSeg = imdbId.takeIf { it.isNotBlank() } ?: "_"
        val url = "$base/api/subtitles/$imdbSeg?" + params.joinToString("&")
        return service.getSubtitles(url, cookie)
    }

    override suspend fun downloadSubtitle(
        baseUrl: String, sessionCookie: String, titulkyId: String,
        season: Int?, episode: Int?, runtime: Int?, imdbId: String?,
    ): SubtitleDownload {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val params = buildList {
            if (season != null && episode != null) { add("season=$season"); add("episode=$episode") }
            if (runtime != null && runtime > 0) add("runtime=$runtime")
            // SUBSYNC: server sám srovná časování podle anglické reference (klasický i narůstající fps
            // drift), jen když má imdb; nic nezmění, když si výsledkem není jistý (safety v subsync.py).
            if (!imdbId.isNullOrBlank()) { add("sync=1"); add("imdb_for_sync=$imdbId") }
        }
        var url = "$base/api/subtitles/download/$titulkyId"
        if (params.isNotEmpty()) url += "?" + params.joinToString("&")
        val isAi = titulkyId.startsWith("ai_")
        val resp = try {
            service.downloadSubtitle(url, cookie)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Server nedostupný → AI překlad z kopie v zařízení (když ji máme), jinak původní chyba.
            if (isAi) aiSubtitles?.read(titulkyId)?.let { return SubtitleDownload(bytes = it, lastTsSec = 0, runtimeOk = "-", syncInfo = null) }
            throw e
        }
        if (!resp.isSuccessful) {
            if (isAi) aiSubtitles?.read(titulkyId)?.let { return SubtitleDownload(bytes = it, lastTsSec = 0, runtimeOk = "-", syncInfo = null) }
            throw HttpException(resp)
        }
        val body = resp.body() ?: throw IllegalStateException("Stažení titulků nevrátilo data")
        val lastTs = resp.headers()["X-Sub-LastTs"]?.toIntOrNull() ?: 0
        val runtimeOk = resp.headers()["X-Sub-RuntimeOk"] ?: "-"
        val syncInfo = resp.headers()["X-Sub-Sync"]?.takeIf { it != "-" }
        // 🔴🔴 `downloadSubtitle` je v `UploaderService` označená `@Streaming` → Retrofit tělo NEBUFFERUJE.
        // `body.bytes()` je tedy BLOKUJÍCÍ čtení ze socketu, a protože se volá z `viewModelScope.launch`
        // (Main dispatcher), spadne na `NetworkOnMainThreadException`. Ta má `message == null`, takže se
        // uživateli ukazovala jen obecná hláška „Stažení titulků selhalo" — server přitom vracel 200 OK
        // s plným tělem (ověřeno curlem přes veřejnou HTTPS cestu). Proto to selhávalo i na JEDINÉ
        // kliknutí a u každého filmu. *Tělo @Streaming odpovědi se NIKDY nesmí číst na hlavním vlákně.*
        // (Malé titulky mohly projít, když se vešly do už načteného bufferu — odtud „někdy to šlo".)
        val bytes = try {
            withContext(Dispatchers.IO) { body.bytes() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Spojení se přerušilo až při čtení těla → u AI překladu kopie v zařízení (Codex review).
            if (isAi) aiSubtitles?.read(titulkyId)?.let { return SubtitleDownload(bytes = it, lastTsSec = 0, runtimeOk = "-", syncInfo = null) }
            throw e
        }
        if (isAi) aiSubtitles?.save(titulkyId, bytes)
        return SubtitleDownload(bytes = bytes, lastTsSec = lastTs, runtimeOk = runtimeOk, syncInfo = syncInfo)
    }

    override suspend fun getActiveTranslations(baseUrl: String, sessionCookie: String): List<com.github.jankoran90.showlyfin.data.uploader.model.ActiveTranslation> {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getActiveTranslations("${baseUrl.trimEnd('/')}/api/subtitles/translate/active", cookie).jobs
    }

    override suspend fun getDoneTranslations(baseUrl: String, sessionCookie: String, ids: List<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getDoneTranslations(
            "${baseUrl.trimEnd('/')}/api/subtitles/ai-hotove", cookie,
            com.github.jankoran90.showlyfin.data.uploader.model.DoneTranslationsRequest(ids),
        ).done.toSet()
    }

    override suspend fun startSubtitleTranslate(
        baseUrl: String, sessionCookie: String, imdbId: String, season: Int?, episode: Int?,
        progressive: Boolean, model: String?, quotaLimit: Float?, title: String?,
    ): SubtitleTranslateJob {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val params = buildList {
            if (season != null && episode != null) { add("season=$season"); add("episode=$episode") }
            if (progressive) add("progressive=1")
            if (!model.isNullOrBlank()) add("model=" + java.net.URLEncoder.encode(model, "UTF-8"))
            if (!title.isNullOrBlank()) add("title=" + java.net.URLEncoder.encode(title.take(200), "UTF-8"))
            if (quotaLimit != null) add("quota_limit=$quotaLimit")
        }
        var url = "$base/api/subtitles/translate/$imdbId"
        if (params.isNotEmpty()) url += "?" + params.joinToString("&")
        return service.startSubtitleTranslate(url, cookie)
    }

    override suspend fun getSubtitleTranslateStatus(
        baseUrl: String, sessionCookie: String, jobId: String,
    ): SubtitleTranslateJob {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.getSubtitleTranslateStatus("$base/api/subtitles/translate/status/$jobId", cookie)
    }

    override suspend fun continueSubtitleTranslate(
        baseUrl: String, sessionCookie: String, jobId: String, confirm: Boolean,
    ): SubtitleTranslateJob {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        var url = "$base/api/subtitles/translate/continue/$jobId"
        if (confirm) url += "?confirm=1"
        return service.continueSubtitleTranslate(url, cookie)
    }

    override suspend fun pauseSubtitleTranslate(
        baseUrl: String, sessionCookie: String, jobId: String,
    ): SubtitleTranslateJob {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        return service.pauseSubtitleTranslate("$base/api/subtitles/translate/pause/$jobId", cookie)
    }

    // TUNER (SHW-62) — YouTube podcast streaming
    override suspend fun getYtFeed(baseUrl: String, sessionCookie: String, channel: String, limit: Int): YtChannelFeed {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val ch = URLEncoder.encode(channel, "UTF-8")
        return service.getYtFeed("$base/api/yt/feed?channel=$ch&limit=$limit", cookie)
    }

    // TRAWL (Slovo, 2026-09-02) — fulltext hledání v CELÉ historii kanálu (proxy antenna /feed_search).
    // Stejný response tvar jako getYtFeed → reuse `service.getYtFeed` (generický @Url endpoint).
    override suspend fun searchYtFeed(baseUrl: String, sessionCookie: String, channel: String, query: String, limit: Int): YtChannelFeed {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val ch = URLEncoder.encode(channel, "UTF-8")
        val q = URLEncoder.encode(query, "UTF-8")
        return service.getYtFeed("$base/api/yt/search?channel=$ch&q=$q&limit=$limit", cookie)
    }

    override suspend fun searchYoutubeGlobal(baseUrl: String, sessionCookie: String, query: String): com.github.jankoran90.showlyfin.data.uploader.model.YtGlobalSearch {
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val q = URLEncoder.encode(query, "UTF-8")
        return service.searchYoutubeGlobal("${baseUrl.trimEnd('/')}/api/yt/global_search?q=$q", cookie)
    }

    // BUG (2026-09-04) — metadata JEDNOHO videa mimo normální feed okno (proxy antenna /yt_video_info).
    override suspend fun getYtVideoInfo(baseUrl: String, sessionCookie: String, videoId: String): YtEpisode {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        val vid = URLEncoder.encode(videoId, "UTF-8")
        return service.getYtVideoInfo("$base/api/yt/video_info?video_id=$vid", cookie)
    }

    override fun ytStreamUrl(baseUrl: String, sessionCookie: String, videoId: String, kind: String, quality: String): String {
        val base = baseUrl.trimEnd('/')
        val key = URLEncoder.encode(sessionCookie, "UTF-8")
        return "$base/api/yt/stream/$videoId?kind=$kind&quality=$quality&key=$key"
    }

    override fun ytVideoUrl(baseUrl: String, sessionCookie: String, videoId: String, quality: String): String {
        val base = baseUrl.trimEnd('/')
        val key = URLEncoder.encode(sessionCookie, "UTF-8")
        // TRELLIS: 360 = progresivní mp4 (video+audio v jednom, byte-proxy). 720/max = jen VIDEO proud
        // (viz ytVideoAudioUrl pro zvuk) — starý kombinovaný HLS (itag 95/96) YouTube přestalo vydávat
        // (ověřeno živě 2026-09-03), appka teď oba proudy spojuje sama v ExoPlayeru.
        return if (quality == "360") "$base/api/yt/stream/$videoId?kind=video&quality=360&key=$key"
        else "$base/api/yt/stream/$videoId?kind=video_track&quality=$quality&key=$key"
    }

    override fun ytVideoAudioUrl(baseUrl: String, sessionCookie: String, videoId: String, quality: String): String? {
        if (quality == "360") return null
        val base = baseUrl.trimEnd('/')
        val key = URLEncoder.encode(sessionCookie, "UTF-8")
        return "$base/api/yt/stream/$videoId?kind=audio_track&quality=$quality&key=$key"
    }

    override suspend fun warmYt(baseUrl: String, sessionCookie: String, videoId: String, kind: String, quality: String) {
        val base = baseUrl.trimEnd('/')
        val cookie = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""
        runCatching { service.getYtResolve("$base/api/yt/resolve?video_id=$videoId&kind=$kind&quality=$quality", cookie) }
    }

    // KAVKA (SHW-76) — ČT iVysílání podcast (DASH stream přes byte-proxy)
    override suspend fun getCtvFeed(
        baseUrl: String,
        sessionCookie: String,
        show: String,
        limit: Int,
        order: String,
    ): CtvShowFeed {
        val base = baseUrl.trimEnd('/')
        val s = URLEncoder.encode(show, "UTF-8")
        return service.getCtvFeed("$base/api/ctv/feed?show=$s&limit=$limit&order=$order", cookieOf(sessionCookie))
    }

    override fun ctvAudioUrl(baseUrl: String, sessionCookie: String, idec: String): String {
        val base = baseUrl.trimEnd('/')
        val key = URLEncoder.encode(sessionCookie, "UTF-8")
        // audio=1 → audio-only DASH (poslech). `.mpd` přípona path → ExoPlayer pozná DASH i bez mime.
        return "$base/api/ctv/manifest/$idec.mpd?audio=1&key=$key"
    }

    override fun ctvVideoUrl(baseUrl: String, sessionCookie: String, idec: String): String {
        val base = baseUrl.trimEnd('/')
        val key = URLEncoder.encode(sessionCookie, "UTF-8")
        return "$base/api/ctv/manifest/$idec.mpd?key=$key"
    }

    // VLTAVA (SHW-110) F6 — hledání v ČT iVysílání; chyba sítě/serveru = prázdný seznam (hledání
    // v ostatních rozsazích nesmí spadnout kvůli ČT).
    override suspend fun searchCtv(baseUrl: String, sessionCookie: String, query: String, limit: Int): List<CtvTitle> {
        val base = baseUrl.trimEnd('/')
        if (base.isBlank() || query.isBlank()) return emptyList()
        val q = URLEncoder.encode(query, "UTF-8")
        return runCatching {
            service.searchCtvTitles("$base/api/ctv/search?q=$q&limit=$limit", cookieOf(sessionCookie)).results
        }.getOrElse { emptyList() }
    }

    override suspend fun getCtvTitle(baseUrl: String, sessionCookie: String, sidp: String): CtvTitle? {
        val base = baseUrl.trimEnd('/')
        if (base.isBlank() || sidp.isBlank()) return null
        val s = URLEncoder.encode(sidp, "UTF-8")
        return runCatching { service.getCtvTitle("$base/api/ctv/title?sidp=$s", cookieOf(sessionCookie)) }.getOrNull()
    }

    override fun ctvAudioFileUrl(baseUrl: String, sessionCookie: String, idec: String): String {
        val key = URLEncoder.encode(sessionCookie, "UTF-8")
        return "${baseUrl.trimEnd('/')}/api/ctv/audiofile/$idec.m4a?key=$key"
    }

    override suspend fun prepareCtvAudioFiles(baseUrl: String, sessionCookie: String, idecs: List<String>) {
        if (idecs.isEmpty()) return
        val json = org.json.JSONObject().put("ids", org.json.JSONArray(idecs)).toString()
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        runCatching { service.speakerPost("${baseUrl.trimEnd('/')}/api/ctv/audiofile/prepare", cookieOf(sessionCookie), body) }
    }

    override suspend fun warmCtv(baseUrl: String, sessionCookie: String, idec: String) {
        val base = baseUrl.trimEnd('/')
        // /api/ctv/resolve vrací {ok}; getYtResolve je generický GET (Response<ResponseBody>) → reuse.
        runCatching { service.getYtResolve("$base/api/ctv/resolve?id=$idec", cookieOf(sessionCookie)) }
    }

    // PRESET (SHW-65) — správce zdrojů Poslechu (sdílený store + hledání + RSS feed)
    private fun cookieOf(sessionCookie: String) = if (sessionCookie.isNotBlank()) "session=$sessionCookie" else ""

    override suspend fun listSources(baseUrl: String, sessionCookie: String): List<PodcastSource> =
        service.listSources("${baseUrl.trimEnd('/')}/api/sources", cookieOf(sessionCookie)).sources

    override suspend fun addSource(baseUrl: String, sessionCookie: String, type: String, ref: String, title: String, thumbnail: String?, addedBy: String?): List<PodcastSource> =
        service.addSource("${baseUrl.trimEnd('/')}/api/sources", cookieOf(sessionCookie), AddSourceRequest(type, ref, title, thumbnail, addedBy)).sources

    override suspend fun removeSource(baseUrl: String, sessionCookie: String, id: String): List<PodcastSource> =
        service.removeSource("${baseUrl.trimEnd('/')}/api/sources/${URLEncoder.encode(id, "UTF-8")}", cookieOf(sessionCookie)).sources

    override suspend fun searchSources(baseUrl: String, sessionCookie: String, query: String, type: String, limit: Int, author: Boolean): List<SourceSearchResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        val a = if (author) "&autor=true" else ""
        return service.searchSources("${baseUrl.trimEnd('/')}/api/sources/search?q=$q&type=$type&limit=$limit$a", cookieOf(sessionCookie)).results
    }

    override suspend fun getRssFeed(baseUrl: String, sessionCookie: String, feedUrl: String, limit: Int): RssFeed {
        val u = URLEncoder.encode(feedUrl, "UTF-8")
        return service.getRssFeed("${baseUrl.trimEnd('/')}/api/rss/feed?url=$u&limit=$limit", cookieOf(sessionCookie))
    }

    // AGORA (F5) — video verze audio epizody na YouTube
    override suspend fun findEpisodeVideo(baseUrl: String, sessionCookie: String, query: String, limit: Int): List<EpisodeVideo> {
        val q = URLEncoder.encode(query, "UTF-8")
        return service.episodeVideo("${baseUrl.trimEnd('/')}/api/sources/episode-video?q=$q&limit=$limit", cookieOf(sessionCookie)).results
    }

    // AGORA (objevovací modul) — procházení zdrojů (země/režim/kategorie/exclude/stránkování) + kategorie
    override suspend fun browseSources(
        baseUrl: String, sessionCookie: String, country: String, mode: String,
        category: String?, exclude: List<String>?, page: Int, pageSize: Int,
    ): SourceBrowseResponse {
        val params = buildList {
            add("country=${URLEncoder.encode(country, "UTF-8")}")
            add("mode=${URLEncoder.encode(mode, "UTF-8")}")
            if (!category.isNullOrBlank()) add("category=${URLEncoder.encode(category, "UTF-8")}")
            val ex = exclude?.filter { it.isNotBlank() }?.joinToString(",")
            if (!ex.isNullOrBlank()) add("exclude=${URLEncoder.encode(ex, "UTF-8")}")
            add("page=$page")
            add("page_size=$pageSize")
        }.joinToString("&")
        return service.browseSources("${baseUrl.trimEnd('/')}/api/sources/browse?$params", cookieOf(sessionCookie))
    }

    override suspend fun getCategories(baseUrl: String, sessionCookie: String, country: String): CategoriesResponse {
        val c = URLEncoder.encode(country, "UTF-8")
        return service.getCategories("${baseUrl.trimEnd('/')}/api/sources/categories?country=$c", cookieOf(sessionCookie))
    }

    override suspend fun browseCategories(baseUrl: String, sessionCookie: String, kids: Boolean) =
        service.browseCategories("${baseUrl.trimEnd('/')}/api/prochazet" + (if (kids) "?deti=true" else ""), cookieOf(sessionCookie))

    override suspend fun browseCards(
        baseUrl: String, sessionCookie: String, works: List<SavedWorkRef>,
    ): SavedWorksCardsResponse =
        service.browseCards("${baseUrl.trimEnd('/')}/api/prochazet/karty", cookieOf(sessionCookie), SavedWorksCardsBody(works))

    override suspend fun browseRelated(
        baseUrl: String, sessionCookie: String, title: String, author: String?, people: List<String>, ref: String?, kids: Boolean,
    ): com.github.jankoran90.showlyfin.data.uploader.model.RelatedResponse {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val params = buildList {
            add("title=${enc(title)}")
            if (!author.isNullOrBlank()) add("author=${enc(author)}")
            if (people.isNotEmpty()) add("lidi=${enc(people.joinToString(","))}")
            if (!ref.isNullOrBlank()) add("ref=${enc(ref)}")
            if (kids) add("deti=true")
        }.joinToString("&")
        return service.browseRelated("${baseUrl.trimEnd('/')}/api/prochazet/souvisejici?$params", cookieOf(sessionCookie))
    }

    override suspend fun browseCategory(
        baseUrl: String, sessionCookie: String, id: String, genre: String?, topic: String?, query: String?, sort: String,
        actor: String?, category: String?, kids: Boolean, decade: String?, yearFrom: Int?, yearTo: Int?, forKids: Boolean,
    ): com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategoryResponse {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val params = buildList {
            if (!genre.isNullOrBlank()) add("zanr=${enc(genre)}")
            if (!topic.isNullOrBlank()) add("tema=${enc(topic)}")
            if (!decade.isNullOrBlank()) add("dekada=${enc(decade)}")
            if (yearFrom != null) add("od=$yearFrom")
            if (yearTo != null) add("do=$yearTo")
            if (!query.isNullOrBlank()) add("q=${enc(query)}")
            if (!actor.isNullOrBlank()) add("herec=${enc(actor)}")
            if (!category.isNullOrBlank()) add("kat=${enc(category)}")
            if (kids) add("deti=true")
            if (forKids) add("prodeti=true")
            add("razeni=${enc(sort)}")
        }.joinToString("&")
        // Jméno herce v cestě: mezera jako %20 (URLEncoder dává „+", které by server nechal jako plus).
        val path = enc(id).replace("+", "%20")
        return service.browseCategory("${baseUrl.trimEnd('/')}/api/prochazet/$path?$params", cookieOf(sessionCookie))
    }

    override suspend fun browseActors(baseUrl: String, sessionCookie: String, query: String?) =
        service.browseActors(
            "${baseUrl.trimEnd('/')}/api/prochazet/herci" + (if (query.isNullOrBlank()) "" else "?q=${URLEncoder.encode(query, "UTF-8")}"),
            cookieOf(sessionCookie),
        )
}
