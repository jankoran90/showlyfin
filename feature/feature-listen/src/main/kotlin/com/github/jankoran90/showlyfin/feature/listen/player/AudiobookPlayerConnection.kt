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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** Nejdelší pauza tiku, když nic nehraje a appka není vidět (N79): stav se jinak obnoví hned událostí přehrávače. */
private const val IDLE_TICK_MS = 5_000L
/** Po konci hraní ještě chvíli rychlý tik (revize N79 P2): dožene uložení pozice za 4s throttlem. */
private const val AFTER_PLAY_FAST_MS = 6_000L

/**
 * Most mezi UI a [AudiobookPlayerService]. Drží jeden [MediaController] (sdílený fullscreen
 * playerem i mini-playerem), publikuje [PlayerState] (poll 500 ms při hraní + Player listener) a
 * forwarduje příkazy. Kapitoly aktuální knihy drží zvlášť pro skip ◀▶ a název kapitoly.
 * Pro podcasty drží frontu epizod (auto-advance + auto mark-finished na konci).
 */
@Singleton
class AudiobookPlayerConnection @Inject constructor(
    @param:ApplicationContext internal val context: Context,
    internal val repo: AbsRepository,
    internal val prefs: AbsPreferences,
    internal val downloads: EpisodeDownloadManager,
    internal val audiobookDownloads: AudiobookDownloadManager,
    internal val resumeStore: DirectResumeStore,
    // BUG (2026-09-04, user „ve frontě když obnovím přehrávání tak se pustí jen audio a od začátku
    // vůbec nenavaže"): epizoda sledovaná jako VIDEO má pozici jen tady, `resumeStore` (audio) o ní
    // nevěděl — poslech proto vždycky startoval od 0. Viz [VideoResumeStore] dokumentace.
    internal val videoResumeStore: VideoResumeStore,
    internal val profileRepository: ProfileRepository,
    // Stažené direct díly (RSS/YT/ČT): fronta mohla vzniknout dřív, než stažení doběhlo (síťová URL) —
    // při spuštění se proto lokální soubor dohledá VŽDY (Codex review 2026-10-12, offline fronta dětí).
    internal val offline: com.github.jankoran90.showlyfin.data.offline.OfflineDownloadManager,
    /** AMPHORA F4: spánek, zesílení pro pořad, rychlost (extension funkce v PlayerExtras.kt). */
    internal val listenPrefs: ListenPlayerPrefs,
    /** AMPHORA F8 (CH2): statistiky poslechu (opravdu přehraný čas, viz [ListenStatsHook]). */
    internal val listenStats: com.github.jankoran90.showlyfin.feature.listen.stats.ListenStatsStore,
    /** FOLIANT ZD3: nahrávka z fóra se po N min poslechu sama uloží do knihovny. */
    internal val forumAutoSave: com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSave,
    /** N85: audiokniha z YouTube a dílo Rozhlasu se po N min poslechu samy přidají do knihovny. */
    internal val workAutoSave: com.github.jankoran90.showlyfin.feature.listen.books.parovani.WorkAutoSave,
    /** User 14:12: po návratu signálu poslat stav poslechu, i když už nehraje. */
    networkReturnSync: NetworkReturnSync,
    /** N11: kapitoly dlouhé audioknihy z YouTube podle časových značek v popisu videa. */
    internal val ytKapitoly: com.github.jankoran90.showlyfin.data.uploader.YtKapitolyRepository,
    internal val lastPlayedStore: LastPlayedStore,
) {
    // Internal (ne private) = čtou/píší je extension funkce fronty v AudiobookPlayerQueue.kt.
    internal val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** L2b: throttle pro periodický zápis resume pozice direct epizod (RSS/YT) z [pushState]. */
    internal var lastDirectSaveMs = 0L
    internal var lastDirectSavedPos = -1L

    internal var controller: MediaController? = null
    /** Příkazy čekající na připojení controlleru — VŠECHNY v pořadí (dřív jen poslední, Codex sweep 2026-10-12). */
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var connecting = false
    private var pollJob: Job? = null
    /**
     * N79 (moto g32 21. 12. PRILIS_ZDROJU: 7,9 s CPU za 5 min v uspané appce): tik po 500 ms při hraní,
     * načítání, chvíli po pauze a vždy, když je appka vidět (nastavení, zesílení, banner „Vrátit“ jdou jen
     * přes tik — revize P2). Jinak smyčka čeká na událost přehrávače (nejdéle [IDLE_TICK_MS]).
     */
    private val activeTick = MutableStateFlow(false)
    private var lastActiveAt = 0L
    private val memInfo = android.app.ActivityManager.RunningAppProcessInfo()

    private fun appVisible(): Boolean = runCatching {
        android.app.ActivityManager.getMyMemoryState(memInfo)
        memInfo.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }.getOrDefault(true)
    /** AMPHORA F4: minutový spánek se ztišením, otřesem a „usnul jsi v…“. */
    internal var lastFailedItem: String? = null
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

    internal val _chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapters = _chapters.asStateFlow()

    /** N80: díl z YouTube, pro který už se kapitoly načítaly ([ensureYtChapters] je nechce znovu). */
    internal var ytChaptersFor: String? = null

    /** Revize N80 (P1): díl z YouTube, jehož kapitoly jsou právě v [_chapters] (null = žádné z YouTube). */
    internal var ytChaptersShown: String? = null

    /** Fronta podcastových epizod. Naplní se reaktivně (viz init) — per profil, ne natvrdo při konstrukci. */
    internal val _queue = MutableStateFlow<List<QueuedEpisode>>(emptyList())
    val queue = _queue.asStateFlow()

    /** Katalog #25 OP1: poslední položka profilu pro mini přehrávač (LastPlayedTracking.kt). */
    internal val _lastPlayed = MutableStateFlow<LastPlayed?>(null)
    val lastPlayed = _lastPlayed.asStateFlow()

    /** Profil, jehož frontu [_queue] právě drží — [setQueue]/persistQueue z AudiobookPlayerQueue.kt
     * potřebují vědět, do kterého per-profil slotu zapsat (internal = čtou ho extension funkce). */
    internal var queueProfileUuid: String? = null

    /** Aktuálně hraná podcast epizoda (null = audiokniha → bez fronty/auto-mark). */
    internal var currentEpisode: QueuedEpisode? = null
    internal var advancing = false

    init {
        networkReturnSync.start()
        trackLastPlayed()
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
                if (!sameProfile) {
                    _queue.value = loadPersistedQueue(prefs, uuid, profile.isDefault)
                    _lastPlayed.value = lastPlayedStore.load(uuid)
                }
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
        ytChaptersFor = null
        ytChaptersShown = null
        _state.value = PlayerState()
    }

    /** Vysune právě načtenou položku z přehrávače (mini-lišta zmizí), fronta zůstává. Pořadí je
     * záměrně OPAČNÉ než výš: služba při zastavení ukládá pozici (onIsPlayingChanged → syncNow) —
     * s už prázdným playerem nemá co uložit, takže nevrátí právě ukončenou položku do „Pokračovat". */
    internal fun ejectCurrent() {
        forgetLastPlayed()
        cancelSleepTimers()
        withController { c -> c.clearMediaItems(); c.stop() }
        currentEpisode = null
        _chapters.value = emptyList()
        ytChaptersFor = null
        ytChaptersShown = null
        _state.value = PlayerState()
    }

    // Stabilní titul/autor knihy — drží se mimo MediaItem metadata, protože systémovou metadata titulek
    // (notifikace + Android Auto) přepisujeme na PRÁVĚ HRANOU KAPITOLU. In-app UI tak ukáže titul knihy
    // velkým písmem + kapitolu zvlášť, kdežto lišta systému ukáže kapitolu (dřív se duplikoval titul).
    internal var bookTitle: String = ""
    internal var bookAuthor: String? = null

    /**
     * Prohlídka přehrávače 2026-12-18 (P0): mediaId položek, které spustila appka ([playBook]/[playDirect]).
     * Převezme-li přehrávání jiná cesta (Android Auto přes `onSetMediaItems` ve službě), hraje položka mimo
     * tuhle sadu a [currentEpisode]/[PlayerState.currentItemId] patří STARÉ položce → zápis pozice by přepsal
     * starý díl pozicí nového. [pushState] to pozná a starou identitu zahodí (pozici nové ukládá služba).
     */
    internal var ownedMediaIds: Set<String> = emptySet()

    /**
     * Revize kola 2 (P1): od nastavení [ownedMediaIds] do chvíle, kdy přehrávač nové položky opravdu hlásí,
     * hraje ještě odcházející položka — to NENÍ převzetí jinou cestou. Čas začátku čekání (0 = nečeká se);
     * po [OWN_SWITCH_TIMEOUT_MS] bez potvrzení se to bere jako převzetí.
     */
    internal var ownSwitchSince = 0L

    /**
     * Prohlídka přehrávače 2026-12-18 (P1): generace startu. Každý start, vymazání i přepnutí profilu ji zvýší;
     * pozdní síťový start (ABS díl z fronty, pokračování pořadu) přehraje jen tehdy, když se mezitím nic jiného
     * nespustilo — jinak by přebil volbu usera nebo zapsal díl do fronty jiného profilu.
     */
    internal var startGen = 0

    /**
     * Prohlídka přehrávače 2026-12-18 (P0): false = kniha hraje pod Matyho ABS účtem (asKid) → nezapisovat
     * lokální průběh stažené knihy (index stažených patří účtu dospělého, odeslal by se mu).
     */
    internal var localBookProgress = true

    /** true = právě hraje kniha pod Matyho účtem (asKid) — obal v přehrávači otevře kartu v jeho režimu. */
    var playingAsKid = false
        internal set

    /** Sleep „do konce kapitoly/epizody": cílový čas kapitoly (book ms) nebo -1 = do konce epizody. */
    internal var sleepEndChapterMs: Long? = null
    internal var sleepEndOfEpisode = false

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            activeTick.value = player.isPlaying || player.playbackState == Player.STATE_BUFFERING
            pushState()
            controller?.let { ensureYtChapters(it) }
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
            ensureYtChapters(c)
        }, ContextCompat.getMainExecutor(context))
    }

    /**
     * Revize F8: služba ji volá při startu hraní, aby statistiky poslechu (tik v [pushState]) běžely i
     * když přehrávání spustilo Android Auto nebo sluchátka bez otevřené appky.
     */
    fun ensureAttached() = withController { }

    internal fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else { pending += block; ensureController() }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (true) {
                pushState()
                controller?.let { c -> activeTick.value = c.isPlaying || c.playbackState == Player.STATE_BUFFERING }
                val now = android.os.SystemClock.elapsedRealtime()
                if (activeTick.value) lastActiveAt = now
                if (activeTick.value || now - lastActiveAt < AFTER_PLAY_FAST_MS || appVisible()) delay(500)
                else withTimeoutOrNull(IDLE_TICK_MS) { activeTick.first { it } }
            }
        }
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
        ytChaptersFor = null
        ytChaptersShown = null
        bookTitle = pb.title
        bookAuthor = pb.author
        _state.update {
            it.copy(
                isActive = true, title = pb.title, author = pb.author, coverUrl = pb.coverUrl,
                narrator = pb.narrator, book = null, seriesName = pb.seriesName, seriesSequence = pb.seriesSequence,
                isOfflineCopy = pb.sessionId.isEmpty(),
                guest = episode?.guest, showTitle = episode?.podcastTitle,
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

    /** Pozice v čase CELÉ knihy = offset aktuálního souboru + pozice v něm. */
    internal fun bookPosMs(c: MediaController): Long {
        val offSec = c.currentMediaItem?.mediaMetadata?.extras
            ?.getDouble(AudiobookPlayerService.KEY_TRACK_OFFSET_SEC) ?: 0.0
        return (offSec * 1000).toLong() + c.currentPosition.coerceAtLeast(0L)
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
        if (next != null) { seekBook(c, (next.startSec * 1000).toLong()); persistManualSeek(c) }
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
        persistManualSeek(c)   // N11: kapitoly YouTube dílu — posun hned uložit (jinak by ho Play vrátil)
    }

    /** Skok na konkrétní kapitolu (čas celé knihy). Pro seznam kapitol v playeru. */
    fun seekToChapter(startSec: Double) = withController { seekBook(it, (startSec * 1000).toLong()); persistManualSeek(it) }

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
    internal fun clearEndTimers() {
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
        forgetLastPlayed()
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
        ytChaptersFor = null
        ytChaptersShown = null
        setQueue(emptyList())
        _state.value = PlayerState()
    }

    internal var episodeStartJob: Job? = null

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
}
