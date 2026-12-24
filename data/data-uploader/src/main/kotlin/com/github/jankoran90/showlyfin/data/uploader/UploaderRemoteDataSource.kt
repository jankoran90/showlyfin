package com.github.jankoran90.showlyfin.data.uploader

import com.github.jankoran90.showlyfin.data.uploader.model.*

interface UploaderRemoteDataSource {
    suspend fun getStreams(baseUrl: String, sessionCookie: String, mediaType: String, imdbId: String, season: Int? = null, episode: Int? = null, strict: Boolean? = null, link: String? = null, wideLastResort: Boolean? = null): List<UploaderStream>
    // Plan CASCADE Fáze 3: probnuté zdroje (reálný addMagnet test) — jen smysluplné (instant/downloadable), mrtvé+infringing pryč.
    suspend fun getProbedStreams(baseUrl: String, sessionCookie: String, mediaType: String, imdbId: String, season: Int? = null, episode: Int? = null): List<UploaderStream>
    suspend fun resolveStream(baseUrl: String, sessionCookie: String, infoHash: String, fileIdx: Int = 0, ctx: UploaderResolveContext? = null): String
    suspend fun resolveCometStream(baseUrl: String, sessionCookie: String, cometPath: String, ctx: UploaderResolveContext? = null): String
    suspend fun rdAdd(baseUrl: String, sessionCookie: String, infoHash: String?, fileIdx: Int, cometPath: String?): UploaderRdAddResponse
    suspend fun rdProgress(baseUrl: String, sessionCookie: String, torrentId: String, fileIdx: Int): UploaderRdProgressResponse
    /** Bod 3 re-verify: je infoHash STÁLE stažený (cached) na RD účtu? (levné, cache 60 s). */
    suspend fun rdCached(baseUrl: String, sessionCookie: String, infoHash: String): Boolean
    suspend fun rdSearch(baseUrl: String, sessionCookie: String, title: String, year: Int?): List<UploaderStream>
    // Plan WINNOW (SHW-41, item 2): bezpečný úklid RD — smaž torrenty z [hashes] kromě [keepHash]. Vrací počet smazaných.
    suspend fun rdCleanup(baseUrl: String, sessionCookie: String, keepHash: String?, hashes: List<String>): Int
    // Plan LEDGER (SHW-43): správa RD účtu z Nastavení — seznam všeho na RD + ruční/hromadné mazání.
    suspend fun rdList(baseUrl: String, sessionCookie: String, force: Boolean = false): List<UploaderRdSavedItem>
    suspend fun rdDelete(baseUrl: String, sessionCookie: String, hashes: List<String>): Int
    suspend fun rdPurgeOrphans(baseUrl: String, sessionCookie: String): Int
    suspend fun rdMatch(baseUrl: String, sessionCookie: String, items: List<RdMatchItem>): List<Int>
    suspend fun getRdLibrary(baseUrl: String, sessionCookie: String): RdLibraryResponse
    suspend fun getStreamFilter(baseUrl: String, sessionCookie: String): StreamFilterPrefs
    suspend fun putStreamFilter(baseUrl: String, sessionCookie: String, prefs: StreamFilterPrefs)
    suspend fun capture(baseUrl: String, sessionCookie: String, request: UploaderCaptureRequest): UploaderCaptureResponse
    suspend fun login(baseUrl: String, password: String): String
    // Plan PROFILES Fáze 2 — config balík per profil (raw JSON; key = jellyfinUserId)
    suspend fun getProfileConfig(baseUrl: String, sessionCookie: String, key: String): String?
    suspend fun putProfileConfig(baseUrl: String, sessionCookie: String, key: String, json: String)
    // COMPASS follow-up — Oblíbené per profil (raw JSON tělo {"favorites":[…]}; key = jellyfinUserId)
    suspend fun getProfileFavorites(baseUrl: String, sessionCookie: String, key: String): String?
    suspend fun putProfileFavorites(baseUrl: String, sessionCookie: String, key: String, json: String)
    // BESPOKE F2 — akumulovaná doporučení „Pro tebe" per profil (raw JSON {"recommendations":[…]})
    suspend fun getProfileRecommendations(baseUrl: String, sessionCookie: String, key: String): String?
    suspend fun putProfileRecommendations(baseUrl: String, sessionCookie: String, key: String, json: String)
    // BESPOKE F3 — vlastní hodnocení filmů 1–10 hvězd per profil (raw JSON {"ratings":[…]})
    suspend fun getProfileRatings(baseUrl: String, sessionCookie: String, key: String): String?
    suspend fun putProfileRatings(baseUrl: String, sessionCookie: String, key: String, json: String)
    // SIEVE follow-up — Zapamatované zdroje per profil (raw JSON {"sources":[…]})
    suspend fun getProfileWorkingSources(baseUrl: String, sessionCookie: String, key: String): String?
    suspend fun putProfileWorkingSources(baseUrl: String, sessionCookie: String, key: String, json: String)
    // SUBSTRATE (SHW-99) F2b — generický delta sync per profil+doména (favorites/working-sources/ratings/…).
    // pull `?since=v` → null při chybě (offline safety); push dirty řádků → null při chybě.
    suspend fun getProfileDelta(baseUrl: String, sessionCookie: String, key: String, domain: String, since: Long): DeltaResponse?
    suspend fun postProfileDelta(baseUrl: String, sessionCookie: String, key: String, domain: String, rows: List<DeltaRow>): DeltaPushResponse?
    // SUBSTRATE F2c KROK 2 — kopne server mirror po Trakt loginu (server hned natáhne Trakt vkus). null = chyba/offline.
    suspend fun mirrorRefresh(baseUrl: String, sessionCookie: String, key: String): MirrorRefreshResponse?

