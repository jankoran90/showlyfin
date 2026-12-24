package com.github.jankoran90.showlyfin.feature.listen.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import com.github.jankoran90.showlyfin.feature.listen.service.AudiobookPlayerService
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

/*
 * Úklid 2026-12-19 (prohlídka Slova): start dílu z fronty a přímé přehrání (RSS/YouTube), vyčleněno ze
 * spojení přehrávače. Chování beze změny.
 */

/**
 * TUNER (SHW-62): přehraj přímou audio URL (YouTube podcast) přes stejný přehrávač jako ABS
 * podcasty — mini-player, notifikace, zámek, běh na pozadí, rychlost, sleep. BEZ ABS session
 * (KEY_SESSION_ID prázdný → service neskáče sync na ABS; žádný auto-mark/fronta).
 * [mediaId] např. "yt:<videoId>" (unikátní). [startMs] = resume pozice (zatím 0).
 */
fun AudiobookPlayerConnection.playDirect(
    url: String,
    title: String,
    author: String?,
    coverUrl: String?,
    durationSec: Double,
    mediaId: String,
    startMs: Long = 0L,
    episode: QueuedEpisode? = null,
    play: Boolean = true,
) {
    // N96: díl audioknihy z YouTube → název knihy, autor a čtenář (i spuštěný z Pokračovat nebo staré fronty).
    val withBook = episode?.withBook(context, coverUrl)
    val book = withBook?.book
    // Revize: kniha bez známého autora nebere náhradou kanál (ten autorem knihy není); název dílu s číslem dílu zůstane.
    val shownTitle = if (book == null || title.startsWith(book.title, ignoreCase = true) || PART_MARK.containsMatchIn(title)) title else book.title
    playDirectItem(url, shownTitle, if (book != null) book.author else author, coverUrl,
        durationSec, mediaId, startMs, withBook, play)
}

/** „1/3“, „díl 2“, „část 4“ — název dílu nese číslo dílu, název knihy by ho schoval. */
private val PART_MARK = Regex("\\b\\d+\\s*/\\s*\\d+\\b|\\b(díl|část|kapitola)\\s*\\d+", RegexOption.IGNORE_CASE)

private fun AudiobookPlayerConnection.playDirectItem(
    url: String,
    title: String,
    author: String?,
    coverUrl: String?,
    durationSec: Double,
    mediaId: String,
    startMs: Long,
    episode: QueuedEpisode?,
    play: Boolean,
) {
    // LEVER (SHW-61): RSS/YT epizoda smí žít ve frontě (auto-advance) — když [episode] != null,
    // sledujeme ji jako aktuální a zařadíme do fronty (jako playBook u ABS). Bez [episode] = staré
    // chování (jednorázové přehrání bez fronty/auto-advance).
    startGen++
    currentEpisode = episode
    advancing = false
    localBookProgress = true
    playingAsKid = false
    ownedMediaIds = setOf(mediaId)
    ownSwitchSince = System.currentTimeMillis()
    clearEndTimers()
    if (episode != null) queueOrRefresh(episode)
    _chapters.value = emptyList()
    ytChaptersShown = null
    bookTitle = title
    bookAuthor = author
    _state.update {
        it.copy(
            isActive = true, title = title, author = author, coverUrl = coverUrl, guest = episode?.guest, showTitle = episode?.podcastTitle,
            narrator = episode?.book?.narrator, book = episode?.book, seriesName = null, seriesSequence = null, isOfflineCopy = false,
            durationMs = (durationSec * 1000).toLong(),
            isPodcastEpisode = true, currentItemId = episode?.itemId, currentEpisodeId = episode?.episodeId,
        )
    }
    withController { c ->
        // Persist pozici ODCHÁZEJÍCÍ ABS položky (přepnutí z knihy/epizody na YouTube).
        val outExtras = c.currentMediaItem?.mediaMetadata?.extras
        val outSession = outExtras?.getString(AudiobookPlayerService.KEY_SESSION_ID)
        if (!outSession.isNullOrBlank()) {
            val outDur = outExtras.getDouble(AudiobookPlayerService.KEY_DURATION_SEC)
            val outPos = bookPosMs(c) / 1000.0
            scope.launch { repo.syncProgress(outSession, outPos, 0.0, outDur) }
        } else {
            // L2b: odcházející DIRECT epizoda (RSS/YT) → ulož resume pozici lokálně před přepnutím.
            saveOutgoingDirectResume(c, outExtras, incomingMediaId = mediaId)
        }
        val artwork = coverUrl?.let(Uri::parse)
        val extras = Bundle().apply {
            // KEY_SESSION_ID schválně NEnastaveno → service.syncNow() se přeskočí (žádný ABS sync).
            putDouble(AudiobookPlayerService.KEY_DURATION_SEC, durationSec)
            putDouble(AudiobookPlayerService.KEY_TRACK_OFFSET_SEC, 0.0)
            putString(AudiobookPlayerService.KEY_BOOK_TITLE, title)
            author?.let { putString(AudiobookPlayerService.KEY_BOOK_AUTHOR, it) }
            putShowExtras(showKeyFor(episode, null), listenPrefs)
            // Revize F8: síťová adresa dílu i při hraní staženého souboru (záložka ze sluchátek / Auta).
            (episode?.direct?.url ?: url).takeIf { it.startsWith("http") }
                ?.let { putString(com.github.jankoran90.showlyfin.feature.listen.bookmarks.KEY_ORIGIN_URL, it) }
        }
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaId(mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(author)
                    .setArtworkUri(artwork)
                    .setExtras(extras)
                    .build(),
            )
            .build()
        // BUG (2026-09-29, user „pořád na začátku", emu: start=74285 spočten správně, hrálo od 0):
        // `setMediaItems(list)` + samostatný `seekTo` — session zpracuje setMediaItems až po
        // `onSetMediaItems` future, takže seekTo mohl doběhnout DŘÍV a položka se pak nastavila
        // s resetem pozice na 0. Start pozice teď jde atomicky v témže příkazu.
        c.setMediaItems(listOf(item), 0, startMs.coerceAtLeast(0L))
        c.prepare()
        c.setPlaybackSpeed(startSpeed(podcast = true))
        c.playWhenReady = play
    }
    loadYtChapters(mediaId, durationSec)
}

