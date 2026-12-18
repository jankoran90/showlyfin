package com.github.jankoran90.showlyfin.feature.listen.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.resume.VideoResumeStore
import com.github.jankoran90.showlyfin.data.abs.AbsPreferences
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager
import com.github.jankoran90.showlyfin.data.abs.download.EpisodeDownloadManager
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlayback
import com.github.jankoran90.showlyfin.data.abs.model.Chapter
import com.github.jankoran90.showlyfin.feature.listen.service.AudiobookPlayerService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Most mezi UI a [AudiobookPlayerService]. Drží jeden [MediaController] (sdílený fullscreen
 * playerem i mini-playerem), publikuje [PlayerState] (poll 500 ms + Player listener) a
 * forwarduje příkazy. Kapitoly aktuální knihy drží zvlášť pro skip ◀▶ a název kapitoly.
 * Pro podcasty drží frontu epizod (auto-advance + auto mark-finished na konci).
 */
@Singleton
class AudiobookPlayerConnection @Inject constructor(
    @param:ApplicationContext internal val context: Context,
    private val repo: AbsRepository,
    internal val prefs: AbsPreferences,
    private val downloads: EpisodeDownloadManager,
    private val audiobookDownloads: AudiobookDownloadManager,
    private val resumeStore: DirectResumeStore,
    // BUG (2026-09-04, user „ve frontě když obnovím přehrávání tak se pustí jen audio a od začátku
    // vůbec nenavaže"): epizoda sledovaná jako VIDEO má pozici jen tady, `resumeStore` (audio) o ní
    // nevěděl — poslech proto vždycky startoval od 0. Viz [VideoResumeStore] dokumentace.
    private val videoResumeStore: VideoResumeStore,
    private val profileRepository: ProfileRepository,
    // Stažené direct díly (RSS/YT/ČT): fronta mohla vzniknout dřív, než stažení doběhlo (síťová URL) —
    // při spuštění se proto lokální soubor dohledá VŽDY (Codex review 2026-10-12, offline fronta dětí).
    private val offline: com.github.jankoran90.showlyfin.data.offline.OfflineDownloadManager,
    /** AMPHORA F4: spánek, zesílení pro pořad, rychlost (extension funkce v PlayerExtras.kt). */
    internal val listenPrefs: ListenPlayerPrefs,
    /** AMPHORA F8 (CH2): statistiky poslechu (opravdu přehraný čas, viz [ListenStatsHook]). */
    private val listenStats: com.github.jankoran90.showlyfin.feature.listen.stats.ListenStatsStore,
    /** FOLIANT ZD3: nahrávka z fóra se po N min poslechu sama uloží do knihovny. */
    private val forumAutoSave: com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSave,
    /** User 14:12: po návratu signálu poslat stav poslechu, i když už nehraje. */
    networkReturnSync: NetworkReturnSync,
) {
    // Internal (ne private) = čtou/píší je extension funkce fronty v AudiobookPlayerQueue.kt.
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** L2b: throttle pro periodický zápis resume pozice direct epizod (RSS/YT) z [pushState]. */
    private var lastDirectSaveMs = 0L
    private var lastDirectSavedPos = -1L

    internal var controller: MediaController? = null
    /** Příkazy čekající na připojení controlleru — VŠECHNY v pořadí (dřív jen poslední, Codex sweep 2026-10-12). */
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var connecting = false
    private var pollJob: Job? = null
    /** AMPHORA F4: minutový spánek se ztišením, otřesem a „usnul jsi v…“. */
    private var lastFailedItem: String? = null
    private val sleep = SleepTimerEngine(context, scope, listenPrefs, sleepHost())

    // Tester 2026-12-18 (P1): po studeném startu byl swipe ve Frontě mrtvý, dokud se nepřipojil přehrávač (gesta
    // byla 0 = vypnuto) → nastavení gest a zobrazení načíst už do výchozího stavu.
    internal val _state = MutableStateFlow(
        PlayerState(
            skipSeconds = prefs.skipSeconds,
            showRemainingTime = prefs.showRemainingTime,
            showSpeedButton = prefs.showSpeedButton,
            showSleepButton = prefs.showSleepButton,
            queueSwipeAction = prefs.queueSwipeAction,
            queueSwipeLeft = prefs.queueSwipeLeft,
            queueSwipeRight = prefs.queueSwipeRight,
        ),
    )
    val state = _state.asStateFlow()

    private val _chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapters = _chapters.asStateFlow()

    /** Fronta podcastových epizod. Naplní se reaktivně (viz init) — per profil, ne natvrdo při konstrukci. */
    internal val _queue = MutableStateFlow<List<QueuedEpisode>>(emptyList())
    val queue = _queue.asStateFlow()

    /** Profil, jehož frontu [_queue] právě drží — [setQueue]/persistQueue z AudiobookPlayerQueue.kt
     * potřebují vědět, do kterého per-profil slotu zapsat (internal = čtou ho extension funkce). */
    internal var queueProfileUuid: String? = null

    /** Aktuálně hraná podcast epizoda (null = audiokniha → bez fronty/auto-mark). */
    internal var currentEpisode: QueuedEpisode? = null
    private var advancing = false

    init {
        networkReturnSync.start()
        // PROFIL (2026-08-16, user „vse per profile") — fronta přehrávání byla GLOBÁLNÍ napříč
        // profily (Nel by po přepnutí uviděla rozehrané věci Honzy). AudiobookPlayerConnection je
        // @Singleton (přežije i re-create Activity při přepnutí profilu), takže se sama nepřenačte —
        // musí se aktivně přihlásit k odběru aktivního profilu, vzor [DirectResumeStore.activeUuidFlow].
        scope.launch {
            profileRepository.activeProfile.collect { profile ->
                val uuid = profile?.profileUuid?.takeIf { it.isNotBlank() } ?: return@collect
                // Reálné PŘEPNUTÍ (ne první start appky) → zastav přehrávání, ať se nová identita
                // neocitne uprostřed cizí epizody. Frontu STARÉHO profilu tím nemažeme (jen playback).
                if (queueProfileUuid != null && queueProfileUuid != uuid) {
                    stopPlaybackForProfileSwitch()
                }
                // Prohlídka (P2): opětovné zveřejnění TÉHOŽ profilu (PIN, úprava) frontu nepřenačítá — s vypnutým
                // „Pamatovat frontu“ by z úložiště přišla prázdná a fronta by za běhu zmizela.
                val sameProfile = queueProfileUuid == uuid
                queueProfileUuid = uuid
                if (!sameProfile) _queue.value = loadPersistedQueue(prefs, uuid, profile.isDefault)
            }
        }
    }

    /** Zastaví přehrávání a vyprázdní stav BEZ zápisu do perzistované fronty (ta patří starému
     * profilu a zůstává netknutá — na rozdíl od [clearAll], což je uživatelská akce „vyprázdnit"). */
    private fun stopPlaybackForProfileSwitch() {
        cancelSleepTimers()
        startGen++
        ownedMediaIds = emptySet()
        episodeStartJob?.cancel() // rozběhnutý start ABS epizody starého profilu nesmí doběhnout (Codex sweep)
        withController { c -> c.stop(); c.clearMediaItems() }
        currentEpisode = null
        _chapters.value = emptyList()
        _state.value = PlayerState()
    }

    /** Vysune právě načtenou položku z přehrávače (mini-lišta zmizí), fronta zůstává. Pořadí je
     * záměrně OPAČNÉ než výš: služba při zastavení ukládá pozici (onIsPlayingChanged → syncNow) —
     * s už prázdným playerem nemá co uložit, takže nevrátí právě ukončenou položku do „Pokračovat". */
    internal fun ejectCurrent() {
        cancelSleepTimers()
        withController { c -> c.clearMediaItems(); c.stop() }
        currentEpisode = null
        _chapters.value = emptyList()
        _state.value = PlayerState()
    }

    // Stabilní titul/autor knihy — drží se mimo MediaItem metadata, protože systémovou metadata titulek
    // (notifikace + Android Auto) přepisujeme na PRÁVĚ HRANOU KAPITOLU. In-app UI tak ukáže titul knihy
    // velkým písmem + kapitolu zvlášť, kdežto lišta systému ukáže kapitolu (dřív se duplikoval titul).
    private var bookTitle: String = ""
    private var bookAuthor: String? = null

    /**
     * Prohlídka přehrávače 2026-12-18 (P0): mediaId položek, které spustila appka ([playBook]/[playDirect]).
     * Převezme-li přehrávání jiná cesta (Android Auto přes `onSetMediaItems` ve službě), hraje položka mimo
     * tuhle sadu a [currentEpisode]/[PlayerState.currentItemId] patří STARÉ položce → zápis pozice by přepsal
     * starý díl pozicí nového. [pushState] to pozná a starou identitu zahodí (pozici nové ukládá služba).
     */
    private var ownedMediaIds: Set<String> = emptySet()

    /**
     * Revize kola 2 (P1): od nastavení [ownedMediaIds] do chvíle, kdy přehrávač nové položky opravdu hlásí,
     * hraje ještě odcházející položka — to NENÍ převzetí jinou cestou. Čas začátku čekání (0 = nečeká se);
     * po [OWN_SWITCH_TIMEOUT_MS] bez potvrzení se to bere jako převzetí.
     */
    private var ownSwitchSince = 0L

    /**
     * Prohlídka přehrávače 2026-12-18 (P1): generace startu. Každý start, vymazání i přepnutí profilu ji zvýší;
     * pozdní síťový start (ABS díl z fronty, pokračování pořadu) přehraje jen tehdy, když se mezitím nic jiného
     * nespustilo — jinak by přebil volbu usera nebo zapsal díl do fronty jiného profilu.
     */
    private var startGen = 0

    /**
     * Prohlídka přehrávače 2026-12-18 (P0): false = kniha hraje pod Matyho ABS účtem (asKid) → nezapisovat
     * lokální průběh stažené knihy (index stažených patří účtu dospělého, odeslal by se mu).
     */
    private var localBookProgress = true

    /** true = právě hraje kniha pod Matyho účtem (asKid) — obal v přehrávači otevře kartu v jeho režimu. */
    var playingAsKid = false
        private set

    /** Sleep „do konce kapitoly/epizody": cílový čas kapitoly (book ms) nebo -1 = do konce epizody. */
    private var sleepEndChapterMs: Long? = null
    private var sleepEndOfEpisode = false

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            pushState()
            if (player.playbackState == Player.STATE_ENDED) onPlaybackEnded()
        }
    }

    private fun ensureController() {
        if (controller != null || connecting) return // jediné rozběhnuté připojení, ne controller na každé volání
        connecting = true
        val token = SessionToken(context, ComponentName(context, AudiobookPlayerService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            connecting = false
            val c = runCatching { future.get() }.getOrNull()
            if (c == null) { pending.clear(); return@addListener }
            controller = c
            c.addListener(playerListener)
            startPolling()
            val blocks = pending.toList()
            pending.clear()
            blocks.forEach { it(c) }
            pushState()
        }, ContextCompat.getMainExecutor(context))
    }

    /**
     * Revize F8: služba ji volá při startu hraní, aby statistiky poslechu (tik v [pushState]) běžely i
     * když přehrávání spustilo Android Auto nebo sluchátka bez otevřené appky.
     */
    fun ensureAttached() = withController { }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else { pending += block; ensureController() }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (true) {
                pushState()
                delay(500)
            }
        }
    }

    private fun pushState() {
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
                durationMs = bookDurationMs.takeIf { d -> d > 0 } ?: it.durationMs,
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

        listenStats.tick(listenItemNow(), c.isPlaying, c.playbackParameters.speed)
        forumAutoSave.tick(currentEpisode?.episodeId, c.isPlaying)

        // Prohlídka (P1): aktivní profil se už přepnul, ale zastavení přehrávání ještě nedoběhlo → pozice
        // patří starému posluchači a nesmí se zapsat novému profilu.
        val activeUuid = profileRepository.activeProfile.value?.profileUuid?.takeIf { it.isNotBlank() }
        if (queueProfileUuid != null && activeUuid != null && activeUuid != queueProfileUuid) return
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
    private fun dropForeignItem(c: MediaController): Boolean {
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
        _state.update { it.copy(currentItemId = null, currentEpisodeId = null, isPodcastEpisode = false, sleepAtEnd = false) }
        return true
    }

    private fun sessionId(extras: Bundle?): String? = extras?.getString(AudiobookPlayerService.KEY_SESSION_ID)

    fun playBook(
        pb: AbsPlayback,
        fromStart: Boolean,
        startOverrideSec: Double? = null,
        episode: QueuedEpisode? = null,
        itemId: String? = null,
        /** false = jen připravit (klep na miniplayer ve frontě), nepřehrávat. */
        play: Boolean = true,
        /** false = kniha pod jiným ABS účtem (Maty) → bez lokálního průběhu stažené knihy (viz [localBookProgress]). */
        localProgress: Boolean = true,
    ) {
        startGen++
        currentEpisode = episode
        localBookProgress = localProgress
        playingAsKid = !localProgress
        ownedMediaIds = pb.tracks.mapTo(HashSet()) { "${pb.sessionId}_${it.index}" }
        ownSwitchSince = System.currentTimeMillis()
        // Časovač „do konce kapitoly / epizody“ patří odcházející položce (prohlídka P1).
        clearEndTimers()
        // Podcast epizoda zůstává ve frontě (highlight „hraje") — manuální přeskok ji NEodebírá,
        // odejde až přirozeným dohráním. Když ve frontě ještě není (spuštěná z detailu), přidej ji nahoru.
        if (episode != null) queueOrRefresh(episode)
        _chapters.value = pb.chapters
        bookTitle = pb.title
        bookAuthor = pb.author
        _state.update {
            it.copy(
                isActive = true, title = pb.title, author = pb.author, coverUrl = pb.coverUrl,
                narrator = pb.narrator, seriesName = pb.seriesName, seriesSequence = pb.seriesSequence,
                isOfflineCopy = pb.sessionId.isEmpty(),
                guest = episode?.guest,
                durationMs = (pb.durationSec * 1000).toLong(),
                isPodcastEpisode = episode != null,
                currentItemId = itemId ?: episode?.itemId,
                currentEpisodeId = episode?.episodeId,
            )
        }
        withController { c ->
            // Persist pozici ODCHÁZEJÍCÍ položky PŘED přepnutím média — jinak rychlé přepínání
            // (klik tam/zpět) ztratí progres, protože periodický sync (15 s) ani pauza neproběhnou.
            val outExtras = c.currentMediaItem?.mediaMetadata?.extras
            val outSession = outExtras?.getString(AudiobookPlayerService.KEY_SESSION_ID)
            if (!outSession.isNullOrBlank() && outSession != pb.sessionId) {
                val outDur = outExtras.getDouble(AudiobookPlayerService.KEY_DURATION_SEC)
                val outPos = bookPosMs(c) / 1000.0
                scope.launch { repo.syncProgress(outSession, outPos, 0.0, outDur) }
            } else if (outSession.isNullOrBlank()) {
                // L2b: odcházející DIRECT epizoda (RSS/YT) → ulož resume pozici lokálně.
                saveOutgoingDirectResume(c, outExtras)
            }
            val artwork = pb.coverUrl?.let(Uri::parse)
            val items = pb.tracks.map { t ->
                val extras = Bundle().apply {
                    putString(AudiobookPlayerService.KEY_SESSION_ID, pb.sessionId)
                    putDouble(AudiobookPlayerService.KEY_DURATION_SEC, pb.durationSec)
                    putDouble(AudiobookPlayerService.KEY_TRACK_OFFSET_SEC, t.startOffsetSec)
                    putString(AudiobookPlayerService.KEY_BOOK_TITLE, pb.title)
                    pb.author?.let { putString(AudiobookPlayerService.KEY_BOOK_AUTHOR, it) }
                    putShowExtras(showKeyFor(episode, itemId), listenPrefs)
                    episode?.let { putString(AudiobookPlayerService.KEY_ABS_EPISODE_ID, it.episodeId) }
                }
                MediaItem.Builder()
                    .setUri(t.url)
                    .setMediaId("${pb.sessionId}_${t.index}")
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(pb.title)
                            .setArtist(pb.author)
                            .setArtworkUri(artwork)
                            .setExtras(extras)
                            .build(),
                    )
                    .build()
            }
            val startBookMs = when {
                startOverrideSec != null -> (startOverrideSec * 1000).toLong()
                fromStart -> 0L
                else -> (pb.startPositionSec * 1000).toLong()
            }.coerceAtLeast(0L)
            // BUG (2026-09-29): start pozice atomicky v setMediaItems — samostatný seek po něm mohla
            // session zpracovat dřív než samotné položky (viz [playDirect]) → start od 0.
            val offsetsMs = items.map { ((it.mediaMetadata.extras?.getDouble(AudiobookPlayerService.KEY_TRACK_OFFSET_SEC) ?: 0.0) * 1000).toLong() }
            val startIdx = offsetsMs.indexOfLast { it <= startBookMs + 1 }.coerceAtLeast(0)
            c.setMediaItems(items, startIdx, (startBookMs - (offsetsMs.getOrNull(startIdx) ?: 0L)).coerceAtLeast(0L))
            c.prepare()
            // Rychlost: výchozí z Nastavení (user 17:36 „rychlost vždy normální“), poslední jen na přání.
            c.setPlaybackSpeed(startSpeed(podcast = episode != null))
            c.playWhenReady = play
        }
    }

    /**
     * TUNER (SHW-62): přehraj přímou audio URL (YouTube podcast) přes stejný přehrávač jako ABS
     * podcasty — mini-player, notifikace, zámek, běh na pozadí, rychlost, sleep. BEZ ABS session
     * (KEY_SESSION_ID prázdný → service neskáče sync na ABS; žádný auto-mark/fronta).
     * [mediaId] např. "yt:<videoId>" (unikátní). [startMs] = resume pozice (zatím 0).
     */
    fun playDirect(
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
        bookTitle = title
        bookAuthor = author
        _state.update {
            it.copy(
                isActive = true, title = title, author = author, coverUrl = coverUrl, guest = episode?.guest,
                narrator = null, seriesName = null, seriesSequence = null, isOfflineCopy = false,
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
    }

    /** Pozice v čase CELÉ knihy = offset aktuálního souboru + pozice v něm. */
    internal fun bookPosMs(c: MediaController): Long {
        val offSec = c.currentMediaItem?.mediaMetadata?.extras
            ?.getDouble(AudiobookPlayerService.KEY_TRACK_OFFSET_SEC) ?: 0.0
        return (offSec * 1000).toLong() + c.currentPosition.coerceAtLeast(0L)
    }

    /** L2b: ulož resume pozici odcházející DIRECT epizody (RSS/YT). `mediaId` = `episodeKey` z VM. */
    private fun saveOutgoingDirectResume(c: MediaController, outExtras: Bundle?, incomingMediaId: String? = null) {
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

    /** Skok na pozici v čase celé knihy — najde správný soubor a posun v něm. */
    internal fun seekBook(c: MediaController, bookMs: Long) {
        val target = bookMs.coerceAtLeast(0L)
        val count = c.mediaItemCount
        if (count <= 1) { c.seekTo(target); return }
        var idx = 0
        for (i in 0 until count) {
            val offMs = ((c.getMediaItemAt(i).mediaMetadata.extras
                ?.getDouble(AudiobookPlayerService.KEY_TRACK_OFFSET_SEC) ?: 0.0) * 1000).toLong()
            if (offMs <= target + 1) idx = i else break
        }
        val idxOffMs = ((c.getMediaItemAt(idx).mediaMetadata.extras
            ?.getDouble(AudiobookPlayerService.KEY_TRACK_OFFSET_SEC) ?: 0.0) * 1000).toLong()
        c.seekTo(idx, (target - idxOffMs).coerceAtLeast(0L))
    }

    fun playPause() = withController { c ->
        if (c.isPlaying) c.pause() else { catchUpToSharedPosition(c); c.play() }
    }

    /** L2b: navázat přehrávání PRÁVĚ NAČTENÉ epizody (resume bez reloadu streamu). Idempotentní. */
    fun play() = withController { c -> if (!c.isPlaying) catchUpToSharedPosition(c); c.play() }

    /**
     * BUG (2026-09-29, emu důkaz): po „Přepnout na video" zůstane audio v pauze na staré pozici; video
     * mezitím posune SDÍLENOU pozici epizody dál. Obyčejné play() by rozjelo audio odtamtud a jeho
     * ukládání by pak přepsalo postup z videa. Před rozjezdem pozastavené direct epizody proto skoč na
     * sdílenou pozici, pokud je jinde než přehrávač (> 3 s; video, jiné zařízení).
     */
    private fun catchUpToSharedPosition(c: MediaController) {
        val key = currentEpisode?.takeIf { it.direct != null }?.episodeId?.takeIf { it.isNotBlank() } ?: return
        val shared = resumeStore.get(key)?.takeUnless { it.isFinished }?.posMs ?: return
        // Prohlídka (P1): vlastní zápis tohohle přehrávače (až 4 s starý, při 2× rychlosti 8 s audia) není
        // „pozice odjinud“ — skok zpět na něj po pauze+play by vrátil poslech o kus zpátky.
        if (shared == lastDirectSavedPos) return
        if (kotlin.math.abs(shared - c.currentPosition) > 3_000L) {
            c.seekTo(shared)
            lastDirectSavedPos = shared
        }
    }

    /** ADAPT (2026-09-04): zastav poslech beze ztráty fronty/pozice — např. při přepnutí na video verzi. */
    fun pause() = withController { it.pause() }

    /** [ms] je v čase celé knihy. */
    fun seekTo(ms: Long) = withController { c -> seekBook(c, ms); persistManualSeek(c) }

    fun seekBy(deltaMs: Long) = withController { c -> seekBook(c, bookPosMs(c) + deltaMs); persistManualSeek(c) }

    /**
     * Codex sweep 2026-10-12: ruční posun direct epizody ulož HNED — jinak Play do 4 s (throttle
     * ukládání) vrátil přehrávač přes [catchUpToSharedPosition] na starou uloženou pozici.
     */
    internal fun persistManualSeek(c: MediaController) {
        val ep = currentEpisode?.takeIf { it.direct != null && it.episodeId.isNotBlank() } ?: return
        val pos = bookPosMs(c)
        val durMs = ((c.currentMediaItem?.mediaMetadata?.extras?.getDouble(AudiobookPlayerService.KEY_DURATION_SEC) ?: 0.0) * 1000).toLong()
        resumeStore.save(ep.episodeId, pos, durMs)
        lastDirectSavedPos = pos
    }

    fun nextChapter() = withController { c ->
        val posSec = bookPosMs(c) / 1000.0
        val next = _chapters.value.firstOrNull { it.startSec > posSec + 1.0 }
        if (next != null) seekBook(c, (next.startSec * 1000).toLong())
    }

    fun prevChapter() = withController { c ->
        val posSec = bookPosMs(c) / 1000.0
        // do začátku aktuální kapitoly; pokud jsme < 3 s v ní, skoč na předchozí
        val current = _chapters.value.lastOrNull { it.startSec <= posSec }
        val target = if (current != null && posSec - current.startSec > 3.0) {
            current.startSec
        } else {
            _chapters.value.lastOrNull { it.startSec < (current?.startSec ?: posSec) - 0.1 }?.startSec ?: 0.0
        }
        seekBook(c, (target * 1000).toLong())
    }

    /** Skok na konkrétní kapitolu (čas celé knihy). Pro seznam kapitol v playeru. */
    fun seekToChapter(startSec: Double) = withController { seekBook(it, (startSec * 1000).toLong()) }

    fun setSpeed(speed: Float) = withController { c ->
        val s = speed.coerceIn(0.5f, 3.5f)
        c.setPlaybackSpeed(s)
        if (listenPrefs.rememberLastSpeed) {
            if (_state.value.isPodcastEpisode) prefs.lastPodcastSpeed = s else prefs.lastBookSpeed = s
        }
    }

    /** Sleep timer v minutách; null = zrušit. */
    fun setSleepTimer(minutes: Int?) {
        // minutový časovač přebíjí „do konce kapitoly/epizody"
        sleepEndChapterMs = null
        sleepEndOfEpisode = false
        _state.update { it.copy(sleepAtEnd = false) }
        if (minutes == null || minutes <= 0) sleep.cancel() else sleep.start(minutes)
    }

    /** Revize F4: vyprázdnění přehrávače / přepnutí profilu ruší i spánek (jinak by uspal novou položku). */
    /** Časovač „do konce kapitoly / epizody“ zruší při spuštění jiné položky (prohlídka P1); minutový běží dál. */
    private fun clearEndTimers() {
        if (sleepEndChapterMs == null && !sleepEndOfEpisode) return
        sleepEndChapterMs = null
        sleepEndOfEpisode = false
        _state.update { it.copy(sleepAtEnd = false) }
    }

    private fun cancelSleepTimers() {
        sleepEndChapterMs = null
        sleepEndOfEpisode = false
        sleep.cancel()
        _state.update { it.copy(sleepAtEnd = false) }
    }

    private fun sleepHost() = object : SleepTimerEngine.Host {
        override fun onMinutesLeft(minutes: Int?) = _state.update { it.copy(sleepMinutesLeft = minutes) }
        override fun pausePlayback() { controller?.pause() }
        override fun setVolume(volume: Float) { controller?.volume = volume }
        override fun currentPosition(): Pair<String, Long>? {
            val c = controller ?: return null
            return wakeKey()?.let { it to bookPosMs(c) }
        }
    }

    /** Sleep „do konce kapitoly" (audiokniha) nebo „do konce epizody" (podcast). */
    fun setSleepEndOfCurrent() = withController { c ->
        sleep.cancel()
        if (_state.value.isPodcastEpisode) {
            sleepEndChapterMs = null
            sleepEndOfEpisode = true
        } else {
            val posSec = bookPosMs(c) / 1000.0
            val chapterEndSec = _chapters.value.firstOrNull { posSec >= it.startSec && posSec < it.endSec }?.endSec
            sleepEndChapterMs = ((chapterEndSec ?: (state.value.durationMs / 1000.0)) * 1000).toLong()
            sleepEndOfEpisode = false
        }
        _state.update { it.copy(sleepAtEnd = true) }
    }

    // ──────────────────────────── Fronta epizod ────────────────────────────
    // Perzistence + list-operace fronty (setQueue/enqueue/removeFromQueue/moveQueueItem/…) jsou
    // extension funkce v AudiobookPlayerQueue.kt (anti-monolit). Tady zůstává přehrávací jádro.

    /** Vymaže CELOU frontu včetně aktuálně přehrávaného → přehrávač zůstane prázdný (neaktivní). */
    fun clearAll() {
        cancelSleepTimers()
        startGen++
        ownedMediaIds = emptySet()
        episodeStartJob?.cancel() // prohlídka (P1): rozběhnutý start dílu by po vymazání frontu znovu naplnil
        withController { c ->
            c.stop()
            c.clearMediaItems()
        }
        currentEpisode = null
        _chapters.value = emptyList()
        setQueue(emptyList())
        _state.value = PlayerState()
    }

    /**
     * LEVER (SHW-61): sjednocené spuštění položky fronty bez ohledu na typ zdroje — RSS/YouTube
     * (`direct`) přes přímou URL ([playDirect]), klasická ABS epizoda přes ABS play session.
     */
    /** [startOverrideMs] = start z daného místa (záložka), jinak navázání na uloženou pozici. */
    private fun startEpisode(episode: QueuedEpisode, startOverrideMs: Long? = null, play: Boolean = true) {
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

    private var episodeStartJob: Job? = null

    /** Přehraj konkrétní epizodu z fronty hned (klik v seznamu). NEodebírá ji z fronty. */
    fun playQueued(episode: QueuedEpisode) = startEpisode(episode)

    /**
     * Klep na miniplayer v režimu fronty: díl jen připravit (pozice, obal) a otevřít přehrávač, NEpřehrávat
     * (user 2026-12-15 05:27 „ať se hned nepřehrává, ale jen vejde do přehrávače“).
     */
    fun prepareQueued(episode: QueuedEpisode) = startEpisode(episode, play = false)

    /** AMPHORA F5: díl od daného místa (záložka). */
    fun playEpisodeAt(episode: QueuedEpisode, startMs: Long) = startEpisode(episode, startMs.coerceAtLeast(0L))

    /** Přehraj přímou RSS/YouTube epizodu HNED + zařaď do fronty (auto-advance). Vstup z VM. */
    fun playDirectEpisode(episode: QueuedEpisode) = startEpisode(episode)

    /** Přeskoč na další epizodu ve frontě za aktuální (skip ▶). No-op když žádná není. */
    fun playNextInQueue() {
        val q = _queue.value
        val idx = currentIndex()
        val next = if (idx >= 0) q.getOrNull(idx + 1) else q.firstOrNull()
        if (next != null) playQueued(next)
    }

    /** Přeskoč na předchozí epizodu ve frontě (skip ◀). Když žádná není, skoč na začátek aktuální. */
    fun playPrevInQueue() {
        val q = _queue.value
        val idx = currentIndex()
        val prev = if (idx > 0) q.getOrNull(idx - 1) else null
        if (prev != null) playQueued(prev) else withController { seekBook(it, 0) }
    }

    /**
     * Konec přehrávání podcast epizody. Dle nastavení: označ dokončenou, smaž stažení, přehraj
     * další z fronty / pokračuj dalšími epizodami podcastu. U audioknihy ([currentEpisode] == null)
     * frontu/auto-advance neřešíme (knihy nemají), jen OFFLINE dohrání zapíšeme lokálně (viz níže).
     */
    private fun onPlaybackEnded() {
        if (advancing) return
        // Prohlídka (P2): user už mezitím zvolil jiný díl a jeho síťový start běží → dohrání starého ho nepřebije.
        if (episodeStartJob?.isActive == true) return
        listenItemNow()?.let(listenStats::markFinished)
        val ended = currentEpisode
        if (ended == null) {
            // Audiokniha (ne epizoda) dohrána offline — server o tom neví (offline session nemá
            // periodický sync), zapiš lokálně, ať appka nezůstane myslet, že je rozposlouchaná od
            // začátku (viz [pushState] výše, stejný vzor).
            val itemId = _state.value.currentItemId
            val extras = controller?.currentMediaItem?.mediaMetadata?.extras
            // I při serverové session (viz [pushState]) — výpadek sítě by jinak dohrání ztratil.
            // Matyho účet (asKid) ne — lokální index patří dospělému (prohlídka P0).
            if (localBookProgress && !itemId.isNullOrBlank()) {
                val durSec = extras?.getDouble(AudiobookPlayerService.KEY_DURATION_SEC) ?: 0.0
                audiobookDownloads.updateLocalProgress(itemId, durSec, isFinished = true)
            }
            return
        }
        advancing = true
        currentEpisode = null

        // ABS-specifické operace jen u ABS epizod (RSS/YT `direct` nemá ABS server stav ani stažení).
        if (ended.direct == null) {
            if (prefs.autoMarkFinished) {
                scope.launch { repo.setEpisodeFinished(ended.itemId, ended.episodeId, true) }
            }
            if (prefs.deleteDownloadAfterFinish && downloads.localFile(ended.episodeId) != null) {
                downloads.delete(ended.episodeId)
            }
        } else {
            // L2b: direct epizoda dohraná → označ poslechnuto (Domů dohrané filtruje přes isFinished).
            // Dřív `clear()` = značka „poslechnuto" zmizela (Codex sweep 2026-10-12).
            resumeStore.markFinished(ended.episodeId)
        }

        // Sleep „do konce epizody" → zastav, nepokračuj.
        if (sleepEndOfEpisode) {
            sleepEndOfEpisode = false
            _state.update { it.copy(sleepAtEnd = false) }
            advancing = false
            return
        }
        // Dohraná epizoda přirozeně odejde z fronty; další = ta, co byla hned za ní.
        val q = _queue.value
        val endedIdx = q.indexOfFirst { it.episodeId == ended.episodeId }
        val next = if (endedIdx >= 0) q.getOrNull(endedIdx + 1) else q.firstOrNull()
        setQueue(q.filterNot { it.episodeId == ended.episodeId })

        if (!prefs.autoAdvanceQueue) { advancing = false; return }

        if (next != null) {
            // Sjednocené spuštění (ABS i RSS/YT). currentEpisode je teď null → případný další
            // STATE_ENDED během přepnutí se v onPlaybackEnded zahodí; startEpisode nastaví nový.
            startEpisode(next)
            advancing = false
            return
        }

        // Fronta prázdná → volitelně pokračuj další nepřehranou epizodou téhož podcastu (jen ABS;
        // RSS/YT nemá serverový seznam navazujících epizod).
        if (ended.direct == null && prefs.continuePodcastAfterQueue) {
            val gen = ++startGen
            scope.launch {
                val detail = runCatching { repo.getPodcastDetail(ended.itemId) }.getOrNull()
                val nextEp = detail?.episodes?.firstOrNull { !it.isFinished && it.id != ended.episodeId }
                if (nextEp != null) {
                    val q = QueuedEpisode(nextEp.itemId, nextEp.id, nextEp.title, ended.coverUrl, nextEp.guest, nextEp.description, detail.podcast.title)
                    runCatching { repo.startEpisodePlayback(nextEp.itemId, nextEp.id) }
                        // Prohlídka (P1): mezitím jiný start / profil / vymazání → nepřebíjet.
                        .onSuccess { pb -> if (gen == startGen) playBook(pb, fromStart = false, episode = q, itemId = nextEp.itemId) }
                        .onFailure { Timber.w(it, "[Listen] pokračování podcastu selhalo") }
                }
                advancing = false
            }
            return
        }
        advancing = false
    }

    private companion object {
        /** L2b: minimální interval mezi zápisy resume pozice direct epizody (ms). */
        const val DIRECT_SAVE_INTERVAL_MS = 4_000L
        /** Vlastní přepnutí položky, které přehrávač do té doby nepotvrdí, se bere jako převzetí jinou cestou. */
        const val OWN_SWITCH_TIMEOUT_MS = 15_000L
    }
}
