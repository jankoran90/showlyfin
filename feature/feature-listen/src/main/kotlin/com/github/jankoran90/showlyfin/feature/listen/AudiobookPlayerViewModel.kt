package com.github.jankoran90.showlyfin.feature.listen

import android.content.SharedPreferences
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.domain.resume.VideoResumeStore
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager
import com.github.jankoran90.showlyfin.data.abs.download.EpisodeDownloadManager
import com.github.jankoran90.showlyfin.data.uploader.UploaderRemoteDataSource
import com.github.jankoran90.showlyfin.data.uploader.youtubeVideoUrl
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.Bookmark
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.addAt
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.currentBookmarkKey
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.currentBookmarkTarget
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.clearPreviewIfIdle
import com.github.jankoran90.showlyfin.feature.listen.player.clearQueue
import com.github.jankoran90.showlyfin.feature.listen.player.moveQueueItem
import com.github.jankoran90.showlyfin.feature.listen.player.moveToFront
import com.github.jankoran90.showlyfin.feature.listen.player.moveAfterCurrent
import com.github.jankoran90.showlyfin.feature.listen.player.removeFromQueue
import com.github.jankoran90.showlyfin.feature.listen.player.removeFinishedFromQueue
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode
import dagger.hilt.android.lifecycle.HiltViewModel
import com.github.jankoran90.showlyfin.feature.listen.player.dismissWakeMark
import com.github.jankoran90.showlyfin.feature.listen.player.returnToWakeMark
import com.github.jankoran90.showlyfin.feature.listen.player.setShowBoost
import com.github.jankoran90.showlyfin.feature.listen.player.setSkipSilence
import com.github.jankoran90.showlyfin.feature.listen.player.preview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named

/**
 * Most fullscreen/mini playeru na sdílený [AudiobookPlayerConnection]. `open()` otevře ABS
 * play session (stream URL + uložená pozice + kapitoly) a předá ji connectionu.
 */
