package com.github.jankoran90.showlyfin.feature.listen.ui

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import java.text.Collator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.Podcast
import com.github.jankoran90.showlyfin.feature.listen.ListenUiState
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel
import java.util.Locale

/**
 * Profily (2026-08-15, user zpřesnění — „plná sekce audioknihy i když nejsou stažené, plus sloučené
 * podcasty které dětem schválím") — dětský profil dostane JEDNU sloučenou sekci Poslech (bez
 * přepínače Audioknihy/Podcasty, bez knihovních chips — dětská knihovna je jediná viditelná díky
 * [com.github.jankoran90.showlyfin.core.domain.ProfileConfig.absLibraryWhitelist]).
 *
 * Obsah = PLNÁ dětská knihovna audioknih (série sloučené, [groupBooksBySeries], bez omezení na
 * stažené) + živé podcasty, které admin (Dospělý profil) schválil ([ProfileConfig.hiddenPodcastIds]
 * na profilu Děti — [state.podcasts] je touhle whitelistí filtrovaný už v [ListenViewModel]).
 * Tap na podcast otevře STEJNÝ plný detail jako u dospělého (streamované epizody, ne jen stažené) —
 * proto tenhle Composable NEstaví vlastní detail, jen deleguje na [onOpenPodcast] (shell naviguje).
 */
internal sealed interface KidsShelfItem {
    val sortKey: String
    val itemKey: String

    data class BookItem(val item: BookShelfItem) : KidsShelfItem {
        override val sortKey get() = item.sortKey
        override val itemKey get() = "book_${item.itemKey}"
    }

    data class PodcastItem(val podcast: Podcast) : KidsShelfItem {
        override val sortKey get() = podcast.title.lowercase(Locale("cs"))
        override val itemKey get() = "podcast_${podcast.id}"
    }

    /**
     * SLOVO-KIDS-EPISODE — admin-schválený vlastní zdroj (RSS/YouTube/ČT, whitelist
     * [com.github.jankoran90.showlyfin.core.domain.ProfileConfig.visibleForKidsSourceKeys]).
     * [card] je vždy [LibraryCard.Plain] nebo [LibraryCard.Merged] (nikdy Abs — ty jdou přes [PodcastItem]).
     */
    data class SourceItem(val card: LibraryCard) : KidsShelfItem {
        override val sortKey get() = card.sortTitle.lowercase(Locale("cs"))
        override val itemKey get() = "src_${card.itemKey}"
    }

    /**
     * SLOVO-KIDS-EPISODE — admin schválil jen JEDNU AUTO-detekovanou sérii uvnitř zdroje (např.
     * „Ďábelský káry" v „Na Výbornou"), ne celý zdroj — [source] zůstává nefiltrovaný (tap otevře
     * jen sérii přes [seriesSlug], viz `onOpenSourceSeries`).
     */
    data class SeriesItem(
        val source: com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource,
        val seriesSlug: String,
        val seriesTitle: String,
    ) : KidsShelfItem {
        override val sortKey get() = seriesTitle.lowercase(Locale("cs"))
        override val itemKey get() = "series_${source.id}_$seriesSlug"
    }

    /**
     * Rodičovská správa R3 (2026-11-19) — jednotlivě schválený díl (`typ:ref#ep:id|Název`). [source] je
     * null, když Slovo zdroj nezná (ABS podcast, nebo zdroj mimo seznam) — díl jde přehrát i tak.
     */
    data class EpisodeItem(
        val episode: com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.Episode,
        val source: com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource?,
    ) : KidsShelfItem {
        override val sortKey get() = episode.title.lowercase(Locale("cs"))
        override val itemKey get() = "ep_${episode.sourceKey}#${episode.episodeId}"
    }
}