    // Čtení serverového zrcadla „Chci vidět" — záloha, když appce vyprší vlastní Trakt token (401).
    suspend fun mirrorWatchlist(baseUrl: String, sessionCookie: String, key: String): MirrorReadResponse?
    // SEZONA (SHW-113) — sledovanost seriálu PO DÍLECH z Traktu. null = chyba/offline (fajfky nechat být).
    suspend fun showProgress(baseUrl: String, sessionCookie: String, key: String, imdb: String?, tmdb: Long?, fresh: Boolean = false): ShowProgressResponse?
    // AUTEUR (SHW-91) — kurátorský mozek: taste payload (raw JSON) → doporučení (raw JSON), nebo null při chybě.
    suspend fun curatorRecommend(baseUrl: String, sessionCookie: String, json: String): String?

    /** „Protože jsi viděl X" — podobné jednomu titulu (`/curator/similar`). */
    suspend fun curatorSimilar(baseUrl: String, sessionCookie: String, json: String): String?
    // FILMYCAST — cast telefon→TV do Filmy appky. castCommand = zařaď příkaz (bodyJson) pro profil (jellyfinUserId);
    // true = HTTP OK. castCommandGet = POP (vrátí+smaže) čekající příkaz pro profil → raw JSON (`{pending:…}`) nebo null.
    suspend fun castCommand(baseUrl: String, sessionCookie: String, profile: String, bodyJson: String): Boolean
    suspend fun castCommandGet(baseUrl: String, sessionCookie: String, profile: String): String?
    /** Jako [castCommand], ale vrací id zařazeného příkazu (pro [castState]); "" = přijato bez id (starý server), null = selhalo. */
    suspend fun castCommandSend(baseUrl: String, sessionCookie: String, profile: String, bodyJson: String): String?
    /** Stav příkazu: pending / picked / expired / cancelled / unknown / none; null = server nedostupný. */
    suspend fun castState(baseUrl: String, sessionCookie: String, commandId: String): String?
    // LAPIDARY (SHW-96) — vzácné klenoty. cacheOne = watchlist/favorite trigger (fire-and-forget, backend běží na pozadí,
    // po nacachování zapíše auto-WorkingSource do profilu). gemsCatalog = obsah sekce (raw JSON {"items":[…]}), null při chybě.
    suspend fun gemsCacheOne(baseUrl: String, sessionCookie: String, imdb: String, tmdb: Long, profile: String, policy: String, title: String, year: Int?)
    // SEZONA (SHW-113) f3 — najdi zdroj pro CELOU sezónu seriálu (přednostně cached balík) a zapiš do profilu.
    suspend fun gemsCacheSeason(baseUrl: String, sessionCookie: String, imdb: String, tmdb: Long, profile: String, policy: String, title: String, year: Int?, season: Int)
    // CATALOGUE (SHW-98) — batch = zařaď celý chybějící watchlist do serverové fronty (auto-retry na pozadí),
    // vrací počet NOVĚ zařazených. status = kolik ještě ve frontě čeká pro profil (null při chybě/nedostupnosti).
    suspend fun gemsCacheBatch(baseUrl: String, sessionCookie: String, bodyJson: String): Int
    suspend fun gemsCacheStatus(baseUrl: String, sessionCookie: String, profile: String): Int?
    /**
     * REPACK (SEZONA f3e) — nech server PŘEBALIT nehratelný release (ffmpeg `-c copy`: video i zvuk 1:1,
     * pryč jdou obrazové titulky, fonty a metadata, na kterých Android přehrávač padá).
     * [repackStart] je idempotentní (týž zdroj = týž job), [repackStatus] vrací průběh.
     */
    suspend fun repackStart(baseUrl: String, sessionCookie: String, srcUrl: String,
                            stableId: String? = null): RepackJob?
    suspend fun repackStatus(baseUrl: String, sessionCookie: String, jobId: String): RepackJob?
    suspend fun gemsCatalog(baseUrl: String, sessionCookie: String, country: String, status: String = "all", sort: String? = null): String?
    suspend fun putProfile(baseUrl: String, sessionCookie: String, key: String, name: String, isAdmin: Boolean, jellyfinUserId: String, templateUuid: String? = null, loginPinHash: String? = null, maxAgeRating: String? = null)
    // Plan WARDEN W3c — raw JSON: pole šablon (/api/templates) + pole profilových meta (/api/profiles).
    suspend fun getTemplates(baseUrl: String, sessionCookie: String): String?
    suspend fun getProfilesMeta(baseUrl: String, sessionCookie: String): String?
    // Plan HELM — admin parity (in-app administrace profilů): JF knihovny, TMDB žánry, export/import.
    suspend fun getJellyfinLibraries(baseUrl: String, sessionCookie: String, userId: String): String?
    suspend fun getTmdbGenres(baseUrl: String, sessionCookie: String): String?
    suspend fun exportProfiles(baseUrl: String, sessionCookie: String): String?
    suspend fun importProfiles(baseUrl: String, sessionCookie: String, json: String): Boolean
    // Plan WARDEN W3c (část 2) — write-through authoring šablon na backend.
    suspend fun putTemplate(baseUrl: String, sessionCookie: String, uuid: String, name: String, ageRating: String?, configJson: String)
    suspend fun deleteTemplate(baseUrl: String, sessionCookie: String, uuid: String)
    suspend fun getSdillejStreams(baseUrl: String, sessionCookie: String, mediaType: String, imdbId: String, title: String, titleCs: String, year: Int? = null, season: Int? = null, episode: Int? = null, origTitle: String = ""): List<UploaderStream>
    suspend fun captureSdillej(baseUrl: String, sessionCookie: String, request: UploaderCaptureRequest): UploaderCaptureResponse