@HiltViewModel
class AudiobookPlayerViewModel @Inject constructor(
    private val repo: AbsRepository,
    private val connection: AudiobookPlayerConnection,
    private val downloadManager: EpisodeDownloadManager,
    private val audiobookDownloads: AudiobookDownloadManager,
    private val absPrefs: com.github.jankoran90.showlyfin.data.abs.AbsPreferences,
    private val accounts: com.github.jankoran90.showlyfin.data.abs.AbsAccountProgress,
    private val kidAccount: com.github.jankoran90.showlyfin.feature.listen.books.KidAbsAccount,
    // ADAPT (2026-09-04, user screenshot „chybí mi tam přepínač na verzi audio/video přímo ve
    // frontě... v tu chvíli zůstane čas poslechu jak je při přepínání"): přepnutí AUDIO→VIDEO
    // uprostřed poslechu, se zachováním pozice.
    private val uploaderDs: UploaderRemoteDataSource,
    private val videoResumeStore: VideoResumeStore,
    @Named("traktPreferences") private val prefs: SharedPreferences,
    private val sourcesRepo: com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository,
    kidsQueueGuard: com.github.jankoran90.showlyfin.feature.listen.kids.KidsQueueGuard,
    private val directResume: com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore,
    private val bookmarkStore: com.github.jankoran90.showlyfin.feature.listen.bookmarks.BookmarkStore,
    private val favoriteEpisodes: com.github.jankoran90.showlyfin.feature.listen.player.FavoriteEpisodesStore,
    private val warforum: com.github.jankoran90.showlyfin.data.uploader.warforum.WarforumRepository,
) : ViewModel() {

    /**
     * User 20. 12. („Pláň Tortilla … v now play nevidím proklik na Steinbecka, vše musí být s vazbou, jako album pod
     * umělcem“): kniha z fóra hraje jako díly feedu `wf:` bez autora → autor, čtenář a kniha ze serveru podle nahrávky.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val forumBook: kotlinx.coroutines.flow.StateFlow<com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording?> =
        connection.state
            .map { com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSave.recordingOf(it.currentEpisodeId) }
            .distinctUntilChanged()
            // Revize 2.0.13 (P2): při přepnutí nejdřív prázdno (ne autor předchozí knihy); výpadek sítě → zkusit znovu.
            .transformLatest { id ->
                emit(null)
                if (id == null) return@transformLatest
                for (wait in longArrayOf(0L, 15_000L, 60_000L, 300_000L)) {
                    if (wait > 0) kotlinx.coroutines.delay(wait)
                    warforum.item(id)?.let { emit(it); return@transformLatest }
                }
            }
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), null)

    // Tester 2026-11-19: odebraný díl Dětí z fronty / mini-přehrávače (hlídač je singleton, start jen jednou).
    init { kidsQueueGuard.start() }

    /**
     * 2026-12-18 (user: díl „Pod cylindrem" → ťuk na obal = „Nepodařilo se načíst epizody kanálu"):
     * starší položky fronty z nesledovaného kanálu nesou místo ref jeho NÁZEV a [sourceRef] ho nepřeloží.
     * Kanál dílu dohledáme předem z `yt:<id>` (`/yt_video_info` → channel_id, repo cache), ať je
     * ťuk okamžitý. Klíč = epizoda, hodnota = ref kanálu.
     */
    private val ytChannelRefs = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Před init blokem níž (ten ji čte hned při startu sběru).
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    init {
        viewModelScope.launch {
            connection.state
                .map { it.currentEpisodeId to it.currentItemId }
                .distinctUntilChanged()
                .collect { (epId, itemId) ->
                    // Prohlídka 2026-12-19: chyba startu platí jen do změny hrané položky (VM je sdílený
                    // pro celou aktivitu — jinak by „nepodařilo se spustit“ zakrylo přehrávač natrvalo).
                    if (itemId != null) _error.value = null
                    resolveYtChannel(epId, itemId)
                }
        }
    }

    private suspend fun resolveYtChannel(epId: String?, itemId: String?) {
        if (epId == null || !epId.startsWith("yt:") || itemId.isNullOrBlank() || ytChannelRefs.containsKey(epId)) return
        if (YT_REF_LIKE.matches(itemId) || sourceRef("youtube", itemId) != itemId) return
        val ref = runCatching { sourcesRepo.resolveYoutubeEpisode(epId.removePrefix("yt:")) }.getOrNull()
            ?.sourceKey?.substringAfter(':')?.takeIf { it.isNotBlank() } ?: return
        ytChannelRefs[epId] = ref
    }

    val state = connection.state
    val chapters = connection.chapters
    val queue = connection.queue

    /** Jednotné zobrazení epizody ve frontě (stejné jako v detailu; z nastavení). */
    val episodeDisplay: com.github.jankoran90.showlyfin.feature.listen.ui.EpisodeDisplaySettings
        get() = com.github.jankoran90.showlyfin.feature.listen.ui.EpisodeDisplaySettings(
            titleLines = absPrefs.episodeTitleLines,
            descriptionLines = absPrefs.episodeDescriptionLines,
            highlightGuest = absPrefs.highlightGuest,
            fontScale = absPrefs.episodeFontScale,
        )

    private val _kidNotice = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** F8: jednorázová hláška pro Domů (police Pokračovat děti), přehrávač se při ní neotevírá. */
    val kidNotice = _kidNotice.asSharedFlow()
    private val _notice = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** Jednorázová hláška k akci ve frontě (Fronta, přehrávač) — toast. */
    val notice = _notice.asSharedFlow()

    private var openedFor: String? = null

    /**
     * PERCH (SHW-69): kam vede klik na cover v přehrávači = seznam dílů RODIČOVSKÉHO pořadu/knihy
     * právě hrané epizody. Typ + identifikátor odvodíme ze stavu connectionu (sdílený napříč zdroji):
     *  - `currentEpisodeId` `rss:…` → RSS/NaVýbornou (itemId = feedUrl), `yt:…` → YouTube (itemId = handle)
     *  - jinak ABS audiokniha. (ABS podcasty už nepoužíváme — podcasty jedou přes RSS/YT/NaVýbornou;
     *    větev [ListenSourceTarget.Podcast] je tu jen jako defenzivní fallback.)
     * Title (jen fallback nadpis, obrazovka si název dotáhne z feedu) = autor/pořad, jinak titulek epizody.
     */
    fun currentSourceTarget(): ListenSourceTarget? {
        val s = connection.state.value
        val itemId = s.currentItemId?.takeIf { it.isNotBlank() } ?: return null
        val title = s.author?.takeIf { it.isNotBlank() } ?: s.title
        val epId = s.currentEpisodeId
        return when {
            // RESONANCE (SHW-81): offline hraná epizoda (lokální soubor) → offline detail pořadu,
            // ne ABS/online (to by bez sítě hlásilo „nepodařilo se načíst epizody"). title = pořad.
            itemId == "offline" -> ListenSourceTarget.Offline(title, episodeKey = epId)
            epId != null && epId.startsWith("rss:") -> ListenSourceTarget.Rss(sourceRef("rss", itemId), title, episodeKey = epId)
            epId != null && epId.startsWith("yt:") ->
                ListenSourceTarget.Youtube(ytChannelRefs[epId] ?: sourceRef("youtube", itemId), title, episodeKey = epId)
            // Dřív ČT díl spadl do větve Podcast (ABS) → u dětí pojistka nic neotevřela.
            epId != null && epId.startsWith("ctv:") -> ListenSourceTarget.Ctv(sourceRef("ctv", itemId), title, episodeKey = epId)
            s.isPodcastEpisode -> ListenSourceTarget.Podcast(itemId)
            else -> ListenSourceTarget.Audiobook(itemId, asKid = connection.playingAsKid)
        }
    }

    /**
     * 2026-10-13 (emulátor): starší položky fronty z Domů nesou místo ID zdroje jeho NÁZEV („Po jedné
     * stopě") → přelož název na ref známého zdroje, jinak ponech (feed URL / handle / ID projdou beze změny).
     */
    private fun sourceRef(type: String, itemId: String): String {
        val sources = sourcesRepo.sources.value.filter { it.type == type }
        if (sources.any { it.ref == itemId }) return itemId
        return sources.firstOrNull { it.title.equals(itemId, ignoreCase = true) }?.ref ?: itemId
    }

    private val baseUrl get() = prefs.getString("uploader_base_url", "") ?: ""
    private val cookie get() = prefs.getString("uploader_session_cookie", "") ?: ""

    /** ADAPT — true jen pro YouTube/ČT direct epizody (`yt:`/`ctv:` klíč); RSS video jde jen přes
     *  jfItemId, ten fronta nenese, přepínač se proto u RSS nenabízí (zůstává jen na zdrojové obrazovce). */
    fun hasVideoOption(): Boolean {
        val key = state.value.currentEpisodeId ?: return false
        return key.startsWith("yt:") || key.startsWith("ctv:")
    }

    /**
     * ADAPT (2026-09-04): přepni PRÁVĚ HRANOU direct epizodu z poslechu na video, se zachováním
     * pozice. Zapíše aktuální pozici do LOKÁLNÍHO resume (stejný klíč `resume_$key`/`resume_at_$key`,
     * jaký čte [com.github.jankoran90.showlyfin.feature.playback.PlaybackViewModel.loadExternal] —
     * čerstvý zápis spadá do jeho „stillWatching" okna, video tak naskočí TICHO přesně tam, kde audio
     * skončilo, bez dialogu Pokračovat/Od začátku) + do [videoResumeStore] (badge parita jinde v appce).
     * Pauzne poslech (fronta zůstává, jen se nehraje souběžně s videem). Vrací URL k přehrání, nebo
     * `null` když aktuální epizoda video vůbec nemá ([hasVideoOption]).
     */
    fun switchToVideo(): String? {
        val key = state.value.currentEpisodeId ?: return null
        val id = key.substringAfter(':')
        val url = when {
            key.startsWith("yt:") -> uploaderDs.youtubeVideoUrl(baseUrl, cookie, id, PodcastVideoQuality.stream(prefs))
            key.startsWith("ctv:") -> uploaderDs.ctvVideoUrl(baseUrl, cookie, id)
            else -> return null
        }
        val posMs = state.value.positionMs
        val durMs = state.value.durationMs
        if (posMs > 0L) {
            prefs.edit()
                .putLong("resume_$key", posMs)
                .putLong("resume_at_$key", System.currentTimeMillis())
                .apply()
            videoResumeStore.save(key, posMs, durMs)
        }
        connection.pause()
        return url
    }

    /**
     * Spustí přehrávání knihy nebo podcast epizody. [episodeId] != null = podcast epizoda
     * (single track, bez kapitol). [startSec] != null = skok na začátek vybrané kapitoly.
     * Pokud už totéž hraje (Activity-scoped VM), kapitolu řešíme přímým seekem bez restartu.
     */
    /**
     * [asKid] (F8, police Pokračovat děti): audiokniha poběží pod Matyho ABS účtem — od jeho pozice
     * a průběh se ukládá jemu. Nejde-li jeho session otevřít, nic se nepustí (revize P1: náhrada
     * účtem dospělého by Matyho poslech zapsala dospělému). Sdílí-li Děti účet dospělého, běžná cesta.
     */
    fun open(
        itemId: String,
        fromStart: Boolean,
        startSec: Double? = null,
        episodeId: String? = null,
        asKid: Boolean = false,
        /** false = jen připravit (klep na mini přehrávač s poslední položkou), nepřehrávat. */
        play: Boolean = true,
    ) {
        val kid = asKid && episodeId == null
        val key = (if (kid) "kid:" else "") + if (episodeId != null) "$itemId/$episodeId" else itemId
        // Early-return (seek místo restartu) SMÍ nastat jen když connection SKUTEČNĚ hraje právě tuhle
        // položku. Dřív stačilo `openedFor == key`, jenže `openedFor` se nemění, když přehrávání převezme
        // jiná cesta než open() — offline podcast (playDirectEpisode), fronta, widget, auto-advance.
        // Pak zůstal `openedFor` „zaseknutý" na dřív otevřené knize a klik na play u téže knihy jen otevřel
        // now-playing s cizí (podcastovou) položkou a knihu NIKDY nespustil (bug „Ďábelské káry offline
        // → nejdou přehrát jiné audioknihy", 2026-07-05). Ověř proto reálný stav přehrávače.
        val s = connection.state.value
        val alreadyPlayingThis = s.isActive && s.currentItemId == itemId && s.currentEpisodeId == episodeId
        if (openedFor == key && alreadyPlayingThis) {
            // Codex sweep 2026-10-12: „Od začátku" u už načtené knihy dřív nic neudělalo.
            when {
                fromStart -> connection.seekTo(0L)
                startSec != null -> connection.seekTo((startSec * 1000).toLong())
            }
            // Tester ZD3 (2026-12-18): „Pokračovat“ u načtené POZASTAVENÉ knihy jen otevřel přehrávač.
            // Volající chce poslouchat → rozjeď ji (opakovaný vstup na obrazovku hlídá rememberSaveable v UI).
            if (play && !s.isPlaying) connection.play()
            return
        }
        openedFor = key
        _error.value = null
        viewModelScope.launch {
            // Matyho session; vlastní účet, který nejde otevřít → chyba, nikdy účet dospělého.
            val kidCreds = if (kid) kidAccount.creds() else null
            val kidPb = kidCreds?.let { accounts.startPlaybackAs(itemId, it) }
            if (kidCreds != null && kidPb == null) {
                _kidNotice.tryEmit("Pod Matyho účtem to teď nejde pustit (zkontroluj připojení).")
                openedFor = null
                return@launch
            }
            runCatching {
                if (kidPb != null) return@runCatching kidPb
                // Index stažených čteme JEDNOU do val (dřív se volalo 2× — guard + !! — a souběžná
                // změna indexu mezi voláními mohla hodit NPE → tiché selhání přehrávání v runCatching).
                val offlineBook = if (episodeId == null) audiobookDownloads.offlineAudiobookPlayback(itemId) else null
                val localEpisode = if (episodeId != null) downloadManager.localFile(episodeId) else null
                when {
                    // Stažená audiokniha: hraj z lokálních souborů (offline). Když jsme online, vezmi
                    // server session kvůli resume pozici + syncu, ale URL stop přepiš na lokální (dle
                    // indexu); když server selže (offline) → čistě lokální session.
                    offlineBook != null -> {
                        // Dětský telefon (2026-11-19): offline poslech nejdřív na server (jinak by session
                        // začala ze starší serverové pozice), bez sítě se nečeká déle než pár sekund.
                        withTimeoutOrNull(OFFLINE_PUSH_TIMEOUT_MS) { audiobookDownloads.pushOfflineProgress() }
                        val server = runCatching { repo.startPlayback(itemId) }.getOrNull()
                        if (server != null) {
                            val localByIndex = offlineBook.tracks.associateBy { it.index }
                            val merged = server.copy(tracks = server.tracks.map { t -> localByIndex[t.index]?.let { t.copy(url = it.url) } ?: t })
                            // Odeslání se nepovedlo → novější je pořád lokální pozice, ne ta ze serveru.
                            if (audiobookDownloads.hasUnsyncedLocalProgress(itemId)) {
                                merged.copy(startPositionSec = offlineBook.startPositionSec)
                            } else merged
                        } else {
                            // Pozice mohla být právě převzatá ze serveru → číst index znovu.
                            audiobookDownloads.offlineAudiobookPlayback(itemId) ?: offlineBook
                        }
                    }
                    episodeId == null -> repo.startPlayback(itemId)
                    // Stažená epizoda: hraj z lokálního souboru (funguje offline). Když jsme online,
                    // přesto otevřeme server session kvůli resume pozici + syncu, ale audio URL
                    // přepíšeme na lokální soubor; když server selže (offline) → čistě lokální session.
                    localEpisode != null -> {
                        val server = runCatching { repo.startEpisodePlayback(itemId, episodeId) }.getOrNull()
                        server?.copy(tracks = listOf(server.tracks.first().copy(url = Uri.fromFile(localEpisode).toString())))
                            ?: downloadManager.offlinePlayback(episodeId)
                            ?: error("Stažený soubor epizody chybí.")
                    }
                    else -> repo.startEpisodePlayback(itemId, episodeId)
                }
            }
                .onSuccess { pb ->
                    val ep = if (episodeId != null) {
                        QueuedEpisode(itemId, episodeId, pb.title, pb.coverUrl)
                    } else null
                    connection.playBook(pb, fromStart, startSec, ep, itemId, play = play, localProgress = kidPb == null)
                }
                .onFailure {
                    Timber.w(it, "[Listen] startPlayback selhal")
                    _error.value = "Přehrávání se nepodařilo spustit."
                    openedFor = null
                }
        }
    }

    fun playPause() = connection.playPause()
    fun seekTo(ms: Long) = connection.seekTo(ms)
    fun seekBy(deltaMs: Long) = connection.seekBy(deltaMs)
    fun nextChapter() = connection.nextChapter()
    fun prevChapter() = connection.prevChapter()
    fun seekToChapter(startSec: Double) = connection.seekToChapter(startSec)
    fun setSpeed(speed: Float) = connection.setSpeed(speed)
    fun setSleepTimer(minutes: Int?) = connection.setSleepTimer(minutes)

    // AMPHORA F4 / PR1 — zesílení pro pořad, přeskočení ticha, návrat po spánku.
    val playerPrefs get() = connection.listenPrefs
    fun setShowBoost(level: Int?) = connection.setShowBoost(level)
    fun setSkipSilence(on: Boolean) = connection.setSkipSilence(on)
    fun returnToWakeMark() = connection.returnToWakeMark()
    fun dismissWakeMark() = connection.dismissWakeMark()
    fun setSleepEndOfCurrent() = connection.setSleepEndOfCurrent()

    // AMPHORA F5 / PR2 — záložky právě hrané položky (tlačítko, seznam, značky na ose).
    val bookmarks = bookmarkStore.bookmarks
    fun currentBookmarkKey(): String? = connection.currentBookmarkKey()
    fun addBookmark(): Bookmark? = connection.currentBookmarkTarget()?.let { bookmarkStore.addAt(it) }
    fun updateBookmarkNote(id: String, note: String) = bookmarkStore.updateNote(id, note)
    fun deleteBookmark(id: String) = bookmarkStore.delete(id)
    fun seekToBookmark(b: Bookmark) = connection.seekTo(b.posMs)

    /** Oblíbené díly (srdíčko v přehrávači, user 2026-12-14 19:25). */
    val favorites = favoriteEpisodes.favorites
    /** Přepne srdíčko právě hrajícího dílu; vrací null = nehraje díl (audiokniha), jinak nový stav. */
    fun toggleFavoriteCurrent(): Boolean? = connection.currentEpisode
        ?.takeIf { it.episodeId == state.value.currentEpisodeId }
        ?.let { favoriteEpisodes.toggle(it) }

    fun removeFavorite(episodeId: String) = favoriteEpisodes.remove(episodeId)

    /** Zdroj pořadu oblíbeného dílu pro kartu (typ jako v Timeline: rss / youtube / ctv). */
    data class FavoriteSource(val type: String, val ref: String, val title: String)

    /**
     * Tester 2.0.3 / user 18. 12. 20:02: ťuk na oblíbený díl otevře kartu pořadu se zvýrazněným dílem.
     * Typ z klíče dílu (`rss:` / `yt:` / `ctv:`), ref z [QueuedEpisode.itemId] (stejně jako [currentSourceTarget]).
     * Null = zdroj odvodit nejde (zástupný itemId „rss“/„offline“…, jen název pořadu, ABS díl) → záloha přehrání.
     */
    fun favoriteSource(ep: QueuedEpisode): FavoriteSource? {
        val epId = ep.episodeId
        val type = when {
            epId.startsWith("rss:") -> "rss"
            epId.startsWith("yt:") -> "youtube"
            epId.startsWith("ctv:") -> "ctv"
            else -> return null
        }
        val raw = ep.itemId.takeIf { it.isNotBlank() } ?: return null
        val ref = (if (type == "youtube") ytChannelRefs[epId] else null) ?: sourceRef(type, raw)
        val title = ep.podcastTitle?.takeIf { it.isNotBlank() } ?: ep.direct?.author?.takeIf { it.isNotBlank() } ?: ep.title
        val known = sourcesRepo.sources.value.any { it.type == type && it.ref == ref }
        if (!known) {
            // Neodebíraný zdroj: pustit dál jen ref, který vypadá jako adresa / ID, ne zástupné slovo ani název pořadu.
            if (ref.lowercase() in FAVORITE_PLACEHOLDER_REFS) return null
            if (ref.equals(ep.podcastTitle, ignoreCase = true) || ref.equals(ep.direct?.author, ignoreCase = true)) return null
            val looksLikeRef = when (type) {
                "rss" -> ref.startsWith("http") || (ref.contains(':') && !ref.contains(' '))
                "youtube" -> YT_REF_LIKE.matches(ref)
                else -> !ref.contains(' ')
            }
            if (!looksLikeRef) return null
        }
        return FavoriteSource(type, ref, title)
    }

    // ──────── Fronta (podcast epizody) ────────
    fun playQueued(episode: QueuedEpisode) = connection.playQueued(episode)

    /** Katalog #25 OP1: naposledy přehrávaná položka (mini přehrávač po studeném startu). */
    val lastPlayed = connection.lastPlayed

    /** Obal knihy podle ABS id — přehrávač ho ukáže hned, ještě před startem (OP2). */
    fun coverFor(itemId: String): String = repo.coverUrl(itemId)

    /** Pustí ([play]) nebo jen připraví poslední položku; název a obal se v přehrávači ukážou hned. */
    fun resumeLast(play: Boolean) {
        val last = connection.lastPlayed.value ?: return
        connection.preview(last.title, last.author, last.narrator, last.coverUrl, last.episode?.book)
        val ep = last.episode
        when {
            ep != null -> if (play) connection.playQueued(ep) else connection.prepareQueued(ep)
            last.itemId != null -> open(last.itemId, fromStart = false, asKid = last.asKid, play = play)
        }
        // Revize 23. 12. (P2): start selhal (kniha smazaná, offline bez souboru) → náhled nesmí zůstat jako
        // přehrávač s názvem, který nic nepustí; po 20 s bez načtené položky se náhled zruší.
        viewModelScope.launch {
            kotlinx.coroutines.delay(20_000)
            connection.clearPreviewIfIdle(last.title)
        }
    }
    fun prepareQueued(episode: QueuedEpisode) = connection.prepareQueued(episode)
    fun playNextInQueue() = connection.playNextInQueue()
    fun playPrevInQueue() = connection.playPrevInQueue()
    fun removeFromQueue(episodeId: String) = connection.removeFromQueue(episodeId)
    fun clearQueue() = connection.clearQueue()
    fun clearAll() = connection.clearAll()
    fun moveQueueItem(from: Int, to: Int) = connection.moveQueueItem(from, to)
    fun moveQueuedToFront(episodeId: String) = connection.moveToFront(episodeId)

    /** AMPHORA F1 — pozice direct dílů (RSS/YT/ČT) pro průběh a „zbývá“ na obrazovce Fronta. */
    val directMarks = directResume.marks

    /** AMPHORA F1 — „Vyčistit přehrané“: odebere dohrané díly (právě hraný ne). Vrací počet. */
    fun clearFinishedFromQueue(): Int = connection.removeFinishedFromQueue { q ->
        directMarks.value[q.episodeId]?.isFinished == true
    }
    /**
     * Stáhnout položku fronty offline. ABS přes server; RSS/YT (`direct`) odsud nejde (chybí zdroj pořadu pro
     * dětský filtr) → poctivá hláška místo tichého nic (prohlídka 2026-12-19).
     */
    fun downloadQueued(ep: QueuedEpisode) {
        if (ep.direct != null) {
            _notice.tryEmit(
                if (ep.direct.url.startsWith("file:")) "Díl už je stažený v telefonu."
                else "Díl z RSS nebo YouTube stáhneš z karty pořadu (nabídka dílu → Stáhnout do telefonu).",
            )
            return
        }
        downloadManager.downloadByIds(ep.itemId, ep.episodeId, ep.title, ep.coverUrl)
    }

    /** Akce swipe doprava ve frontě dle nastavení (0=stáhnout, 1=přehrát, 2=na začátek). */
    /** Swipe ve frontě podle Nastavení (viz [AbsPreferences.queueSwipeLeft]). */
    fun onQueueSwipe(ep: QueuedEpisode, action: Int) {
        when (action) {
            1 -> removeFromQueue(ep.episodeId)
            2 -> downloadQueued(ep)
            3 -> connection.playQueued(ep)
            4 -> connection.moveAfterCurrent(ep.episodeId)
        }
    }

    fun onQueueSwipeAction(ep: QueuedEpisode, action: Int) = when (action) {
        1 -> connection.playQueued(ep)
        2 -> connection.moveToFront(ep.episodeId)
        else -> downloadQueued(ep)
    }
}

/** Kolik nejvýš čekat na odeslání offline poslechu před startem stažené knihy (bez sítě selže hned). */
private const val OFFLINE_PUSH_TIMEOUT_MS = 4_000L

/** Ref YouTube zdroje (ID kanálu `UC…`, `@handle`, `typ:…` jako `ytkniha:`/`serie:`, playlist) — ne název kanálu. */
/** Zástupné itemId dílů bez známého zdroje (fallbacky toQueued napříč obrazovkami) — nejsou ref pořadu. */
private val FAVORITE_PLACEHOLDER_REFS = setOf("rss", "yt", "ctv", "offline", "merged", "search")

private val YT_REF_LIKE = Regex("^(UC[A-Za-z0-9_-]{10,}|@\\S+|[a-z]+:\\S.*|(PL|OL|UU)[A-Za-z0-9_-]{10,})$")
