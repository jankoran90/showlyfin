package com.github.jankoran90.showlyfin.feature.listen.service

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.github.jankoran90.showlyfin.data.offline.OfflineDownloadManager
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stažený díl hraje ze souboru, i když se do přehrávače dostal ještě jako stream (user 2026-12-16 09:44: „stažené,
 * a při nesignálu přestalo hrát“). Zdroj se volí jen při startu dílu ([AudiobookPlayerConnection.startEpisode]);
 * díl spuštěný online a stažený až potom, nebo obnovený z uložené session, dál tahal síť → při výpadku signálu stál.
 * Při rozjezdu přehrávání a při chybě přehrávače se proto přímý díl (RSS / YouTube, `mediaId` = klíč stažení)
 * s http adresou přepne na stažený soubor na stejném místě.
 */
@Singleton
class LocalSourceSwap @Inject constructor(private val offline: OfflineDownloadManager) {

    fun listener(exo: ExoPlayer): Player.Listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) swap(exo, "rozjezd")
        }

        override fun onPlayerError(error: PlaybackException) {
            if (swap(exo, "chyba ${error.errorCodeName}")) exo.play()
        }
    }

    /** true = přepnuto na stažený soubor (pozice a stav přehrávání zachované). */
    private fun swap(exo: ExoPlayer, why: String): Boolean {
        val item = exo.currentMediaItem ?: return false
        val scheme = item.localConfiguration?.uri?.scheme ?: return false
        if (scheme != "http" && scheme != "https") return false
        val file = runCatching { offline.localVideo(item.mediaId) }.getOrNull() ?: return false
        val pos = exo.currentPosition.coerceAtLeast(0L)
        val play = exo.playWhenReady
        Timber.i("[Listen] %s: díl %s přepnut ze streamu na stažený soubor (%d ms)", why, item.mediaId, pos)
        // Jedna položka (přímé díly hrají po jedné, frontu drží connection) → pozice předaná rovnou se seznamem
        // (memory: seek po setMediaItems se ztratí).
        exo.setMediaItems(listOf(item.buildUpon().setUri(Uri.fromFile(file)).build()), 0, pos)
        exo.prepare()
        exo.playWhenReady = play
        return true
    }
}