    // TMM Pipeline
    suspend fun getTmmSession(baseUrl: String, sessionCookie: String, sid: String): TmmSession
    suspend fun tmmSearch(baseUrl: String, sessionCookie: String, sid: String, fid: String, query: String, year: Int?): List<TmmCandidate>
    suspend fun tmmConfirm(baseUrl: String, sessionCookie: String, sid: String, fid: String, tmdbId: Int): TmmMatch
    suspend fun tmmProcess(baseUrl: String, sessionCookie: String, sid: String): TmmProcessResponse
    suspend fun tmmMove(baseUrl: String, sessionCookie: String, sid: String, library: String): TmmMoveResponse

    // Libraries
    suspend fun getLibraries(baseUrl: String, sessionCookie: String): List<String>
    suspend fun scanLibrary(baseUrl: String, sessionCookie: String, lib: String): List<LibraryItem>
    suspend fun updateUserdata(baseUrl: String, sessionCookie: String, library: String, folder: String, watched: Boolean?, favorite: Boolean?, jfItemId: String?)

    // Probe + Remux
    suspend fun probeStreams(baseUrl: String, sessionCookie: String, library: String, folder: String): ProbeResponse
    suspend fun startRemux(baseUrl: String, sessionCookie: String, library: String, folder: String, keepIndices: List<Int>, totalDurMs: Long): String
    suspend fun getRemuxStatus(baseUrl: String, sessionCookie: String, jobId: String): RemuxJob

