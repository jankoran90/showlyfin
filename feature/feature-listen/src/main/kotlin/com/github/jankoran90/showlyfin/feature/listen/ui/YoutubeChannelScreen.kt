package com.github.jankoran90.showlyfin.feature.listen.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.core.ui.ShareLinks
import com.github.jankoran90.showlyfin.core.ui.rememberKioskActive
import com.github.jankoran90.showlyfin.data.offline.OfflineStatus
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.YtEpisode
import com.github.jankoran90.showlyfin.feature.listen.SeriesBookChapter
import com.github.jankoran90.showlyfin.feature.listen.SeriesBookViewModel
import com.github.jankoran90.showlyfin.feature.listen.YoutubeChannelViewModel
import com.github.jankoran90.showlyfin.feature.listen.player.choosePlaybackResume
import com.github.jankoran90.showlyfin.feature.listen.player.isNearEnd

/**
 * TUNER (SHW-62): obrazovka YouTube kanálu jako podcast. Seznam epizod, u každé VIDEO / AUDIO.
 * Streaming přes backend, nic se nestahuje.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YoutubeChannelScreen(
    channel: String,
    channelTitle: String,
    onBack: () -> Unit,
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit,
    onOpenAudioPlayer: () -> Unit,
    // NAVIGATE (SHW-73): klíč epizody (`yt:…`) k zvýraznění + scrollu (z Timeline řádku / cover prokliku).
    highlightEpisodeKey: String? = null,
    // SLOVO-KIDS-EPISODE (2026-08-15) — dětský profil: vždy jen audio, video volby úplně skryté.
    audioOnly: Boolean = false,
    // SLOVO-KIDS-EPISODE — non-null = otevřeno JEN na jednu AUTO-detekovanou sérii (dětská cesta).
    seriesFilter: String? = null,
    // User 2026-10-12 — dítě offline vidí jen stažené díly.
    onlyDownloaded: Boolean = false,
    // WATCHDOG — admin (Dospělý) dlouhým stiskem na kartě série „Zobrazit/Skrýt dětem".
    isAdmin: Boolean = false,
    kidsVisibleSeriesKeys: Set<String> = emptySet(),
    onSetSeriesVisibleForKids: (key: String, visible: Boolean) -> Unit = { _, _ -> },
    /** Otevřít jinou nahrávku téže audioknihy (ref, název); null = sekce „Jiné nahrávky“ se neukáže. */
    onOpenAlbum: ((ref: String, title: String) -> Unit)? = null,
    /** Související z katalogu Procházet (police pod díly). */
    footer: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    /** FOLIANT F4: dílo z detailu knihy → celý pořad = jedna kniha s kapitolami; [autoPlay] = rovnou pustit. */
    asBook: Boolean = false,
    autoPlay: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: YoutubeChannelViewModel = hiltViewModel(),
    bookViewModel: SeriesBookViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val layout by bookViewModel.layout.collectAsStateWithLifecycle()
    val offlineStates by viewModel.offlineStates.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val resumeMarks by viewModel.resumeMarks.collectAsStateWithLifecycle()
    // BUG (2026-09-04): video watch pozice — parita s RssPodcastScreen (jiný store, žádné isFinished).
    val videoResumeMarks by viewModel.videoResumeMarks.collectAsStateWithLifecycle()
    val castMessage by viewModel.castMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var actionEpisode by remember { mutableStateOf<YtEpisode?>(null) }
    // FOCUS (2026-09-03, user „hlavně bych měl hledat na jedním zdrojem, ne plošně") — nahrazuje
    // starý pevný textový filtr (ChannelFilterField): lupa v TopAppBar otevře fulltext hledání SCOPED
    // jen na tenhle kanál (celá historie živě přes YouTube-side search, ne jen načtené epizody).
    var showSearch by remember { mutableStateOf(false) }

    LaunchedEffect(channel) { viewModel.load(channel) }

    // SLOVO-KIDS-EPISODE / WATCHDOG — série stejným vzorem jako RssPodcastScreen.
    val sourceKey = "youtube:$channel"
    // Slovo 2026-10-13 — ruční knihy (pravidla) mají přednost před automatickou sérií z názvu.
    val seriesRules by bookViewModel.seriesRules.collectAsStateWithLifecycle()
    val approvedRules by bookViewModel.approvedRules.collectAsStateWithLifecycle()
    val seriesTitleOf: (String) -> String? = remember(seriesRules, approvedRules) {
        { t -> bookViewModel.ruleTitle(sourceKey, t) ?: PodcastEpisodeSeriesGrouping.detectSeriesTitle(t) ?: bookViewModel.approvedTitle(sourceKey, t) }
    }
    val ruleDraft = remember { mutableStateOf<SeriesRuleDraft?>(null) }
    val openBookSlug = rememberSaveable { mutableStateOf<String?>(null) }
    // Dětská pojistka otevřela první schválenou sérii → díl z přehrávače otevře SVOU schválenou sérii.
    @Suppress("NAME_SHADOWING")
    val seriesFilter = remember(seriesFilter, highlightEpisodeKey, state.episodes, seriesTitleOf, kidsVisibleSeriesKeys) {
        seriesFilterForHighlight(seriesFilter, highlightEpisodeKey, state.episodes, viewModel::episodeKey, { seriesTitleOf(it.title) }, sourceKey, kidsVisibleSeriesKeys)
    }
    // DP1 + FL1: lišta filtrů dílů (Nepřehrané, V telefonu, řazení, hledání v dílech).
    val showBar = rememberShowFilter()
    val filteredEpisodes = remember(state.episodes, seriesFilter, onlyDownloaded, offlineStates, seriesTitleOf, showBar.snapshot, resumeMarks, videoResumeMarks) {
        val inSeries = if (seriesFilter == null) state.episodes
        else state.episodes.filter {
            seriesTitleOf(it.title)?.let { t -> PodcastEpisodeSeriesGrouping.seriesSlug(t) } == seriesFilter
        }
        val isOffline = { e: YtEpisode -> offlineStates[viewModel.episodeKey(e)]?.status == OfflineStatus.DOWNLOADED }
        (if (!onlyDownloaded) inSeries else inSeries.filter(isOffline)).filterShow(
            showBar,
            isFinished = { e -> viewModel.episodeKey(e).let { k -> resumeMarks[k]?.isFinished == true || videoResumeMarks[k]?.isNearEnd() == true } },
            isOffline = isOffline,
            text = { e -> e.title + " " + e.description.orEmpty() },
        )
    }
    // Prohlídka P1: kniha ze série bere díly BEZ filtru dílů (Nepřehrané, hledaný text, řazení — jeden stav pro
    // všechny pořady a v knize lišta není vidět); dřív „Pustit“ otevřelo knihu jen z části kapitol, nebo obráceně.
    val bookEpisodes = remember(state.episodes, seriesFilter, onlyDownloaded, offlineStates, seriesTitleOf) {
        val inSeries = if (seriesFilter == null) state.episodes
        else state.episodes.filter { seriesTitleOf(it.title)?.let { t -> PodcastEpisodeSeriesGrouping.seriesSlug(t) } == seriesFilter }
        if (!onlyDownloaded) inSeries else inSeries.filter { e: YtEpisode -> offlineStates[viewModel.episodeKey(e)]?.status == OfflineStatus.DOWNLOADED }
    }
    val bookShelfItems = remember(bookEpisodes, seriesFilter, seriesTitleOf) {
        if (seriesFilter != null) null
        else PodcastEpisodeSeriesGrouping.group(bookEpisodes, titleOf = { it.title }, seriesTitleOf = { seriesTitleOf(it.title) })
    }
    val shelfItems = remember(filteredEpisodes, seriesFilter, seriesTitleOf) {
        if (seriesFilter != null) null
        else PodcastEpisodeSeriesGrouping.group(filteredEpisodes, titleOf = { it.title }, seriesTitleOf = { seriesTitleOf(it.title) })
    }
    // BUG (2026-09-04, user screenshot): rozposlouchané/rozkoukané epizody nahoru. Klíč jen na
    // MNOŽINU rozečtených id (ne na `resumeMarks` samotné) — nepřeuspořádá se s každým tikem pozice
    // právě hrané epizody, jen když se do/ze skupiny rozečtených něco přidá/ubere.
    val inProgressIds = resumeMarks.filterValues { !it.isFinished }.keys + videoResumeMarks.filterValues { !it.isNearEnd() }.keys
    val orderedEpisodes = remember(filteredEpisodes, inProgressIds) {
        PodcastEpisodeSeriesGrouping.pinInProgressFlat(filteredEpisodes) { viewModel.episodeKey(it) in inProgressIds }
    }
    val orderedShelfItems = remember(shelfItems, inProgressIds) {
        shelfItems?.let { PodcastEpisodeSeriesGrouping.pinInProgress(it) { ep -> viewModel.episodeKey(ep) in inProgressIds } }
    }
    var expandedSeries by remember { mutableStateOf(setOf<String>()) }
    var seriesForAction by remember {
        mutableStateOf<PodcastEpisodeSeriesGrouping.EpisodeShelfItem.SeriesGroup<YtEpisode>?>(null)
    }
    var seriesOnly by remember { mutableStateOf(false) }
    val seriesOnlyGroups = remember(shelfItems) {
        shelfItems?.filterIsInstance<PodcastEpisodeSeriesGrouping.EpisodeShelfItem.SeriesGroup<YtEpisode>>()
            ?.sortedByDescending { g -> PodcastEpisodeSeriesGrouping.latestDateMs(g.members) { it.uploadDate } ?: 0L }
    }

    // NAVIGATE (SHW-73): jakmile se epizody načtou, jednorázově odscrolluj na zvýrazněnou epizodu.
    val listState = rememberLazyListState()
    var scrolledToHighlight by remember { mutableStateOf(false) }
    LaunchedEffect(highlightEpisodeKey, filteredEpisodes) {
        if (!scrolledToHighlight && highlightEpisodeKey != null && filteredEpisodes.isNotEmpty()) {
            // Index v kresleném seznamu (rozposlouchané nahoře, série), ne ve filteredEpisodes (test F8 P1).
            val idx = renderedIndexOf(orderedEpisodes, orderedShelfItems, expandedSeries) { viewModel.episodeKey(it) == highlightEpisodeKey }
            if (idx >= 0) {
                listState.scrollToItem(idx)
                scrolledToHighlight = true
            }
        }
    }

    // L4 (LEVER): výsledek castu na TV → jednorázový Toast.
    LaunchedEffect(castMessage) {
        castMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.consumeCastMessage()
        }
    }

    // Slovo 2026-10-13 — série jako kniha (kapitoly = díly), viz [SeriesBookGate].
    fun chapterOf(ep: YtEpisode) = SeriesBookChapter(
        key = viewModel.episodeKey(ep), title = ep.title, durationSec = ep.duration ?: 0.0, date = ep.uploadDate,
        image = ep.thumbnail, description = ep.description, queued = viewModel.toQueued(ep),
        download = viewModel.offlineRequest(ep),
        onVideo = if (audioOnly) null else ({ onPlayVideo(viewModel.videoUrl(ep), ep.title, ep.thumbnail) }),
    )
    SeriesRuleDialog(
        draft = ruleDraft,
        onSave = { original, rule ->
            bookViewModel.saveRule(sourceKey, original, rule)
            openBookSlug.value = PodcastEpisodeSeriesGrouping.seriesSlug(rule.title)
        },
        onDelete = { t -> bookViewModel.removeRule(sourceKey, t); openBookSlug.value = null },
    )
    // Slovo 2026-12-14 (user 12:07–12:08 „proč nejde přehrát vše jako album … seznam jako skladeb, metadata rok,
    // délka, popisek, umělec"): album YouTube Music = kniha se stopami v pořadí alba (Přehrát album, Stáhnout vše).
    state.album?.let { album ->
        if (!showSearch && filteredEpisodes.isNotEmpty()) {
            val tracks = remember(filteredEpisodes) { filteredEpisodes.sortedBy { it.track ?: Int.MAX_VALUE } }
            val chapters = remember(tracks) { tracks.map(::chapterOf) }
            SeriesBookScreen(
                title = album.title ?: state.channelTitle ?: channelTitle,
                author = album.artist?.takeIf { it.isNotBlank() },
                cover = album.cover ?: state.channelThumbnail,
                chapters = chapters,
                onBack = onBack,
                onOpenAudioPlayer = onOpenAudioPlayer,
                highlightKey = highlightEpisodeKey,
                asAlbum = true,
                description = album.description,
                completeness = album.uplnost,
                // Tester F4: Pustit u YouTube verze z detailu knihy — audiokniha z YouTube je album, autoPlay se tu ztrácel.
                autoPlay = autoPlay && state.channel == channel && !state.isLoading,
                // Jiné nahrávky + související (herci, police) — dílo z Procházet je album (user 20:01 „Tři spravedliví…
                // toho dost chybí“: footer se tu dřív zahazoval).
                footer = run {
                    val alts = onOpenAlbum != null && state.alternatives.isNotEmpty()
                    val related = footer
                    val combined: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = if (!alts && related == null) null else ({
                        if (alts) albumAlternatives(state.alternatives, onOpenAlbum!!)
                        if (related != null) item(key = "related_footer") { related() }
                    })
                    combined
                },
                modifier = modifier,
            )
            return
        }
    }

    if (!showSearch && SeriesBookGate(
            layout = layout, shelfItems = bookShelfItems, seriesFiltered = if (seriesFilter != null || asBook) bookEpisodes else null,
            wholeAsBook = asBook, autoPlay = autoPlay && state.channel == channel && !state.isLoading,
            showTitle = state.channelTitle ?: channelTitle, seriesTitleOf = { seriesTitleOf(it.title) },
            keyOf = viewModel::episodeKey,
            chaptersOf = { m -> PodcastEpisodeSeriesGrouping.chapterOrder(m, { it.title }, { it.uploadDate }).map(::chapterOf) },
            openSlug = openBookSlug, highlightKey = highlightEpisodeKey, wideCover = true,
            onBack = onBack, onOpenAudioPlayer = onOpenAudioPlayer, modifier = modifier,
            onEditBook = if (isAdmin) ({ t -> ruleDraft.value = bookRuleDraft(bookViewModel.ruleFor(sourceKey, t), t) }) else null,
            kidsVisible = if (isAdmin) ({ t -> PodcastEpisodeSeriesGrouping.hasSeries(kidsVisibleSeriesKeys, PodcastEpisodeSeriesGrouping.buildSeriesKey(sourceKey, t)) }) else null,
            onToggleKids = { t, v -> onSetSeriesVisibleForKids(PodcastEpisodeSeriesGrouping.buildSeriesKey(sourceKey, t), v) },
        )
    ) return

    if (showSearch) {
        val chTitle = state.channelTitle ?: channelTitle
        PodcastSearchScreen(
            onBack = { showSearch = false },
            scopeSource = PodcastSource(id = sourceKey, type = "youtube", ref = channel, title = chTitle),
            scopeLabel = chTitle,
            audioOnly = audioOnly,
            onPlayVideo = onPlayVideo,
            initialQuery = showBar.query,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.channelTitle ?: channelTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět")
                    }
                },
                actions = {
                    val chTitle = state.channelTitle ?: channelTitle
                    // WATCHDOG — „Jen série" přepínač (jen admin, neserials-filtrovaný pohled).
                    if (seriesFilter == null && !seriesOnlyGroups.isNullOrEmpty()) {
                        IconButton(onClick = { seriesOnly = !seriesOnly }) {
                            Icon(
                                Icons.Rounded.Layers,
                                contentDescription = if (seriesOnly) "Zobrazit vše" else "Jen série",
                                tint = if (seriesOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // Kiosek (dětský telefon): sdílení otevírá jiné appky → skryté.
                    if (rememberShareAllowed()) IconButton(onClick = {
                        ShareLinks.share(context, chTitle, ShareLinks.youtube(channel, chTitle))
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Sdílet kanál")
                    }
                },
            )
        },
    ) { padding ->
        @Composable
        fun EpisodeRowFor(ep: YtEpisode) {
            val key = viewModel.episodeKey(ep)
            val isCurrent = playerState.currentEpisodeId == key && playerState.isActive
            // NAVIGATE: epizoda, ze které se uživatel proklikl (Timeline/cover) — zvýrazni i když nehraje.
            val isHighlighted = highlightEpisodeKey != null && key == highlightEpisodeKey
            // ADAPT (2026-09-04): vyhrává POKROČILEJŠÍ pozice, ne poslední zápis — parita s RssPodcastScreen.
            // Video mark nemá isFinished (store ho při dohrání sám smaže).
            val videoMark = videoResumeMarks[key]
            val mark = resumeMarks[key]
            val choice = choosePlaybackResume(mark?.posMs, mark?.durMs, mark?.isFinished == true, videoMark?.posMs, videoMark?.durMs, mark?.updatedAt ?: 0L, videoMark?.updatedAt ?: 0L)
            val markPos = choice?.posMs
            val markDur = choice?.durMs
            val isFinished = choice?.isFinished == true
            val progress: Float? = when {
                isCurrent && playerState.durationMs > 0 ->
                    (playerState.positionMs.toFloat() / playerState.durationMs).coerceIn(0f, 1f)
                markPos != null && markDur != null && markDur > 0 -> (markPos.toFloat() / markDur).coerceIn(0f, 1f)
                else -> null
            }
            val canResume = !isCurrent && markPos != null && !isFinished
            val remainingLabel = if (canResume && markDur != null && markDur > 0)
                "zbývá ${ytFormatDuration((markDur - markPos!!).coerceAtLeast(0L) / 1000.0)}" else null
            YoutubeEpisodeRow(
                title = ep.title,
                thumbnail = ep.thumbnail,
                durationSec = ep.duration,
                uploadDate = ep.uploadDate,
                description = ep.description,
                downloaded = offlineStates[key]?.status == OfflineStatus.DOWNLOADED,
                isCurrent = isCurrent,
                isPlaying = isCurrent && playerState.isPlaying,
                progress = progress,
                canResume = canResume,
                remainingLabel = remainingLabel,
                highlighted = isHighlighted,
                showVideo = !audioOnly,
                isFinished = isFinished,
                onVideo = { onPlayVideo(viewModel.videoUrl(ep), ep.title, ep.thumbnail) },
                onAudio = {
                    // L2b: ťuk vždy ROVNOU spustí přehrávání (current=resume bez reloadu, jinak nová epizoda).
                    if (isCurrent) viewModel.resumeCurrent() else viewModel.playAudio(ep)
                    onOpenAudioPlayer()
                },
                onMore = { actionEpisode = ep },
                onEndListening = { viewModel.resetPosition(ep) },
            )
        }

        @Composable
        fun SeriesRowFor(group: PodcastEpisodeSeriesGrouping.EpisodeShelfItem.SeriesGroup<YtEpisode>) {
            val latestMs = PodcastEpisodeSeriesGrouping.latestDateMs(group.members) { it.uploadDate }
            PodcastSeriesRow(
                title = group.title,
                memberCount = group.members.size,
                latestDateLabel = latestMs?.let { PodcastEpisodeSeriesGrouping.formatSeriesDate(it) },
                thumbnail = group.members.firstOrNull()?.thumbnail,
                expanded = group.slug in expandedSeries,
                asBook = layout.seriesAsBook,
                onClick = {
                    if (layout.seriesAsBook) openBookSlug.value = group.slug
                    else expandedSeries = if (group.slug in expandedSeries) expandedSeries - group.slug else expandedSeries + group.slug
                },
                onLongClick = if (isAdmin) ({ seriesForAction = group }) else null,
            )
        }

        when {
            state.isLoading && state.episodes.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

            state.error != null && state.episodes.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(state.error!!, color = MaterialTheme.colorScheme.error)
                }

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 96.dp,
                    start = 12.dp, end = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // AMPHORA F8 (DS2): obal jako hrdina nad díly.
                item(key = "source_hero") {
                    ShowHeader(
                        cover = state.channelThumbnail ?: state.episodes.firstOrNull()?.thumbnail,
                        title = state.channelTitle ?: channelTitle, author = null,
                        sources = listOf(sourceLabel("youtube")),
                        meta = episodeCountLabel(if (seriesFilter != null) bookEpisodes.size else state.episodes.size), description = null,
                        wide = state.channelThumbnail == null,
                        follow = if (seriesFilter == null) ShowSourceRef("youtube", channel) else null,
                    )
                }
                item(key = "show_filter") { ShowFilterBar(showBar, count = filteredEpisodes.size) }
                // Tester 2.0.2: filtr bez výsledku = hláška; lupa je jen v liště, hledání v celém archivu odsud.
                if (filteredEpisodes.isEmpty() && state.episodes.isNotEmpty()) item(key = "show_filter_empty") {
                    ShowFilterEmpty(onSearchArchive = if (seriesFilter == null && showBar.query.isNotBlank()) ({ showSearch = true }) else null)
                } else if (seriesFilter == null && showBar.query.isNotBlank()) item(key = "show_archive_search") {
                    ShowArchiveSearchLink { showSearch = true }
                }
                if (shelfItems == null) {
                    items(orderedEpisodes, key = { it.id }) { ep -> EpisodeRowFor(ep) }
                } else if (seriesOnly) {
                    seriesOnlyGroups.orEmpty().forEach { group ->
                        item(key = "series_${group.slug}") { SeriesRowFor(group) }
                        if (group.slug in expandedSeries) {
                            items(group.members, key = { it.id }) { ep -> EpisodeRowFor(ep) }
                        }
                    }
                } else {
                    orderedShelfItems.orEmpty().forEach { shelfItem ->
                        when (shelfItem) {
                            is PodcastEpisodeSeriesGrouping.EpisodeShelfItem.Standalone ->
                                item(key = shelfItem.item.id) { EpisodeRowFor(shelfItem.item) }

                            is PodcastEpisodeSeriesGrouping.EpisodeShelfItem.SeriesGroup -> {
                                item(key = "series_${shelfItem.slug}") { SeriesRowFor(shelfItem) }
                                if (shelfItem.slug in expandedSeries) {
                                    items(shelfItem.members, key = { it.id }) { ep -> EpisodeRowFor(ep) }
                                }
                            }
                        }
                    }
                }
                // Související z katalogu Procházet (dílo `ytkniha:`): herci, „Hraje …“, autor, kategorie.
                footer?.let { f -> item(key = "related_footer") { f() } }
            }
        }
    }

    // WATCHDOG — admin dlouhý stisk na kartě AUTO-detekované série → Zobrazit/Skrýt dětem.
    seriesForAction?.let { group ->
        val seriesKey = PodcastEpisodeSeriesGrouping.buildSeriesKey(sourceKey, group.title)
        val visibleToKids = PodcastEpisodeSeriesGrouping.hasSeries(kidsVisibleSeriesKeys, seriesKey)
        ListenEpisodeActionSheet(
            title = group.title,
            actions = listOf(
                ListenEpisodeAction(
                    if (visibleToKids) Icons.Rounded.ChildCare else Icons.Rounded.Visibility,
                    if (visibleToKids) "Skrýt dětem" else "Zobrazit dětem",
                ) { onSetSeriesVisibleForKids(seriesKey, !visibleToKids) },
            ),
            onDismiss = { seriesForAction = null },
        )
    }

    // LEVER (SHW-61) L2: sjednocené akční menu epizody (Do fronty / Sdílet) jako u ABS/RSS.
    actionEpisode?.let { ep ->
        val kiosk = !rememberShareAllowed() // kiosk nebo dítě = bez systémového sdílení
        ListenEpisodeActionSheet(
            title = ep.title,
            // WEFT (SHW-75/W1): jednotné menu jako NaVýbornou/RSS — Přehrát · Video · Na TV · fronta×2 · …
            // SLOVO-KIDS-EPISODE: dětský profil (audioOnly) = video volby se ani nenabídnou.
            actions = listOfNotNull(
                ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát") {
                    viewModel.playAudio(ep); onOpenAudioPlayer()
                },
                ListenEpisodeAction(Icons.Rounded.Speaker, "Na repro (receiver)") {
                    viewModel.castAudioToSpeaker(ep)
                },
                if (!audioOnly) {
                    ListenEpisodeAction(Icons.Rounded.OndemandVideo, "Přehrát video") {
                        onPlayVideo(viewModel.videoUrl(ep), ep.title, ep.thumbnail)
                    }
                } else null,
                // L4 (LEVER): VIDEO verze epizody na TV/box (jako film). U YouTube vždy dostupné (video).
                if (!audioOnly) {
                    ListenEpisodeAction(Icons.Rounded.Tv, "Přehrát na TV (video)") {
                        viewModel.castVideoToTv(ep)
                    }
                } else null,
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "Přidat do fronty (další)") {
                    viewModel.enqueue(ep, atFront = true)
                },
                ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Přidat do fronty (na konec)") {
                    viewModel.enqueue(ep, atFront = false)
                },
                if (isAdmin) {
                    ListenEpisodeAction(Icons.AutoMirrored.Rounded.MenuBook, "Udělat knihu z dílů…") {
                        ruleDraft.value = SeriesRuleDraft.fromEpisode(ep.title)
                    }
                } else null,
                // Kiosek (dětský telefon): sdílení otevírá jiné appky → skryté.
                if (!kiosk) ListenEpisodeAction(Icons.Rounded.Share, "Sdílet epizodu") {
                    val chTitle = state.channelTitle ?: channelTitle
                    ShareLinks.share(context, ep.title, ShareLinks.youtube(channel, chTitle, v = ep.id))
                } else null,
                offlineDownloadAction(
                    status = offlineStates[viewModel.episodeKey(ep)]?.status ?: OfflineStatus.NONE,
                    progress = offlineStates[viewModel.episodeKey(ep)]?.progress ?: 0f,
                    onDownload = { viewModel.download(ep) },
                    onDelete = { viewModel.deleteOffline(ep) },
                ),
                // User (2026-08-15 16:49) — „Reset poslechu" jen u rozposlouchané epizody.
                if (resumeMarks[viewModel.episodeKey(ep)] != null) {
                    ListenEpisodeAction(
                        Icons.Rounded.Close, "Ukončit poslech",
                        confirmMessage = "Smaže se uložená pozice poslechu a epizoda zmizí z Domů z „Pokračovat“.",
                    ) { viewModel.resetPosition(ep) }
                } else null,
                // User (2026-08-16 12:51, „chci volbu, která označí jako poslechnuto") — parita s audioknihami.
                if (resumeMarks[viewModel.episodeKey(ep)]?.isFinished != true) {
                    ListenEpisodeAction(
                        Icons.Rounded.CheckCircle, "Označit jako poslechnuté",
                        confirmMessage = "Epizoda se označí jako poslechnutá a zmizí z Domů z „Pokračovat“.",
                    ) { viewModel.markFinished(ep) }
                } else null,
            ),
            onDismiss = { actionEpisode = null },
        )
    }
}
