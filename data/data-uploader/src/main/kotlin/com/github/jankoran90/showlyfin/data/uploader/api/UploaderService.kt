package com.github.jankoran90.showlyfin.data.uploader.api

import com.github.jankoran90.showlyfin.data.uploader.model.*
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

interface UploaderService {
    @GET suspend fun getStreams(@Url url: String, @Header("Cookie") cookie: String): UploaderStreamsResponse
    @POST suspend fun resolveStream(@Url url: String, @Header("Cookie") cookie: String, @Body request: UploaderResolveRequest): UploaderResolveResponse
    @POST suspend fun rdAdd(@Url url: String, @Header("Cookie") cookie: String, @Body request: UploaderRdAddRequest): UploaderRdAddResponse
    @GET suspend fun rdProgress(@Url url: String, @Header("Cookie") cookie: String): UploaderRdProgressResponse
    @GET suspend fun rdCached(@Url url: String, @Header("Cookie") cookie: String): UploaderRdCachedResponse
    @GET suspend fun rdSearch(@Url url: String, @Header("Cookie") cookie: String): UploaderStreamsResponse
    @POST suspend fun rdCleanup(@Url url: String, @Header("Cookie") cookie: String, @Body request: UploaderRdCleanupRequest): UploaderRdCleanupResponse
    // Plan LEDGER (SHW-43) — správa RD účtu z Nastavení
    @GET suspend fun rdList(@Url url: String, @Header("Cookie") cookie: String): UploaderRdListResponse
    @POST suspend fun rdDelete(@Url url: String, @Header("Cookie") cookie: String, @Body request: UploaderRdDeleteRequest): UploaderRdCleanupResponse
    @POST suspend fun rdPurgeOrphans(@Url url: String, @Header("Cookie") cookie: String, @Body request: UploaderRdDeleteRequest = UploaderRdDeleteRequest()): UploaderRdCleanupResponse
    @POST suspend fun rdMatch(@Url url: String, @Header("Cookie") cookie: String, @Body request: RdMatchRequest): RdMatchResponse
    @GET suspend fun getRdLibrary(@Url url: String, @Header("Cookie") cookie: String): RdLibraryResponse
    @GET suspend fun getStreamFilter(@Url url: String, @Header("Cookie") cookie: String): StreamFilterPrefs
    @PUT suspend fun putStreamFilter(@Url url: String, @Header("Cookie") cookie: String, @Body prefs: StreamFilterPrefs): Response<ResponseBody>
    @POST suspend fun capture(@Url url: String, @Header("Cookie") cookie: String, @Body request: UploaderCaptureRequest): UploaderCaptureResponse
    @POST suspend fun login(@Url url: String, @Body request: UploaderLoginRequest): Response<ResponseBody>

