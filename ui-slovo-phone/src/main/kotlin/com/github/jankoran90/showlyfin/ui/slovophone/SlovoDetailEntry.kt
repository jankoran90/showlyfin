package com.github.jankoran90.showlyfin.ui.slovophone

import com.github.jankoran90.showlyfin.feature.listen.search.SavedWorksStore
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.YOUTUBE_DASH_URL_DELIMITER
import com.github.jankoran90.showlyfin.data.uploader.model.SubtitleQuery
import com.github.jankoran90.showlyfin.feature.listen.PodcastLinkLookupViewModel
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook

/**
 * Slovo (EXCISE/SHW-103 Krok 2) — lehký back-stack detailů poslechu. Zrcadlo poslechové části
 * `Destination` z `ShowlyfinPhoneApp`, ale bez filmových cílů: audiokniha/podcast detail + přehrávač +
 * zdrojové obrazovky (YouTube/RSS/ČT/sloučený pořad) + video přehrávač epizod. Navigace = seznam entrů
 * ve [SlovoShellContent]: push = přidej, back = odeber poslední; „rodič" = předchozí prvek stacku.
 */
sealed interface SlovoDetailEntry {
    /** Katalog #20 KD1: jednoduchý detail audioknihy už jen pro dětský profil (jinak karta knihy [Kniha]). */
    data class AudiobookDetail(val itemId: String) : SlovoDetailEntry
    /** DROPSHIP F2c — úprava metadata + cover u stávající audioknihy (long press v seznamu). */
    data class AudiobookEdit(val itemId: String, val title: String, val author: String? = null) : SlovoDetailEntry
    data class PodcastDetail(val itemId: String) : SlovoDetailEntry
    data class AudiobookPlayer(
        val itemId: String?,
        val fromStart: Boolean,
        val startSec: Double? = null,
        val episodeId: String? = null,
        val asKid: Boolean = false,
    ) : SlovoDetailEntry
    data class YoutubeChannel(
        val handle: String,
        val title: String,
        val highlightEpisodeKey: String? = null,
        /** SLOVO-KIDS-EPISODE — non-null = dětská cesta, jen tahle AUTO-detekovaná série (celý zdroj skrytý). */
        val seriesFilter: String? = null,
        /** Dílo z katalogu Procházet › Pohádky otevřené z dětského profilu (projde pojistkou). */
        val kidsCatalog: Boolean = false,
        /** FOLIANT F4: dílo z detailu knihy = jedna kniha s kapitolami; [autoPlay] = rovnou pustit. */
        val asBook: Boolean = false,
        val autoPlay: Boolean = false,
    ) : SlovoDetailEntry
    data class RssPodcast(
        val feedUrl: String,
        val title: String,
        val highlightEpisodeKey: String? = null,
        /** SLOVO-KIDS-EPISODE — non-null = dětská cesta, jen tahle AUTO-detekovaná série (celý zdroj skrytý). */
        val seriesFilter: String? = null,
        val kidsCatalog: Boolean = false,
        val asBook: Boolean = false,
        val autoPlay: Boolean = false,
    ) : SlovoDetailEntry
    data class CtvProgram(
        val ctvId: String,
        val title: String,
        val highlightEpisodeKey: String? = null,
        /** SLOVO-KIDS-EPISODE — non-null = dětská cesta, jen tahle AUTO-detekovaná série (celý zdroj skrytý). */
        val seriesFilter: String? = null,
        val asBook: Boolean = false,
        val autoPlay: Boolean = false,
    ) : SlovoDetailEntry
    data class MergedPodcast(val groupId: String, val title: String, val highlightEpisodeKey: String? = null) : SlovoDetailEntry
    /** Video verze epizody (RSS/YouTube/ČT „na výbornou") → sdílený přehrávač z :feature:feature-playback. */
    data class VideoPlayer(
        val itemId: String? = null,
        val externalUrl: String? = null,
        val title: String,
        val posterUrl: String? = null,
        val resumeKey: String? = null,
        /** User (2026-08-22) — YouTube video zpátky do ExoPlayer: nese synteticky "yt:<id>" imdb,
         *  ať přehrávač nabídne AI překlad titulků stejným mechanismem jako u filmů (LINGUA). */
        val subtitleQuery: SubtitleQuery? = null,
        /** 🔴 INCIDENT (2026-08-22, živě chyceno logcatem po nasazení) — spousta YouTube videí NEMÁ
         *  HLS formát (jen progresivní itag 18), backend na to `/api/yt/hls/…` odpovídá schválně 404
         *  („HLS pro toto video nedostupné" — dokumentováno v `routes/youtube.py`, ale klient tenhle
         *  fallback nikdy neimplementoval, dřív to řešila externí YouTube appka sama). Progresivní
         *  360p URL jako záložka — [onPlaybackFailed] u této entry ji jednou zkusí místo pádu na seznam. */
        val fallbackUrl: String? = null,
    ) : SlovoDetailEntry
    /** DROPSHIP F2 — Nahrát audioknihu z telefonu do ABS knihovny. */
    data object UploadAudiobook : SlovoDetailEntry
    /** Stažené pořady (offline díl v přehrávači → ťuk na obal otevře jeho pořad, prohlídka 19. 12.). */
    data object OfflinePodcasts : SlovoDetailEntry
    /**
     * FOLIANT F4 / KD1 — detail knihy s doporučenou verzí a verzemi ze všech zdrojů. [asKid] = otevřeno
     * z Matyho police / čipu Maty → Pustit poběží pod jeho účtem (dozor 21:21, třída záměny účtu).
     */
    data class Kniha(val seed: KnihaSeed, val asKid: Boolean = false) : SlovoDetailEntry
    /** FOLIANT F4 / AU1 — stránka autora s bibliografií. */
    data class Autor(val name: String) : SlovoDetailEntry
    /** Karta série (díly v pořadí, úpravy userem) — user 2026-12-18 14:30–15:06. */
    data class Serie(val id: String, val nazev: String) : SlovoDetailEntry
    /** Moje kolekce (čistě userovy seznamy knih). */
    data object Kolekce : SlovoDetailEntry
    /** Procházet: kategorie / herec (`herec:`) / autor (`autor:`) — cíl „Vše ›“ z polic (user 2026-12-14). */
    data class Browse(val cid: String, val title: String) : SlovoDetailEntry
    /** Katalog Audiotéky (user 2026-11-03) — kniha z katalogu / série nebo kolekce. */
    data class AudiotekaBook(val bookId: String, val title: String) : SlovoDetailEntry
    data class AudiotekaSeries(val seriesId: String, val title: String) : SlovoDetailEntry
    /** Stránka Audioteky uvnitř Slova — nákup, Polička, dovoz koupené knihy (user 2026-11-18). */
    data class AudiotekaWeb(
        val url: String,
        val titleHint: String? = null,
        val authorHint: String? = null,
        /** Kniha z karty → návrh knihovny podle její kategorie ještě před platbou (user 2026-11-18 19:53). */
        val bookId: String? = null,
    ) : SlovoDetailEntry
}

