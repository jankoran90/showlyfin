package com.github.jankoran90.showlyfin.feature.listen.player

import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.github.jankoran90.showlyfin.feature.listen.service.AudiobookPlayerService
import kotlinx.coroutines.flow.update
import timber.log.Timber

/** L2b: minimální interval mezi zápisy resume pozice direct epizody (ms). */
private const val DIRECT_SAVE_INTERVAL_MS = 4_000L
/** Vlastní přepnutí položky, které přehrávač do té doby nepotvrdí, se bere jako převzetí jinou cestou. */
private const val OWN_SWITCH_TIMEOUT_MS = 15_000L

/*
 * Úklid 2026-12-19 (prohlídka Slova): stav přehrávače → [AudiobookPlayerConnection.state] a průběžné ukládání
 * pozice, vyčleněno ze spojení (soubor přerostl 900 řádků). Chování beze změny.
 */

internal fun AudiobookPlayerConnection.pushState() {
    val c = controller ?: return
    val consistent = dropForeignItem(c)
    val pos = bookPosMs(c)
    val posSec = pos / 1000.0
    val currentChapter = _chapters.value.firstOrNull { posSec >= it.startSec && posSec < it.endSec }
    val extras = c.currentMediaItem?.mediaMetadata?.extras
    val bookDurationMs = (extras?.getDouble(AudiobookPlayerService.KEY_DURATION_SEC) ?: 0.0)
        .let { (it * 1000).toLong() }
    // Stabilní titul/autor knihy: z polí (in-app start) nebo z extras (reconnect / Auto start). Systémová
    // metadata.title je totiž přepsaná na kapitolu, takže ji pro in-app titul číst nelze.
    val bookTitleNow = bookTitle.ifBlank { extras?.getString(AudiobookPlayerService.KEY_BOOK_TITLE).orEmpty() }
    val bookAuthorNow = bookAuthor ?: extras?.getString(AudiobookPlayerService.KEY_BOOK_AUTHOR)

    // Systémová metadata (notifikace + Android Auto): u audioknihy s kapitolami ukaž PRÁVĚ HRANOU
    // KAPITOLU jako titulek (autor = kniha). Bez toho lišta jen duplikovala titul knihy. Podcast
    // (epizoda, bez kapitol) necháváme — titulek = název epizody. replaceMediaItem mění jen metadata
    // (stejné URI) → bez přerušení přehrávání. (Auto-spuštěné přehrávání řeší stejně i service.)
    if (currentEpisode == null && currentChapter != null) {
        val cur = c.currentMediaItem
        if (cur != null && cur.mediaMetadata.title?.toString() != currentChapter.title) {
            val newMeta = cur.mediaMetadata.buildUpon()
                .setTitle(currentChapter.title)
                .setArtist(bookTitleNow.ifBlank { bookAuthorNow ?: "" })
                .build()
            runCatching { c.replaceMediaItem(c.currentMediaItemIndex, cur.buildUpon().setMediaMetadata(newMeta).build()) }
        }
    }

    // Sleep „do konce kapitoly" — pauzni, jakmile pozice překročí konec cílové kapitoly.
    sleepEndChapterMs?.let { target ->
        if (pos >= target && c.isPlaying) {
            c.pause()
            sleepEndChapterMs = null
            _state.update { it.copy(sleepAtEnd = false) }
        }
    }

    _state.update {
        it.copy(
            isActive = c.mediaItemCount > 0,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            title = bookTitleNow.ifBlank { c.mediaMetadata.title?.toString() ?: it.title },
            author = bookAuthorNow ?: c.mediaMetadata.artist?.toString() ?: it.author,
            coverUrl = c.mediaMetadata.artworkUri?.toString() ?: it.coverUrl,
            positionMs = pos,
            // Tester 2.0.35 (P2): YouTube kniha bez délky z katalogu (Babička 53 min → 0:00) → délka z přehrávače.
            durationMs = bookDurationMs.takeIf { d -> d > 0 } ?: c.duration.takeIf { d -> d > 0 } ?: it.durationMs,
            speed = c.playbackParameters.speed,
            currentChapterTitle = currentChapter?.title,
            currentChapterIndex = currentChapter?.index,
            skipSeconds = prefs.skipSeconds,
            showRemainingTime = prefs.showRemainingTime,
            showSpeedButton = prefs.showSpeedButton,
            showSleepButton = prefs.showSleepButton,
            queueSwipeAction = prefs.queueSwipeAction,
            queueSwipeLeft = prefs.queueSwipeLeft,
            queueSwipeRight = prefs.queueSwipeRight,
            showBoost = listenPrefs.boostFor(currentShowKey()),
            wakeOffer = wakeOffer(pos),
        )
    }

    // Tester HP (18. 12.): verze z YouTube, kterou zdroj nevydá (502), stála na 0:00 bez hlášky.
    val failedItem = c.currentMediaItem?.mediaId.takeIf { c.playerError != null }
    if (failedItem != null && failedItem != lastFailedItem) {
        android.widget.Toast.makeText(
            context, "Tuhle nahrávku se nepodařilo pustit, zdroj teď nejde. Zkus jinou verzi v detailu knihy.",
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
    lastFailedItem = failedItem

    forumAutoSave.tick(currentEpisode?.episodeId, c.isPlaying)
    workAutoSave.tick(currentEpisode, c.isPlaying)

    // Prohlídka (P1): aktivní profil se už přepnul, ale zastavení přehrávání ještě nedoběhlo → pozice
    // patří starému posluchači a nesmí se zapsat novému profilu.
    val activeUuid = profileRepository.activeProfile.value?.profileUuid?.takeIf { it.isNotBlank() }
    if (queueProfileUuid != null && activeUuid != null && activeUuid != queueProfileUuid) {
        // Prohlídka 19. 12.: ani čas poslechu — dopiš mezisoučet starému profilu a dál nepočítej.
        listenStats.tick(null, false, 1f)
        return
    }
    listenStats.tick(listenItemNow(), c.isPlaying, c.playbackParameters.speed)
    // Vlastní přepnutí ještě nedoběhlo → přehrávač hlásí odcházející položku, identita už je nová.
    if (!consistent) return

    // L2b: periodicky ulož pozici DIRECT epizody (RSS/YT) do lokálního resume storu (ekvivalent
    // serverového ABS progresu). Throttle ~4 s, ať netlučeme do SharedPreferences každých 500 ms.
    val ep = currentEpisode
    // BUG (2026-09-29, emu důkaz): pozastavené audio (po „Přepnout na video") ukládalo dál každé 4 s
    // svou STAROU pozici do SDÍLENÉ pozice epizody → přepisovalo, kam došlo video (tak zmizelo
    // userovo 17:52). Ukládej, když audio hraje, NEBO když se pozice od posledního vlastního zápisu
    // změnila (ruční posun v pauze) — stojící audio se stejnou pozicí už nic nepřepíše.
    if (ep?.direct != null && ep.episodeId.isNotBlank() && (c.isPlaying || pos != lastDirectSavedPos)) {
        val now = System.currentTimeMillis()
        if (now - lastDirectSaveMs >= DIRECT_SAVE_INTERVAL_MS) {
            lastDirectSaveMs = now
            lastDirectSavedPos = pos
            resumeStore.save(ep.episodeId, pos, bookDurationMs)
        }
    } else if (ep == null) {
        // Dětský telefon (2026-11-19, revize): zapisuj i při SERVEROVÉ session stažené knihy — když
        // uprostřed poslechu vypadne síť, `syncProgress` jen zaloguje chybu a poslech by se neuložil
        // nikam. Lokální záznam pak odešle `AudiobookDownloadManager.pushOfflineProgress`.
        // User (2026-08-16 17:38/17:56, „offline nezaznamenává změny") — audiokniha bez ABS
        // session = buď čistě lokální (offline) přehrání stažené knihy, nebo právě dočasně
        // offline stažení (viz `AudiobookDownloadManager.downloadLocked` — session se hned
        // zavírá). `updateLocalProgress` je no-op, pokud kniha není stažená, takže druhý případ
        // nic nezapíše. Stejný throttle jako u direct epizod (sdílený `lastDirectSaveMs`, hraje
        // vždy jen jedna položka najednou).
        // Codex sweep 2026-10-12: po dohrání (STATE_ENDED) a ve stojící pauze NEzapisuj — dřív
        // periodický zápis `isFinished = false` přepsal dokončení z [onPlaybackEnded].
        val itemId = _state.value.currentItemId
        if (localBookProgress && !itemId.isNullOrBlank() && c.playbackState != Player.STATE_ENDED &&
            (c.isPlaying || pos != lastDirectSavedPos)
        ) {
            val now = System.currentTimeMillis()
            if (now - lastDirectSaveMs >= DIRECT_SAVE_INTERVAL_MS) {
                lastDirectSaveMs = now
                lastDirectSavedPos = pos
                audiobookDownloads.updateLocalProgress(itemId, posSec, isFinished = false)
            }
        }
    }
}

/**
 * Viz [ownedMediaIds]: hraje-li cizí položka, stará identita (díl, kniha, kapitoly, časovač konce) se zahodí.
 * false = identita a přehrávač se právě rozcházejí (vlastní přepnutí čeká) → nic nezapisovat.
 */
private fun AudiobookPlayerConnection.dropForeignItem(c: MediaController): Boolean {
    val playing = c.currentMediaItem?.mediaId ?: return true
    if (ownedMediaIds.isEmpty()) return true
    if (playing in ownedMediaIds) { ownSwitchSince = 0L; return true }
    if (ownSwitchSince != 0L && System.currentTimeMillis() - ownSwitchSince < OWN_SWITCH_TIMEOUT_MS) return false
    ownSwitchSince = 0L
    Timber.i("[Listen] přehrávání převzala jiná cesta ($playing) — stará položka se už nezapisuje")
    ownedMediaIds = emptySet()
    currentEpisode = null
    localBookProgress = false
    playingAsKid = false
    sleepEndChapterMs = null
    sleepEndOfEpisode = false
    _chapters.value = emptyList()
    bookTitle = ""
    bookAuthor = null
    _state.update { it.copy(currentItemId = null, currentEpisodeId = null, isPodcastEpisode = false, sleepAtEnd = false, book = null, narrator = null, showTitle = null) }
    return true
}
