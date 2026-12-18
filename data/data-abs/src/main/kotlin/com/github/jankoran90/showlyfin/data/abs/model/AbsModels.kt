package com.github.jankoran90.showlyfin.data.abs.model

import com.google.gson.annotations.SerializedName

// ---- Login ----
data class AbsLoginRequest(
    val username: String,
    val password: String,
)

data class AbsLoginResponse(
    val user: AbsUser?,
    val userDefaultLibraryId: String? = null,
)

data class AbsUser(
    val id: String?,
    val username: String?,
    // Legacy ABS vrací long-lived `token`; ABS 2.26+ vrací accessToken/refreshToken
    // (s hlavičkou x-return-tokens). Bereme `token`, fallback accessToken.
    val token: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
) {
    val bearerToken: String? get() = token ?: accessToken
}

// ---- Libraries ----
data class AbsLibrariesResponse(
    val libraries: List<AbsLibrary> = emptyList(),
)

data class AbsLibrary(
    val id: String,
    val name: String,
    val mediaType: String, // "book" | "podcast"
)

// ---- Library items ----
data class AbsLibraryItemsResponse(
    val results: List<AbsLibraryItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 0,
)

data class AbsLibraryItem(
    val id: String,
    val libraryId: String? = null,
    val mediaType: String? = null,
    val media: AbsMedia? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
)

data class AbsMedia(
    val metadata: AbsMetadata? = null,
    val coverPath: String? = null,
    val duration: Double? = null,
    val numChapters: Int? = null,
    val numTracks: Int? = null,
    val numEpisodes: Int? = null,            // podcast: počet epizod
    val autoDownloadEpisodes: Boolean? = null, // podcast: ABS server auto-download nových epizod
    val chapters: List<AbsChapter>? = null,
    val tracks: List<AbsAudioTrack>? = null,
    val episodes: List<AbsPodcastEpisode>? = null, // podcast: epizody (expanded)
)

/** Tělo PATCH /api/items/{id}/media — zapnutí/vypnutí ABS server auto-downloadu epizod. */
data class AbsMediaUpdate(val autoDownloadEpisodes: Boolean)

/** DROPSHIP F2c — tělo PATCH /api/items/{id}/media pro úpravu metadata audioknihy. */
data class AbsMediaMetadataUpdate(val metadata: AbsMediaMetadata)
data class AbsMediaMetadata(
    val title: String? = null,
    val authors: List<AbsAuthorInput>? = null,
    val narrators: List<String>? = null,
    val publishedYear: String? = null,
    val description: String? = null,
)
data class AbsAuthorInput(val name: String)

// ---- RSS feed: dostupné epizody k stažení na server ----
// ABS 2.x: POST /api/podcasts/feed {rssFeed} → {podcast:{episodes}};
//          POST /api/podcasts/{id}/download-episodes  (tělo = HOLÉ pole feed epizod)

/** Tělo POST /api/podcasts/feed — naparsuje RSS feed a vrátí všechny epizody. */
data class AbsPodcastFeedRequest(
    val rssFeed: String,
)

/** Odpověď POST /api/podcasts/feed. */
data class AbsPodcastFeedResponse(
    val podcast: AbsFeedPodcast? = null,
)

data class AbsFeedPodcast(
    val episodes: List<com.google.gson.JsonObject> = emptyList(),
)

/** DROPSHIP série — položka series[] v expanded book metadata (název série + číslo dílu). */
data class AbsSeriesRef(
    val id: String? = null,
    val name: String? = null,
    val sequence: String? = null,
)

data class AbsMetadata(
    val title: String? = null,
    val subtitle: String? = null,
    val authorName: String? = null,
    val author: String? = null,              // podcast metadata používá `author`
    val narratorName: String? = null,
    /** Plný (ne-minified) tvar metadat, např. mediaMetadata v play session: čtenáři jako pole. */
    val narrators: List<String>? = null,
    val seriesName: String? = null,
    /** DROPSHIP série: expanded=1 vrací i plné series[] s číslem dílu. */
    val series: List<AbsSeriesRef>? = null,
    val description: String? = null,
    val publishedYear: String? = null,
    val genres: List<String>? = null,
    val language: String? = null,
    val feedUrl: String? = null,            // podcast: URL RSS feedu (pro „Prohledat epizody")
) {
    /** Sjednocený autor: audioknihy `authorName`, podcasty `author`. */
    val authorDisplay: String? get() = authorName?.takeIf { it.isNotBlank() } ?: author?.takeIf { it.isNotBlank() }
}

// ---- Podcast epizody ----
data class AbsPodcastEpisode(
    val id: String,
    val index: Int? = null,
    val season: String? = null,
    val episode: String? = null,
    val episodeType: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val description: String? = null,
    val pubDate: String? = null,
    val publishedAt: Long? = null,           // ms
    val duration: Double? = null,            // některé ABS verze; jinak v audioFile/audioTrack
    val audioFile: AbsAudioFile? = null,
    val audioTrack: AbsAudioTrack? = null,
    val enclosure: AbsEnclosure? = null,     // původní RSS enclosure (porovnání s feedem)
) {
    /** Délka epizody v sekundách z nejspolehlivějšího zdroje. */
    val durationSec: Double get() = audioTrack?.duration ?: audioFile?.duration ?: duration ?: 0.0
}

