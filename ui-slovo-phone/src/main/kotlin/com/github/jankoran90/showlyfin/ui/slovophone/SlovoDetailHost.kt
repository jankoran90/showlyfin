package com.github.jankoran90.showlyfin.ui.slovophone

import com.github.jankoran90.showlyfin.feature.listen.search.SpokenRelated
import com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowsePage
import com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowseViewModel
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.autor.AutorScreen
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KolekceScreen
import com.github.jankoran90.showlyfin.feature.listen.books.serie.SerieScreen
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.feature.listen.ListenSourceTarget
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel
import com.github.jankoran90.showlyfin.feature.listen.PodcastLinkLookupViewModel
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaBookScreen
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaPrefs
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaSeriesScreen
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaWebScreen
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
 * Vykreslí aktuální detail. [onPush] přidá nový cíl na stack, [onPop] se vrátí o krok zpět.
 */
@Composable
internal fun SlovoDetail(
    entry: SlovoDetailEntry,
    onPush: (SlovoDetailEntry) -> Unit,
    onPop: () -> Unit,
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
    // Přehrávač → klik na cover → seznam dílů rodiče (napříč zdroji); offline → přepni na Poslech.
    val onOpenSource: (ListenSourceTarget) -> Unit = { target ->
        when (target) {
            is ListenSourceTarget.Offline -> {
                // Prohlídka 19. 12. (P2): seznam stažených pořadů vlastní obrazovkou — Podcasty ani dětský Poslech
                // ho nevykreslují, požadavek by visel a otevřel pořad později na nečekaném místě.
                listenVm.openOfflinePodcast(target.showTitle, target.episodeKey)
                onPush(SlovoDetailEntry.OfflinePodcasts)
            }
            is ListenSourceTarget.Audiobook -> onPush(knihaEntry(target.itemId, library, audioOnly, asKid = target.asKid))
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
        // Katalog #20 KD1: dětský profil kartu knihy nemá → kniha z knihovny jako jednoduchý detail (pojistka i pro
        // cesty, které Kniha s ID pushnou bez ohledu na profil, např. Audioteka v Procházet).
        is SlovoDetailEntry.Kniha -> if (audioOnly && entry.seed.bookId != null) {
            SlovoKidAudiobookDetail(entry.seed.bookId!!, onPush, onPop, openBrowse, related)
        } else SlovoKnihaDetail(
            entry = entry, library = library, audioOnly = audioOnly, isAdmin = activeProfile?.isAdmin == true,
            knihyVm = knihyVm, onPush = onPush, onPop = onPop, openBrowse = openBrowse, related = related,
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
            // Katalog #20 AU1: nedostupná kniha → nahrávka z fóra ▶ = celá jako kniha s kapitolami a rovnou hraje.
            onPlayForum = { r -> onPush(SlovoDetailEntry.RssPodcast(r.id, r.title, asBook = true, autoPlay = true)) },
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
        is SlovoDetailEntry.AudiobookDetail -> SlovoKidAudiobookDetail(entry.itemId, onPush, onPop, openBrowse, related)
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
            onOpenVersions = { seed: KnihaSeed -> onPush(SlovoDetailEntry.Kniha(seed)) }.takeIf { !audioOnly },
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
        // Kniha z fóra: autor › a karta knihy z hlavičky kapitol (user 20. 12.); dětský profil bez prokliku.
        is SlovoDetailEntry.RssPodcast -> androidx.compose.runtime.CompositionLocalProvider(
            com.github.jankoran90.showlyfin.feature.listen.kit.LocalOpenPerson provides openBrowse.takeIf { !audioOnly },
            com.github.jankoran90.showlyfin.feature.listen.kit.LocalOpenBook provides
                { seed: KnihaSeed -> onPush(SlovoDetailEntry.Kniha(seed)) }.takeIf { !audioOnly },
        ) { RssPodcastScreen(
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
        ) }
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
            onPlayVideo = { url, title, poster, resumeKey ->
                onPush(SlovoDetailEntry.VideoPlayer(externalUrl = url, title = title, posterUrl = poster, resumeKey = resumeKey))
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
        SlovoDetailEntry.OfflinePodcasts -> SlovoOfflinePodcasts(listenVm, onPop)
        SlovoDetailEntry.UploadAudiobook -> UploadAudiobookScreen(
            onBack = onPop,
            onEditBook = { id, title, author -> onPush(SlovoDetailEntry.AudiobookEdit(id, title, author)) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
