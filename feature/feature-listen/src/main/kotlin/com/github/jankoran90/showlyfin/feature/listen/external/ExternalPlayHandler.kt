package com.github.jankoran90.showlyfin.feature.listen.external

import android.content.SharedPreferences
import android.net.Uri
import com.github.jankoran90.showlyfin.data.uploader.UploaderRemoteDataSource
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.DirectAudio
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * SPOJKA (user 2026-12-06 11:11–11:26 „audio verze Slovo, video verze Filmy … přepínat a průběh vzájemně“):
 * vstup z Filmů „Poslouchat ve Slovu“ —
 *   `slovo://play?key=<rss:guid|yt:id|ctv:idec>&audio=<adresa zvuku>&title=<díl>&show=<pořad>&image=<obrázek>&dur=<s>`.
 * Pozice se NEPŘEDÁVÁ: obě appky ukládají průběh pod stejným klíčem do sdílené domény `playback-state`
 * (per profil), přehrávač ji podle [QueuedEpisode.episodeId] dohledá sám.
 * `yt:` bez `audio` si adresu zvuku dopočítá přes server; `rss:`/`ctv:` bez `audio` se nepustí.
 */
@Singleton
class ExternalPlayHandler @Inject constructor(
    private val connection: AudiobookPlayerConnection,
    private val resumeStore: DirectResumeStore,
    private val profileRepository: ProfileRepository,
    private val uploaderDs: UploaderRemoteDataSource,
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    /** Je to náš odkaz `slovo://play`? (Aktivita podle toho spustí [handle].) */
    fun isOurs(uri: Uri?): Boolean = uri != null && uri.scheme == SCHEME && uri.host == HOST_PLAY

    /**
     * true = přehrávání se spustilo. Volat z coroutine aktivity: počká na obnovu profilu (studený start z Filmů),
     * stáhne čerstvé pozice ze serveru a naváže tam, kde skončilo video ve Filmech.
     */
    suspend fun handle(uri: Uri?): Boolean {
        if (uri == null || !isOurs(uri)) return false
        val key = uri.getQueryParameter("key")?.trim().orEmpty()
        if (!KEY_RE.matches(key)) {
            Timber.w("[SPOJKA] neplatný klíč v odkazu: %s", key)
            return false
        }
        // Studený start z Filmů: počkej na obnovu profilu (a s ní přihlášení k serveru, viz ytAudioUrl).
        val profile = withTimeoutOrNull(10_000L) { profileRepository.activeProfile.filterNotNull().first() }
            ?: run { Timber.w("[SPOJKA] profil se neobnovil, odkaz nepouštím"); return false }
        // Dětský profil má jen schválené zdroje — vstup zvenku (exportovaný odkaz) by je obešel (revize P1).
        if (!profile.isAdmin) {
            Timber.w("[SPOJKA] odkaz z jiné appky v dětském profilu odmítnut: %s", key)
            return false
        }
        val audio = uri.getQueryParameter("audio")?.takeIf { it.startsWith("http") }
            ?: ytAudioUrl(key)
            ?: run { Timber.w("[SPOJKA] chybí adresa zvuku pro %s", key); return false }
        val title = uri.getQueryParameter("title")?.takeIf { it.isNotBlank() } ?: "Díl"
        val show = uri.getQueryParameter("show")?.takeIf { it.isNotBlank() }
        val dur = uri.getQueryParameter("dur")?.toDoubleOrNull() ?: 0.0
        val episode = QueuedEpisode(
                itemId = key.substringBefore(':'),
                episodeId = key,
                title = title,
                coverUrl = uri.getQueryParameter("image")?.takeIf { it.startsWith("http") },
                podcastTitle = show,
                direct = DirectAudio(url = audio, durationSec = dur, author = show),
        )
        // Čerstvá pozice ze serveru (Filmy ji právě zapsaly). Sync nevyšel → běžné navázání přehrávače (vybere
        // pokročilejší z audio/video pozice), nikdy vynucená 0 — ta by po uložení přepsala novější průběh (revize P2).
        val startMs = resumeStore.freshPositionMs(key)
        Timber.i("[SPOJKA] přehrát z Filmů %s (%s) od %s ms", key, title, startMs ?: "uložené")
        if (startMs != null) connection.playEpisodeAt(episode, startMs) else connection.playDirectEpisode(episode)
        return true
    }

    private fun ytAudioUrl(key: String): String? {
        if (!key.startsWith("yt:")) return null
        val base = prefs.getString("uploader_base_url", "").orEmpty()
        if (base.isBlank()) return null
        val cookie = prefs.getString("uploader_session_cookie", "").orEmpty()
        return uploaderDs.ytStreamUrl(base, cookie, key.removePrefix("yt:"), "audio")
    }

    companion object {
        const val SCHEME = "slovo"
        const val HOST_PLAY = "play"
        // yt: jen skutečné id videa (jde do cesty serverového proxy, revize P3); rss/ctv bez řídicích znaků.
        private val KEY_RE = Regex("^(yt:[A-Za-z0-9_-]{6,20}|(rss|ctv):[^\\s]{1,300})$")
    }
}
