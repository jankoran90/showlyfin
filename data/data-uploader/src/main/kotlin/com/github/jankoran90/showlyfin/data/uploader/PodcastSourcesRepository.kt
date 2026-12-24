package com.github.jankoran90.showlyfin.data.uploader

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.core.domain.matchesQuery
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.RssFeed
import com.github.jankoran90.showlyfin.data.uploader.model.SourceCategory
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/** Karty 2026-12-21: jak dlouho platí výsledek dotazu karty autora / knihy v paměti procesu ([RequestMemo]). */
internal const val CARD_MEMO_TTL_MS = 10 * 60_000L

/** TRELLIS (2026-09-03): oddělovač video/audio DASH proudu v [youtubeVideoUrl] — netisknutelný znak,
 *  v URL se nikdy nevyskytne. Rozděluje `PlaybackScreen.buildMediaItem`. */
val YOUTUBE_DASH_URL_DELIMITER: String = 1.toChar().toString()

/** TRELLIS: sestaví přehrávací URL YouTube videa z [UploaderRemoteDataSource] — sdíleno mezi
 *  [PodcastSourcesRepository.youtubeVideoUrl] a [YoutubeChannelViewModel] (ten jede přímo přes
 *  `uploaderDs`, ne přes repo), ať kombinovací logika (delimiter) nežije na dvou místech odděleně.
 *  360 = jeden progresivní proud. 720/max = video proud + [YOUTUBE_DASH_URL_DELIMITER] + audio proud —
 *  starý kombinovaný HLS (itag 95/96) YouTube přestalo vydávat, appka je spojuje sama v ExoPlayeru. */
fun UploaderRemoteDataSource.youtubeVideoUrl(baseUrl: String, cookie: String, videoId: String, quality: String): String {
    val video = ytVideoUrl(baseUrl, cookie, videoId, quality)
    val audio = ytVideoAudioUrl(baseUrl, cookie, videoId, quality)
    return if (audio != null) "$video$YOUTUBE_DASH_URL_DELIMITER$audio" else video
}

/**
 * PRESET (SHW-65): sdílený seznam ZDROJŮ Poslechu (YouTube kanály + RSS podcasty) uložený NA SERVERU
 * (přidám na jednom telefonu → vidí celá rodina). Jeden zdroj pravdy pro appku = [sources] StateFlow,
 * který reaktivně čtou [ListenViewModel] (render v sekci Podcasty) i AddSourceViewModel (po přidání/
 * odebrání rovnou aktualizuje flow → seznam se přepíše bez ručního refreshe).
 *
 * Zdroj pravdy je SERVER (ne lokální prefs) → držíme jen poslední fetch; baseUrl/cookie čteme ze
 * sdílených `traktPreferences` (klíče `uploader_*`, stejně jako TUNER YouTube cesta).
 */