    // Smart Pair
    suspend fun startPair(baseUrl: String, sessionCookie: String, videoFid: String, audioFid: String, sid: String): PairResponse
    suspend fun getPairStatus(baseUrl: String, sessionCookie: String, jobId: String): PairJob
    suspend fun selectPairTracks(baseUrl: String, sessionCookie: String, jobId: String, videoIndices: List<Int>, audioIndices: List<Int>, overrideOffsetS: Double? = null, applyOverride: Boolean = false, applyAtempo: Boolean = false)
    suspend fun cancelPair(baseUrl: String, sessionCookie: String, jobId: String)
    suspend fun getPairPreviewBytes(baseUrl: String, sessionCookie: String, jobId: String, t: Double, dur: Int, offsetS: Double): okhttp3.ResponseBody

    // Android log upload
    suspend fun uploadLog(baseUrl: String, sessionCookie: String, logBytes: ByteArray)

    // AIRWAVE II Fáze C — nahraj aktuální snapshot stažených filmů/epizod pod profile_key (jellyfinUserId).
    suspend fun reportDownloads(baseUrl: String, sessionCookie: String, profileKey: String, jsonBytes: ByteArray)

    // Remux History
    suspend fun getRemuxHistory(baseUrl: String, sessionCookie: String): List<RemuxSession>
    suspend fun getRemuxSessionDetail(baseUrl: String, sessionCookie: String, rsid: String): RemuxSession
    suspend fun deleteRemuxSession(baseUrl: String, sessionCookie: String, rsid: String)
    suspend fun reDetectRemuxSession(baseUrl: String, sessionCookie: String, rsid: String): RemuxReDetectResponse

    // TMDB detail
    suspend fun getTmdbDetail(baseUrl: String, sessionCookie: String, tmdbId: Int, mediaType: String): TmdbDetail

    // Storagebox detail operations
    suspend fun storageboxSearch(baseUrl: String, sessionCookie: String, library: String, folder: String, query: String, mediaType: String): List<TmmCandidate>
    suspend fun storageboxConfirm(baseUrl: String, sessionCookie: String, library: String, folder: String, tmdbId: Int, mediaType: String, posterUrl: String?, backdropUrl: String?, logoUrl: String?, jfItemId: String?): StorageboxConfirmResponse
    suspend fun setArtwork(baseUrl: String, sessionCookie: String, library: String, folder: String, type: String, url: String, jfItemId: String?)
    suspend fun setCollection(baseUrl: String, sessionCookie: String, library: String, folder: String, collection: String)
    suspend fun getCollections(baseUrl: String, sessionCookie: String, library: String): List<String>
    suspend fun setDateAdded(baseUrl: String, sessionCookie: String, library: String, folder: String, date: String, jfItemId: String?)
    suspend fun deleteFolder(baseUrl: String, sessionCookie: String, library: String, folder: String)