/**
 * Kniha z katalogu → cíl: máme ji = karta naší knihy (katalog #20 KD1; název doplní z ABS), série = seznam dílů,
 * jinak detail v katalogu. Dětskému profilu hostitel kartu s ID knihy vykreslí jako jednoduchý detail.
 */
internal fun audiotekaEntry(b: AtBook): SlovoDetailEntry = when {
    b.inLibrary != null -> SlovoDetailEntry.Kniha(KnihaSeed(title = "", author = null, bookId = b.inLibrary!!))
    b.isSeries -> SlovoDetailEntry.AudiotekaSeries(b.id, b.title)
    else -> SlovoDetailEntry.AudiotekaBook(b.id, b.title)
}

/**
 * Dílo z katalogu Procházet (ČRo `cro:`, YouTube `ytkniha:`) → detail; [kids] = otevřeno z dětského profilu.
 * FOLIANT F4 / C2: kniha (hra, četba, pohádka, audiokniha z YouTube) se dospělému otevře jako DETAIL KNIHY,
 * ne jako YouTube kanál / RSS / pořad ČT; humor a ostatní pořady jako dřív.
 */
internal fun workEntry(r: SourceSearchResult, kids: Boolean): SlovoDetailEntry = when {
    // FOLIANT F5: kniha z Vše dostupné (ID z Databáze knih) = jen kniha, verze si detail najde sám (fórum podle ID)
    r.ref.startsWith("dk-kniha:") -> SlovoDetailEntry.Kniha(
        KnihaSeed(r.title, r.author, cover = r.thumbnail, year = r.year?.take(4)?.toIntOrNull(), knihaId = r.ref),
    )
    !kids && r.isBookWork() -> SlovoDetailEntry.Kniha(KnihaSeed.of(r))
    else -> workSourceEntry(r, kids)
}

internal fun SourceSearchResult.isBookWork(): Boolean =
    ref.startsWith("ytkniha:") || kat in setOf(SavedWorksStore.KAT_HRY, SavedWorksStore.KAT_POHADKY, "cetba")

