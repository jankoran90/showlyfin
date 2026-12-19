package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectTapGestures
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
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
import com.github.jankoran90.showlyfin.data.uploader.model.CtvEpisode
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.feature.listen.CtvProgramViewModel
import com.github.jankoran90.showlyfin.feature.listen.SeriesBookChapter
import com.github.jankoran90.showlyfin.feature.listen.SeriesBookViewModel
import com.github.jankoran90.showlyfin.feature.listen.player.choosePlaybackResume
import com.github.jankoran90.showlyfin.feature.listen.player.isNearEnd

/**
 * KAVKA (SHW-76): obrazovka ČT pořadu jako podcast. Seznam dílů, u každého VIDEO (DASH) nebo AUDIO
 * (poslech, audio-only DASH). Streaming přes backend (api/ctv), nic se nestahuje. Action menu =
 * Přehrát · Přehrát video · Na TV (video) · fronta×2 (sjednocené jako YouTube/RSS). ČT díl nese zvuk
 * i obraz, takže žádné párování (TWINE). Offline a sdílení = navazující (Known gap).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CtvProgramScreen(
    ctvId: String,
    title: String,
    onBack: () -> Unit,
    // Revize prohlídky (Codex P1): klíč dílu `ctv:<id>` → pozice videa se uloží a průběh dílu sedí.
    onPlayVideo: (url: String, title: String, posterUrl: String?, resumeKey: String?) -> Unit,
    onOpenAudioPlayer: () -> Unit,
    // SLOVO-KIDS-EPISODE (2026-08-15) — dětský profil: vždy jen audio, video volby úplně skryté.
    audioOnly: Boolean = false,
    // SLOVO-KIDS-EPISODE — non-null = otevřeno JEN na jednu AUTO-detekovanou sérii (dětská cesta).
    seriesFilter: String? = null,
    // WATCHDOG — admin (Dospělý) dlouhým stiskem na kartě série „Zobrazit/Skrýt dětem".
    isAdmin: Boolean = false,
    kidsVisibleSeriesKeys: Set<String> = emptySet(),
    onSetSeriesVisibleForKids: (key: String, visible: Boolean) -> Unit = { _, _ -> },
    highlightEpisodeKey: String? = null,
    // Slovo 2026-10-13 — dítě offline vidí jen stažené díly (parita s RSS / YouTube).
    onlyDownloaded: Boolean = false,
    /** FOLIANT F4: dílo z detailu knihy → celý pořad = jedna kniha s kapitolami; [autoPlay] = rovnou pustit. */
    asBook: Boolean = false,
    autoPlay: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: CtvProgramViewModel = hiltViewModel(),
    bookViewModel: SeriesBookViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val layout by bookViewModel.layout.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val resumeMarks by viewModel.resumeMarks.collectAsStateWithLifecycle()
    // BUG (2026-09-04): video watch pozice — parita s RssPodcastScreen/YoutubeChannelScreen.
    val videoResumeMarks by viewModel.videoResumeMarks.collectAsStateWithLifecycle()
    val castMessage by viewModel.castMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var actionEpisode by remember { mutableStateOf<CtvEpisode?>(null) }
    // FOCUS (2026-09-03, user „hlavně bych měl hledat na jedním zdrojem, ne plošně") — lupa v TopAppBar
    // otevře fulltext hledání SCOPED jen na tenhle pořad (parita s YoutubeChannelScreen/RssPodcastScreen).
    var showSearch by remember { mutableStateOf(false) }

    LaunchedEffect(ctvId) { viewModel.load(ctvId) }

    // SLOVO-KIDS-EPISODE / WATCHDOG — série stejným vzorem jako RssPodcastScreen.
    val sourceKey = "ctv:$ctvId"
    val showTitle = state.showTitle ?: title
    // Slovo 2026-10-13: série ČT = řada ze serveru / číslované díly „N/M" / prefix před dvojtečkou.
    val seriesRules by bookViewModel.seriesRules.collectAsStateWithLifecycle()
    val approvedRules by bookViewModel.approvedRules.collectAsStateWithLifecycle()
    val seriesTitleOf: (CtvEpisode) -> String? = remember(state.episodes, showTitle, seriesRules, approvedRules) {
        val auto = PodcastEpisodeSeriesGrouping.ctvSeriesTitleOf(state.episodes, showTitle)
        val combined: (CtvEpisode) -> String? = { ep -> bookViewModel.ruleTitle(sourceKey, ep.title) ?: auto(ep) ?: bookViewModel.approvedTitle(sourceKey, ep.title) }
        combined
    }
    val ruleDraft = remember { mutableStateOf<SeriesRuleDraft?>(null) }
    val openBookSlug = rememberSaveable { mutableStateOf<String?>(null) }
    val offlineStates by bookViewModel.offlineStates.collectAsStateWithLifecycle()
    // Dětská pojistka otevřela první schválenou sérii → díl z přehrávače otevře SVOU schválenou sérii.
    @Suppress("NAME_SHADOWING")
    val seriesFilter = remember(seriesFilter, highlightEpisodeKey, state.episodes, seriesTitleOf, kidsVisibleSeriesKeys) {
        seriesFilterForHighlight(seriesFilter, highlightEpisodeKey, state.episodes, viewModel::episodeKey, seriesTitleOf, sourceKey, kidsVisibleSeriesKeys)
    }
    // DP1 + FL1: lišta filtrů dílů (Nepřehrané, V telefonu, řazení, hledání v dílech).
    val showBar = rememberShowFilter()
    // Tester 2.0.2: ČT neposílá díly striktně od nejnovějšího (řady po sobě, připojené díly z hledání
    // vepředu) → „Nejnovější“ nechal díl z 2020 nad řadami z 2023. Lišta i série čekají vstup od
    // nejnovějšího, tak ho tu podle data seřadíme (stabilně; díl bez data na konec).
    val episodesByDate = remember(state.episodes) {
        state.episodes.sortedByDescending { com.github.jankoran90.showlyfin.feature.listen.parseEpisodeDateMs(it.date) ?: Long.MIN_VALUE }
    }
    val filteredEpisodes = remember(episodesByDate, seriesFilter, seriesTitleOf, onlyDownloaded, offlineStates, showBar.snapshot, resumeMarks, videoResumeMarks) {
        val inSeries = if (seriesFilter == null) episodesByDate
        else episodesByDate.filter {
            seriesTitleOf(it)?.let { t -> PodcastEpisodeSeriesGrouping.seriesSlug(t) } == seriesFilter
        }
        val isOffline = { e: CtvEpisode -> offlineStates[viewModel.episodeKey(e)]?.status == com.github.jankoran90.showlyfin.data.offline.OfflineStatus.DOWNLOADED }
        (if (!onlyDownloaded) inSeries else inSeries.filter(isOffline)).filterShow(
            showBar,
            isFinished = { e -> viewModel.episodeKey(e).let { k -> resumeMarks[k]?.isFinished == true || videoResumeMarks[k]?.isNearEnd() == true } },
            isOffline = isOffline,
            text = { e -> e.title + " " + e.description.orEmpty() },
        )
    }
    // Prohlídka P1: kniha ze série bere díly BEZ filtru dílů (Nepřehrané, hledaný text, řazení — jeden stav pro
    // všechny pořady a v knize lišta není vidět); dřív „Pustit“ otevřelo knihu jen z části kapitol, nebo obráceně.
    val bookEpisodes = remember(episodesByDate, seriesFilter, onlyDownloaded, offlineStates, seriesTitleOf) {
        val inSeries = if (seriesFilter == null) episodesByDate
        else episodesByDate.filter { seriesTitleOf(it)?.let { t -> PodcastEpisodeSeriesGrouping.seriesSlug(t) } == seriesFilter }
        if (!onlyDownloaded) inSeries else inSeries.filter { e: CtvEpisode -> offlineStates[viewModel.episodeKey(e)]?.status == com.github.jankoran90.showlyfin.data.offline.OfflineStatus.DOWNLOADED }
    }
    val bookShelfItems = remember(bookEpisodes, seriesFilter, seriesTitleOf) {
        if (seriesFilter != null) null
        else PodcastEpisodeSeriesGrouping.group(bookEpisodes, titleOf = { it.title }, seriesTitleOf = seriesTitleOf)
    }
    val shelfItems = remember(filteredEpisodes, seriesFilter, seriesTitleOf) {
        if (seriesFilter != null) null
        else PodcastEpisodeSeriesGrouping.group(filteredEpisodes, titleOf = { it.title }, seriesTitleOf = seriesTitleOf)
    }
    // BUG (2026-09-04, user screenshot): rozposlouchané/rozkoukané epizody nahoru, parita s YoutubeChannelScreen.
    val inProgressIds = resumeMarks.filterValues { !it.isFinished }.keys + videoResumeMarks.filterValues { !it.isNearEnd() }.keys
    val orderedEpisodes = remember(filteredEpisodes, inProgressIds) {
        PodcastEpisodeSeriesGrouping.pinInProgressFlat(filteredEpisodes) { viewModel.episodeKey(it) in inProgressIds }
    }
    val orderedShelfItems = remember(shelfItems, inProgressIds) {
        shelfItems?.let { PodcastEpisodeSeriesGrouping.pinInProgress(it) { ep -> viewModel.episodeKey(ep) in inProgressIds } }
    }
    var expandedSeries by remember { mutableStateOf(setOf<String>()) }
    var seriesForAction by remember {
        mutableStateOf<PodcastEpisodeSeriesGrouping.EpisodeShelfItem.SeriesGroup<CtvEpisode>?>(null)
    }
    var seriesOnly by remember { mutableStateOf(false) }
    val seriesOnlyGroups = remember(shelfItems) {
        shelfItems?.filterIsInstance<PodcastEpisodeSeriesGrouping.EpisodeShelfItem.SeriesGroup<CtvEpisode>>()
            ?.sortedByDescending { g -> PodcastEpisodeSeriesGrouping.latestDateMs(g.members) { it.date } ?: 0L }
    }

    // Po načtení dílů jednorázově odscrolluj na zvýrazněný díl (z Timeline / cover prokliku).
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

    LaunchedEffect(castMessage) {
        castMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.consumeCastMessage()
        }
    }

    // Slovo 2026-10-13 — série jako kniha (kapitoly = díly), viz [SeriesBookGate].
    fun chapterOf(ep: CtvEpisode) = SeriesBookChapter(
        key = viewModel.episodeKey(ep), title = ep.title, durationSec = ep.duration ?: 0.0, date = ep.date,
        image = ep.image, description = ep.description, queued = viewModel.toQueued(ep),
        download = viewModel.offlineRequest(ep),
        onVideo = if (audioOnly) null else ({ onPlayVideo(viewModel.videoUrl(ep), ep.title, ep.image, viewModel.episodeKey(ep)) }),
    )
    SeriesRuleDialog(
        draft = ruleDraft,
        onSave = { original, rule ->
            bookViewModel.saveRule(sourceKey, original, rule)
            openBookSlug.value = PodcastEpisodeSeriesGrouping.seriesSlug(rule.title)
        },
        onDelete = { t -> bookViewModel.removeRule(sourceKey, t); openBookSlug.value = null },
    )
    if (!showSearch && SeriesBookGate(
            layout = layout, shelfItems = bookShelfItems, seriesFiltered = if (seriesFilter != null || asBook) bookEpisodes else null,
            wholeAsBook = asBook, autoPlay = autoPlay,
            showTitle = showTitle, seriesTitleOf = seriesTitleOf, keyOf = viewModel::episodeKey,
            chaptersOf = { m -> PodcastEpisodeSeriesGrouping.chapterOrder(m, { it.title }, { it.date }).map(::chapterOf) },
            openSlug = openBookSlug, highlightKey = highlightEpisodeKey, wideCover = true,
            onBack = onBack, onOpenAudioPlayer = onOpenAudioPlayer, modifier = modifier,
            onEditBook = if (isAdmin) ({ t -> ruleDraft.value = bookRuleDraft(bookViewModel.ruleFor(sourceKey, t), t) }) else null,
            kidsVisible = if (isAdmin) ({ t -> PodcastEpisodeSeriesGrouping.hasSeries(kidsVisibleSeriesKeys, PodcastEpisodeSeriesGrouping.buildSeriesKey(sourceKey, t)) }) else null,
            onToggleKids = { t, v -> onSetSeriesVisibleForKids(PodcastEpisodeSeriesGrouping.buildSeriesKey(sourceKey, t), v) },
        )
    ) return

    if (showSearch) {
        val chTitle = state.showTitle ?: title
        PodcastSearchScreen(
            onBack = { showSearch = false },
            scopeSource = PodcastSource(id = sourceKey, type = "ctv", ref = ctvId, title = chTitle),
            scopeLabel = chTitle,
            audioOnly = audioOnly,
            onPlayVideo = { u, t, p -> onPlayVideo(u, t, p, null) },
            initialQuery = showBar.query,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.showTitle ?: title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět")
                    }
                },
                actions = {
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
                },
            )
        },
    ) { padding ->
        @Composable
        fun EpisodeRowFor(ep: CtvEpisode) {
            val key = viewModel.episodeKey(ep)
            val isCurrent = playerState.currentEpisodeId == key && playerState.isActive
            val isHighlighted = highlightEpisodeKey != null && key == highlightEpisodeKey
            // ADAPT (2026-09-04): vyhrává POKROČILEJŠÍ pozice, ne poslední zápis.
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
                "zbývá ${formatDuration((markDur - markPos!!).coerceAtLeast(0L) / 1000.0)}" else null
            ShowEpisodeRow(
                title = ep.title,
                image = ep.image,
                meta = listOfNotNull(formatDate(ep.date), ep.duration?.let { formatDuration(it) }).joinToString(" · "),
                description = ep.description,
                downloaded = offlineStates[key]?.status == com.github.jankoran90.showlyfin.data.offline.OfflineStatus.DOWNLOADED,
                wideImage = true,
                isCurrent = isCurrent,
                isPlaying = isCurrent && playerState.isPlaying,
                progress = progress,
                canResume = canResume,
                remainingLabel = remainingLabel,
                highlighted = isHighlighted,
                hasVideo = !audioOnly,
                isFinished = isFinished,
                onVideo = { onPlayVideo(viewModel.videoUrl(ep), ep.title, ep.image, viewModel.episodeKey(ep)) },
                onAudio = {
                    if (isCurrent) viewModel.resumeCurrent() else viewModel.playAudio(ep)
                    onOpenAudioPlayer()
                },
                onMore = { actionEpisode = ep },
                onEndListening = { viewModel.resetPosition(ep) },
            )
        }

        @Composable
        fun SeriesRowFor(group: PodcastEpisodeSeriesGrouping.EpisodeShelfItem.SeriesGroup<CtvEpisode>) {
            val latestMs = PodcastEpisodeSeriesGrouping.latestDateMs(group.members) { it.date }
            PodcastSeriesRow(
                title = group.title,
                memberCount = group.members.size,
                latestDateLabel = latestMs?.let { PodcastEpisodeSeriesGrouping.formatSeriesDate(it) },
                thumbnail = group.members.firstOrNull()?.image,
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
                        cover = state.episodes.firstNotNullOfOrNull { it.image },
                        title = state.showTitle ?: title, author = "Česká televize",
                        sources = listOf(sourceLabel("ctv")),
                        meta = episodeCountLabel(if (seriesFilter != null) bookEpisodes.size else state.episodes.size), description = null,
                        wide = true,
                        follow = if (seriesFilter == null) ShowSourceRef("ctv", ctvId) else null,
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

    actionEpisode?.let { ep ->
        ListenEpisodeActionSheet(
            title = ep.title,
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
                        onPlayVideo(viewModel.videoUrl(ep), ep.title, ep.image, viewModel.episodeKey(ep))
                    }
                } else null,
                if (!audioOnly) {
                    ListenEpisodeAction(Icons.Rounded.Tv, "Přehrát na TV (video)") {
                        viewModel.castVideoToTv(ep)
                    }
                } else null,
                // Slovo 2026-10-13: ČT díl jde stáhnout (server ho složí do jednoho souboru).
                ListenEpisodeAction(Icons.Rounded.Download, "Stáhnout do telefonu") {
                    bookViewModel.download(chapterOf(ep))
                },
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

private fun formatDuration(sec: Double): String {
    val total = sec.toLong()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** ISO "YYYY-MM-DD..." → "D. M. YYYY" (null/neúplné → null). */
private fun formatDate(d: String?): String? {
    if (d.isNullOrBlank()) return null
    val p = d.take(10).split("-")
    if (p.size != 3) return null
    val day = p[2].toIntOrNull() ?: return null
    val mon = p[1].toIntOrNull() ?: return null
    return "$day. $mon. ${p[0]}"
}