    // Fix Audio Delay
    suspend fun startFixAudioDelay(baseUrl: String, sessionCookie: String, library: String, folder: String, offsetS: Double): String
    suspend fun getFixAudioDelayStatus(baseUrl: String, sessionCookie: String, jobId: String): FixAudioDelayJob
    suspend fun deleteFixAudioDelayBackup(baseUrl: String, sessionCookie: String, jobId: String)

    // Library presence
    suspend fun checkLibraryPresence(baseUrl: String, sessionCookie: String, imdbIds: List<String>): Map<String, Boolean>

    // Titulky.com CZ titulky (Fáze E)
    suspend fun getSubtitles(
        baseUrl: String, sessionCookie: String, imdbId: String,
        title: String, origTitle: String, year: Int?,
        season: Int? = null, episode: Int? = null, release: String? = null, fps: Double? = null,
    ): SubtitlesResponse
    suspend fun downloadSubtitle(
        baseUrl: String, sessionCookie: String, titulkyId: String,
        season: Int? = null, episode: Int? = null, runtime: Int? = null,
        // SUBSYNC (user 2026-08-20, "po 3. minutě jdou opožděně"): server umí titulky sám srovnat
        // podle anglické reference (řeší i narůstající fps drift, ne jen konstantní posun) — funkce
        // existovala od 2026-08-02, ale appka `sync`/`imdb_for_sync` nikdy neposílala (mrtvý kód).
        // Server sám nic nemění, když si výsledkem není jistý (viz `services/subsync.py`).
        imdbId: String? = null,
    ): SubtitleDownload
    // Plan LINGUA Fáze 2 — async AI překlad EN→CS (poslední záloha když 0 CZ titulků)
    // progressive (2026-09-16): jen LINGUA-YT (imdbId = "yt:<id>") — vlnový překlad (VLNY 2026-09-18)
    // s kvótovou brzdou, ať uživatel řídí spotřebu 5h mozek kvóty (viz routes/subtitles.py).
    // model (VLNY, jen LINGUA-YT): plné "claude-*" ID (Haiku), null = server default (Sonnet).
    // quotaLimit (VLNY): % z 5h okna z Nastavení appky, null = server default (80 %).
    suspend fun startSubtitleTranslate(
        baseUrl: String, sessionCookie: String, imdbId: String,
        season: Int? = null, episode: Int? = null, progressive: Boolean = false,
        model: String? = null, quotaLimit: Float? = null,
        // AMFITEÁTR F2: název do přehledu běžících překladů (ukazatel v appkách, notifikace).
        title: String? = null,
    ): SubtitleTranslateJob
    suspend fun getSubtitleTranslateStatus(
        baseUrl: String, sessionCookie: String, jobId: String,
    ): SubtitleTranslateJob
    /** AMFITEÁTR F2 — běžící a nedávno dokončené AI překlady (stále viditelný ukazatel). */
    suspend fun getActiveTranslations(baseUrl: String, sessionCookie: String): List<com.github.jankoran90.showlyfin.data.uploader.model.ActiveTranslation>
    /** AMFITEÁTR F2 — které `yt:<id>` / `tt…` už mají hotový CZ překlad (štítek CZ na kartách). */
    suspend fun getDoneTranslations(baseUrl: String, sessionCookie: String, ids: List<String>): Set<String>
    // confirm (VLNY, 2026-09-18): uživatel odsouhlasil pokračování i přes kvótové varování —
    // přeloží JEDNU další vlnu bez ohledu na limit, pak se brzda vrátí pro vlny další.
    suspend fun continueSubtitleTranslate(
        baseUrl: String, sessionCookie: String, jobId: String, confirm: Boolean = false,
    ): SubtitleTranslateJob
    // Ruční pauza LINGUA-YT vln (user 2026-09-17: appka uměla jen automatickou kvótovou brzdu,
    // ne zastavit rozjetý překlad na požádání). Efekt do ~pár dávek (vlna už rozeběhnutá doběhne).
    suspend fun pauseSubtitleTranslate(
        baseUrl: String, sessionCookie: String, jobId: String,
    ): SubtitleTranslateJob

