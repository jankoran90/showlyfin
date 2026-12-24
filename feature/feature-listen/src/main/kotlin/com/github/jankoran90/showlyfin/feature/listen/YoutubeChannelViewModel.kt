package com.github.jankoran90.showlyfin.feature.listen

import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.domain.resume.VideoResumeStore
import com.github.jankoran90.showlyfin.data.offline.OfflineDownloadManager
import com.github.jankoran90.showlyfin.data.offline.OfflineRequest
import com.github.jankoran90.showlyfin.data.jellyfin.FerrySubtitle
import com.github.jankoran90.showlyfin.data.uploader.UploaderRemoteDataSource
import com.github.jankoran90.showlyfin.data.uploader.model.YtEpisode
import com.github.jankoran90.showlyfin.data.uploader.subtitle.SubtitleTranslationStore
import com.github.jankoran90.showlyfin.data.uploader.youtubeVideoUrl
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.ejectIfLoaded
import com.github.jankoran90.showlyfin.feature.listen.player.enqueue
import com.github.jankoran90.showlyfin.feature.listen.player.DirectAudio
import com.github.jankoran90.showlyfin.feature.listen.player.EpisodeBook
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode
import com.github.jankoran90.showlyfin.feature.listen.tv.ListenSpeakerCaster
import com.github.jankoran90.showlyfin.feature.listen.tv.ListenTvCaster
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named

/**
 * TUNER (SHW-62): YouTube kanál jako podcast — seznam epizod (streaming přes backend api/yt),
 * přehrání VIDEO (callback → externí přehrávač) nebo AUDIO (náš poslechový přehrávač přes [playDirect]).
 * Žádné stahování na server.
 *
 * LEVER (SHW-61) L3: AUDIO epizodu lze stáhnout DO TELEFONU (offline) přes sdílený
 * [OfflineDownloadManager] (`TYPE_PODCAST`) z proxy `/api/yt/stream/{id}?kind=audio`.
 */