    // Plan PROFILES Fáze 2 — config balík per profil (raw JSON přes ResponseBody/RequestBody)
    @GET suspend fun getProfileConfig(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @PUT suspend fun putProfileConfig(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    // COMPASS follow-up — Oblíbené per profil (raw JSON: {"favorites":[…]})
    @GET suspend fun getProfileFavorites(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @PUT suspend fun putProfileFavorites(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>

    @GET suspend fun getProfileRecommendations(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @PUT suspend fun putProfileRecommendations(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>

    @GET suspend fun getProfileRatings(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @PUT suspend fun putProfileRatings(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    // SIEVE follow-up — Zapamatované zdroje per profil (raw JSON: {"sources":[…]})
    @GET suspend fun getProfileWorkingSources(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @PUT suspend fun putProfileWorkingSources(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    // SUBSTRATE (SHW-99) F2b — generický delta sync per profil+doména (typed JSON přes Gson converter)
    @GET suspend fun getProfileDelta(@Url url: String, @Header("Cookie") cookie: String): DeltaResponse
    @POST suspend fun postProfileDelta(@Url url: String, @Header("Cookie") cookie: String, @Body body: DeltaPushBody): DeltaPushResponse
    // SUBSTRATE F2c KROK 2 — po Trakt loginu appka kopne server mirror (server hned natáhne Trakt vkus do mirroru)
    @POST suspend fun profileMirrorRefresh(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): MirrorRefreshResponse
    // Čtení serverového ZRCADLA Trakt vkusu — záloha, když appce vyprší vlastní Trakt token.
    @GET suspend fun profileMirrorRead(@Url url: String, @Header("Cookie") cookie: String): MirrorReadResponse
    // SEZONA (SHW-113) — sledovanost seriálu po dílech z Traktu (fajfky + „další díl" i mimo Jellyfin).
    @GET suspend fun profileShowProgress(@Url url: String, @Header("Cookie") cookie: String): ShowProgressResponse
    @PUT suspend fun putProfile(@Url url: String, @Header("Cookie") cookie: String, @Body request: ProfileMetaRequest): Response<ResponseBody>
    // LAPIDARY (SHW-96) — vzácné klenoty: watchlist/favorite trigger (cache-one) + katalog sekce
    @POST suspend fun gemsCacheOne(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    // CATALOGUE (SHW-98) — dávkový backfill watchlistu (fronta + server worker s auto-retry) + jeho stav
    @POST suspend fun gemsCacheBatch(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    @GET suspend fun gemsCacheStatus(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    // REPACK (SEZONA f3e): přebal nehratelného releasu — start (idempotentní) + poll stavu.
    @POST suspend fun repackStart(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @GET suspend fun repackStatus(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @GET suspend fun gemsCatalog(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    // Plan WARDEN W3c — šablony + profilová meta (raw JSON pole přes ResponseBody)
    @GET suspend fun getTemplates(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @GET suspend fun getProfilesMeta(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @PUT suspend fun putTemplate(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    @DELETE suspend fun deleteTemplate(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    // Plan HELM — admin parity (raw JSON přes ResponseBody)
    @GET suspend fun getJellyfinLibraries(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @GET suspend fun getTmdbGenres(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @GET suspend fun exportProfiles(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @POST suspend fun importProfiles(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>

    // Titulky.com CZ titulky (Fáze E)
    @GET suspend fun getSubtitles(@Url url: String, @Header("Cookie") cookie: String): SubtitlesResponse
    @GET @Streaming suspend fun downloadSubtitle(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    // Plan LINGUA Fáze 2 — async AI překlad EN→CS (start + poll status)
    @POST suspend fun startSubtitleTranslate(@Url url: String, @Header("Cookie") cookie: String): SubtitleTranslateJob
    @GET suspend fun getSubtitleTranslateStatus(@Url url: String, @Header("Cookie") cookie: String): SubtitleTranslateJob
    @GET suspend fun getActiveTranslations(@Url url: String, @Header("Cookie") cookie: String): com.github.jankoran90.showlyfin.data.uploader.model.ActiveTranslationsResponse
    @POST suspend fun getDoneTranslations(@Url url: String, @Header("Cookie") cookie: String, @retrofit2.http.Body body: com.github.jankoran90.showlyfin.data.uploader.model.DoneTranslationsRequest): com.github.jankoran90.showlyfin.data.uploader.model.DoneTranslationsResponse
    // PROGRESSIVE (2026-09-16) — pokračování rozděleného LINGUA-YT jobu (2. půlka), viz UploaderRemoteDataSource
    @POST suspend fun continueSubtitleTranslate(@Url url: String, @Header("Cookie") cookie: String): SubtitleTranslateJob
    // Ruční pauza LINGUA-YT vln (user 2026-09-17), viz UploaderRemoteDataSource
    @POST suspend fun pauseSubtitleTranslate(@Url url: String, @Header("Cookie") cookie: String): SubtitleTranslateJob

    // ČSFD popis + recenze (scrape na backendu, server zvládá Anubis)
    @GET suspend fun getCsfdPlot(@Url url: String, @Header("Cookie") cookie: String): CsfdPlotResponse
    @GET suspend fun getCsfdReviews(@Url url: String, @Header("Cookie") cookie: String): CsfdReviewsResponse
    @GET suspend fun getCsfdGallery(@Url url: String, @Header("Cookie") cookie: String): CsfdGalleryResponse

    // SUMÁŘ (SHW-122): kurátorský text sdílecí karty (ČSFD recenze + Trakt komentáře → mozek).
    @GET suspend fun getShareText(@Url url: String, @Header("Cookie") cookie: String): ShareTextResponse

    // SEJF (FLM-03): vlastní filmotéka na dellhome (archivace job + stav + přehrání + sdílení).
    @POST suspend fun sejfArchive(@Url url: String, @Header("Cookie") cookie: String, @Body request: SejfArchiveRequest): SejfArchiveResponse
    @GET suspend fun sejfStatus(@Url url: String, @Header("Cookie") cookie: String): SejfJobResponse
    @GET suspend fun sejfStream(@Url url: String, @Header("Cookie") cookie: String): SejfStreamResponse
    @GET suspend fun sejfShareLink(@Url url: String, @Header("Cookie") cookie: String): SejfStreamResponse
    @GET suspend fun sejfActive(@Url url: String, @Header("Cookie") cookie: String): SejfJobResponse
    @GET suspend fun sejfItems(@Url url: String, @Header("Cookie") cookie: String): SejfItemsResponse

    // TMM Pipeline
    @GET suspend fun getTmmSession(@Url url: String, @Header("Cookie") cookie: String): TmmSession
    @POST suspend fun tmmSearch(@Url url: String, @Header("Cookie") cookie: String, @Body request: TmmSearchRequest): TmmSearchResponse
    @POST suspend fun tmmConfirm(@Url url: String, @Header("Cookie") cookie: String, @Body request: TmmConfirmRequest): TmmConfirmResponse
    @POST suspend fun tmmProcess(@Url url: String, @Header("Cookie") cookie: String, @Body request: TmmProcessRequest): TmmProcessResponse
    @POST suspend fun tmmMove(@Url url: String, @Header("Cookie") cookie: String, @Body request: TmmMoveRequest): TmmMoveResponse

    // Libraries
    @GET suspend fun getLibraries(@Url url: String, @Header("Cookie") cookie: String): List<String>
    @GET suspend fun scanLibrary(@Url url: String, @Header("Cookie") cookie: String): LibraryScanResponse
    @PATCH suspend fun updateUserdata(@Url url: String, @Header("Cookie") cookie: String, @Body request: StorageboxUserdataRequest): Any

    // Probe + Remux
    @GET suspend fun probeStreams(@Url url: String, @Header("Cookie") cookie: String): ProbeResponse
    @POST suspend fun startRemux(@Url url: String, @Header("Cookie") cookie: String, @Body request: RemuxStartRequest): RemuxStartResponse
    @GET suspend fun getRemuxStatus(@Url url: String, @Header("Cookie") cookie: String): RemuxJob

    // Smart Pair
    @POST suspend fun startPair(@Url url: String, @Header("Cookie") cookie: String, @Body request: PairRequest): PairResponse
    @GET suspend fun getPairStatus(@Url url: String, @Header("Cookie") cookie: String): PairJob
    @POST suspend fun selectPairTracks(@Url url: String, @Header("Cookie") cookie: String, @Body request: PairMergeRequest): Response<ResponseBody>
    @DELETE suspend fun cancelPair(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>

    // TMDB detail
    @GET suspend fun getTmdbDetail(@Url url: String, @Header("Cookie") cookie: String): TmdbDetail

    // Storagebox detail operations
    @POST suspend fun storageboxSearch(@Url url: String, @Header("Cookie") cookie: String, @Body request: StorageboxSearchRequest): TmmSearchResponse
    @POST suspend fun storageboxConfirm(@Url url: String, @Header("Cookie") cookie: String, @Body request: StorageboxConfirmRequest): StorageboxConfirmResponse
    @PATCH suspend fun setArtwork(@Url url: String, @Header("Cookie") cookie: String, @Body request: StorageboxArtworkRequest): Any
    @PATCH suspend fun setCollection(@Url url: String, @Header("Cookie") cookie: String, @Body request: StorageboxCollectionRequest): Any
    @GET suspend fun getCollections(@Url url: String, @Header("Cookie") cookie: String): StorageboxCollectionsResponse
    @GET suspend fun checkLibraryPresence(@Url url: String, @Header("Cookie") cookie: String): Map<String, Boolean>
    @PATCH suspend fun setDateAdded(@Url url: String, @Header("Cookie") cookie: String, @Body request: StorageboxDateAddedRequest): Any
    @DELETE suspend fun deleteFolder(@Url url: String, @Header("Cookie") cookie: String): Any

    // Fix Audio Delay
    @POST suspend fun startFixAudioDelay(@Url url: String, @Header("Cookie") cookie: String, @Body request: FixAudioDelayRequest): FixAudioDelayStartResponse
    @GET suspend fun getFixAudioDelayStatus(@Url url: String, @Header("Cookie") cookie: String): FixAudioDelayJob
    @DELETE suspend fun deleteFixAudioDelayBackup(@Url url: String, @Header("Cookie") cookie: String): Any

    // Smart Pair Preview
    @GET @Streaming suspend fun getPairPreview(@Url url: String, @Header("Cookie") cookie: String): ResponseBody

    // Android log upload
    @POST suspend fun uploadLog(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Any

    // AIRWAVE II Fáze C — nahlášení aktuálního snapshotu stažených filmů/epizod (profile_key = jellyfinUserId)
    @POST suspend fun reportDownloads(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>

    // Remux History
    @GET suspend fun getRemuxHistory(@Url url: String, @Header("Cookie") cookie: String): RemuxHistoryResponse
    @GET suspend fun getRemuxSession(@Url url: String, @Header("Cookie") cookie: String): RemuxSession
    @DELETE suspend fun deleteRemuxSession(@Url url: String, @Header("Cookie") cookie: String): Any
    @POST suspend fun reDetectRemuxSession(@Url url: String, @Header("Cookie") cookie: String): RemuxReDetectResponse

    // TUNER (SHW-62) — YouTube podcast feed (proxy na antenna; jen metadata)
    @GET suspend fun getYtFeed(@Url url: String, @Header("Cookie") cookie: String): YtChannelFeed
    // BUG (2026-09-04) — metadata JEDNOHO videa mimo normální feed okno (rozposlouchaná epizoda
    // mimo limit, viz PodcastSourcesRepository.getYtVideoInfo).
    @GET suspend fun getYtVideoInfo(@Url url: String, @Header("Cookie") cookie: String): YtEpisode
    // AMFITEÁTR (Filmy 1.2.129) — hledání videí a kanálů na celém YouTube
    @GET suspend fun searchYoutubeGlobal(@Url url: String, @Header("Cookie") cookie: String): com.github.jankoran90.showlyfin.data.uploader.model.YtGlobalSearch
    // TUNER — pre-warm resolve cache (rychlejší start přehrávání nejnovějších epizod)
    @GET suspend fun getYtResolve(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>

    // KAVKA (SHW-76) — ČT iVysílání podcast feed (díly pořadu; přehrání přes DASH manifest proxy)
    @GET suspend fun getCtvFeed(@Url url: String, @Header("Cookie") cookie: String): CtvShowFeed
    // VLTAVA (SHW-110) F6 — hledání titulů v ČT iVysílání (film/pořad + idec k přehrání)
    @GET suspend fun searchCtvTitles(@Url url: String, @Header("Cookie") cookie: String): CtvSearchResponse
    // VLTAVA F6b — metadata jednoho ČT titulu podle sidp (dohydratace uloženého titulu ve Filmotéce)
    @GET suspend fun getCtvTitle(@Url url: String, @Header("Cookie") cookie: String): CtvTitle

    // PRESET (SHW-65) — dynamický správce zdrojů Poslechu (sdílený store + hledání + RSS feed)
    @GET suspend fun listSources(@Url url: String, @Header("Cookie") cookie: String): SourcesResponse
    @POST suspend fun addSource(@Url url: String, @Header("Cookie") cookie: String, @Body request: AddSourceRequest): SourcesResponse
    @DELETE suspend fun removeSource(@Url url: String, @Header("Cookie") cookie: String): SourcesResponse
    @GET suspend fun searchSources(@Url url: String, @Header("Cookie") cookie: String): SourceSearchResponse
    @GET suspend fun getRssFeed(@Url url: String, @Header("Cookie") cookie: String): RssFeed
    // AGORA (F5) — video verze audio epizody na YouTube
    @GET suspend fun episodeVideo(@Url url: String, @Header("Cookie") cookie: String): EpisodeVideoResponse
    // AGORA (objevovací modul) — procházení zdrojů dle země/režimu/kategorie + seznam kategorií
    @GET suspend fun browseSources(@Url url: String, @Header("Cookie") cookie: String): SourceBrowseResponse
    @GET suspend fun getCategories(@Url url: String, @Header("Cookie") cookie: String): CategoriesResponse
    // Hledat › Procházet (2026-12-14) — kategorie mluveného slova a díla jedné kategorie
    @GET suspend fun browseCategories(@Url url: String, @Header("Cookie") cookie: String): com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategoriesResponse
    @GET suspend fun browseRelated(@Url url: String, @Header("Cookie") cookie: String): com.github.jankoran90.showlyfin.data.uploader.model.RelatedResponse
    @POST suspend fun setKidsWork(@Url url: String, @Header("Cookie") cookie: String, @Body body: KidsWorkBody): Response<ResponseBody>
    @POST suspend fun browseCards(@Url url: String, @Header("Cookie") cookie: String, @Body body: SavedWorksCardsBody): SavedWorksCardsResponse
    @GET suspend fun browseActors(@Url url: String, @Header("Cookie") cookie: String): com.github.jankoran90.showlyfin.data.uploader.model.BrowseActorsResponse
    @GET suspend fun browseCategory(@Url url: String, @Header("Cookie") cookie: String): com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategoryResponse

    // AUTEUR (SHW-91) — kurátorský mozek (raw JSON body → raw JSON odpověď)
    @POST suspend fun curatorRecommend(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>

    @POST suspend fun curatorSimilar(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>

    // FILMYCAST — cast telefon→TV do Filmy appky (fronta příkazů na backendu, POP jednorázově).
    @POST suspend fun castCommand(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    @GET suspend fun castCommandGet(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    // „Na repro" — zvuk na Chromecast u receiveru (server: routes/speaker.py).
    @POST suspend fun speakerPost(@Url url: String, @Header("Cookie") cookie: String, @Body body: RequestBody): Response<ResponseBody>
    @GET suspend fun speakerGet(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>
    @GET suspend fun castStatus(@Url url: String, @Header("Cookie") cookie: String): Response<ResponseBody>

    // DROPSHIP F2 — nahrát audioknihu (multipart) do ABS knihovny přes uploader backend.
    @Multipart
    @POST
    suspend fun uploadAudiobook(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part files: List<MultipartBody.Part>,
        @Part("library_id") libraryId: RequestBody,
        @Part("title") title: RequestBody?,
        @Part("author") author: RequestBody?,
        @Part("auto_match") autoMatch: RequestBody,
        @Part cover: MultipartBody.Part?,
    ): Response<AudiobookUploadResponse>

    /** DROPSHIP F2c — dohledání CZ metadata+cover pro existující item: POST /api/audiobook/match. */
    @Multipart
    @POST
    suspend fun matchAudiobook(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("item_id") itemId: RequestBody,
        @Part("title") title: RequestBody,
        @Part("author") author: RequestBody?,
    ): Response<com.github.jankoran90.showlyfin.data.uploader.model.AudiobookMatchResponse>

    /** EXCISE (2026-08-19) — soft-smazání audioknihy (archivace, ne fyzické mazání): POST /api/audiobook/delete. */
    @Multipart
    @POST
    suspend fun deleteAudiobook(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("item_id") itemId: RequestBody,
        @Part("requested_by") requestedBy: RequestBody?,
    ): Response<com.github.jankoran90.showlyfin.data.uploader.model.AudiobookDeleteResponse>

    /** EXCISE (2026-08-19) — víc kandidátů obálky k ručnímu výběru: POST /api/audiobook/cover_search. */
    @Multipart
    @POST
    suspend fun searchAudiobookCovers(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("title") title: RequestBody,
        @Part("author") author: RequestBody?,
    ): Response<com.github.jankoran90.showlyfin.data.uploader.model.AudiobookCoverSearchResponse>

    /** EXCISE (2026-08-19) — aplikuje vybranou obálku z /cover_search: POST /api/audiobook/set_cover. */
    @Multipart
    @POST
    suspend fun setAudiobookCover(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("item_id") itemId: RequestBody,
        @Part("cover_url") coverUrl: RequestBody,
    ): Response<com.github.jankoran90.showlyfin.data.uploader.model.AudiobookSetCoverResponse>

    /** PROFIL (2026-08-16) — kdo nahrál kterou audioknihu: GET /api/audiobook/ownership. */
    @GET
    suspend fun getAudiobookOwnership(
        @Url url: String,
        @Header("Cookie") cookie: String,
    ): Map<String, AudiobookOwnershipEntry>

    // SLOVO-UPLOAD-NET — chunkovaný upload (velký multipart v jednom requestu umíral na mobilní
    // síti/CGNAT po ~45s-2min, dřív než tělo dorazilo; rozsekáno na malé kousky s vlastním retry).
    @Multipart
    @POST
    suspend fun startUploadSession(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("library_id") libraryId: RequestBody,
        @Part("title") title: RequestBody?,
        @Part("author") author: RequestBody?,
        @Part("auto_match") autoMatch: RequestBody,
        /** PROFIL (2026-08-16) — profil, co audioknihu nahrává (viz backend `audiobook_ownership.json`). */
        @Part("added_by") addedBy: RequestBody?,
    ): Response<UploadSessionStartResponse>

    @Multipart
    @POST
    suspend fun uploadChunk(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("session_id") sessionId: RequestBody,
        @Part("file_index") fileIndex: RequestBody,
        @Part("chunk_index") chunkIndex: RequestBody,
        @Part("total_chunks") totalChunks: RequestBody,
        @Part("filename") filename: RequestBody,
        @Part chunk: MultipartBody.Part,
    ): Response<ResponseBody>

    @Multipart
    @POST
    suspend fun finishUploadFile(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("session_id") sessionId: RequestBody,
        @Part("file_index") fileIndex: RequestBody,
    ): Response<ResponseBody>

    @Multipart
    @POST
    suspend fun finalizeUpload(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("session_id") sessionId: RequestBody,
        @Part cover: MultipartBody.Part?,
    ): Response<AudiobookUploadResponse>

    @Multipart
    @POST
    suspend fun cancelUploadSession(
        @Url url: String,
        @Header("Cookie") cookie: String,
        @Part("session_id") sessionId: RequestBody,
    ): Response<ResponseBody>
}

data class UploadSessionStartResponse(
    @com.google.gson.annotations.SerializedName("session_id") val sessionId: String = "",
)