    // ČSFD popis + recenze přes backend (server zvládá Anubis anti-bot; csfdId se páruje on-device přes Wikidata)
    suspend fun getCsfdPlot(baseUrl: String, sessionCookie: String, csfdId: Long): CsfdPlotResponse
    suspend fun getCsfdReviews(baseUrl: String, sessionCookie: String, csfdId: Long): List<CsfdReviewItem>
    suspend fun getCsfdGallery(baseUrl: String, sessionCookie: String, csfdId: Long): List<String>

    /**
     * SUMÁŘ (SHW-122) — kurátorský text sdílecí karty. `warm = true` jen nastartuje výpočet na serveru
     * a hned se vrátí (počítá se 16–20 s), `warm = false` vyzvedne hotový text z trvalé cache.
     */
    suspend fun getShareText(baseUrl: String, sessionCookie: String, isShow: Boolean, imdbId: String, title: String, year: Int, warm: Boolean): ShareTextResponse

    // SEJF (FLM-03) — vlastní filmotéka na dellhome: archivace (job), stav, LAN přehrání, veřejný odkaz.
    suspend fun sejfArchive(baseUrl: String, sessionCookie: String, request: SejfArchiveRequest): SejfArchiveResponse
    suspend fun sejfStatus(baseUrl: String, sessionCookie: String, jobId: String): SejfJobResponse
    // RODY identity (user 13:50 2026-08-30 „id je absolutní trefa"): imdb/tmdb nese přesnou shodu
    // bez ohledu na podobu názvu složky; default = dosavadní chování ostatních volajících.
    suspend fun sejfStream(baseUrl: String, sessionCookie: String, title: String, year: Int,
                           imdb: String = "", tmdb: String = ""): SejfStreamResponse
    suspend fun sejfShareLink(baseUrl: String, sessionCookie: String, title: String, year: Int): SejfStreamResponse
    suspend fun sejfActive(baseUrl: String, sessionCookie: String, title: String, year: Int): SejfJobResponse
    suspend fun sejfItems(baseUrl: String, sessionCookie: String): List<String>

    // TUNER (SHW-62) — YouTube podcast (streaming): feed + samonosné stream URL (?key=, jako sdilej/titulky)
    suspend fun getYtFeed(baseUrl: String, sessionCookie: String, channel: String, limit: Int = 30): YtChannelFeed
    /** TRAWL (Slovo, 2026-09-02): fulltext hledání v CELÉ historii kanálu (YouTube 'Search this
     *  channel', ne jen lokálně načtený feed) — vrací i `viewCount`, `uploadDate` best-effort/null. */
    suspend fun searchYtFeed(baseUrl: String, sessionCookie: String, channel: String, query: String, limit: Int = 30): YtChannelFeed
    /** BUG (2026-09-04, user „starší díl se nezobrazí na kartě/Domů, chci plnou podporu"): metadata
     *  JEDNOHO videa (drahá plná extrakce) — pro rozposlouchanou/rozkoukanou epizodu MIMO normálně
     *  načtené okno (`getYtFeed`/`searchYtFeed` mají limit). Volat JEN pro jednotlivé konkrétní
     *  video_id (resume marky), nikdy plošně/pro procházení. */
    suspend fun getYtVideoInfo(baseUrl: String, sessionCookie: String, videoId: String): YtEpisode
    /** AMFITEÁTR (Filmy 1.2.129): videa + kanály z celého YouTube (jen na výslovný přepínač v Hledat). */
    suspend fun searchYoutubeGlobal(baseUrl: String, sessionCookie: String, query: String): com.github.jankoran90.showlyfin.data.uploader.model.YtGlobalSearch
    /** Přímá přehrávací URL přes backend byte-proxy (googlevideo je IP-locked na server). kind = "video"|"audio".
     *  CLARITY: quality jen pro video. Pro audio + progresivní 360p video. */
    fun ytStreamUrl(baseUrl: String, sessionCookie: String, videoId: String, kind: String, quality: String = "720"): String

