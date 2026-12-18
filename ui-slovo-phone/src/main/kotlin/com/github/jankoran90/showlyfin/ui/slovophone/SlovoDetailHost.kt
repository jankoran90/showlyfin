package com.github.jankoran90.showlyfin.ui.slovophone

import com.github.jankoran90.showlyfin.feature.listen.search.SpokenRelated
import com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowsePage
import com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowseViewModel
import com.github.jankoran90.showlyfin.feature.listen.search.SavedWorksStore
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.autor.AutorScreen
import com.github.jankoran90.showlyfin.feature.listen.books.detail.KnihaDetailScreen
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KolekceScreen
import com.github.jankoran90.showlyfin.feature.listen.books.serie.SerieScreen
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.data.uploader.YOUTUBE_DASH_URL_DELIMITER
import com.github.jankoran90.showlyfin.data.uploader.model.SubtitleQuery
import com.github.jankoran90.showlyfin.feature.listen.ListenSourceTarget
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel
import com.github.jankoran90.showlyfin.feature.listen.PodcastLinkLookupViewModel
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaBookScreen
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaPrefs
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaSeriesScreen
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaWebScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookDetailScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookEditScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookPlayerScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.CtvProgramScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.MergedPodcastScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.PodcastDetailScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.RssPodcastScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.UploadAudiobookScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.YoutubeChannelScreen
import com.github.jankoran90.showlyfin.feature.playback.ui.PlaybackScreen

/**
 * Slovo (EXCISE/SHW-103 Krok 2) — lehký back-stack detailů poslechu. Zrcadlo poslechové části
 * `Destination` z `ShowlyfinPhoneApp`, ale bez filmových cílů: audiokniha/podcast detail + přehrávač +
 * zdrojové obrazovky (YouTube/RSS/ČT/sloučený pořad) + video přehrávač epizod. Navigace = seznam entrů
 * ve [SlovoShellContent]: push = přidej, back = odeber poslední; „rodič" = předchozí prvek stacku.
 */