data class AbsEnclosure(
    val url: String? = null,
)

data class AbsAudioFile(
    val ino: String? = null,
    val duration: Double? = null,
    val mimeType: String? = null,
    val codec: String? = null,
    val metadata: AbsFileMetadata? = null,
)

data class AbsFileMetadata(
    val filename: String? = null,
)

/** Tělo PATCH /api/me/progress/{itemId}/{episodeId} pro označení přehráno/nepřehráno. */
data class AbsProgressUpdate(
    val isFinished: Boolean? = null,
    /**
     * User (2026-08-16 13:38, „kniha se po ukončení poslechu vrátí za 2s") — root cause (ABS server
     * zdroj `MeController.js`): DELETE `/api/me/progress/:id` hledá podle INTERNÍHO id media-progress
     * záznamu (`mediaProgresses.id`), NE podle libraryItemId, který appka posílala → vždy 404 „Media
     * progress not found", reset se tiše nepovedl. PATCH naopak `libraryItemId` čeká správně, takže
     * reset teď jde přes PATCH `currentTime=0` (null = neposílat, Gson pole s null vynechá).
     */
    val currentTime: Double? = null,
    /**
     * User (2026-08-16 15:48, „ukončit poslech se pořád vrací") — DRUHÝ, skutečný root cause (ověřeno
     * přímo ve zdroji `MediaProgress.js`/`User.js` na serveru): appka čte pole `progress` z API, ale
     * ABS ho NEPOČÍTÁ čerstvě z `currentTime/duration` — `getOldMediaProgress()` vrací uložené
     * `extraData.progress`, samostatné pole, které `currentTime` reset vůbec nemaže. A `applyProgressUpdate`
     * na serveru navíc `extraData.progress` resetuje JEN větví „isFinished: true→false" (nikdy pro
     * normální nedohranou knihu), JINDY čte `progress` z payloadu VÝHRADNĚ když `isFinished` v
     * požadavku vůbec NENÍ přítomné — proto teď `resetProgress` posílá `progress=0.0` a `isFinished`
     * vynechává (null), ať ABS server skutečně smaže i tohle druhé pole.
     */
    val progress: Double? = null,
    /** Délka knihy (s) — ABS ji použije při ZALOŽENÍ záznamu postupu (jinak 0 → nefunguje zbývající čas). */
    val duration: Double? = null,
)

data class AbsChapter(
    val id: Int,
    val start: Double,
    val end: Double,
    val title: String? = null,
)

// ---- Me / progress ----
data class AbsMeResponse(
    val id: String? = null,
    val username: String? = null,
    val mediaProgress: List<AbsMediaProgress> = emptyList(),
)

data class AbsMediaProgress(
    /** Interní id media-progress řádku (ABS `getOldMediaProgress().id`) — pro DELETE /api/me/progress/{id}. */
    val id: String? = null,
    val libraryItemId: String? = null,
    val episodeId: String? = null,
    val duration: Double? = null,
    val progress: Double? = null,       // 0.0 - 1.0
    val currentTime: Double? = null,    // sekundy
    val isFinished: Boolean = false,
    val lastUpdate: Long? = null,
)

// ---- Play session ----
data class AbsPlayRequest(
    val deviceInfo: AbsDeviceInfo,
    val forceDirectPlay: Boolean = true,
    val forceTranscode: Boolean = false,
    val mediaPlayer: String = "exoplayer",
)

data class AbsDeviceInfo(
    val clientName: String = "Showlyfin",
    val deviceId: String,
)

data class AbsPlaySession(
    val id: String,
    val libraryItemId: String? = null,
    val displayTitle: String? = null,
    val displayAuthor: String? = null,
    val coverPath: String? = null,
    val duration: Double? = null,
    val currentTime: Double? = null,    // uložená pozice ze serveru
    val chapters: List<AbsChapter> = emptyList(),
    val audioTracks: List<AbsAudioTrack> = emptyList(),
    /** F9 přehrávač: metadata knihy v session (čte, série) — ABS je posílá spolu s relací. */
    val mediaMetadata: AbsMetadata? = null,
)

data class AbsAudioTrack(
    val index: Int? = null,
    val ino: String? = null,
    val contentUrl: String? = null,     // relativní, např. /api/items/{id}/file/{ino}
    val startOffset: Double? = null,    // posun tracku v rámci celé knihy (s)
    val duration: Double? = null,
    val mimeType: String? = null,
    val codec: String? = null,
    val title: String? = null,
)

data class AbsSyncRequest(
    val currentTime: Double,
    val timeListening: Double = 0.0,
    val duration: Double? = null,
)