    /** TRELLIS (2026-09-03): přehrávací URL VIDEA dle kvality. 360 = progresivní byte-proxy (video+audio
     *  v jednom). 720/max = video-only DASH proud (viz [ytVideoAudioUrl] pro doplňkový audio proud) —
     *  starý kombinovaný HLS (itag 95/96) YouTube přestalo vydávat. Funguje i pro TV. */
    fun ytVideoUrl(baseUrl: String, sessionCookie: String, videoId: String, quality: String = "720"): String
    /** TRELLIS: audio proud k [ytVideoUrl] pro quality 720/max (appka je spojí v ExoPlayeru,
     *  MergingMediaSource). `null` u quality="360" (progresiv už zvuk obsahuje). */
    fun ytVideoAudioUrl(baseUrl: String, sessionCookie: String, videoId: String, quality: String = "720"): String?
    /** Pre-warm resolve cache (best-effort) — rychlejší start přehrávání. */
    suspend fun warmYt(baseUrl: String, sessionCookie: String, videoId: String, kind: String, quality: String = "720")

    // KAVKA (SHW-76) — ČT iVysílání podcast (DASH stream přes byte-proxy; o2tv CDN je IP-locked na server)
    /**
     * Díly ČT pořadu. `order` = `newest` (poslech) nebo `oldest` — Filmy jedou od nejstaršího dílu,
     * jako seriál od S01E01 (user 2026-07-28).
     */
    suspend fun getCtvFeed(
        baseUrl: String,
        sessionCookie: String,
        show: String,
        limit: Int = 100,
        order: String = "newest",
    ): CtvShowFeed
    /** Poslechová (audio-only) varianta DASH manifestu dílu — `?audio=1`, ExoPlayer hraje jen aac stopu. */
    fun ctvAudioUrl(baseUrl: String, sessionCookie: String, idec: String): String
    /** Plný DASH manifest dílu (video) — ExoPlayer ABR (default nejvyšší dostupná, až 1080p). I pro cast na TV. */
    fun ctvVideoUrl(baseUrl: String, sessionCookie: String, idec: String): String
    /** Pre-warm resolve cache ČT dílu (best-effort). */
    suspend fun warmCtv(baseUrl: String, sessionCookie: String, idec: String)
    /**
     * Slovo 2026-10-13 — ČT díl jako JEDEN m4a pro stažení do telefonu (server ho složí z DASH ffmpegem).
     * Dokud se připravuje, server vrací 202 + Retry-After (OfflineDownloadManager čeká a ptá se znovu).
     */
    fun ctvAudioFileUrl(baseUrl: String, sessionCookie: String, idec: String): String
    /** „Stáhnout vše" u ČT knihy — server připraví soubory dopředu (po 2), telefon pak jen stahuje. Best-effort. */
    suspend fun prepareCtvAudioFiles(baseUrl: String, sessionCookie: String, idecs: List<String>)

    /**
     * VLTAVA (SHW-110) F6 — hledání titulů v ČT iVysílání (záložka „Česká televize" v Hledat).
     * Vrací filmy i pořady s díly; přehrávací odkaz si z `ctv:<idec>` vytáhne ZAŘÍZENÍ
     * (`CtvStreamResolver`), protože playlist API ČT je geoblokované na náš server.
     */
    suspend fun searchCtv(baseUrl: String, sessionCookie: String, query: String, limit: Int = 20): List<CtvTitle>

    /**
     * VLTAVA F6b — čerstvá metadata ČT titulu podle `sidp` (popis, obrázek, `idec` k přehrání).
     * Uložený zdroj drží jen identitu `ctvid:<sidp>`, protože `idec` je krátkodobá věc. null = nepovedlo se.
     */
    suspend fun getCtvTitle(baseUrl: String, sessionCookie: String, sidp: String): CtvTitle?