sealed interface SlovoDetailEntry {
    /** [asKid] = otevřeno z Matyho police / čipu Maty → Pustit poběží pod jeho účtem (dozor 21:21, třída záměny účtu). */
    data class AudiobookDetail(val itemId: String, val asKid: Boolean = false) : SlovoDetailEntry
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
    /** FOLIANT F4 / KD1 — detail knihy s doporučenou verzí a verzemi ze všech zdrojů. */
    data class Kniha(val seed: KnihaSeed) : SlovoDetailEntry
    /** FOLIANT F4 / AU1 — stránka autora s bibliografií. */
    data class Autor(val name: String) : SlovoDetailEntry
    /** Karta série (díly v pořadí, úpravy userem) — user 2026-12-18 14:30–15:06. */
    data class Serie(val id: String, val nazev: String) : SlovoDetailEntry
    /** Moje kolekce (čistě userovy seznamy knih). */
    data object Kolekce : SlovoDetailEntry
    /** Procházet: kategorie / herec (`herec:`) / autor (`autor:`) — cíl „Vše ›“ z polic (user 2026-12-14). */
    data class Browse(val cid: String, val title: String) : SlovoDetailEntry
    /** Katalog Audioteky (user 2026-11-03) — kniha z katalogu / série nebo kolekce. */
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

/** Kniha z katalogu → cíl: máme ji = naše kniha, série = seznam dílů, jinak detail v katalogu. */
internal fun audiotekaEntry(b: AtBook): SlovoDetailEntry = when {
    b.inLibrary != null -> SlovoDetailEntry.AudiobookDetail(b.inLibrary!!)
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
 * Zdroj epizody → SLOUČENÁ obrazovka (TWINE), pokud je pořad propojený, jinac samostatný zdroj podle typu.
 * Sdílené shellem (onOpenSourceEpisode z Poslechu) i přehrávačem (onOpenSource). [type] = "youtube"/"ctv"/rss.
 */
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

/**
 * Vykreslí aktuální detail. [onPush] přidá nový cíl na stack, [onPop] se vrátí o krok zpět,
 * [onGoToPoslech] vyprázdní stack a přepne shell na sekci Poslech (pro offline epizody).
 */
@Composable
internal fun SlovoDetail(
    entry: SlovoDetailEntry,
    onPush: (SlovoDetailEntry) -> Unit,
    onPop: () -> Unit,
    onGoToPoslech: () -> Unit,
    listenVm: ListenViewModel,
    podcastLinkLookup: PodcastLinkLookupViewModel,
) {
    // SLOVO-KIDS-EPISODE (2026-08-15) — dětský profil: vždy jen audio, video volby v RSS/YouTube/ČT/
    // sloučeném pořadu se úplně skryjí (i u TWINE-propojeného páru, nikdy YouTube odkaz dětem).
    val activeProfile by listenVm.activeProfile.collectAsStateWithLifecycle()
    val ctxHost = androidx.compose.ui.platform.LocalContext.current
    val audioOnly = activeProfile?.isAdmin == false
    // Dítě offline vidí jen stažené díly (user 2026-10-12).
    val listenOffline = listenVm.uiState.collectAsStateWithLifecycle().value.isOffline
    // User (2026-08-22) — „youtube videa ze slova musíme zpět do exoplayer": dřív šlo VŽDY ven do
    // YouTube appky/prohlížeče (2026-08-15 rozhodnutí), teď hraje ROVNOU ve sdíleném přehrávači
    // (:feature:feature-playback — stejný, co používá Filmy), ať appka nabídne stejný styl titulků
    // + AI překlad (viz [youtubeSubtitleQuery]).
    val playYoutubeVideo: (url: String, title: String, poster: String?) -> Unit = { url, title, poster ->
        onPush(
            SlovoDetailEntry.VideoPlayer(
                externalUrl = url, title = title, posterUrl = poster,
                subtitleQuery = youtubeSubtitleQuery(url, title),
                fallbackUrl = youtube360Fallback(url),
            ),
        )
    }
    // SLOVO-KIDS-EPISODE — admin dlouhý stisk na AUTO-detekované sérii (RssPodcastScreen) potřebuje
    // vědět, které série jsou dětskému profilu už schválené (toggle stav v action sheetu).
    val kidsVisibleSourceKeys by listenVm.kidsVisibleSourceKeys.collectAsStateWithLifecycle()

    // Přehrávač → klik na cover → seznam dílů rodiče (napříč zdroji); offline → přepni na Poslech.
    val onOpenSource: (ListenSourceTarget) -> Unit = { target ->
        when (target) {
            is ListenSourceTarget.Offline -> {
                listenVm.openOfflinePodcast(target.showTitle, target.episodeKey)
                onGoToPoslech()
            }
            is ListenSourceTarget.Audiobook -> onPush(SlovoDetailEntry.AudiobookDetail(target.itemId))
            is ListenSourceTarget.Podcast -> onPush(SlovoDetailEntry.PodcastDetail(target.itemId))
            is ListenSourceTarget.Rss -> onPush(linkedOrPlain(podcastLinkLookup, "rss", target.feedUrl, target.title, target.episodeKey))
            is ListenSourceTarget.Youtube -> onPush(linkedOrPlain(podcastLinkLookup, "youtube", target.handle, target.title, target.episodeKey))
            is ListenSourceTarget.Ctv -> onPush(linkedOrPlain(podcastLinkLookup, "ctv", target.ctvId, target.title, target.episodeKey))
        }
    }

    // Související u titulu (user 2026-12-14 19:05): police s proklikem na dílo a „Vše ›“ na stránku Procházet.
    // FOLIANT F4 / AU1: autor → jeho stránka (bibliografie); čte / hraje → Procházet jako dřív. Děti beze změny.
    val openBrowse: (String, String) -> Unit = { cid, t ->
        if (!audioOnly && cid.startsWith(SpokenBrowseViewModel.AUTHOR_PREFIX)) onPush(SlovoDetailEntry.Autor(t))
        else onPush(SlovoDetailEntry.Browse(cid, t))
    }
    val listenBooks = listenVm.uiState.collectAsStateWithLifecycle().value.books
    // Tester 2.0.3: Knihy ukazují i dětské knihovny (Harry Potter), ListenViewModel drží jen vybranou knihovnu →
    // karta knihy / série / autora je doplní, ať najde verzi „Moje knihovna“ (dospělým; dítě má svou vybranou).
    val knihyVm: com.github.jankoran90.showlyfin.feature.listen.books.KnihyViewModel? =
        if (audioOnly) null else androidx.hilt.navigation.compose.hiltViewModel()
    val kidsLibrary = knihyVm?.kidsLibrary?.collectAsStateWithLifecycle()?.value.orEmpty()
    androidx.compose.runtime.LaunchedEffect(knihyVm, activeProfile?.profileUuid) { knihyVm?.ensureKidsLibrary(activeProfile?.profileUuid) }
    val library = androidx.compose.runtime.remember(listenBooks, kidsLibrary) {
        if (kidsLibrary.isEmpty()) listenBooks else (listenBooks + kidsLibrary).distinctBy { it.id }
    }
    val related: @Composable (title: String, author: String?, people: List<String>, ref: String?, free: Boolean) -> Unit =
        { t, a, ppl, ref, free ->
            SpokenRelated(
                title = t, author = a, people = ppl, ref = ref, kids = audioOnly, showFree = free,
                onOpenWork = { onPush(workEntry(it, audioOnly)) }, onOpenBrowse = openBrowse,
            )
        }
    val workRelated: (String, String) -> (@Composable () -> Unit)? = { ref, title ->
        if (ref.startsWith("cro:") || ref.startsWith("ytkniha:")) ({ related(title, null, emptyList(), ref, false) }) else null
    }
    when (entry) {
        is SlovoDetailEntry.Kniha -> KnihaDetailScreen(
            seed = entry.seed,
            library = library,
            onBack = onPop,
            onPlayBook = { id -> onPush(SlovoDetailEntry.AudiobookPlayer(id, fromStart = false)) },
            onOpenBook = { id -> onPush(SlovoDetailEntry.AudiobookDetail(id)) },
            onOpenWork = { w, play -> onPush(workSourceEntry(w, audioOnly, asBook = true, autoPlay = play)) },
            onOpenForum = { r, play -> onPush(SlovoDetailEntry.RssPodcast(r.id, r.title, asBook = true, autoPlay = play)) },
            onOpenPerson = openBrowse,
            modifier = Modifier.fillMaxSize(),
            related = { t, a -> related(t, a, emptyList(), entry.seed.work?.ref, false) },
            // Série a kolekce jen dospělým (dětský profil = kiosek bez úprav).
            onOpenSerie = { id: String, nazev: String -> onPush(SlovoDetailEntry.Serie(id, nazev)) }.takeIf { !audioOnly },
            onOpenKniha = { onPush(SlovoDetailEntry.Kniha(it)) },
        )
        is SlovoDetailEntry.Serie -> SerieScreen(
            id = entry.id,
            nazev = entry.nazev,
            library = library,
            onBack = onPop,
            onOpenKniha = { onPush(SlovoDetailEntry.Kniha(it)) },
            modifier = Modifier.fillMaxSize(),
            onOpenPerson = openBrowse,
            onPlayBook = { id -> onPush(SlovoDetailEntry.AudiobookPlayer(id, fromStart = false)) },
        )
        SlovoDetailEntry.Kolekce -> KolekceScreen(
            library = library,
            onBack = onPop,
            onOpenKniha = { onPush(SlovoDetailEntry.Kniha(it)) },
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.Autor -> AutorScreen(
            name = entry.name,
            library = library,
            onBack = onPop,
            onOpenBook = { onPush(SlovoDetailEntry.Kniha(it)) },
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.Browse -> SpokenBrowsePage(
            cid = entry.cid,
            title = entry.title,
            onBack = onPop,
            onOpenWork = { onPush(workEntry(it, audioOnly)) },
            modifier = Modifier.fillMaxSize(),
            kids = audioOnly,
            onOpenAudioteka = { b: AtBook -> onPush(audiotekaEntry(b)) },
        )
        is SlovoDetailEntry.AudiobookDetail -> AudiobookDetailScreen(
            itemId = entry.itemId,
            onBack = onPop,
            onPlay = { itemId, fromStart, startSec ->
                onPush(SlovoDetailEntry.AudiobookPlayer(itemId, fromStart, startSec, asKid = entry.asKid))
            },
            asKid = entry.asKid,
            modifier = Modifier.fillMaxSize(),
            onOpenAudioteka = { b: AtBook -> onPush(audiotekaEntry(b)) }
                .takeIf { activeProfile?.isAdmin == true && AudiotekaPrefs.suggestionsInBook(ctxHost) },
            onOpenBrowse = openBrowse,
            related = { t, a, ppl -> related(t, a, ppl, null, false) },
        )
        is SlovoDetailEntry.AudiotekaBook -> AudiotekaBookScreen(
            bookId = entry.bookId,
            title = entry.title,
            onBack = onPop,
            onOpen = { onPush(audiotekaEntry(it)) },
            modifier = Modifier.fillMaxSize(),
            onBuyInApp = { b: AtBook ->
                b.url?.let { onPush(SlovoDetailEntry.AudiotekaWeb(it, b.title, b.authors.joinToString(", ").ifBlank { null }, b.id)) }
                Unit
            }.takeIf { AudiotekaPrefs.buyInApp(ctxHost) },
            onOpenBrowse = openBrowse,
            related = { t, a, ppl -> related(t, a, ppl, null, true) },
        )
        is SlovoDetailEntry.AudiotekaWeb -> AudiotekaWebScreen(
            url = entry.url,
            titleHint = entry.titleHint,
            authorHint = entry.authorHint,
            bookId = entry.bookId,
            onBack = onPop,
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.AudiotekaSeries -> AudiotekaSeriesScreen(
            seriesId = entry.seriesId,
            title = entry.title,
            onBack = onPop,
            onOpen = { onPush(audiotekaEntry(it)) },
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.PodcastDetail -> PodcastDetailScreen(
            itemId = entry.itemId,
            onBack = onPop,
            onPlayEpisode = { itemId, episodeId, fromStart, startSec ->
                onPush(SlovoDetailEntry.AudiobookPlayer(itemId, fromStart, startSec, episodeId))
            },
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.AudiobookPlayer -> AudiobookPlayerScreen(
            itemId = entry.itemId,
            fromStart = entry.fromStart,
            startSec = entry.startSec,
            episodeId = entry.episodeId,
            asKid = entry.asKid,
            onBack = onPop,
            onOpenSource = onOpenSource,
            audioOnly = audioOnly,
            onPlayVideo = playYoutubeVideo,
            onOpenPerson = openBrowse,
            // „Verze ›“ → karta knihy s Jinými verzemi (jako ze série); dětský profil kartu knihy nemá.
            onOpenVersions = { t: String, a: String?, id: String, cover: String? ->
                onPush(SlovoDetailEntry.Kniha(KnihaSeed(t, a, bookId = id, cover = cover)))
            }.takeIf { !audioOnly },
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.YoutubeChannel -> YoutubeChannelScreen(
            channel = entry.handle,
            channelTitle = entry.title,
            highlightEpisodeKey = entry.highlightEpisodeKey,
            audioOnly = audioOnly,
            seriesFilter = entry.seriesFilter,
            onlyDownloaded = audioOnly && listenOffline,
            isAdmin = activeProfile?.isAdmin == true,
            kidsVisibleSeriesKeys = kidsVisibleSourceKeys,
            onSetSeriesVisibleForKids = { key, visible -> listenVm.setSourceVisibleForKids(setOf(key), visible) },
            onBack = onPop,
            onPlayVideo = playYoutubeVideo,
            onOpenAudioPlayer = { onPush(SlovoDetailEntry.AudiobookPlayer(itemId = null, fromStart = false)) },
            // Jiné nahrávky audioknihy z YouTube — dětský profil je nevidí (jen schválené zdroje).
            onOpenAlbum = if (audioOnly) null else ({ ref, title -> onPush(SlovoDetailEntry.YoutubeChannel(ref, title)) }),
            footer = workRelated(entry.handle, entry.title),
            asBook = entry.asBook,
            autoPlay = entry.autoPlay,
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.RssPodcast -> RssPodcastScreen(
            feedUrl = entry.feedUrl,
            title = entry.title,
            highlightEpisodeKey = entry.highlightEpisodeKey,
            audioOnly = audioOnly,
            seriesFilter = entry.seriesFilter,
            onlyDownloaded = audioOnly && listenOffline,
            isAdmin = activeProfile?.isAdmin == true,
            kidsVisibleSeriesKeys = kidsVisibleSourceKeys,
            onSetSeriesVisibleForKids = { key, visible -> listenVm.setSourceVisibleForKids(setOf(key), visible) },
            onBack = onPop,
            onOpenAudioPlayer = { onPush(SlovoDetailEntry.AudiobookPlayer(itemId = null, fromStart = false)) },
            onPlayVideo = { jfItemId, videoTitle, resumeKey ->
                onPush(SlovoDetailEntry.VideoPlayer(itemId = jfItemId, title = videoTitle, resumeKey = resumeKey))
            },
            onPlayYoutubeVideo = playYoutubeVideo,
            footer = workRelated(entry.feedUrl, entry.title),
            asBook = entry.asBook || entry.feedUrl.startsWith("wf:"),
            autoPlay = entry.autoPlay,
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.CtvProgram -> CtvProgramScreen(
            ctvId = entry.ctvId,
            title = entry.title,
            highlightEpisodeKey = entry.highlightEpisodeKey,
            audioOnly = audioOnly,
            onlyDownloaded = audioOnly && listenOffline,
            seriesFilter = entry.seriesFilter,
            isAdmin = activeProfile?.isAdmin == true,
            kidsVisibleSeriesKeys = kidsVisibleSourceKeys,
            onSetSeriesVisibleForKids = { key, visible -> listenVm.setSourceVisibleForKids(setOf(key), visible) },
            onBack = onPop,
            onPlayVideo = { url, title, poster ->
                onPush(SlovoDetailEntry.VideoPlayer(externalUrl = url, title = title, posterUrl = poster))
            },
            onOpenAudioPlayer = { onPush(SlovoDetailEntry.AudiobookPlayer(itemId = null, fromStart = false)) },
            asBook = entry.asBook,
            autoPlay = entry.autoPlay,
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.MergedPodcast -> MergedPodcastScreen(
            groupId = entry.groupId,
            title = entry.title,
            highlightEpisodeKey = entry.highlightEpisodeKey,
            audioOnly = audioOnly,
            onlyDownloaded = audioOnly && listenOffline,
            onBack = onPop,
            onOpenAudioPlayer = { onPush(SlovoDetailEntry.AudiobookPlayer(itemId = null, fromStart = false)) },
            onPlayVideo = playYoutubeVideo,
            onUnlinked = onPop,
        )
        is SlovoDetailEntry.AudiobookEdit -> AudiobookEditScreen(
            itemId = entry.itemId,
            initialTitle = entry.title,
            initialAuthor = entry.author,
            onBack = onPop,
            modifier = Modifier.fillMaxSize(),
        )
        is SlovoDetailEntry.VideoPlayer -> PlaybackScreen(
            itemId = entry.itemId ?: "",
            externalUrl = entry.externalUrl,
            externalTitle = entry.title,
            externalPosterUrl = entry.posterUrl,
            resumeKey = entry.resumeKey,
            subtitleQuery = entry.subtitleQuery,
            onBack = onPop,
            // 🔴 INCIDENT (2026-08-22) — HLS 404 (viz VideoPlayer.fallbackUrl) → zkus JEDNOU 360p
            // progresiv místo pádu na seznam. NAHRADÍ vršek stacku (pop pak push), ne pushne navrch —
            // jinak by druhé selhání (360p taky nejde) spadlo zpátky na PRVNÍ (už známě mrtvou) entry
            // a zacyklilo se. `fallbackUrl = null` v nové entry = druhé selhání už nemá kam couvnout.
            onPlaybackFailed = {
                val fb = entry.fallbackUrl
                if (fb != null) {
                    onPop()
                    onPush(entry.copy(externalUrl = fb, fallbackUrl = null))
                } else {
                    onPop()
                }
            },
        )
        SlovoDetailEntry.UploadAudiobook -> UploadAudiobookScreen(
            onBack = onPop,
            onEditBook = { id, title, author -> onPush(SlovoDetailEntry.AudiobookEdit(id, title, author)) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