/** Dílo jako pořad zdroje; [asBook] = celé jako jedna kniha s kapitolami, [autoPlay] = rovnou pustit. */
internal fun workSourceEntry(r: SourceSearchResult, kids: Boolean, asBook: Boolean = false, autoPlay: Boolean = false): SlovoDetailEntry =
    when (r.type) {
        "youtube" -> SlovoDetailEntry.YoutubeChannel(r.ref, r.title, kidsCatalog = kids, asBook = asBook, autoPlay = autoPlay)
        "ctv" -> SlovoDetailEntry.CtvProgram(r.ref, r.title, asBook = asBook, autoPlay = autoPlay)
        else -> SlovoDetailEntry.RssPodcast(r.ref, r.title, kidsCatalog = kids, asBook = asBook, autoPlay = autoPlay)
    }

/** True = tento cíl je fullscreen přehrávač (skryj MiniPlayer overlay nad ním). */
internal fun SlovoDetailEntry.isFullscreenPlayer(): Boolean =
    this is SlovoDetailEntry.AudiobookPlayer || this is SlovoDetailEntry.VideoPlayer

/**
 * Proxy stream URL (`.../api/yt/stream/{id}?...` nebo `.../api/yt/hls/{id}.m3u8?...`, viz
 * `UploaderApi.ytVideoUrl`) má syrové YouTube ID v cestě — vytáhneme ho odsud, ať se nesahá na
 * sdílený `feature-listen` kód (stejný modul používá i app-filmy). Slouží k sestavení syntetického
 * "yt:<id>" klíče pro AI překlad titulků (viz [youtubeSubtitleQuery]).
 */
internal fun youtubeIdFromProxyUrl(url: String): String? =
    Regex("""/yt/(?:stream|hls)/([^/?.]+)""").find(url)?.groupValues?.get(1)

/**
 * TRELLIS: 720p/„max" DASH pár (video proud + [YOUTUBE_DASH_URL_DELIMITER] + audio proud) → progresivní
 * 360p záložka (stejný base+key, jiná cesta/kvalita). 360p přes `/api/yt/stream/…?kind=video&quality=360`
 * funguje prakticky vždy (progresivní itag 18, univerzální). `null` = url nesedí na očekávaný tvar
 * (žádná záložka, ať se nic nerozbije na neznámém formátu URL).
 */
internal fun youtube360Fallback(dashUrl: String): String? {
    val videoPart = dashUrl.substringBefore(YOUTUBE_DASH_URL_DELIMITER)
    val m = Regex("""^(.*)/api/yt/stream/([^/?.]+)\?kind=video_track&quality=[^&]+&(key=[^&]+)$""").find(videoPart) ?: return null
    val (base, id, key) = m.destructured
    return "$base/api/yt/stream/$id?kind=video&quality=360&$key"
}

/**
 * User (2026-08-22) — „youtube videa ze slova musíme zpět do exoplayer": AI titulky bez IMDb (běžný
 * LINGUA gate čeká na `tt…` id) fungují přes stejné pole `SubtitleQuery.imdb`, jen synteticky "yt:<id>"
 * — backend na tenhle prefix v `/api/subtitles/{imdb}` (žádné CZ hledání, rovnou 0 kandidátů) a
 * `/api/subtitles/translate/{imdb}` (anglické titulky z YouTube místo OpenSubtitles) reaguje zvlášť.
 * Bez rozpoznatelného id (neproxovaná/cizí URL) vrací null → přehraje se beze titulků, beze pádu.
 */
internal fun youtubeSubtitleQuery(url: String, title: String): SubtitleQuery? =
    youtubeIdFromProxyUrl(url)?.let { id -> SubtitleQuery(imdb = "yt:$id", title = title, origTitle = title) }

/**
 * Zdroj epizody → SLOUČENÁ obrazovka (TWINE), pokud je pořad propojený, jinak samostatný zdroj podle typu.
 * Sdílené shellem (onOpenSourceEpisode z Poslechu) i přehrávačem (onOpenSource). [type] = "youtube"/"ctv"/rss.
 */
internal fun linkedOrPlain(
    podcastLinkLookup: PodcastLinkLookupViewModel,
    type: String,
    ref: String,
    title: String,
    epKey: String?,
): SlovoDetailEntry {
    val group = podcastLinkLookup.groupFor(type, ref)
    return when {
        group != null -> SlovoDetailEntry.MergedPodcast(group.id, group.title ?: title, highlightEpisodeKey = epKey)
        type == "youtube" -> SlovoDetailEntry.YoutubeChannel(ref, title, highlightEpisodeKey = epKey)
        type == "ctv" -> SlovoDetailEntry.CtvProgram(ref, title, highlightEpisodeKey = epKey)
        else -> SlovoDetailEntry.RssPodcast(ref, title, highlightEpisodeKey = epKey)
    }
}