@HiltViewModel
class YoutubeChannelViewModel @Inject constructor(
    private val uploaderDs: UploaderRemoteDataSource,
    private val connection: AudiobookPlayerConnection,
    private val offline: OfflineDownloadManager,
    private val tvCaster: ListenTvCaster,
    private val speakerCaster: ListenSpeakerCaster,
    private val resumeStore: DirectResumeStore,
    // BUG (2026-09-04, user „uvidím to video z hledání i na kartě... jako rozposlouchané?"): video
    // (PlaybackViewModel.saveExternalPosition, REWIND SHW-68 store) — parita s RssPodcastScreen,
    // co videoResumeMarks už dřív četlo pro svoje jfItemId video.
    private val videoResumeStore: VideoResumeStore,
    // EPHEMERON (2026-09-04): epizody manuálně připojené ke kartě přes scoped hledání (i mimo okno feedu).
    private val attachedStore: com.github.jankoran90.showlyfin.feature.listen.player.AttachedEpisodeStore,
    // VLNY follow-up (2026-09-17, user „pošlu to na TV, budou tam titulky?"): AI překlad (LINGUA-YT)
    // persistovaný stav — cast na TV pošle CZ stopu, pokud už existuje.
    private val translateStore: SubtitleTranslationStore,
    @Named("traktPreferences") private val prefs: SharedPreferences,
    private val offlineEpisodes: ListenOfflineEpisodes,
) : ViewModel() {

    /** Stav offline stahování epizod (badge / akce v menu). Klíč = [episodeKey]. */
    val offlineStates = offline.states

    /** L2b: stav přehrávače (aktuální epizoda + živá pozice) → zvýraznění řádku + ikona hraje/pauza. */
    val playerState = connection.state

    /** L2b: uložené pozice direct epizod (mediaId=[episodeKey]) → progres + „Pokračovat" u nehrané. */
    val resumeMarks = resumeStore.marks

    /** BUG (2026-09-04): video watch pozice (stejný klíč `yt:<id>`, jiný store — video nemá `isFinished`,
     *  viz [com.github.jankoran90.showlyfin.core.domain.resume.VideoResumeStore] dokumentace). */
    val videoResumeMarks = videoResumeStore.marks

    /** L4: jednorázová hláška po pokusu o cast na TV (Toast v obrazovce, pak [consumeCastMessage]). */
    private val _castMessage = MutableStateFlow<String?>(null)
    val castMessage = _castMessage.asStateFlow()

    fun consumeCastMessage() { _castMessage.value = null }

    data class UiState(
        val isLoading: Boolean = false,
        val error: String? = null,
        val channelTitle: String? = null,
        /** AMPHORA F8 (DS2): obrázek kanálu z feedu (hlavička detailu); null = první díl. */
        val channelThumbnail: String? = null,
        val episodes: List<YtEpisode> = emptyList(),
        /** Slovo 2026-12-14: album YouTube Music → obrazovka ho ukáže jako album (stopy v pořadí, Přehrát album). */
        val album: com.github.jankoran90.showlyfin.data.uploader.model.YtAlbumMeta? = null,
        /** Jiné nahrávky téže audioknihy z YouTube (prázdné u ostatních zdrojů). */
        val alternatives: List<com.github.jankoran90.showlyfin.data.uploader.model.YtAlbumAlternative> = emptyList(),
        /** Tester 2.0.28 (P1): kanál / dílo, ke kterému stav patří — Pustit nesmí vzít díly předchozího díla. */
        val channel: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    // EPHEMERON (2026-09-04, user 20:51 „pořád nevidím připíchlou tuhle epizodu na kartě podcastu"):
    // `state.episodes` dřív psal JEN jednorázově `load()` úspěch — `hiltViewModel()` bez klíče žije
    // po celou dobu Activity (manuální backstack, ne NavBackStackEntry), takže návrat na tuhle
    // obrazovku PO připojení epizody (jiná obrazovka, scoped hledání) narazil na `loadedFor == channel
    // && episodes.isNotEmpty()` guard a NIKDY se znovu nesloučil s [attachedStore]. Teď REAKTIVNÍ —
    // `state` je `combine` čerstvého feedu s live [AttachedEpisodeStore.bySource], projeví se okamžitě
    // i beze změny obrazovky.
    private val _rawEpisodes = MutableStateFlow<List<YtEpisode>>(emptyList())
    val state: StateFlow<UiState> = combine(_state, _rawEpisodes, attachedStore.bySource) { base, raw, attachedMap ->
        val channel = loadedFor
        val knownIds = raw.mapTo(mutableSetOf()) { it.id }
        val attached = if (channel != null) {
            attachedMap["youtube:$channel"].orEmpty()
                .filter { it.id !in knownIds }
                .map { ep ->
                    YtEpisode(
                        id = ep.id, title = ep.title, thumbnail = ep.imageUrl,
                        duration = ep.durationSec.takeIf { it > 0.0 }, uploadDate = ep.date,
                        description = ep.description, viewCount = ep.viewCount, uploader = ep.subtitle,
                    )
                }
        } else emptyList()
        base.copy(episodes = attached + raw)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private val baseUrl get() = prefs.getString("uploader_base_url", "") ?: ""
    private val cookie get() = prefs.getString("uploader_session_cookie", "") ?: ""
    // CLARITY: kvalita videa pro stream z Nastavení (360 progresiv / 720·max HLS).
    private val streamQuality get() = PodcastVideoQuality.stream(prefs)

    private var loadedFor: String? = null
    private var fromOfflineCache = false

    fun load(channel: String) {
        if (loadedFor == channel && _rawEpisodes.value.isNotEmpty() && !fromOfflineCache) return
        // Prohlídka 2026-12-19: VM sdílený pro aktivitu → díly předchozího pořadu neukazovat pod jiným (ani po selhání).
        if (loadedFor != channel) _rawEpisodes.value = emptyList()
        loadedFor = channel
        fromOfflineCache = false
        _state.update { it.copy(isLoading = true, error = null, channelThumbnail = null, album = null, alternatives = emptyList(), channel = channel) }
        viewModelScope.launch {
            val result = runCatching { uploaderDs.getYtFeed(baseUrl, cookie, channel, limit = YoutubeFeedPrefs.limit(prefs)) }
            // VM sdílí všechny detaily kanálu (Jiné nahrávky → zpět dřív, než se načte): opožděná odpověď
            // jiného kanálu nesmí přepsat otevřené album (revize Codex P2, 1.0.127).
            if (loadedFor != channel) return@launch
            result
                .onSuccess { feed ->
                    _rawEpisodes.value = feed.entries
                    _state.update { it.copy(isLoading = false, channelTitle = feed.channel, channelThumbnail = feed.thumbnail, album = feed.album, alternatives = feed.alternatives) }
                    // Slovo 2026-10-13: offline záloha seznamu dílů (parita s RSS).
                    launch {
                        offlineEpisodes.save("youtube:$channel", feed.entries.map { ep ->
                            com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode(
                                id = ep.id, title = ep.title, subtitle = feed.channel,
                                streamUrl = uploaderDs.ytStreamUrl(baseUrl, cookie, ep.id, "audio"),
                                imageUrl = ep.thumbnail, date = ep.uploadDate, resumeKey = "yt:${ep.id}",
                                description = ep.description, durationSec = ep.duration ?: 0.0,
                            )
                        })
                    }
                    // Pre-warm: resolvni audio nejnovějších pár epizod → start přehrávání pak ~okamžitý.
                    feed.entries.take(3).forEach { ep ->
                        viewModelScope.launch { runCatching { uploaderDs.warmYt(baseUrl, cookie, ep.id, "audio") } }
                    }
                    // RESONANCE (SHW-81) D: dovyplň popis + datum u UŽ stažených epizod z čerstvého feedu
                    // (parita s RSS backfill) → offline detail je ukáže i u pořadů otevřených přes YouTube.
                    // Ne-stažené epizody backfillMeta ignoruje (levný no-op).
                    // PERF (2026-08-15, WATCHDOG incident): backfillMeta serializuje CELÝ stažený index
                    // na hlavním vlákně při každé změně → přesunuto na IO (viz RssPodcastViewModel).
                    withContext(Dispatchers.IO) {
                        feed.entries.forEach { ep ->
                            offline.backfillMeta(episodeKey(ep), ep.description, parseEpisodeDateMs(ep.uploadDate), loadedFor?.let { "youtube:$it" })
                        }
                    }
                }
                .onFailure {
                    Timber.w(it, "[TUNER] načtení YouTube feedu selhalo")
                    // Slovo 2026-10-13 — bez sítě díly z paměti + stažené (stažené jdou přehrát).
                    val cached = offlineEpisodes.load("youtube:$channel", "yt:")
                    if (cached.isNotEmpty()) {
                        _rawEpisodes.value = cached.map { e ->
                            YtEpisode(
                                id = e.id, title = e.title, thumbnail = e.imageUrl,
                                duration = e.durationSec.takeIf { d -> d > 0.0 }, uploadDate = e.date, description = e.description,
                            )
                        }
                        _state.update { s -> s.copy(isLoading = false, channelTitle = cached.firstNotNullOfOrNull { e -> e.subtitle } ?: s.channelTitle) }
                        fromOfflineCache = true // příští otevření zkusí síť znovu (Codex 2026-10-13)
                        return@onFailure
                    }
                    loadedFor = null
                    _state.update { s -> s.copy(isLoading = false, error = "Nepodařilo se načíst epizody kanálu.") }
                }
        }
    }

    /** URL pro video přehrávač i cast na TV. TRELLIS: přes sdílenou extension (ne holé ytVideoUrl) —
     *  jinak by 720p/„max" chyběl zvuk (starý kombinovaný HLS YouTube přestalo vydávat, appka teď
     *  spojuje video+audio proud sama, viz [UploaderRemoteDataSource.youtubeVideoUrl]). */
    fun videoUrl(ep: YtEpisode): String = uploaderDs.youtubeVideoUrl(baseUrl, cookie, ep.id, streamQuality)

    /** Stabilní klíč epizody pro frontu i offline index (audio). */
    fun episodeKey(ep: YtEpisode): String = "yt:${ep.id}"

    /** User (2026-08-15 16:49) — „Reset poslechu" u rozposlouchané epizody (long-press menu).
     *  BUG (2026-09-04): smaž i video pozici (jiný store) — jinak by "Reset poslechu" nechal video
     *  mark stát a epizoda by dál vypadala rozkoukaná (video má v UI přednost). */
    fun resetPosition(ep: YtEpisode) {
        val key = episodeKey(ep)
        connection.ejectIfLoaded(key)  // 2026-10-02: ukončená epizoda nesmí dál viset v mini-liště
        resumeStore.clear(key)
        videoResumeStore.clear(key)
    }

    /** User (2026-08-16, „chci volbu, která označí jako poslechnuto") — ruční „Označit jako poslechnuté". */
    fun markFinished(ep: YtEpisode) {
        val key = episodeKey(ep)
        resumeStore.markFinished(key)
        // BUG (2026-09-04): video mark nemá isFinished a v UI má přednost — bez smazání by "Označit
        // jako poslechnuté" na rozkoukaném videu zůstalo tiše bez efektu.
        videoResumeStore.clear(key)
    }

    /**
     * Mapování YouTube epizody na položku fronty (LEVER): audio přes náš proxy, bez ABS session.
     * L3: stažená epizoda hraje z lokálního `file://` souboru (offline + šetří mobilní data).
     */
    fun toQueued(ep: YtEpisode): QueuedEpisode {
        val channel = _state.value.channelTitle
        val key = episodeKey(ep)
        // 2026-10-13 (Codex): do fronty vždy síťová URL — stažený soubor dohledá AudiobookPlayerConnection.startEpisode
        // při spuštění; uložené file:// by po smazání stažení zůstalo neplatné.
        return QueuedEpisode(
            itemId = loadedFor ?: "yt",
            episodeId = key,
            title = ep.title,
            coverUrl = ep.thumbnail,
            description = ep.description,
            podcastTitle = channel,
            direct = DirectAudio(
                url = uploaderDs.ytStreamUrl(baseUrl, cookie, ep.id, "audio"),
                durationSec = ep.duration ?: 0.0,
                author = _state.value.album?.artist?.takeIf { it.isNotBlank() } ?: channel,
            ),
            // N96: díl audioknihy z YouTube nese knihu (autor, čtenář) pro přehrávač i Pokračovat.
            book = _state.value.album?.takeIf { loadedFor?.startsWith("ytkniha:") == true }
                ?.let { EpisodeBook.of(it.title ?: channel, it.author, it.narrator, loadedFor, it.drama == true) },
        )
    }

    /** Spustí AUDIO režim v našem poslechovém přehrávači (mini-player, pozadí, zámek) + do fronty. */
    fun playAudio(ep: YtEpisode) = connection.playDirectEpisode(toQueued(ep))

    /** L2b: „Pokračovat" u PRÁVĚ NAČTENÉ (pozastavené) epizody → jen navázat přehrávání (bez reloadu). */
    fun resumeCurrent() = connection.play()

    /** Přidá YouTube epizodu do fronty (atFront = hned po aktuální, jinak na konec). */
    fun enqueue(ep: YtEpisode, atFront: Boolean) = connection.enqueue(toQueued(ep), atFront)

    /** L3: stáhni AUDIO epizodu do telefonu (offline) přes proxy `/api/yt/stream?kind=audio`. */
    fun download(ep: YtEpisode) = offline.enqueue(offlineRequest(ep))

    /** Požadavek na stažení AUDIO epizody (sdílí ho i kniha ze série). */
    fun offlineRequest(ep: YtEpisode): OfflineRequest =
            OfflineRequest(
                key = episodeKey(ep),
                title = ep.title,
                subtitle = _state.value.channelTitle,
                type = OfflineRequest.TYPE_PODCAST,
                sourceLabel = "YouTube",
                videoUrl = uploaderDs.ytStreamUrl(baseUrl, cookie, ep.id, "audio"),
                posterUrl = ep.thumbnail,
                durationSec = ep.duration ?: 0.0,
                description = ep.description,
                publishedAt = parseEpisodeDateMs(ep.uploadDate),
                // RESONANCE (SHW-81) D: klíč zdroje pro filtr skrytých pořadů offline (dětský profil).
                sourceKey = loadedFor?.let { "youtube:$it" },
            )

    /** L3: smaž staženou AUDIO epizodu z telefonu. */
    fun deleteOffline(ep: YtEpisode) = offline.delete(episodeKey(ep))

    /** „Na repro" (2026-10-03): zvuk YouTube dílu (m4a proxy serveru) na Chromecast u receiveru. */
    fun castAudioToSpeaker(ep: YtEpisode) {
        viewModelScope.launch {
            _castMessage.value = speakerCaster.castAudio(
                uploaderDs.ytStreamUrl(baseUrl, cookie, ep.id, "audio"), ep.title, ep.thumbnail, episodeKey(ep),
            )
        }
    }

    /**
     * L4 (LEVER): pošle VIDEO verzi epizody na běžící yellyfin session na TV/boxu (FERRY cast),
     * stejně jako film z Detailu. Bez „telefon = ovladač" (polish).
     * VLNY follow-up (2026-09-17): pokud pro epizodu existuje persistovaný AI překlad (LINGUA-YT,
     * [SubtitleTranslationStore.doneSubId]), pošle se s videem i CZ stopa (viz [buildTvSubtitle]) —
     * 🔴 TV si soubor stáhne JEN JEDNOU při startu, takže dodá to, co je přeložené V TU CHVÍLI, ne
     * živě po vlnách jako na telefonu (žádný mechanismus, jak by TV klient re-fetchoval za běhu).
     * Výsledek → jednorázová [castMessage] (Toast v obrazovce).
     */
    fun castVideoToTv(ep: YtEpisode) {
        viewModelScope.launch {
            _castMessage.value = tvCaster.castVideo(videoUrl(ep), ep.title, ep.thumbnail, episodeKey(ep), buildTvSubtitle(ep), onStatus = { _castMessage.value = it })
        }
    }

    /** VLNY follow-up (2026-09-17): persistovaný AI překlad epizody (pokud existuje) jako samonosná
     *  `?key=` URL pro TV — stejný vzor jako [com.github.jankoran90.showlyfin.feature.detail.DetailViewModel.buildTvSubtitles]
     *  u filmů. Bez CZ titulky.com/OpenSubtitles hledání — YouTube epizoda nemá jiný zdroj CZ stopy
     *  než náš vlastní LINGUA-YT překlad. */
    private fun buildTvSubtitle(ep: YtEpisode): List<FerrySubtitle> {
        if (baseUrl.isBlank()) return emptyList()
        val key = translateStore.keyOf("yt:${ep.id}", null, null)
        val subId = translateStore.doneSubId(key) ?: return emptyList()
        val keyParam = java.net.URLEncoder.encode(cookie, "UTF-8")
        return listOf(
            FerrySubtitle(
                url = "${baseUrl.trimEnd('/')}/api/subtitles/download/$subId?key=$keyParam",
                language = "cs",
                label = "AI překlad (čeština)",
            ),
        )
    }
}
