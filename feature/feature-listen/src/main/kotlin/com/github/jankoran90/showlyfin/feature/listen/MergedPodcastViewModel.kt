package com.github.jankoran90.showlyfin.feature.listen

import android.content.SharedPreferences
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.offline.OfflineDownloadManager
import com.github.jankoran90.showlyfin.data.offline.OfflineRequest
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.ejectIfLoaded
import com.github.jankoran90.showlyfin.feature.listen.player.enqueue
import com.github.jankoran90.showlyfin.feature.listen.player.DirectAudio
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.github.jankoran90.showlyfin.feature.listen.player.PodcastLinkStore
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode
import com.github.jankoran90.showlyfin.feature.listen.tv.ListenSpeakerCaster
import com.github.jankoran90.showlyfin.feature.listen.tv.ListenTvCaster
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/**
 * TWINE (SHW-74 / plán F7): SLOUČENÝ pohled na pořad, jehož audio (RSS) a video (YouTube) verze byly
 * propojeny ([PodcastLinkStore]). Načte epizody všech členských zdrojů přes sjednocené
 * [PodcastSourcesRepository.loadEpisodes], spáruje audio↔video ([PodcastPairing]) a vystaví řádky se
 * správným datem (audio/RSS). Přehrávání jde stejnou cestou jako Timeline/RSS obrazovky (sdílený
 * [AudiobookPlayerConnection] + resume klíče `rss:`/`yt:`), video přes proxy URL jako YouTube kanál.
 */