@Singleton
class PodcastSourcesRepository @Inject constructor(
    private val remote: UploaderRemoteDataSource,
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
    private val offlineCache: SourceOfflineCache,
) {
    private val _sources = MutableStateFlow<List<PodcastSource>>(emptyList())

    // Offline paměť (user 2026-10-12): start z posledního známého seznamu (na pozadí, mimo UI vlákno),
    // každá úspěšná změna seznamu (refresh / přidání / odebrání) se do ní uloží.
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** true = seznam už nastavil server / uživatel — pozdě dočtená paměť ho nesmí přepsat. */
    private var sourcesTouched = false

    private val cacheRestore = cacheScope.launch {
        val cached = offlineCache.readSources() ?: return@launch
        synchronized(this@PodcastSourcesRepository) { if (!sourcesTouched) _sources.value = cached }
    }

    private fun setSources(list: List<PodcastSource>) {
        synchronized(this) {
            sourcesTouched = true
            _sources.value = list
        }
        // Hodnota se čte až pod zámkem cache: poslední doběhnutý zápis vždy uloží nejnovější seznam,
        // i když se souběžné zápisy na IO vláknech předběhnou (Codex review).
        cacheScope.launch { offlineCache.writeSources { _sources.value } }
    }
    val sources = _sources.asStateFlow()

    private val baseUrl get() = prefs.getString("uploader_base_url", "") ?: ""
    private val cookie get() = prefs.getString("uploader_session_cookie", "") ?: ""
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && cookie.isNotBlank()

    /**
     * Znovu načte sdílený seznam ze serveru. GATE pouze na `baseUrl` — cookie smí být PRÁZDNÁ nebo
     * stará: listSources pak dostane 401 a [UploaderAuthInterceptor] se přihlásí uloženým heslem a
     * požadavek zopakuje. Dřív gate na `isConfigured` (vyžadoval i cookie) → na cold startu, kde
     * `ProfileConfigApplier.apply` ZAHODÍ uploader cookie (vynucení reloginu), se zdroje tiše
     * vyprázdnily a vůbec se neposlal request (interceptor neměl co zachytit) → zůstaly prázdné,
     * dokud user nepřepnul záložku. To byl bug „v této knihovně nejsou žádné podcasty" po cold startu.
     */
    suspend fun refresh() {
        // Offline start: volající hned po refresh čtou [sources] → paměť musí být dočtená (Codex review).
        cacheRestore.join()
        if (baseUrl.isBlank()) { synchronized(this) { sourcesTouched = true; _sources.value = emptyList() }; return }
        // Domů do 3 s (2026-12-20): start volal /api/sources 5–6× (Domů, Poslech, Auto, Děti…) → jeden dotaz.
        val url = baseUrl
        sourcesRefresh.run(url) { current ->
            runCatching { remote.listSources(url, cookie) }
                .onSuccess {
                    // Revize 2.0.11: mezitím přidaný/odebraný zdroj nebo jiný server — starší odpověď nepřepisuje.
                    if (!current()) return@onSuccess
                    setSources(it.normalized())
                    Timber.i("[PRESET] zdrojů načteno: %d", it.size)
                }
                .onFailure { Timber.w(it, "[PRESET] načtení zdrojů selhalo — držím poslední známý seznam") }
                .isSuccess
        }
    }
    private val sourcesRefresh = SharedRefresh(cacheScope)

    /**
     * Přidá zdroj (sdíleně na server) a aktualizuje flow. Vrací true při úspěchu.
     * [addedBy] = profileUuid profilu, co zdroj přidává (PROFIL, 2026-08-16) — volající (VM) ho zná
     * z aktivního profilu; repo samo profil nezná (nižší datová vrstva, žádná závislost na core-data).
     */
    suspend fun add(type: String, ref: String, title: String, thumbnail: String?, addedBy: String? = null): Boolean {
        if (!isConfigured) return false
        return runCatching { remote.addSource(baseUrl, cookie, type, ref, title, thumbnail, addedBy) }
            .onSuccess { sourcesRefresh.invalidate(); setSources(it.normalized()) }
            .onFailure { Timber.w(it, "[PRESET] přidání zdroje selhalo") }
            .isSuccess
    }

    /** Odebere zdroj ze sdíleného store a aktualizuje flow. */
    suspend fun remove(id: String): Boolean {
        if (!isConfigured) return false
        return runCatching { remote.removeSource(baseUrl, cookie, id) }
            .onSuccess { sourcesRefresh.invalidate(); setSources(it.normalized()) }
            .onFailure { Timber.w(it, "[PRESET] odebrání zdroje selhalo") }
            .isSuccess
    }

    /**
     * Hledání zdroje podle názvu (YouTube + CZ podcasty). [type] = all|youtube|rss|books.
     * Karty 2026-12-21: `books` (YouTube audioknihy, za studena 3–13 s) přes [cardMemo] — karta autora, karta
     * knihy a Hledat sdílí běžící i nedávný výsledek; ostatní typy beze změny.
     * [shared] = false (psaní v Hledat): dotaz se zruší s volajícím, ne aby se na serveru hromadil pro každou
     * předponu (tester 2.0.19 P2: „Van“ se vrátilo až po „Vancura“).
     */
    suspend fun search(query: String, type: String, shared: Boolean = true, author: Boolean = false): List<SourceSearchResult> {
        val load: suspend () -> List<SourceSearchResult> = {
            remote.searchSources(baseUrl, cookie, query, type, author = author).map { it.copy(thumbnail = it.thumbnail.httpsUrl()) }
        }
        // N105: [author] = stránka autora (všechny jeho uložené knihy) → vlastní klíč paměti
        return if (type == "books" && shared) searchMemo.get("$baseUrl|$type|$author|${query.trim().lowercase()}", load = load) else load()
    }

    private val searchMemo = RequestMemo<List<SourceSearchResult>>(cacheScope, CARD_MEMO_TTL_MS)
    private val relatedMemo = RequestMemo<com.github.jankoran90.showlyfin.data.uploader.model.RelatedResponse>(cacheScope, CARD_MEMO_TTL_MS)

    /**
     * AGORA: objevovací procházení zdrojů. [country] = cz|us|gb|au, [mode] = active|new|az|popular,
     * [category] = id kategorie (string) nebo null, [exclude] = id kategorií k vynechání.
     * Vrací obohacené karty (popis/počet epizod/kategorie); thumbnail normalizován jako v [search].
     */
    suspend fun browse(
        country: String, mode: String, category: String? = null, exclude: List<String>? = null,
        page: Int = 1, pageSize: Int = 30,
    ): List<SourceSearchResult> =
        remote.browseSources(baseUrl, cookie, country, mode, category, exclude, page, pageSize)
            .results.map { it.copy(thumbnail = it.thumbnail.httpsUrl()) }

    /** Hledat › Procházet: kategorie mluveného slova (ČRo) s ukázkou nejnovějších děl. */
    suspend fun browseSpokenCategories(kids: Boolean = false): com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategoriesResponse =
        remote.browseCategories(baseUrl, cookie, kids).let { r ->
            r.copy(categories = r.categories.map { c -> c.copy(preview = c.preview.map { it.copy(thumbnail = it.thumbnail.httpsUrl()) }) })
        }

    /** Hledat › Procházet › Herci: rejstřík (počet děl), [query] = hledání ve jménu. */
    suspend fun browseSpokenActors(query: String? = null) = remote.browseActors(baseUrl, cookie, query).actors

    /** Hledat › Procházet: díla jedné kategorie (podsekce, fulltext v kategorii, řazení nove|abc|kratke). */
    suspend fun browseSpokenCategory(
        id: String, genre: String? = null, topic: String? = null, query: String? = null, sort: String = "nove",
        actor: String? = null, category: String? = null, kids: Boolean = false, decade: String? = null,
        yearFrom: Int? = null, yearTo: Int? = null, forKids: Boolean = false,
    ): com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategoryResponse =
        remote.browseCategory(baseUrl, cookie, id, genre, topic, query, sort, actor, category, kids, decade, yearFrom, yearTo, forKids).let { r ->
            r.copy(results = r.results.map { it.copy(thumbnail = it.thumbnail.httpsUrl()) })
        }

    /** Aktuální karty děl uložených v knihovně, ve stejném pořadí (null = dílo v katalogu už není). */
    suspend fun browseCards(works: List<com.github.jankoran90.showlyfin.data.uploader.model.SavedWorkRef>): List<com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult?> =
        remote.browseCards(baseUrl, cookie, works).cards.map { it?.copy(thumbnail = it.thumbnail.httpsUrl()) }

    /** Police souvisejících děl k titulu: zdarma (táž kniha), herci, „Hraje X", „Další od autora", kategorie. */
    suspend fun browseRelated(
        title: String, author: String? = null, people: List<String> = emptyList(), ref: String? = null, kids: Boolean = false,
    ): com.github.jankoran90.showlyfin.data.uploader.model.RelatedResponse =
        // Karty 2026-12-21: detail knihy (verze z katalogu) a police Související chtějí totéž souběžně → jeden dotaz.
        relatedMemo.get(listOf(baseUrl, title, author, people.joinToString(","), ref, kids).joinToString("|")) {
            loadRelated(title, author, people, ref, kids)
        }

    private suspend fun loadRelated(title: String, author: String?, people: List<String>, ref: String?, kids: Boolean) =
        remote.browseRelated(baseUrl, cookie, title, author, people, ref, kids).let { r ->
            r.copy(
                free = r.free.map { it.copy(thumbnail = it.thumbnail.httpsUrl()) },
                shelves = r.shelves.map { s -> s.copy(items = s.items.map { it.copy(thumbnail = it.thumbnail.httpsUrl()) }) },
            )
        }

    /** AGORA: kategorie podcastů pro danou zemi (CZ kategorie ≠ Apple žánr). */
    suspend fun categories(country: String): List<SourceCategory> =
        remote.getCategories(baseUrl, cookie, country).categories

    /**
     * AGORA (F5): dohledá VIDEO verzi audio epizody na YouTube. [query] = název podcastu + název epizody.
     * Vrací kandidáty (řadí backend dle relevance) — výběr nejlepšího řeší volající (VM dle délky/uploadera).
     */
    suspend fun findEpisodeVideo(query: String, limit: Int = 6): List<com.github.jankoran90.showlyfin.data.uploader.model.EpisodeVideo> {
        if (!isConfigured || query.isBlank()) return emptyList()
        return runCatching { remote.findEpisodeVideo(baseUrl, cookie, query, limit) }
            .onFailure { Timber.w(it, "[AGORA] hledání video verze epizody selhalo") }
            .getOrDefault(emptyList())
    }

    /** Přehrávací URL YouTube videa — viz [UploaderRemoteDataSource.youtubeVideoUrl]. */
    fun youtubeVideoUrl(videoId: String, quality: String = "720"): String =
        remote.youtubeVideoUrl(baseUrl, cookie, videoId, quality)

    // BUG (2026-09-04, user „starší díl se nezobrazí na kartě/Domů, chci plnou podporu"): cache pro
    // [resolveYoutubeEpisode] — drahá plná extrakce (~1-2s+), volá se jen pro pár konkrétních
    // rozposlouchaných video_id mimo normálně načtené okno, ale KAŽDÝ Domů refresh by jinak zaplatil
    // znovu. `Singleton` repo → cache přežije mezi obrazovkami/refreshi, jen ne restart appky.
    private val ytVideoInfoCache = java.util.concurrent.ConcurrentHashMap<String, SourceEpisode>()

    /** Metadata + přehratelný [SourceEpisode] JEDNOHO YouTube videa MIMO normálně načtené okno kanálu
     *  (rozposlouchaná/rozkoukaná epizoda starší než `getYtFeed`/`searchYtFeed` limit) — viz
     *  [UploaderRemoteDataSource.getYtVideoInfo]. `null` = video nenalezeno/smazané/chyba. NEvolat
     *  plošně pro procházení — jen pro jednotlivé konkrétní resume marky. */
    suspend fun resolveYoutubeEpisode(videoId: String, sourceTitle: String? = null): SourceEpisode? {
        ytVideoInfoCache[videoId]?.let { return it }
        if (!isConfigured) return null
        val result = runCatching { remote.getYtVideoInfo(baseUrl, cookie, videoId) }
            .onFailure { Timber.w(it, "[TUNER] getYtVideoInfo($videoId) selhalo") }
            .getOrNull()
            ?.takeIf { !it.title.isNullOrBlank() }
            ?.let { ep ->
                SourceEpisode(
                    id = ep.id,
                    title = ep.title,
                    subtitle = sourceTitle ?: ep.uploader,
                    streamUrl = remote.ytStreamUrl(baseUrl, cookie, ep.id, "audio"),
                    imageUrl = com.github.jankoran90.showlyfin.data.uploader.model.ytSafeThumbnail(ep.id, ep.thumbnail.httpsUrl()),
                    date = ep.uploadDate,
                    resumeKey = "yt:${ep.id}",
                    description = ep.description,
                    durationSec = ep.duration ?: 0.0,
                    viewCount = ep.viewCount,
                    // 2026-12-18: kanál dílu (i nesledovaný) → Domů/fronta nesou jeho ID, ne název.
                    sourceKey = ep.channelId?.takeIf { it.isNotBlank() }?.let { "youtube:$it" },
                )
            }
        // ConcurrentHashMap nebere null (NPE by shodila celou řadu Pokračovat) a dočasnou chybu
        // si stejně nechceme pamatovat do restartu → kešuj jen úspěch.
        if (result != null) ytVideoInfoCache[videoId] = result
        return result
    }

    /** Epizody RSS podcastu (přímé audio enclosure URL). */
    suspend fun loadRss(feedUrl: String, limit: Int = 50): RssFeed = loadRssInner(feedUrl, limit) {}

    /** [onOffline] = vrací se poslední uložený feed místo odpovědi serveru (revize 2.0.11: ten se nesdílí). */
    private suspend fun loadRssInner(feedUrl: String, limit: Int, onOffline: () -> Unit): RssFeed = try {
        remote.getRssFeed(baseUrl, cookie, feedUrl, limit).let { feed ->
            feed.copy(
                image = feed.image.httpsUrl(),
                episodes = feed.episodes.map { it.copy(image = it.image.httpsUrl()) },
            )
        }.also { feed -> cacheScope.launch { offlineCache.writeRss(feedUrl, feed) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Offline / výpadek: poslední načtený feed (stažené díly pak jdou přehrát), jinak původní chyba.
        offlineCache.readRss(feedUrl)?.also { onOffline(); Timber.w(e, "[OFFLINE] feed z paměti: %s", feedUrl) } ?: throw e
    }

    /**
     * CRUISE (SHW-70): epizody libovolného zdroje (YouTube/RSS/NaVýbornou) jako přehratelné [SourceEpisode]
     * s PŘÍMOU stream URL — pro Android Auto browse strom (a sdílitelné jinde). Datová vrstva vlastní
     * stavbu URL: YouTube = proxy `/api/yt/stream?kind=audio`, RSS = přímá enclosure `audioUrl`.
     */
    suspend fun loadEpisodes(source: PodcastSource, limit: Int = 50): List<SourceEpisode> {
        if (baseUrl.isBlank()) return emptyList()
        // Domů do 3 s (2026-12-20): Nové díly a Pokračovat chtějí na startu tytéž feedy → jeden dotaz (viz [EpisodesMemo]).
        // Název a obal zdroje se zapékají do dílů → patří do klíče (revize 2.0.11).
        val key = "$baseUrl|${source.type}:${source.ref}|${source.title}|${source.thumbnail}"
        return episodesMemo.get(key, limit) { lim, onOffline -> fetchEpisodes(source, lim, onOffline) }
    }
    private val episodesMemo = EpisodesMemo(cacheScope)

    private suspend fun fetchEpisodes(source: PodcastSource, limit: Int, onOffline: () -> Unit): List<SourceEpisode> {
        // WEFT (SHW-75/W4): gate jen na baseUrl, NE na cookie. Na cold startu je cookie prázdná
        // (ProfileConfigApplier ji při aplikaci profilu čistí) → `!isConfigured` dřív tiše vracel []
        // → Timeline „Nepodařilo se načíst nové epizody" dokud user nepřepnul záložku. Request
        // s prázdnou/starou cookie → 401 → UploaderAuthInterceptor relogin heslem → retry 200.
        // Stejná oprava jako ROSTER-FIX provedl v refresh().
        if (baseUrl.isBlank()) return emptyList()
        return runCatching {
            when (source.type) {
                "youtube" -> remote.getYtFeed(baseUrl, cookie, source.ref, limit).entries.map { ep ->
                    SourceEpisode(
                        id = ep.id,
                        title = ep.title,
                        subtitle = source.title,
                        streamUrl = remote.ytStreamUrl(baseUrl, cookie, ep.id, "audio"),
                        imageUrl = (ep.thumbnail ?: source.thumbnail).httpsUrl(),
                        date = ep.uploadDate,
                        resumeKey = "yt:${ep.id}",   // shoda s YoutubeChannelViewModel.episodeKey
                        description = ep.description,
                        durationSec = ep.duration ?: 0.0,
                    )
                }
                "ctv" -> remote.getCtvFeed(baseUrl, cookie, source.ref, limit).episodes.map { ep ->
                    SourceEpisode(
                        id = ep.id,
                        title = ep.title,
                        subtitle = source.title,
                        streamUrl = remote.ctvAudioUrl(baseUrl, cookie, ep.id),
                        imageUrl = (ep.image ?: source.thumbnail).httpsUrl(),
                        date = ep.date,
                        resumeKey = "ctv:${ep.id}",   // shoda s CtvProgramViewModel.episodeKey
                        description = ep.description,
                        durationSec = ep.duration ?: 0.0,
                        seriesTitle = ep.seasonTitle?.takeIf { it.isNotBlank() },
                    )
                }
                else -> loadRssInner(source.ref, limit, onOffline).let { feed ->
                    feed.episodes.map { ep ->
                        SourceEpisode(
                            id = ep.id,
                            title = ep.title,
                            subtitle = source.title,
                            streamUrl = ep.audioUrl,
                            imageUrl = ep.image ?: feed.image ?: source.thumbnail,
                            date = ep.date,
                            resumeKey = "rss:${ep.id}",   // shoda s RssPodcastViewModel.episodeKey
                            link = ep.link,
                            description = ep.description,
                            durationSec = parseDurationSec(ep.duration),
                            // ADAPT (2026-09-04): nese se dál, ať Domů umí spustit VIDEO verzi RSS
                            // epizody (NaVýbornou), ne jen poslech — viz [HomeViewModel.videoLaunch].
                            jfItemId = ep.jfItemId,
                        )
                    }
                }
            }
        }.onSuccess { eps -> if (source.type != "rss") cacheScope.launch { offlineCache.writeEpisodes(source.key, eps) } }
            .onFailure { Timber.w(it, "[CRUISE] načtení epizod zdroje '%s' selhalo", source.title) }
            // RSS má paměť už v [loadRss]; YouTube/ČT tady (offline Domů / Poslech dětí).
            .getOrElse { onOffline(); if (source.type != "rss") offlineCache.readEpisodes(source.key).orEmpty() else emptyList() }
    }

    /**
     * TRAWL (Slovo, 2026-09-02, user „fulltext vč. celé historie, napříč zdroji"): hledá SOUČASNĚ
     * přes VŠECHNY sledované zdroje. YouTube = živé `/feed_search` (YouTube VLASTNÍ „Search this
     * channel", indexuje i popis, NENÍ omezené na lokálně načtenou cache — viz INCIDENT 2026-08-22,
     * proč appka NEstahuje celou historii sama). RSS/NaVýbornou/ČT nemají fulltext endpoint na
     * serveru → [loadEpisodes] s velkým limitem (feed se stejně stahuje celý, viz `/api/rss/feed`
     * strop 200→1000) + klientský [matchesQuery] (diakritika/case-insensitive) na název+popis.
     */
    suspend fun searchEpisodes(
        query: String,
        limitPerSource: Int = 30,
        // Profilová viditelnost ([PodcastSource.isVisibleTo]) — hledá jen ve zdrojích, které profil vidí.
        isVisible: (PodcastSource) -> Boolean = { true },
        // Slovo 2026-12-14 (user „proč nejsou výsledky do 3–5 s"): průběžné výsledky, jak který zdroj odpoví
        // (YouTube kanály server hledá po dvou, nejpomalejší dřív držel celé Díly).
        onPartial: ((List<SourceEpisode>) -> Unit)? = null,
        // Prohlídka Slova (hledání): selhání zdroje (síť/server) — volající pozná „nehledalo se“ od „nic není“.
        onSourceFailed: (() -> Unit)? = null,
    ): List<SourceEpisode> = coroutineScope {
        if (baseUrl.isBlank() || query.isBlank()) return@coroutineScope emptyList()
        val done = java.util.concurrent.ConcurrentLinkedQueue<List<SourceEpisode>>()
        _sources.value.filter(isVisible)
            .map { source ->
                async {
                    searchOneSource(source, query, limitPerSource, onSourceFailed).also { found ->
                        if (onPartial != null && found.isNotEmpty()) {
                            done.add(found)
                            onPartial(done.flatten())
                        }
                    }
                }
            }.awaitAll().flatten()
    }

    /**
     * TRAWL/FOCUS (Slovo, 2026-09-03, user „hlavně bych měl hledat na jedním zdrojem, ne plošně —
     * kor když to prohledá vše od počátku věků"): hledání jen v JEDNOM zdroji (lupa v obrazovce
     * YouTube kanálu / RSS / Na Výbornou), nahrazuje starý pevný textový filtr. Stejná datová cesta
     * jako [searchEpisodes], bez fan-outu přes všechny sledované zdroje → rychlejší, levnější.
     */
    suspend fun searchInSource(
        source: PodcastSource, query: String, limit: Int = 50, onSourceFailed: (() -> Unit)? = null,
    ): List<SourceEpisode> {
        if (baseUrl.isBlank() || query.isBlank()) return emptyList()
        return searchOneSource(source, query, limit, onSourceFailed)
    }

    private suspend fun searchOneSource(
        source: PodcastSource, query: String, limitPerSource: Int, onFailed: (() -> Unit)? = null,
    ): List<SourceEpisode> =
        runCatching {
            if (source.type == "youtube") {
                remote.searchYtFeed(baseUrl, cookie, source.ref, query, limitPerSource).entries.map { ep ->
                    SourceEpisode(
                        id = ep.id,
                        title = ep.title,
                        subtitle = source.title,
                        streamUrl = remote.ytStreamUrl(baseUrl, cookie, ep.id, "audio"),
                        imageUrl = (ep.thumbnail ?: source.thumbnail).httpsUrl(),
                        date = ep.uploadDate,
                        resumeKey = "yt:${ep.id}",
                        description = ep.description,
                        durationSec = ep.duration ?: 0.0,
                        viewCount = ep.viewCount,
                        sourceKey = "${source.type}:${source.ref}",
                    )
                }
            } else {
                val all = loadEpisodes(source, limit = 500)
                // N63 (tester 2.0.17, ANR): normalizace názvů a popisů stovek dílů běžela na hlavním vlákně
                // volajícího (viewModelScope) → filtr na Default.
                kotlinx.coroutines.withContext(Dispatchers.Default) {
                    all.filter { matchesQuery(query, it.title, it.description) }
                        .map { it.copy(sourceKey = "${source.type}:${source.ref}") }
                }
            }
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            Timber.w(it, "[TRAWL] hledání ve zdroji '%s' selhalo", source.title)
            onFailed?.invoke()
        }.getOrDefault(emptyList())
}

/**
 * Protocol-relative `//host/...` → `https:`. yt3/RSS thumbnaily chodí často bez schématu, Coil je pak
 * nenačte (prázdný cover zdroje). Obranná normalizace — backend (uploader/antenna) už normalizuje, tohle
 * je pojistka pro stará/cachovaná data. PRESET FIX 2.
 */
private fun String?.httpsUrl(): String? =
    if (this != null && startsWith("//")) "https:$this" else this

private fun List<PodcastSource>.normalized(): List<PodcastSource> =
    map { it.copy(thumbnail = it.thumbnail.httpsUrl()) }

/** itunes:duration → sekundy (RSS). Podporuje "HH:MM:SS", "MM:SS" i čisté sekundy. 0 = neznámé. */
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
