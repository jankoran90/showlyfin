package com.github.jankoran90.showlyfin.feature.listen.share

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.FileProvider
import com.github.jankoran90.showlyfin.data.offline.OfflineDownloadManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Sdílení dílu (user 2026-12-06 10:50 „sdílet díl podcastu … jako mp3“, 10:52 „ať je odkaz čtení friendly“).
 *
 * • [shareFile] — pošle SOUBOR dílu (WhatsApp, e-mail…): stažená kopie z telefonu, jinak se díl stáhne do cache.
 *   Formát je ten, který zdroj má (Počítám do tří = MP3, YouTube = m4a/webm) — nic se nepřekódovává.
 * • [shareLink] — čitelný odkaz `upload.jankoran.cz/d/<id>/<porad>-<dil>.mp3` ze serveru (routes/sharelink.py),
 *   přehraje se v prohlížeči bez appky; tajné klíče prémiových feedů ven neodcházejí. YouTube = odkaz na YouTube.
 *
 * Vrací null = sdílení otevřeno, jinak lidskou hlášku pro toast.
 */
@Singleton
class EpisodeSharer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val offline: OfflineDownloadManager,
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _pending = MutableStateFlow<EpisodeShareTarget?>(null)
    /** Díl čekající na volbu Odkaz / Soubor ([EpisodeShareDialogHost] v shellu). */
    val pending: StateFlow<EpisodeShareTarget?> = _pending.asStateFlow()

    fun ask(target: EpisodeShareTarget?) { _pending.value = target }

    private val baseUrl get() = prefs.getString("uploader_base_url", "").orEmpty().trimEnd('/')
    private val cookie get() = prefs.getString("uploader_session_cookie", "").orEmpty()

    suspend fun shareFile(target: EpisodeShareTarget): String? = withContext(Dispatchers.IO) {
        // Vlastní podsložka (`share/` patří i ShareCard); úklid jen starých souborů, ať nezmizí příloha,
        // kterou cílová appka ještě nepřečetla (revize P2).
        val dir = File(context.cacheDir, "share/episodes").apply { mkdirs() }
        val stale = System.currentTimeMillis() - STALE_MS
        dir.listFiles()?.forEach { if (it.lastModified() < stale) it.delete() }
        val local = target.offlineKey?.let { key -> offline.downloads.value.firstOrNull { it.key == key } }
            ?.videoPath?.let(::File)?.takeIf { it.isFile && it.length() > 0 }
        val ext: String
        val out: File
        if (local != null) {
            // Stažená kopie má interní příponu `.video` → formát z původní adresy, jinak z hlavičky souboru (revize P1).
            ext = target.audioUrl?.let(::extFromPath) ?: sniffExt(local)
            out = File(dir, fileName(target, ext))
            val copied = runCatching { local.copyTo(out, overwrite = true) }
                .onFailure { Timber.w(it, "[SHARE] kopie staženého dílu selhala"); out.delete() }
                .isSuccess
            if (!copied) return@withContext "Díl se nepodařilo připravit ke sdílení (málo místa?)."
        } else {
            val url = target.audioUrl?.takeIf { it.startsWith("http") }
                ?: return@withContext "Tenhle díl nemá soubor ke sdílení."
            val req = Request.Builder().url(url).apply {
                if (isOwnServer(url) && cookie.isNotBlank()) header("Cookie", "session=$cookie")
            }.build()
            val result = runCatching {
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val e = extFrom(url, resp.header("Content-Type"))
                    val f = File(dir, fileName(target, e))
                    runCatching {
                        resp.body?.byteStream()?.use { input -> f.outputStream().use { input.copyTo(it) } }
                    }.onFailure { f.delete(); throw it }
                    f.takeIf { it.length() > 0 }
                }
            }.onFailure { Timber.w(it, "[SHARE] stažení dílu selhalo") }.getOrNull()
                ?: return@withContext "Díl se nepodařilo stáhnout ke sdílení."
            out = result
            ext = out.extension
        }
        val authority = context.packageName + ".fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, out)
        // User 11:30 „sdílet vše včetně obrázků a popisu“: k souboru obal dílu jako druhá příloha + název a popisek
        // jako text zprávy (WhatsApp ho dá jako popisek, e-mail do těla). Obal se nepovede → jen soubor.
        val cover = target.imageUrl?.takeIf { it.startsWith("http") }?.let { downloadCover(it, dir, out.nameWithoutExtension) }
        val caption = listOfNotNull(target.displayTitle(), target.description?.let(::shortDescription)).joinToString("\n")
        val send = if (cover != null) {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(
                    Intent.EXTRA_STREAM,
                    arrayListOf(uri, FileProvider.getUriForFile(context, authority, cover)),
                )
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeOf(ext)
                putExtra(Intent.EXTRA_STREAM, uri)
            }
        }.apply {
            putExtra(Intent.EXTRA_SUBJECT, target.displayTitle())
            putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        withContext(Dispatchers.Main) { startChooser(send) }
        null
    }

    /** Obal dílu do cache vedle souboru (jpg/png podle hlavičky); null = nepovedlo se (sdílí se jen zvuk). */
    private fun downloadCover(url: String, dir: File, baseName: String): File? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val ext = if (resp.header("Content-Type").orEmpty().contains("png")) "png" else "jpg"
            val f = File(dir, "$baseName.$ext")
            runCatching { resp.body?.byteStream()?.use { input -> f.outputStream().use { input.copyTo(it) } } }
                .onFailure { f.delete(); throw it }
            f.takeIf { it.length() in 1..(10L * 1024 * 1024) } ?: run { f.delete(); null }
        }
    }.onFailure { Timber.w(it, "[SHARE] obal dílu se nestáhl") }.getOrNull()

    /**
     * Neprémiový díl → přímý odkaz (stránka dílu u autora, jinak zvuk) + popisek ve zprávě; prémiový → naše stránka
     * s náhledem (fotka, popisek, přehrávač) — rozhoduje server (user 2026-12-06 11:05). YouTube → odkaz na YouTube.
     */
    suspend fun shareLink(target: EpisodeShareTarget): String? {
        var direct = true
        val link = target.youtubeVideoId?.let { "https://youtu.be/$it" } ?: run {
            val url = target.audioUrl?.takeIf { it.startsWith("http") } ?: return "Tenhle díl nemá odkaz ke sdílení."
            if (baseUrl.isBlank()) return "Chybí adresa serveru (Nastavení → Server)."
            withContext(Dispatchers.IO) {
                val body = JSONObject()
                    .put("url", url)
                    .put("show", target.show.orEmpty())
                    .put("title", target.title)
                    .put("image", target.imageUrl.orEmpty())
                    .put("description", target.description.orEmpty())
                    .put("link", target.pageLink.orEmpty())
                val req = Request.Builder().url("$baseUrl/api/share-link")
                    .header("Cookie", "session=$cookie")
                    .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                runCatching {
                    http.newCall(req).execute().use { resp ->
                        val json = JSONObject(resp.body?.string().orEmpty().ifBlank { "{}" })
                        if (!resp.isSuccessful) return@use null
                        direct = json.optBoolean("direct", true)
                        json.optString("link").ifBlank { null }
                    }
                }.onFailure { Timber.w(it, "[SHARE] odkaz se nepodařilo vytvořit") }.getOrNull()
            } ?: return "Odkaz se nepodařilo vytvořit."
        }
        // Naše stránka nese popisek v náhledu; u přímého odkazu ho přidej do zprávy (zkrácený).
        val snippet = if (direct) target.description?.let(::shortDescription) else null
        val text = listOfNotNull(target.displayTitle(), snippet, link).joinToString("\n")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, target.displayTitle())
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startChooser(send)
        return null
    }

    private fun shortDescription(raw: String): String? {
        val d = raw.replace(Regex("\\s+"), " ").trim()
        if (d.isEmpty()) return null
        return if (d.length <= 220) d else d.take(217).substringBeforeLast(' ') + "…"
    }

    private fun startChooser(send: Intent) {
        context.startActivity(Intent.createChooser(send, "Sdílet").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun isOwnServer(url: String): Boolean = runCatching {
        baseUrl.isNotBlank() && URI(url).host.equals(URI(baseUrl).host, ignoreCase = true)
    }.getOrDefault(false)

    private fun fileName(t: EpisodeShareTarget, ext: String): String {
        val base = listOfNotNull(t.show?.takeIf { it.isNotBlank() }, t.title).joinToString(" - ")
        val clean = base.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").replace(Regex("\\s+"), " ").trim().take(90)
        return "${clean.ifBlank { "dil" }}.$ext"
    }

    private fun extFromPath(url: String): String? {
        val path = runCatching { URI(url).path.orEmpty() }.getOrDefault("").lowercase()
        return Regex("\\.([a-z0-9]{2,5})$").find(path)?.groupValues?.get(1)?.takeIf { it in AUDIO_EXT }
    }

    /** Formát podle prvních bajtů souboru (ID3/MPEG rámec, MP4 `ftyp`, Ogg, Matroska/WebM). */
    private fun sniffExt(file: File): String {
        val h = ByteArray(12)
        val n = runCatching { file.inputStream().use { it.read(h) } }.getOrDefault(0)
        if (n < 4) return "mp3"
        fun at(i: Int, s: String) = s.indices.all { h[i + it] == s[it].code.toByte() }
        return when {
            at(0, "ID3") -> "mp3"
            n >= 8 && at(4, "ftyp") -> "m4a"
            at(0, "OggS") -> "ogg"
            h[0] == 0x1A.toByte() && h[1] == 0x45.toByte() && h[2] == 0xDF.toByte() && h[3] == 0xA3.toByte() -> "webm"
            h[0] == 0xFF.toByte() && (h[1].toInt() and 0xE0) == 0xE0 -> "mp3"
            else -> "mp3"
        }
    }

    private fun extFrom(url: String, contentType: String?): String {
        extFromPath(url)?.let { return it }
        return when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
            "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/webm", "video/webm" -> "webm"
            "audio/ogg", "audio/opus" -> "ogg"
            "video/mp4" -> "mp4"
            else -> "mp3"
        }
    }

    private fun mimeOf(ext: String) = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "webm" -> "audio/webm"
        "mp4" -> "video/mp4"
        else -> "audio/*"
    }

    private companion object {
        const val STALE_MS = 6 * 60 * 60 * 1000L
        val AUDIO_EXT = setOf("mp3", "m4a", "aac", "ogg", "opus", "mp4", "webm", "wav", "flac")
    }
}

/** Co se sdílí: [audioUrl] vzdálená adresa zvuku, [offlineKey] klíč stažené kopie, [youtubeVideoId] u YouTube dílu. */
data class EpisodeShareTarget(
    val title: String,
    val show: String? = null,
    val audioUrl: String? = null,
    val offlineKey: String? = null,
    val youtubeVideoId: String? = null,
    /** Fotka dílu (jinak pořadu) a popisek → náhled sdílené stránky / text zprávy. */
    val imageUrl: String? = null,
    val description: String? = null,
    /** Stránka dílu u autora (RSS `<link>`) → přímý odkaz u neprémiových dílů. */
    val pageLink: String? = null,
) {
    fun displayTitle(): String =
        if (show.isNullOrBlank() || title.startsWith(show)) title else "$show — $title"
}