    // PRESET (SHW-65) — dynamický správce zdrojů Poslechu: sdílený store + hledání podle názvu + RSS epizody
    suspend fun listSources(baseUrl: String, sessionCookie: String): List<PodcastSource>
    suspend fun addSource(baseUrl: String, sessionCookie: String, type: String, ref: String, title: String, thumbnail: String?, addedBy: String? = null): List<PodcastSource>
    suspend fun removeSource(baseUrl: String, sessionCookie: String, id: String): List<PodcastSource>
    /** [author] = N105: stránka autora ([query] = jméno) — server přidá všechny jeho uložené YouTube knihy. */
    suspend fun searchSources(baseUrl: String, sessionCookie: String, query: String, type: String = "all", limit: Int = 8, author: Boolean = false): List<SourceSearchResult>
    /** RSS podcast feed → epizody (přímé audio enclosure URL — ExoPlayer hraje rovnou, nic se neukládá). */
    suspend fun getRssFeed(baseUrl: String, sessionCookie: String, feedUrl: String, limit: Int = 50): RssFeed
    /** AGORA (F5) — kandidáti VIDEO verze audio epizody na YouTube (q = název podcastu + název epizody). */
    suspend fun findEpisodeVideo(baseUrl: String, sessionCookie: String, query: String, limit: Int = 6): List<EpisodeVideo>

    // AGORA (objevovací modul) — procházení zdrojů dle země/režimu/kategorie + seznam kategorií
    suspend fun browseSources(
        baseUrl: String, sessionCookie: String, country: String, mode: String,
        category: String? = null, exclude: List<String>? = null, page: Int = 1, pageSize: Int = 30,
    ): SourceBrowseResponse
    suspend fun getCategories(baseUrl: String, sessionCookie: String, country: String): CategoriesResponse

    /** Hledat › Procházet: kategorie mluveného slova s ukázkou (`/api/prochazet`). */
    suspend fun browseCategories(baseUrl: String, sessionCookie: String, kids: Boolean = false): com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategoriesResponse

    /** Police souvisejících děl k titulu (detail díla, knihy z knihovny i z Audioteky). */
    suspend fun browseRelated(
        baseUrl: String, sessionCookie: String, title: String, author: String?, people: List<String>, ref: String?, kids: Boolean,
    ): com.github.jankoran90.showlyfin.data.uploader.model.RelatedResponse

    /** Díla kategorie (nebo herce `herec:<jméno>`); [genre]/[show]/[actor]/[category] = podsekce,
     *  [query] = fulltext v kategorii, [sort] = nove|abc|kratke. */
    suspend fun browseCategory(
        baseUrl: String, sessionCookie: String, id: String, genre: String?, topic: String?, query: String?, sort: String,
        actor: String? = null, category: String? = null, kids: Boolean = false, decade: String? = null,
        yearFrom: Int? = null, yearTo: Int? = null, forKids: Boolean = false,
    ): com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategoryResponse


    /** Aktuální karty děl uložených v knihovně (obal, popis, úplnější verze). */
    suspend fun browseCards(baseUrl: String, sessionCookie: String, works: List<com.github.jankoran90.showlyfin.data.uploader.model.SavedWorkRef>): com.github.jankoran90.showlyfin.data.uploader.model.SavedWorksCardsResponse

    /** Rejstřík herců a čtenářů (počet děl), [query] = hledání ve jménu. */
    suspend fun browseActors(baseUrl: String, sessionCookie: String, query: String?): com.github.jankoran90.showlyfin.data.uploader.model.BrowseActorsResponse
}

/**
 * OKAPI (2026-09-10) — HTTP status z výjimky vyhozené implementací (retrofit `HttpException`),
 * nebo null u jiných chyb. `retrofit2` je jen `implementation` závislost tohohle modulu (ne `api`),
 * takže volající feature moduly (ty s `HttpException` do classpath nevidí) potřebují tuhle
 * tenkou fasádu místo přímého `is retrofit2.HttpException` castu.
 */
fun Throwable.uploaderHttpStatusOrNull(): Int? = (this as? retrofit2.HttpException)?.code()