@Composable
fun KidsListenContent(
    state: ListenUiState,
    viewModel: ListenViewModel,
    onOpenBook: (String) -> Unit,
    onOpenPodcast: (String) -> Unit,
    onOpenSource: (com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource) -> Unit,
    onOpenMerged: (groupId: String, title: String) -> Unit,
    // SLOVO-KIDS-EPISODE — otevři JEN sérii uvnitř zdroje (admin schválil sérii, ne celý zdroj).
    onOpenSourceSeries: (source: com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource, seriesSlug: String, seriesTitle: String) -> Unit,
) {
    // Podcasty se jinak načtou líně jen při přepnutí na záložku Podcasty — dětský profil žádnou
    // záložku nemá, takže si o načtení řekneme sami (idempotentní, no-op když už jsou načtené).
    LaunchedEffect(Unit) { viewModel.ensurePodcastsLoaded() }
    // Schválené vlastní zdroje / série jsou i offline z paměti — chyba/načítání knih je nesmí schovat
    // (user 2026-10-12, „musí fungovat i offline"). Rozhoduje jen to, co dítě SMÍ vidět, ne celý seznam.
    val kidsCfg by viewModel.profileConfig.collectAsStateWithLifecycle()
    val hasApprovedSources = remember(state.customSources, kidsCfg.visibleForKidsSourceKeys) {
        val approved = kidsCfg.visibleForKidsSourceKeys.mapTo(HashSet()) { key ->
            com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.sourceOf(key)
        }
        state.customSources.any { it.key in approved } ||
            com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.approvedEpisodes(kidsCfg.visibleForKidsSourceKeys).isNotEmpty()
    }

    when {
        state.isLoading && state.books.isEmpty() && state.podcasts.isEmpty() && !hasApprovedSources ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

        state.error != null && state.books.isEmpty() && state.podcasts.isEmpty() && !hasApprovedSources ->
            CenteredMessage(state.error)

        else -> {
            // SLOVO-KIDS-EPISODE — vlastní zdroje (RSS/YouTube/ČT) admin schválil pro tenhle (dětský)
            // profil: [ListenViewModel.profileConfig] tady čte config AKTIVNÍHO profilu = přímo dětský
            // profil sám, žádná zvláštní whitelist StateFlow potřeba (na rozdíl od admin session).
            val cfg by viewModel.profileConfig.collectAsStateWithLifecycle()
            val links by viewModel.sourceLinks.collectAsStateWithLifecycle()
            val visibleKeys = cfg.visibleForKidsSourceKeys
            val byKey = remember(state.customSources) { state.customSources.associateBy { viewModel.sourceKey(it) } }
            val linkedKeys = remember(links) { links.flatMap { it.members }.toSet() }
            val sourceCards = remember(links, byKey, visibleKeys, state.customSources) {
                buildList<LibraryCard> {
                    links.forEach { g ->
                        if (g.members.none { it in visibleKeys }) return@forEach
                        val members = g.members.mapNotNull { byKey[it] }
                        if (members.isEmpty()) return@forEach
                        add(
                            LibraryCard.Merged(
                                g.id, g.title ?: members.first().title,
                                g.thumbnail ?: members.firstNotNullOfOrNull { it.thumbnail }, g.members,
                            ),
                        )
                    }
                    state.customSources
                        .filter { viewModel.sourceKey(it) !in linkedKeys && viewModel.sourceKey(it) in visibleKeys }
                        .forEach { add(LibraryCard.Plain(it, viewModel.sourceKey(it))) }
                }
            }
            // SLOVO-KIDS-EPISODE — schválené JEDNOTLIVÉ série (klíč `type:ref#series:slug|Titulek`,
            // dekódováno beze sítě). Zdroj, který je schválený CELÝ, se tu přeskočí (`sourceCards` už
            // ho nese jako plnou kartu) — série by pak byla nadbytečná duplicita.
            val wholeSourceApproved = remember(state.customSources, visibleKeys) {
                state.customSources.map { viewModel.sourceKey(it) }.filter { it in visibleKeys }.toSet()
            }
            val seriesItems = remember(visibleKeys, byKey, wholeSourceApproved) {
                visibleKeys.mapNotNull { key -> PodcastEpisodeSeriesGrouping.parseSeriesKey(key) }
                    .filter { it.sourceKey !in wholeSourceApproved }
                    // Prohlídka P0: táž série pod dvěma klíči (jiný „|Název“) = jedna karta (duplicitní klíč = pád).
                    .distinctBy { it.sourceKey to it.slug }
                    .mapNotNull { parsed -> byKey[parsed.sourceKey]?.let { src -> Triple(src, parsed.slug, parsed.title) } }
            }

            // User 2026-10-12: offline dítě vidí jen pořad/sérii, ze které je něco STAŽENÉ (knihy offline
            // řeší už ListenViewModel — jen stažené dětské). ABS podcasty offline nejsou.
            val offlineDls by viewModel.offlinePodcasts.collectAsStateWithLifecycle()
            val shelfActions: com.github.jankoran90.showlyfin.feature.listen.KidsShelfActionsViewModel = hiltViewModel()
            val downloadedTitlesBySource = remember(offlineDls) {
                offlineDls.filter { it.sourceKey != null }.groupBy({ it.sourceKey!! }, { it.title to it.seriesTitle })
            }
            // 2026-10-13: série i z uložené ČT řady / ruční knihy (dřív jen prefix z názvu → ČT řada offline zmizela).
            fun hasDownloaded(sourceKey: String, slug: String? = null): Boolean =
                downloadedTitlesBySource[sourceKey].orEmpty().any { (t, series) ->
                    slug == null || shelfActions.downloadSlug(sourceKey, t, series) == slug
                }
            val offline = state.isOffline
            // Rodičovská správa R3: jednotlivé díly. Přeskoč díl, jehož pořad nebo série je schválená celá
            // (karta pořadu / série už ho nese). Offline jen stažené.
            val absEpDls by shelfActions.absEpisodeDownloads.collectAsStateWithLifecycle()
            val offStates by shelfActions.offlineStates.collectAsStateWithLifecycle()
            val absStates by shelfActions.absEpisodeStates.collectAsStateWithLifecycle()
            val episodeCovers by shelfActions.episodeCovers.collectAsStateWithLifecycle()
            val absPodcastIds = remember(state.podcasts) { state.podcasts.mapTo(HashSet()) { "abs:${it.id}" } }
            val episodeItems = remember(visibleKeys, byKey, seriesItems, offlineDls, absEpDls, offline, absPodcastIds) {
                com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.approvedEpisodes(visibleKeys)
                    .filter { e -> e.sourceKey !in visibleKeys && e.sourceKey !in absPodcastIds }
                    .filter { e ->
                        val src = byKey[e.sourceKey]
                        val seriesSlugs = seriesItems.filter { it.first.key == e.sourceKey }.map { it.second }
                        val epTitle = e.title
                        // Díl uvnitř schválené série (podle názvu) je už na kartě série.
                        src == null || seriesSlugs.isEmpty() ||
                            shelfActions.downloadSlug(e.sourceKey, epTitle, null) !in seriesSlugs
                    }
                    .filter { e -> !offline || shelfActions.isEpisodeDownloaded(e) }
                    .map { e -> KidsShelfItem.EpisodeItem(e, byKey[e.sourceKey]) }
            }

            // Díla z Hry a četba z Matyho police (klíč `youtube:ytkniha:…` / `rss:cro:…`): karta jako pořad,
            // název a obal z katalogu (kopie v telefonu pro offline). Řadí se mezi ostatní podle názvu.
            val workKeys = remember(visibleKeys, byKey) {
                visibleKeys.filter { com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.isWorkKey(it) && it !in byKey }.toSet()
            }
            LaunchedEffect(workKeys, offline) { if (!offline) shelfActions.requestWorkSources(workKeys) }
            val workSources by shelfActions.workSources.collectAsStateWithLifecycle()
            val workCards = remember(workKeys, workSources, offline, downloadedTitlesBySource) {
                workKeys.mapNotNull { workSources[it] }.filter { !offline || hasDownloaded(it.key) }
                    .map { KidsShelfItem.SourceItem(LibraryCard.Plain(it, it.key)) }
            }

            val shelfItems = remember(state.books) { groupBooksBySeries(state.books) }
            // České řazení (Collator) — „Ď" dřív spadlo podle kódu znaku až za „Z" (user 2026-10-12).
            val collator = remember { Collator.getInstance(Locale("cs")) }
            val items = remember(shelfItems, state.podcasts, sourceCards, seriesItems, offline, downloadedTitlesBySource, episodeItems, workCards) {
                (
                    shelfItems.map { KidsShelfItem.BookItem(it) } +
                        (if (offline) emptyList() else state.podcasts.map { KidsShelfItem.PodcastItem(it) }) +
                        sourceCards
                            .filter { c ->
                                !offline || when (c) {
                                    is LibraryCard.Plain -> hasDownloaded(c.source.key)
                                    is LibraryCard.Merged -> c.members.any { hasDownloaded(it) }
                                    is LibraryCard.Abs -> false
                                }
                            }
                            .map { KidsShelfItem.SourceItem(it) } +
                        seriesItems
                            .filter { (src, slug, _) -> !offline || hasDownloaded(src.key, slug) }
                            .map { (src, slug, t) -> KidsShelfItem.SeriesItem(src, slug, t) } +
                        episodeItems + workCards
                    ).sortedWith(compareBy(collator) { it.sortKey })
                    // Pád Matyho telefonu 16. 12. (1.0.140): dva zdroje bez id i klíče = dvakrát „src_src:“ → mřížka padá
                    // dokola. Zdvojený klíč nesmí shodit obrazovku — ponech první výskyt.
                    .distinctBy { it.itemKey }
            }
            // Dlouhý stisk na pořadu/sérii → „Stáhnout všechny díly" (user 2026-10-12; od 2026-11-21 bez fronty).
            val shelfMessage by shelfActions.message.collectAsStateWithLifecycle()
            val seriesCovers by shelfActions.seriesCovers.collectAsStateWithLifecycle()
            val context = LocalContext.current
            LaunchedEffect(shelfMessage) {
                shelfMessage?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); shelfActions.consumeMessage() }
            }
            var downloadFor by remember { mutableStateOf<SourceDownloadTarget?>(null) }
            fun mergedSource(c: LibraryCard.Merged): com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource? =
                c.members.filter { it in visibleKeys }.mapNotNull { byKey[it] }
                    .sortedBy { it.type == "youtube" }.firstOrNull()
            var openSeries by remember { mutableStateOf<BookShelfItem.SeriesGroup?>(null) }
            var actionBook by remember { mutableStateOf<Audiobook?>(null) }

            if (items.isEmpty() && !state.isLoading) {
                CenteredMessage("V dětské knihovně zatím nic není.")
                return
            }

            val notDownloaded = state.books.any { it.id !in state.downloadedBookIds }
            val batchProgress by viewModel.batchDownloadProgress.collectAsStateWithLifecycle()
            val playerState by viewModel.playerState.collectAsStateWithLifecycle()
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    if (!state.isOffline && (notDownloaded || batchProgress != null)) {
                        DownloadAllRow(progress = batchProgress, onClick = viewModel::downloadAllBooks)
                    }
                    // AMPHORA F7 (DE1 + Z1): velké dlaždice, počet sloupců a názvy pod obaly řídí rodič
                    // (Pro rodiče v appce / Rodičovská appka na webu → config profilu Dětí).
                    val display = cfg.kidsDisplay ?: com.github.jankoran90.showlyfin.core.domain.KidsDisplayPrefs.DEFAULT
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.github.jankoran90.showlyfin.core.ui.LocalCoverCardTitles provides display.showTitles,
                    ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(display.safeColumns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(items, key = { it.itemKey }) { item ->
                            when (item) {
                                is KidsShelfItem.BookItem -> when (val b = item.item) {
                                    is BookShelfItem.Standalone -> AudiobookCard(
                                        book = b.book,
                                        onClick = { onOpenBook(b.book.id) },
                                        downloaded = b.book.id in state.downloadedBookIds,
                                        isPlaying = playerState.isActive && playerState.currentItemId == b.book.id,
                                        onLongClick = { actionBook = b.book },
                                    )
                                    is BookShelfItem.SeriesGroup -> SeriesCard(
                                        group = b,
                                        onClick = { openSeries = b },
                                    )
                                }
                                is KidsShelfItem.PodcastItem -> PodcastCard(
                                    podcast = item.podcast,
                                    onClick = { onOpenPodcast(item.podcast.id) },
                                )
                                is KidsShelfItem.SourceItem -> when (val c = item.card) {
                                    is LibraryCard.Plain -> SourceCard(
                                        source = c.source,
                                        onClick = { onOpenSource(c.source) },
                                        onLongClick = { downloadFor = SourceDownloadTarget(c.source, setOf(c.source.key), null, c.source.title) },
                                    )
                                    is LibraryCard.Merged -> MergedSourceCard(
                                        title = c.title,
                                        thumbnail = c.thumbnail,
                                        onClick = { onOpenMerged(c.groupId, c.title) },
                                        onLongClick = {
                                            downloadFor = SourceDownloadTarget(mergedSource(c), c.members.filter { it in visibleKeys }.toSet(), null, c.title)
                                        },
                                    )
                                    is LibraryCard.Abs -> Unit // nikdy nevzniká pro SourceItem (jde přes PodcastItem)
                                }
                                is KidsShelfItem.SeriesItem -> {
                                    LaunchedEffect(item.itemKey) { shelfActions.requestSeriesCover(item.source, item.seriesSlug) }
                                    SourceCard(
                                        source = item.source.copy(
                                            title = item.seriesTitle,
                                            thumbnail = seriesCovers["${item.source.key}#${item.seriesSlug}"] ?: item.source.thumbnail,
                                        ),
                                        onClick = { onOpenSourceSeries(item.source, item.seriesSlug, item.seriesTitle) },
                                        onLongClick = { downloadFor = SourceDownloadTarget(item.source, setOf(item.source.key), item.seriesSlug, item.seriesTitle) },
                                    )
                                }
                                is KidsShelfItem.EpisodeItem -> {
                                    LaunchedEffect(item.itemKey) { shelfActions.requestEpisodeCover(item.episode, item.source) }
                                    val coverKey = "${item.episode.sourceKey}#ep:${item.episode.episodeId}"
                                    val dlState = remember(offlineDls, absEpDls, offStates, absStates) {
                                        shelfActions.episodeDownloadState(item.episode, offStates, absStates)
                                    }
                                    KidsEpisodeCard(
                                        title = item.episode.title.ifBlank { "Díl" },
                                        showTitle = item.source?.title,
                                        imageUrl = episodeCovers[coverKey] ?: item.source?.thumbnail,
                                        downloaded = dlState == true,
                                        downloading = dlState == false,
                                        onClick = { shelfActions.playEpisode(item.episode, item.source) },
                                        onLongClick = if (offline) null else ({ shelfActions.downloadEpisode(item.episode, item.source) }),
                                    )
                                }
                            }
                        }
                    }
                    }
                }

                openSeries?.let { group ->
                    SeriesVolumesSheet(
                        group = group,
                        downloadedBookIds = state.downloadedBookIds,
                        onOpenBook = { id -> openSeries = null; onOpenBook(id) },
                        onLongClickBook = { book -> openSeries = null; actionBook = book },
                        onDismiss = { openSeries = null },
                        asGrid = true,
                    )
                }

                downloadFor?.let { target ->
                    // User 2026-10-13 („nabízí jen stažení, ne odstranění; po úpravách musím stáhnout znovu").
                    val (info, actions) = sourceDownloadActions(target, offline, shelfActions)
                    ListenEpisodeActionSheet(title = target.title, infoLine = info, actions = actions, onDismiss = { downloadFor = null })
                }

                actionBook?.let { book ->
                    AudiobookActionSheet(
                        book = book,
                        canDownload = !state.isOffline && book.id !in state.downloadedBookIds,
                        onDownload = { viewModel.downloadBook(book) },
                        isDownloaded = book.id in state.downloadedBookIds,
                        onDeleteDownload = { viewModel.deleteBookDownload(book) },
                        onRedownload = if (state.isOffline) null else ({ viewModel.redownloadBook(book) }),
                        // Audit dětí (2026-10-12): dítě metadata knih neupravuje.
                        onEdit = null,
                        onResetProgress = { viewModel.resetBookProgress(book) },
                        onMarkFinished = { viewModel.markBookFinished(book) },
                        onDismiss = { actionBook = null },
                    )
                }
            }
        }
    }
}