@HiltViewModel
class MergedPodcastViewModel @Inject constructor(
    private val repo: PodcastSourcesRepository,
    private val connection: AudiobookPlayerConnection,
    private val offline: OfflineDownloadManager,
    private val linkStore: PodcastLinkStore,
    private val tvCaster: ListenTvCaster,
    private val speakerCaster: ListenSpeakerCaster,
    private val resumeStore: DirectResumeStore,
    private val videoResumeStore: com.github.jankoran90.showlyfin.core.domain.resume.VideoResumeStore,
    @javax.inject.Named("traktPreferences") private val prefs: SharedPreferences,
    private val profileRepository: com.github.jankoran90.showlyfin.core.data.ProfileRepository,
) : ViewModel() {

    /** Stav stahování epizod (badge / akce). Klíč = [PodcastPairing.MergedEpisode.key]. */
    val offlineStates = offline.states

    /** Stav přehrávače → zvýraznění hrané epizody + ikona hraje/pauza. */
    val playerState = connection.state

    /** Uložené pozice direct epizod (mediaId = resume klíč) → progres + „Pokračovat" u nehrané. */
    val resumeMarks = resumeStore.marks

    /** WEFT (SHW-75/W1): jednorázová hláška po pokusu o cast na TV (Toast v obrazovce). Parita s YT/RSS. */
    private val _castMessage = MutableStateFlow<String?>(null)
    val castMessage = _castMessage.asStateFlow()

    fun consumeCastMessage() { _castMessage.value = null }

    private val baseUrl get() = prefs.getString("uploader_base_url", "") ?: ""
    private val cookie get() = prefs.getString("uploader_session_cookie", "") ?: ""
    // CLARITY: kvalita videa pro stream z Nastavení (360 progresiv / 720·max HLS).
    private val streamQuality get() = PodcastVideoQuality.stream(prefs)

    data class UiState(
        val isLoading: Boolean = false,
        val error: String? = null,
        val title: String = "",
        val image: String? = null,
        val episodes: List<PodcastPairing.MergedEpisode> = emptyList(),
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private var loadedFor: String? = null
    private var loadedProfile: String? = null
    private var loadGen = 0

    init {
        // Revize prohlídky (Codex P1): změna profilu nebo dětského schválení → otevřený sloučený pořad se načte znovu.
        viewModelScope.launch {
            profileRepository.activeProfileWithConfig
                .map { (p, cfg) -> Triple(p?.profileUuid, p?.isAdmin, cfg.visibleForKidsSourceKeys) }
                .distinctUntilChanged()
                .drop(1)
                .collect { loadedFor?.let { g -> loadedProfile = STALE; load(g) } }
        }
    }

    /** WEFT (SHW-75/W2-FIX): členské zdroje skupiny → odvození REF pro `itemId` fronty (cover skok). */
    private var members: List<PodcastSource> = emptyList()

    /** Načti sloučený pohled propojené skupiny [groupId]. */
    fun load(groupId: String) {
        // Revize (Codex P1): profil a config atomicky z jedné dvojice; každé načtení má vlastní generaci.
        val (profile, cfg) = profileRepository.activeProfileWithConfig.value
        val profileKey = profile?.profileUuid
        if (loadedFor == groupId && loadedProfile == profileKey && _state.value.episodes.isNotEmpty()) return
        // Prohlídka 2026-12-19: VM sdílený pro aktivitu → díly jiné skupiny (i jiného profilu) neukazovat, pozdní odpověď zahodit.
        if (loadedFor != groupId || loadedProfile != profileKey) _state.update { it.copy(episodes = emptyList()) }
        loadedFor = groupId
        loadedProfile = profileKey
        val myGen = ++loadGen
        fun stale() = myGen != loadGen
        val group = linkStore.links.value.firstOrNull { it.id == groupId }
        if (group == null) {
            _state.update { it.copy(isLoading = false, error = "Propojení už neexistuje.") }
            return
        }
        // Prohlídka P1: dítě (i neověřený profil) vidí jen díly zdrojů, které rodič schválil celé — dřív stačil
        // jeden schválený zdroj a dítě pustilo i díly neschváleného kanálu propojeného s ním.
        val kidsKeys = cfg.visibleForKidsSourceKeys
        members = group.members.mapNotNull { mk -> repo.sources.value.firstOrNull { linkStore.key(it) == mk } }
            .filter { profile?.isAdmin == true || linkStore.key(it) in kidsKeys }
        val title = group.title ?: members.firstOrNull()?.title.orEmpty()
        val image = group.thumbnail ?: members.firstNotNullOfOrNull { it.thumbnail }
        _state.update { it.copy(isLoading = true, error = null, title = title, image = image) }
        viewModelScope.launch {
            val episodesBySource = runCatching {
                withContext(Dispatchers.IO) {
                    members.map { src -> async { src to repo.loadEpisodes(src, limit = EPISODES_PER_SOURCE) } }.awaitAll()
                }
            }.getOrElse {
                if (stale()) return@launch
                Timber.w(it, "[TWINE] načtení epizod propojeného pořadu selhalo")
                _state.update { s -> s.copy(isLoading = false, error = "Nepodařilo se načíst epizody.") }
                return@launch
            }
            if (stale()) return@launch
            val audio = episodesBySource.flatMap { it.second }.filter { it.resumeKey?.startsWith("rss:") == true }
            val video = episodesBySource.flatMap { it.second }.filter { it.resumeKey?.startsWith("yt:") == true }
            val merged = PodcastPairing.pairEpisodes(audio, video)
            _state.update { it.copy(isLoading = false, episodes = merged, image = image ?: merged.firstNotNullOfOrNull { e -> e.imageUrl }) }
            // RESONANCE (SHW-81) D: dovyplň popis + datum u UŽ stažených epizod z čerstvých feedů (parita
            // s RSS backfill) → offline detail je ukáže i u pořadů otevřených přes sloučený pohled.
            // Ne-stažené epizody backfillMeta ignoruje (levný no-op).
            // PERF (2026-08-15, WATCHDOG incident): backfillMeta serializuje CELÝ stažený index na hlavním
            // vlákně při každé změně → přesunuto na IO (viz RssPodcastViewModel — stejný fix).
            withContext(Dispatchers.IO) {
                merged.forEach { ep ->
                    offline.backfillMeta(ep.key, ep.description, parseEpisodeDateMs(ep.date), members.firstOrNull { it.type == "rss" }?.let { "rss:${it.ref}" })
                }
            }
        }
    }

    fun unlink() {
        loadedFor?.let { linkStore.unlink(it) }
    }

    // ───────────────────────── Přehrávání / fronta / offline ─────────────────────────

    private fun toQueued(ep: SourceEpisode): QueuedEpisode {
        val key = ep.resumeKey ?: ep.id
        val podcast = ep.subtitle ?: _state.value.title
        val localUrl = offline.localVideo(key)?.let { Uri.fromFile(it).toString() }
        // WEFT (SHW-75/W2-FIX): itemId = REF členského zdroje téhož typu jako epizoda (`rss:`→rss member,
        // `yt:`→youtube member). `currentSourceTarget()` z něj odvodí cover-skok → `groupFor(type, ref)`
        // najde TUTO sloučenou skupinu → cover otevře sloučenou kartu + zvýrazní epizodu (ne NaVýbornou).
        val epType = if (key.startsWith("yt:")) "youtube" else "rss"
        val sourceRef = members.firstOrNull { it.type == epType }?.ref
            ?: members.firstOrNull()?.ref
        return QueuedEpisode(
            itemId = sourceRef ?: _state.value.title.ifBlank { "merged" },
            episodeId = key,
            title = ep.title,
            coverUrl = ep.imageUrl ?: _state.value.image,
            description = ep.description,
            podcastTitle = podcast,
            direct = DirectAudio(url = localUrl ?: ep.streamUrl, durationSec = ep.durationSec, author = podcast),
        )
    }

    /** Přehraj AUDIO verzi (RSS enclosure preferováno; u jen-video epizody = YT audio proxy). */
    fun playAudio(item: PodcastPairing.MergedEpisode) {
        val a = item.audio ?: return
        connection.playDirectEpisode(toQueued(a))
    }

    /** „Pokračovat" u načtené pozastavené epizody → navázat bez reloadu. */
    fun resumeCurrent() = connection.play()

    /** WEFT (SHW-75/W1): fronta s volbou pozice (další = hned po aktuální / na konec) — parita s RSS/YT. */
    fun enqueue(item: PodcastPairing.MergedEpisode, atFront: Boolean = false) {
        val a = item.audio ?: return
        connection.enqueue(toQueued(a), atFront = atFront)
    }

    /** User (2026-08-15 16:49) — „Reset poslechu" u rozposlouchané epizody (long-press menu). */
    fun resetPosition(item: PodcastPairing.MergedEpisode) {
        // 2026-10-02: ukončená epizoda nesmí dál viset v mini-liště (hraje se klíčem audio verze, viz [toQueued]).
        item.audio?.let { connection.ejectIfLoaded(it.resumeKey ?: it.id) }
        connection.ejectIfLoaded(item.key)
        resumeStore.clear(item.key)
        clearVideoMark(item)
    }

    /** Prohlídka 2026-12-19 (parita s YouTube/ČT): pozice spárovaného videa jinak drží díl v Rozposlouchaných. */
    private fun clearVideoMark(item: PodcastPairing.MergedEpisode) {
        item.video?.let { v -> videoResumeStore.clear(v.resumeKey ?: v.id) }
    }

    /** User (2026-08-16, „chci volbu, která označí jako poslechnuto") — ruční „Označit jako poslechnuté". */
    fun markFinished(item: PodcastPairing.MergedEpisode) {
        resumeStore.markFinished(item.key)
        clearVideoMark(item)
    }

    /** VIDEO URL pro přehrání i cast na TV — jen u epizody s video verzí. CLARITY: 360 progresiv / 720·max HLS. */
    fun videoUrl(item: PodcastPairing.MergedEpisode): String? {
        val v = item.video ?: return null
        val id = v.resumeKey?.removePrefix("yt:") ?: v.id
        return repo.youtubeVideoUrl(id, streamQuality)
    }

    /** „Na repro" (2026-10-03): zvuk audio verze (RSS enclosure / YT audio proxy) na Chromecast u receiveru. */
    fun castAudioToSpeaker(item: PodcastPairing.MergedEpisode) {
        val a = item.audio ?: return
        viewModelScope.launch {
            _castMessage.value = speakerCaster.castAudio(
                a.streamUrl, item.title, item.imageUrl ?: _state.value.image, a.resumeKey ?: a.id,
            )
        }
    }

    /**
     * WEFT (SHW-75/W1): pošle VIDEO verzi (YouTube) propojené epizody na běžící TV session (FERRY cast),
     * stejnou cestou jako YouTube kanál. Jen u epizod s video verzí. Parita „Přehrát na TV (video)".
     */
    fun castVideoToTv(item: PodcastPairing.MergedEpisode) {
        val url = videoUrl(item) ?: return
        viewModelScope.launch {
            _castMessage.value = tvCaster.castVideo(url, item.title, item.imageUrl, item.key, onStatus = { _castMessage.value = it })
        }
    }

    fun download(item: PodcastPairing.MergedEpisode) {
        val a = item.audio ?: return
        if (a.streamUrl.isBlank()) return
        offline.enqueue(
            OfflineRequest(
                key = item.key,
                title = item.title.ifBlank { _state.value.title },
                subtitle = _state.value.title,
                type = OfflineRequest.TYPE_PODCAST,
                sourceLabel = if (a.resumeKey?.startsWith("yt:") == true) "YouTube" else "Podcast",
                videoUrl = a.streamUrl,
                posterUrl = item.imageUrl ?: _state.value.image,
                durationSec = a.durationSec,
                description = item.description,
                publishedAt = parseEpisodeDateMs(item.date),
                // RESONANCE (SHW-81) D: klíč RSS zdroje (audio verze) pro filtr skrytých pořadů offline.
                sourceKey = members.firstOrNull { it.type == "rss" }?.let { "rss:${it.ref}" },
            ),
        )
    }

    fun deleteOffline(item: PodcastPairing.MergedEpisode) = offline.delete(item.key)

    companion object {
        private const val EPISODES_PER_SOURCE = 30
        private const val STALE = "\u0000stale"
    }
}