/** Kratší YouTube díl kapitoly nepotřebuje (a dotaz stojí serveru plnou extrakci videa). */
private const val YT_CHAPTERS_MIN_SEC = 20 * 60

/**
 * N11 (dozor 22. 12.): dlouhá audiokniha z YouTube dostane kapitoly podle časových značek v popisu videa
 * (server je kontroluje, radši žádné než špatné). Patří jen k dílu, který mezitím pořád hraje.
 */
private fun AudiobookPlayerConnection.loadYtChapters(mediaId: String, durationSec: Double) {
    // Revize N80 (P2): neznámá délka (0) ještě není rozhodnutí — [ensureYtChapters] to zkusí, až ji přehrávač zjistí.
    if (durationSec <= 0.0) return
    ytChaptersFor = mediaId
    if (!mediaId.startsWith("yt:") || durationSec < YT_CHAPTERS_MIN_SEC) return
    val gen = startGen
    scope.launch {
        val k = ytKapitoly.kapitoly(mediaId.removePrefix("yt:")) ?: return@launch
        val playing = mediaId in ownedMediaIds || controller?.currentMediaItem?.mediaId == mediaId
        if (k.isEmpty() || startGen != gen || !playing || ytChaptersFor != mediaId) return@launch
        _chapters.value = k.mapIndexed { i, c ->
            com.github.jankoran90.showlyfin.data.abs.model.Chapter(i, c.title, c.startSec, c.endSec)
        }
        ytChaptersShown = mediaId
        pushState()
    }
}

/**
 * N80: díl z YouTube, který se do přehrávače dostal jinou cestou než [playDirect] (Android Auto, sluchátka,
 * znovupřipojení appky k běžící službě), dostane kapitoly taky — jednou na díl, ne při každé události.
 */
internal fun AudiobookPlayerConnection.ensureYtChapters(c: MediaController) {
    val id = c.currentMediaItem?.mediaId ?: return
    // Čeká se na vlastní přepnutí ([playDirect]/[playBook]) — hraje ještě odcházející díl, ten kapitoly nechce.
    if (ownSwitchSince != 0L) return
    // Revize N80 (P1): přehrávač přešel jinou cestou (Auto, znovupřipojení) na jiný díl → kapitoly
    // předchozího dílu z YouTube zahodit, jinak by ⏮⏭ skákaly po jeho časech.
    if (ytChaptersShown != null && id != ytChaptersShown) { _chapters.value = emptyList(); ytChaptersShown = null }
    if (!id.startsWith("yt:") || id == ytChaptersFor) return
    val extrasDur = c.currentMediaItem?.mediaMetadata?.extras?.getDouble(AudiobookPlayerService.KEY_DURATION_SEC) ?: 0.0
    val dur = extrasDur.takeIf { it > 0 } ?: (c.duration.takeIf { it > 0 }?.div(1000.0) ?: return)
    loadYtChapters(id, dur)
}

