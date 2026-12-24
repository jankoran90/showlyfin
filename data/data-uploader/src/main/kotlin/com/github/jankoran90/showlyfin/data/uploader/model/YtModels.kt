package com.github.jankoran90.showlyfin.data.uploader.model

import com.google.gson.annotations.SerializedName

private val YT_VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

/**
 * 2026-12-18: spolehlivý obal YouTube dílu. `/yt_video_info` posílá `maxresdefault.webp`, který u videí
 * bez HD náhledu vrací 404 (Pod cylindrem, Stopařův průvodce) → šedá ikona. `hqdefault.jpg` existuje vždy.
 * Prázdný / maxres náhled → hqdefault odvozený z ID videa; jiný náhled (obal alba ap.) beze změny.
 */
fun ytSafeThumbnail(videoId: String?, thumbnail: String?): String? {
    val t = thumbnail?.takeIf { it.isNotBlank() }
    if (t != null && "maxresdefault" !in t) return t
    val id = videoId?.takeIf { YT_VIDEO_ID.matches(it) } ?: return t
    return "https://i.ytimg.com/vi/$id/hqdefault.jpg"
}

/** TUNER (SHW-62): YouTube kanál jako video/audio podcast (streaming přes backend api/yt). */
data class YtChannelFeed(
    val channel: String? = null,
    @SerializedName("channel_url") val channelUrl: String? = null,
    val thumbnail: String? = null,
    val entries: List<YtEpisode> = emptyList(),
    // Slovo 2026-12-14: jen u alba YouTube Music (`…list=OLAK5uy_…`) — server pak posílá stopy v pořadí alba.
    val album: YtAlbumMeta? = null,
    // Slovo 2026-12-14 (user 17:11 ANO „Jiné nahrávky téže knihy na kartě alba"): jen u audioknihy z YouTube
    // (`ytkniha:`) — další nahrávky stejného titulu, každá je vlastní album (ref).
    val alternatives: List<YtAlbumAlternative> = emptyList(),
)

/** Jiná nahrávka téže audioknihy (jiný nahrávající / čtenář / rozdělení na díly). */
data class YtAlbumAlternative(
    val ref: String,
    val title: String = "",
    val subtitle: String = "",
    val thumbnail: String? = null,
)

/** Metadata alba YouTube Music (karta alba: interpret, rok, délka, popisek). */
data class YtAlbumMeta(
    val title: String? = null,
    val artist: String? = null,
    val year: String? = null,
    val duration: Double? = null,
    val cover: String? = null,
    val description: String? = null,
    /** Krátký údaj úplnosti díla z Procházet („Kompletní“, „Možná neúplné“, „2 z 4 dílů“). */
    val uplnost: String? = null,
    /** N96: jen u audioknihy z YouTube (`ytkniha:`) — autor knihy a kdo ji čte („“ = neznámo; [artist] má náhradou nahrávajícího). */
    val author: String? = null,
    val narrator: String? = null,
    /** Dramatizace: [narrator] = herci (tester 2.0.35). */
    val drama: Boolean? = null,
)

data class YtEpisode(
    val id: String,
    val title: String,
    val url: String? = null,
    val thumbnail: String? = null,
    val duration: Double? = null,
    @SerializedName("upload_date") val uploadDate: String? = null,
    val description: String? = null,
    // TRAWL (Slovo, 2026-09-02): jen z `/feed_search` (fulltext hledání) — `/feed` ho neposílá (null).
    @SerializedName("view_count") val viewCount: Long? = null,
    // BUG (2026-09-04): jen z `/yt_video_info` (metadata jednoho videa mimo okno) — `/feed`/`/feed_search`
    // ho neposílají (channel název appka zná z vlastního zdroje, ne z feedu).
    val uploader: String? = null,
    // 2026-12-18: jen z `/yt_video_info` — ID kanálu (ref zdroje), aby díl z nesledovaného kanálu
    // otevřel ťukem v přehrávači správný kanál (dřív se posílal jeho NÁZEV → „Nepodařilo se načíst").
    @SerializedName("channel_id") val channelId: String? = null,
    // Slovo 2026-12-14: jen u stop alba — číslo stopy a interpret stopy.
    val track: Int? = null,
    val artist: String? = null,
)

/** AMFITEÁTR (Filmy 1.2.129): hledání na celém YouTube z Hledat (`/api/yt/global_search`). */
data class YtGlobalSearch(
    val videos: List<YtSearchVideo> = emptyList(),
    val channels: List<YtSearchChannel> = emptyList(),
)

data class YtSearchVideo(
    val id: String,
    val title: String = "",
    val uploader: String = "",
    /** Sekundy (0 = neznámá). */
    val duration: Int = 0,
    val thumbnail: String? = null,
)

data class YtSearchChannel(
    /** channel_id (UC…) nebo @handle — stejný `ref` jako u zdroje typu youtube. */
    val ref: String,
    val title: String = "",
    val thumbnail: String? = null,
)
