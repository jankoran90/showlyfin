package com.github.jankoran90.showlyfin.feature.listen

import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.domain.resume.VideoResumeStore
import com.github.jankoran90.showlyfin.data.offline.OfflineDownloadManager
import com.github.jankoran90.showlyfin.data.offline.OfflineRequest
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.EpisodeVideo
import com.github.jankoran90.showlyfin.data.uploader.model.RssEpisode
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.ejectIfLoaded
import com.github.jankoran90.showlyfin.feature.listen.player.enqueue
import com.github.jankoran90.showlyfin.feature.listen.player.DirectAudio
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
 * PRESET (SHW-65): RSS podcast jako zdroj Poslechu — seznam epizod z feedu (přímé audio enclosure URL),
 * přehrání přes náš poslechový přehrávač ([playDirect] = mini-player, pozadí, zámek, rychlost, sleep).
 * Žádné stahování na server (na rozdíl od ABS) → sedí do filozofie nezávislosti.
 *
 * LEVER (SHW-61) L3: epizodu lze stáhnout DO TELEFONU (offline „na chatu bez wifi") přes sdílený
 * [OfflineDownloadManager] (`TYPE_PODCAST`). Stažená epizoda se přehraje z lokálního `file://` souboru.
 */
@HiltViewModel
class RssPodcastViewModel @Inject constructor(
    private val repo: PodcastSourcesRepository,
    private val connection: AudiobookPlayerConnection,
    private val offline: OfflineDownloadManager,
    private val tvCaster: ListenTvCaster,
    private val speakerCaster: ListenSpeakerCaster,
    private val resumeStore: DirectResumeStore,
    videoResumeStore: VideoResumeStore,
    // EPHEMERON (2026-09-04): epizody manuálně připojené ke kartě přes scoped hledání (i mimo okno feedu).
    private val attachedStore: com.github.jankoran90.showlyfin.feature.listen.player.AttachedEpisodeStore,
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) : ViewModel() {

    /** Stav offline stahování epizod (badge / akce v menu). Klíč = [episodeKey]. */
    val offlineStates = offline.states

    /** L2b: stav přehrávače (aktuální epizoda + živá pozice) → zvýraznění řádku + ikona hraje/pauza. */
    val playerState = connection.state

    /** L2b: uložené pozice direct (audio) epizod (mediaId=[episodeKey]) → progres + „Pokračovat" u nehrané. */
    val resumeMarks = resumeStore.marks

    /** REWIND (SHW-68): uložené pozice VIDEA (sdílený klíč = [episodeKey]) → progres + „Pokračovat" u video epizody. */
    val videoResumeMarks = videoResumeStore.marks

    /** EXODUS E2: jednorázová hláška po pokusu o cast videa na TV (Toast v obrazovce). */
    private val _castMessage = MutableStateFlow<String?>(null)
    val castMessage = _castMessage.asStateFlow()

    fun consumeCastMessage() { _castMessage.value = null }

    data class UiState(
        val isLoading: Boolean = false,
        val error: String? = null,
        val title: String? = null,
        val image: String? = null,
        /** Autor / stanice pořadu z feedu (DP1). */
        val author: String? = null,
        val episodes: List<RssEpisode> = emptyList(),
    )

    private val _state = MutableStateFlow(UiState())
    // EPHEMERON (2026-09-04): REAKTIVNÍ merge s [AttachedEpisodeStore] — viz shodná oprava a
    // zdůvodnění v [YoutubeChannelViewModel.state] (`hiltViewModel()` bez klíče přežívá návrat na
    // obrazovku, jednorázový merge v `load()` se bez toho nikdy neprojevil po připojení epizody jinde).
    private val _rawEpisodes = MutableStateFlow<List<RssEpisode>>(emptyList())
    val state: StateFlow<UiState> = combine(_state, _rawEpisodes, attachedStore.bySource) { base, raw, attachedMap ->
        val feedUrl = loadedFor
        val knownIds = raw.mapTo(mutableSetOf()) { it.id }
        val attached = if (feedUrl != null) {
            attachedMap["rss:$feedUrl"].orEmpty()
                .filter { it.id !in knownIds }
                .map { ep ->
                    RssEpisode(
                        id = ep.id, title = ep.title, audioUrl = ep.streamUrl, date = ep.date,
                        description = ep.description, duration = formatRssDuration(ep.durationSec),
                        image = ep.imageUrl, jfItemId = ep.jfItemId,
                    )
                }
        } else emptyList()
        base.copy(episodes = attached + raw)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private var loadedFor: String? = null

    fun load(feedUrl: String) {
        if (loadedFor == feedUrl && _rawEpisodes.value.isNotEmpty()) return
        // Prohlídka 2026-12-19: VM sdílený pro aktivitu → díly předchozího pořadu neukazovat pod jiným (ani po selhání).
        if (loadedFor != feedUrl) {
            _rawEpisodes.value = emptyList()
            _state.update { it.copy(author = null) }
        }
        loadedFor = feedUrl
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val result = runCatching { repo.loadRss(feedUrl) }
            if (loadedFor != feedUrl) return@launch // opožděná odpověď jiného pořadu
            result
                .onSuccess { feed ->
                    _rawEpisodes.value = feed.episodes
                    _state.update { it.copy(isLoading = false, title = feed.title, image = feed.image, author = feed.author) }
                    // User 2026-10-13 („seznam dílů to ořezává, nejsou vidět první díly, ani celá skupina") —
                    // prvních 50 hned, celá historie feedu (server strop 1000) potichu na pozadí → série/knihy
                    // se složí celé. Selhání = zůstane těch 50.
                    if (feed.episodes.size >= FIRST_PAGE) {
                        launch {
                            runCatching { repo.loadRss(feedUrl, limit = FULL_HISTORY) }.getOrNull()
                                ?.takeIf { loadedFor == feedUrl && it.episodes.size > _rawEpisodes.value.size }
                                ?.let { full -> _rawEpisodes.value = full.episodes }
                        }
                    }
                    // RESONANCE (SHW-81) D: dovyplň popis + datum u UŽ stažených epizod (staré stažení bez
                    // těchto polí) → offline detail je ukáže i u „Divokých kár". Ignoruje ne-stažené.
                    // PERF (2026-08-15, WATCHDOG incident): [OfflineDownloadManager.backfillMeta] serializuje
                    // CELÝ stažený index (gson.toJson) při každé změně — na hlavním vlákně to appku na
                    // několik sekund zablokuje (nejde recomposovat, dokud smyčka nedoběhne). Přesunuto na IO.
                    withContext(Dispatchers.IO) {
                        feed.episodes.forEach { ep ->
                            offline.backfillMeta(episodeKey(ep), ep.description, parseEpisodeDateMs(ep.date), loadedFor?.let { "rss:$it" })
                        }
                    }
                }
                .onFailure {
                    Timber.w(it, "[PRESET] načtení RSS feedu selhalo")
                    loadedFor = null
                    _state.update { s -> s.copy(isLoading = false, error = "Nepodařilo se načíst epizody podcastu.") }
                }
        }
    }

    /** Stabilní klíč epizody pro frontu i offline index. */
    fun episodeKey(ep: RssEpisode): String = "rss:${ep.id}"

    /** User (2026-08-15 16:49) — „Reset poslechu" u rozposlouchané epizody (long-press menu). */
    fun resetPosition(ep: RssEpisode) {
        val key = episodeKey(ep)
        connection.ejectIfLoaded(key)  // 2026-10-02: ukončená epizoda nesmí dál viset v mini-liště
        resumeStore.clear(key)
    }

    /** User (2026-08-16, „chci volbu, která označí jako poslechnuto") — ruční „Označit jako poslechnuté". */
    fun markFinished(ep: RssEpisode) = resumeStore.markFinished(episodeKey(ep))

    /**
     * Mapování RSS epizody na položku fronty (LEVER): přímá enclosure URL, bez ABS session.
     * L3: když je epizoda STAŽENÁ, hraj z lokálního `file://` souboru (offline + šetří data).
     */
    fun toQueued(ep: RssEpisode, fallbackTitle: String): QueuedEpisode {
        val podcast = _state.value.title ?: fallbackTitle
        val key = episodeKey(ep)
        // 2026-10-13 (Codex): do fronty vždy síťová URL — stažený soubor dohledá AudiobookPlayerConnection.startEpisode
        // při spuštění; uložené file:// by po smazání stažení zůstalo neplatné.
        return QueuedEpisode(
            itemId = loadedFor ?: "rss",
            episodeId = key,
            title = ep.title.ifBlank { fallbackTitle },
            coverUrl = ep.image ?: _state.value.image,
            description = ep.description,
            podcastTitle = podcast,
            direct = DirectAudio(
                url = ep.audioUrl,
                durationSec = parseDurationSec(ep.duration),
                author = podcast,
            ),
        )
    }

    /** Spustí epizodu v našem poslechovém přehrávači (přímá enclosure URL, bez stahování) + do fronty. */
    fun playAudio(ep: RssEpisode, fallbackTitle: String) =
        connection.playDirectEpisode(toQueued(ep, fallbackTitle))

    /** L2b: „Pokračovat" u PRÁVĚ NAČTENÉ (pozastavené) epizody → jen navázat přehrávání (bez reloadu). */
    fun resumeCurrent() = connection.play()

    /** Přidá RSS epizodu do fronty (atFront = hned po aktuální, jinak na konec). */
    fun enqueue(ep: RssEpisode, fallbackTitle: String, atFront: Boolean) =
        connection.enqueue(toQueued(ep, fallbackTitle), atFront)

    /** L3: stáhni epizodu do telefonu (offline). Idempotentní (už stažené/stahující se přeskočí). */
    fun download(ep: RssEpisode, fallbackTitle: String) {
        offlineRequest(ep, fallbackTitle)?.let(offline::enqueue)
    }

    /** Délka epizody v sekundách (RSS `itunes:duration` bývá „1:02:03" i čisté sekundy). */
    fun durationSecOf(ep: RssEpisode): Double = parseDurationSec(ep.duration)

    /** Požadavek na stažení epizody (null = feed nemá audio URL). Sdílí ho i kniha ze série. */
    fun offlineRequest(ep: RssEpisode, fallbackTitle: String): OfflineRequest? {
        if (ep.audioUrl.isBlank()) return null
        val podcast = _state.value.title ?: fallbackTitle
        return OfflineRequest(
                key = episodeKey(ep),
                title = ep.title.ifBlank { fallbackTitle },
                subtitle = podcast,
                type = OfflineRequest.TYPE_PODCAST,
                sourceLabel = "Podcast",
                videoUrl = ep.audioUrl,
                posterUrl = ep.image ?: _state.value.image,
                durationSec = parseDurationSec(ep.duration),
                description = ep.description,
                publishedAt = parseEpisodeDateMs(ep.date),
                // RESONANCE (SHW-81) D: klíč zdroje pro filtr skrytých pořadů offline (dětský profil).
                sourceKey = loadedFor?.let { "rss:$it" },
            )
    }

    /** L3: smaž staženou epizodu z telefonu. */
    fun deleteOffline(ep: RssEpisode) = offline.delete(episodeKey(ep))

    /** „Na repro" (2026-10-03): ZVUK epizody na Chromecast u receiveru (vždy vzdálená adresa, ne stažená kopie). */
    fun castAudioToSpeaker(ep: RssEpisode, fallbackTitle: String) {
        viewModelScope.launch {
            _castMessage.value = speakerCaster.castAudio(
                ep.audioUrl, ep.title.ifBlank { fallbackTitle }, ep.image ?: _state.value.image, episodeKey(ep),
            )
        }
    }

    /**
     * EXODUS (SHW-67) E2: pošle VIDEO verzi epizody (JF knihovní položka) na běžící yellyfin session
     * na TV/boxu (FERRY cast), jako film z Detailu. Jen u epizod, co mají [RssEpisode.jfItemId].
     */
    fun castVideoToTv(ep: RssEpisode) {
        val itemId = ep.jfItemId ?: return
        viewModelScope.launch {
            // Video Na výbornou žije v Jellyfin knihovně (hero_bot) → stream URL potřebuje Jellyfin přihlášení
            // i při posílání do Filmy na TV.
            val jfUrl = prefs.getString("jellyfin_server_url", "") ?: ""
            val jfToken = prefs.getString("jellyfin_token", "") ?: ""
            if (jfUrl.isBlank() || jfToken.isBlank()) {
                _castMessage.value = "Chybí přihlášení k Jellyfinu (Nastavení → Jellyfin)."
                return@launch
            }
            val streamUrl = "${jfUrl.trimEnd('/')}/Videos/$itemId/stream?static=true&api_key=$jfToken"
            _castMessage.value = tvCaster.castVideo(streamUrl, ep.title, ep.image, episodeKey(ep), onStatus = { _castMessage.value = it })
        }
    }

    // ───────────────────────── AGORA (F5): VIDEO verze epizody přes YouTube ─────────────────────────
    // Iterace „ruční výběr" (user device feedback): místo auto-přehrání nejlepšího kandidáta načteme
    // VŠECHNY kandidáty a uživatel si v sheetu sám vybere video (+ akci Přehrát / Na TV).

    /** F5: probíhá hledání video verze (spinner v menu) — klíč epizody, pro kterou se hledá; null = neběží. */
    private val _videoLoadingFor = MutableStateFlow<String?>(null)
    val videoLoadingFor = _videoLoadingFor.asStateFlow()

    /** F5: nalezení kandidáti video verze pro picker. null = picker zavřený; prázdný = „nenalezeno". */
    private val _videoCandidates = MutableStateFlow<List<EpisodeVideo>?>(null)
    val videoCandidates = _videoCandidates.asStateFlow()

    /** F5: id (yt video id) doporučeného kandidáta dle heuristiky [pickBestVideo] — odznak „doporučeno". */
    private val _recommendedVideoId = MutableStateFlow<String?>(null)
    val recommendedVideoId = _recommendedVideoId.asStateFlow()

    /** Sestaví dotaz pro YouTube: „<název podcastu> <název epizody>". */
    private fun videoQuery(ep: RssEpisode, fallbackTitle: String): String {
        val podcast = _state.value.title ?: fallbackTitle
        return listOf(podcast, ep.title).filter { it.isNotBlank() }.joinToString(" ").trim()
    }

    /**
     * F5: vybere nejlepšího kandidáta video verze. Když epizoda zná délku, preferuj kandidáta s délkou
     * do ~20 % od epizody (video verze bývá ~stejně dlouhá); jinak preferuj uploadera textově podobného
     * názvu podcastu/autora; fallback = první (backend řadí dle relevance).
     */
    private fun pickBestVideo(candidates: List<EpisodeVideo>, ep: RssEpisode, fallbackTitle: String): EpisodeVideo? {
        if (candidates.isEmpty()) return null
        val epDur = parseDurationSec(ep.duration)
        if (epDur > 0) {
            val tol = epDur * 0.20
            candidates.filter { it.duration > 0 && kotlin.math.abs(it.duration - epDur) <= tol }
                .minByOrNull { kotlin.math.abs(it.duration - epDur) }
                ?.let { return it }
        }
        val podcast = (_state.value.title ?: fallbackTitle).lowercase()
        candidates.firstOrNull { c ->
            val up = c.uploader.lowercase()
            up.isNotBlank() && (podcast.contains(up) || up.contains(podcast) ||
                podcast.split(" ").any { it.length >= 4 && up.contains(it) })
        }?.let { return it }
        return candidates.first()
    }

    /**
     * F5: dohledej video verze epizody na YouTube a vystav kandidáty do [videoCandidates] (picker).
     * Doporučený kandidát ([pickBestVideo]) se v sheetu označí odznakem a dá nahoru.
     * Guard přes [_videoLoadingFor] (blokace dvojího ťuku). Nic nenalezeno → prázdný seznam (sheet ukáže text).
     */
    fun requestVideoVersions(ep: RssEpisode, fallbackTitle: String) {
        if (_videoLoadingFor.value != null) return
        val key = episodeKey(ep)
        viewModelScope.launch {
            _videoLoadingFor.value = key
            _videoCandidates.value = null
            _recommendedVideoId.value = null
            val candidates = repo.findEpisodeVideo(videoQuery(ep, fallbackTitle))
            val best = pickBestVideo(candidates, ep, fallbackTitle)
            // Doporučeného dej nahoru, zbytek v pořadí backendu (dle relevance).
            val ordered = if (best != null) listOf(best) + candidates.filter { it.id != best.id } else candidates
            _recommendedVideoId.value = best?.id
            _videoCandidates.value = ordered
            _videoLoadingFor.value = null
            Timber.i("[AGORA] kandidáti video verze epizody '%s' → %d (doporučeno=%s)", ep.title, ordered.size, best?.id)
        }
    }

    /** F5: zavře picker (zahodí kandidáty). */
    fun clearVideoCandidates() {
        _videoCandidates.value = null
        _recommendedVideoId.value = null
    }

    /**
     * F5: PŘEHRÁJ vybraného kandidáta video verze (proxy `/api/yt/stream/{id}?kind=video`) — stejnou
     * cestou jako video YouTube kanálu. Přehrání řeší obrazovka přes [onResolved] (navigace).
     */
    fun playVideoVersion(video: EpisodeVideo, ep: RssEpisode, fallbackTitle: String, onResolved: (url: String, title: String, poster: String?) -> Unit) {
        Timber.i("[AGORA] přehrát video verzi epizody '%s' → yt=%s (%s)", ep.title, video.id, video.title)
        clearVideoCandidates()
        onResolved(repo.youtubeVideoUrl(video.id, PodcastVideoQuality.stream(prefs)), ep.title.ifBlank { fallbackTitle }, ep.image ?: _state.value.image)
    }

    /**
     * F5: pošli vybraného kandidáta video verze na TV (FERRY cast), stejně jako YouTube kanál.
     * Výsledek → jednorázová [castMessage] (Toast).
     */
    fun castVideoVersion(video: EpisodeVideo, ep: RssEpisode) {
        clearVideoCandidates()
        viewModelScope.launch {
            _castMessage.value = tvCaster.castVideo(repo.youtubeVideoUrl(video.id, PodcastVideoQuality.stream(prefs)), ep.title, ep.image, episodeKey(ep), onStatus = { _castMessage.value = it })
        }
    }
}

/** itunes:duration → sekundy. Podporuje "HH:MM:SS", "MM:SS" i čisté sekundy. */
private const val FIRST_PAGE = 50
private const val FULL_HISTORY = 1000

private fun parseDurationSec(d: String?): Double {
    val t = d?.trim().orEmpty()
    if (t.isEmpty()) return 0.0
    if (":" in t) {
        val p = t.split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (p.size) {
            3 -> (p[0] * 3600 + p[1] * 60 + p[2]).toDouble()
            2 -> (p[0] * 60 + p[1]).toDouble()
            else -> 0.0
        }
    }
    return t.toDoubleOrNull() ?: 0.0
}

/** EPHEMERON (2026-09-04) — opak [parseDurationSec]: [AttachedEpisodeStore] drží sekundy (sjednocený
 *  [SourceEpisode] tvar), RSS zdrojová obrazovka čeká itunes:duration string. 0 = neznámá (prázdný string). */
private fun formatRssDuration(sec: Double): String {
    if (sec <= 0.0) return ""
    val total = sec.toLong()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