/** L2b: ulož resume pozici odcházející DIRECT epizody (RSS/YT). `mediaId` = `episodeKey` z VM. */
internal fun AudiobookPlayerConnection.saveOutgoingDirectResume(c: MediaController, outExtras: Bundle?, incomingMediaId: String? = null) {
    val mediaId = c.currentMediaItem?.mediaId
    if (mediaId.isNullOrBlank()) return
    // Prohlídka (P2): offline kniha (prázdná session → mediaId „_<stopa>“) není díl — nesmyslný záznam
    // sdílený všemi offline knihami by se synchronizoval; její průběh drží index stažených.
    if (mediaId.startsWith("_")) return
    // 2026-09-29: znovuspuštění TÉŽE epizody (pozastavené audio → mezitím video dál) — neukládej
    // starou audio pozici přes čerstvou sdílenou (start se už spočetl z ní).
    if (mediaId == incomingMediaId) return
    val durMs = ((outExtras?.getDouble(AudiobookPlayerService.KEY_DURATION_SEC) ?: 0.0) * 1000).toLong()
    resumeStore.save(mediaId, bookPosMs(c), durMs)
}

/**
 * LEVER (SHW-61): sjednocené spuštění položky fronty bez ohledu na typ zdroje — RSS/YouTube
 * (`direct`) přes přímou URL ([playDirect]), klasická ABS epizoda přes ABS play session.
 */
/** [startOverrideMs] = start z daného místa (záložka), jinak navázání na uloženou pozici. */
internal fun AudiobookPlayerConnection.startEpisode(episode: QueuedEpisode, startOverrideMs: Long? = null, play: Boolean = true) {
    // Codex sweep 2026-10-12: jediný řízený start — rychlé A→B nebo přepnutí profilu dřív nechalo
    // doběhnout starý síťový start a přehrát/zařadit cizí epizodu.
    episodeStartJob?.cancel()
    val d = episode.direct
    if (d != null) {
        playDirect(
            url = offline.localVideo(episode.episodeId)?.let { android.net.Uri.fromFile(it).toString() } ?: d.url,
            title = episode.title,
            author = d.author,
            coverUrl = episode.coverUrl,
            durationSec = d.durationSec,
            mediaId = episode.episodeId,
            // L2b: navázat na uloženou pozici — DOHRANOU (2026-08-16, isFinished) epizodu spusť
            // znovu od začátku, ne od uloženého konce. ADAPT (2026-09-04): audio i video pozice —
            // stejný klíč, jiné úložiště — vyhrává POKROČILEJŠÍ pozice, ne poslední zápis (viz
            // [choosePlaybackResume]). Fronta hraje vždy audio proud, takže i když „vede" video
            // (delší pozice), navazuje se aspoň zvukem ze SPRÁVNÉHO místa — skutečné přepnutí na
            // video přehrávač řeší volající mimo frontu (Domů „Pokračovat", viz [HomeViewModel]).
            startMs = startOverrideMs ?: run {
                val audio = resumeStore.get(episode.episodeId)?.takeUnless { it.isFinished }
                val video = videoResumeStore.get(episode.episodeId)
                val start = choosePlaybackResume(audio?.posMs, audio?.durMs, false, video?.posMs, video?.durMs, audio?.updatedAt ?: 0L, video?.updatedAt ?: 0L)?.posMs ?: 0L
                android.util.Log.i("SlovoResume", "startEpisode key=${episode.episodeId} audio=${resumeStore.get(episode.episodeId)} video=$video start=$start")
                start
            },
            episode = episode,
            play = play,
        )
        return
    }
    val gen = ++startGen
    episodeStartJob = scope.launch {
        runCatching {
            // Stažená ABS epizoda hraje z lokálního souboru i z fronty / auto-advance (dřív jen
            // z detailu → offline fronta nehrála). Online server session kvůli resume + syncu.
            val local = downloads.localFile(episode.episodeId)
            if (local == null) {
                repo.startEpisodePlayback(episode.itemId, episode.episodeId)
            } else {
                runCatching { repo.startEpisodePlayback(episode.itemId, episode.episodeId) }.getOrNull()
                    ?.let { pb -> pb.copy(tracks = listOf(pb.tracks.first().copy(url = Uri.fromFile(local).toString()))) }
                    ?: downloads.offlinePlayback(episode.episodeId)
                    ?: error("Stažený soubor epizody chybí.")
            }
        }
            // isActive: vnitřní runCatching mohl spolknout zrušení a spadnout do offline větve.
            .onSuccess { pb ->
                if (isActive && gen == startGen) playBook(pb, fromStart = false, startOverrideSec = startOverrideMs?.let { it / 1000.0 }, episode = episode, itemId = episode.itemId, play = play)
            }
            .onFailure { Timber.w(it, "[Listen] přehrání epizody z fronty selhalo") }
    }
}
