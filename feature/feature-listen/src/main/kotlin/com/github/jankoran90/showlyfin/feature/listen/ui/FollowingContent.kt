package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.feature.listen.ListenMode
import com.github.jankoran90.showlyfin.feature.listen.ListenUiState
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel
import kotlinx.coroutines.launch

// Vyčleněno z ListenScreen (2026-10-13, anti-monolit): strana Sledované.

/**
 * AGORA-TABS: Sledované = grid vlastních zdrojů + ABS podcastů. User (2026-08-16 18:23, „Poslech
 * čisté jako Domů") — samostatná swipe strana bez filtru typu zdroje (ten dřív žil ve sdíleném
 * filtr sheetu s Timeline/Objev — na téhle čisté stránce se neukazuje; `sourceType` volající strana
 * nechá na "all").
 */
@Composable
fun FollowingContent(
    state: ListenUiState,
    viewModel: ListenViewModel,
    onOpenPodcast: (String) -> Unit,
    onOpenSource: (com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource) -> Unit,
    onOpenMerged: (groupId: String, title: String) -> Unit,
    downloadCount: Int,
    sourceType: String,
    /** User 2026-11-23: „proč pořady nemají lištu filtrů a řazení nebo tlačítka pohledu jako knihy“ — Domů › Pořady. */
    withToolbar: Boolean = false,
    /** F6 / PO1: blok nad sledovanými (Nové za týden), roluje s mřížkou; s ním i nadpis „Sledované“. */
    /** Dostane aktivní typ zdroje z filtru (tester 2.0.5: filtr ČT/YouTube měnil jen mřížku). */
    topContent: (@Composable (sourceType: String) -> Unit)? = null,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var showFilter by remember { mutableStateOf(LibraryPrefs.showFilter(ctx)) }
    var showSort by remember { mutableStateOf(LibraryPrefs.showSort(ctx)) }
    var listMode by remember { mutableStateOf(LibraryPrefs.showListMode(ctx)) }
    var rowSize by remember { mutableStateOf(LibraryPrefs.showRowSize(ctx)) }
    val effType = if (withToolbar) showFilter.type else sourceType
    // Nejnovější díl pořadu = z časové osy (Nové díly), klíč `type:ref`; pořad mimo osu = 0 (řadí se nakonec).
    val newestByKey: Map<String, Long> = if (withToolbar && showSort == ShowSort.NEWEST) {
        val timelineVm: com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel = hiltViewModel()
        val tl by timelineVm.state.collectAsStateWithLifecycle()
        remember(tl.buckets) {
            val m = HashMap<String, Long>()
            tl.buckets.forEach { b -> b.items.forEach { i ->
                val k = "${i.sourceType}:${i.sourceRef}"
                if (i.timestampMs > (m[k] ?: 0L)) m[k] = i.timestampMs
            } }
            m
        }
    } else emptyMap()

    // WEFT (SHW-75/W5): per-profil skrytí pořadů ve Sledovaných + akční sheet při dlouhém stisku karty.
    val cfg by viewModel.profileConfig.collectAsStateWithLifecycle()
    val hiddenFollowing = cfg.hiddenFollowingSourceKeys
    var actionCard by remember { mutableStateOf<LibraryCard?>(null) }
    // User (2026-08-15) — dlouhý stisk na ABS podcast (jen Dospělý) → "Zobrazit/Skrýt dětem".
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    // PROFIL (2026-08-16, „zdroje per profil + sdílení") — vidím jen svoje vlastní zdroje + co mi kdo
    // sdílel. Legacy zdroje (addedBy == null, vznikly PŘED touhle featurou) zůstávají viditelné všem.
    val myUuid = activeProfile?.profileUuid
    val visibleSources = remember(state.customSources, myUuid, cfg.sharedSourceKeys) {
        // Dětský profil sem nechodí (má KidsListenContent) → isKids = false.
        state.customSources.filter { it.isVisibleTo(myUuid, isKids = false, cfg.sharedSourceKeys, emptySet()) }
    }
    // Filtr typu zdroje (z filtru): all|rss|youtube — aplikuje se na vlastní zdroje. ABS podcasty
    // ukazujeme jen u „Vše" nebo „Podcasty" (jsou to RSS-like pořady, ne YouTube).
    val sources = visibleSources.filter { effType == "all" || it.type == effType }
    val showAbs = effType == "all" || effType == "rss"

    // TWINE (SHW-74 / plán F7): slinkované zdroje (audio+video = týž pořad) → 1 sloučená karta.
    val links by viewModel.sourceLinks.collectAsStateWithLifecycle()
    var linkFor by remember { mutableStateOf<com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource?>(null) }
    // SLOVO-KIDS-EPISODE — dlouhý stisk i na vlastních zdrojích (Plain/Merged) → "Zobrazit/Skrýt dětem".
    val kidsVisibleSources by viewModel.kidsVisibleSourceKeys.collectAsStateWithLifecycle()
    val byKey = remember(visibleSources) { visibleSources.associateBy { viewModel.sourceKey(it) } }
    val linkedKeys = remember(links) { links.flatMap { it.members }.toSet() }
    // Samostatné karty = filtrované zdroje, které nejsou v žádné skupině.
    val plainSources = sources.filter { viewModel.sourceKey(it) !in linkedKeys }

    // WEFT (SHW-75/W3+W5): sloučené + samostatné + ABS karty do JEDNOHO abecedně řazeného gridu
    // (dřív sloučené vždy první → nepůsobilo „podle abecedy"), odfiltrované o per-profil skryté
    // ve Sledovaných (W5). Sloučená karta zmizí, až když jsou skryté VŠECHNY její verze.
    val libraryCards = remember(links, byKey, plainSources, state.podcasts, showAbs, effType, hiddenFollowing, showSort, newestByKey) {
        buildList<LibraryCard> {
            links.forEach { g ->
                val members = g.members.mapNotNull { byKey[it] }
                if (members.isEmpty()) return@forEach
                if (effType != "all" && members.none { it.type == effType }) return@forEach
                add(LibraryCard.Merged(g.id, g.title ?: members.first().title, g.thumbnail ?: members.firstNotNullOfOrNull { it.thumbnail }, g.members))
            }
            plainSources.forEach { add(LibraryCard.Plain(it, viewModel.sourceKey(it))) }
            if (showAbs) state.podcasts.forEach { add(LibraryCard.Abs(it)) }
        }
            .filter { card -> card.hideKeys.any { it !in hiddenFollowing } }
            .let { cards ->
                val collator = java.text.Collator.getInstance(java.util.Locale("cs"))
                val byTitle = compareBy<LibraryCard, String>(collator) { it.sortTitle }
                when (if (withToolbar) showSort else ShowSort.TITLE) {
                    ShowSort.TITLE -> cards.sortedWith(byTitle)
                    ShowSort.NEWEST -> cards.sortedWith(
                        compareByDescending<LibraryCard> { c -> c.hideKeys.maxOfOrNull { newestByKey[it] ?: 0L } ?: 0L }.then(byTitle),
                    )
                    ShowSort.ADDED -> cards.sortedWith(
                        compareByDescending<LibraryCard> { c -> c.addedAt(byKey) }.then(byTitle),
                    )
                }
            }
            // Zdvojený klíč karty (zdroj bez id, stejná skupina dvakrát) by shodil LazyColumn (pád 16. 12.).
            .distinctBy { it.itemKey }
    }
    val hasContent = libraryCards.isNotEmpty()

    Column(Modifier.fillMaxSize()) {
        when {
            state.isLoading && !hasContent ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

            state.isOffline && !hasContent ->
                CenteredMessage(
                    if (downloadCount > 0) {
                        "Offline — online seznam podcastů není dostupný.\nStažené epizody najdeš nahoře."
                    } else {
                        "Jsi offline a nemáš žádné stažené epizody."
                    },
                )

            state.error != null && !hasContent -> CenteredMessage(state.error)

            else -> {
                if (withToolbar) {
                    LibraryToolbar(
                        filterOptions = ShowFilter.entries.map { it.name to it.label },
                        selectedFilter = showFilter.name,
                        onFilter = { n -> ShowFilter.entries.firstOrNull { it.name == n }?.let { showFilter = it; LibraryPrefs.setShowFilter(ctx, it) } },
                        sortOptions = ShowSort.entries.map { it.name to it.label },
                        selectedSort = showSort.name,
                        onSort = { n -> ShowSort.entries.firstOrNull { it.name == n }?.let { showSort = it; LibraryPrefs.setShowSort(ctx, it) } },
                        listMode = listMode,
                        rowSize = rowSize,
                        onView = { list, size ->
                            listMode = list; rowSize = size
                            LibraryPrefs.setShowListMode(ctx, list); LibraryPrefs.setShowRowSize(ctx, size)
                        },
                    )
                }
                if (showAbs && state.podcastLibraries.size > 1) {
                    LibraryChips(
                        libraries = state.podcastLibraries.map { it.id to it.name },
                        selectedId = state.selectedPodcastLibraryId,
                        onSelect = viewModel::selectPodcastLibrary,
                    )
                }
                if (!hasContent && !state.isLoading) {
                    CenteredMessage(
                        if (withToolbar && showFilter != ShowFilter.ALL) "Žádný pořad neodpovídá filtru „${showFilter.label}“."
                        else "Zatím nesleduješ žádné podcasty.\nPřidej zdroje v záložce Objev.",
                    )
                } else if (withToolbar && listMode) {
                    ShowShelfList(
                        cards = libraryCards,
                        rowSize = rowSize,
                        newestByKey = newestByKey,
                        onClick = { card ->
                            when (card) {
                                is LibraryCard.Merged -> onOpenMerged(card.groupId, card.title)
                                is LibraryCard.Plain -> onOpenSource(card.source)
                                is LibraryCard.Abs -> onOpenPodcast(card.podcast.id)
                            }
                        },
                        onActions = { actionCard = it },
                        // Tester 2.0.2: v seznamu stejný levý okraj novinek a nadpisu jako v mřížce (její contentPadding).
                        header = topContent?.let { top -> { FollowingHeader({ top(effType) }, libraryCards.size, Modifier.padding(horizontal = GRID_PADDING)) } },
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 150.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(GRID_PADDING),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (topContent != null) item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                            FollowingHeader({ topContent(effType) }, libraryCards.size)
                        }
                        // WEFT (SHW-75/W3): jeden abecedně řazený grid (sloučené + samostatné + ABS).
                        items(libraryCards, key = { it.itemKey }) { card ->
                            when (card) {
                                is LibraryCard.Merged ->
                                    MergedSourceCard(
                                        title = card.title,
                                        thumbnail = card.thumbnail,
                                        onClick = { onOpenMerged(card.groupId, card.title) },
                                        onLongClick = { actionCard = card },
                                    )
                                is LibraryCard.Plain ->
                                    SourceCard(
                                        source = card.source,
                                        onClick = { onOpenSource(card.source) },
                                        onLongClick = { actionCard = card },
                                    )
                                is LibraryCard.Abs ->
                                    PodcastCard(
                                        podcast = card.podcast,
                                        onClick = { onOpenPodcast(card.podcast.id) },
                                        onLongClick = { actionCard = card },
                                    )
                            }
                        }
                    }
                }
            }
        }
    }

    // WEFT (SHW-75/W5): dlouhý stisk karty → akce (Propojit / Skrýt ve Sledovaných / Skrýt na časové ose).
    // User (2026-08-15): u ABS podcastu navíc (jen Dospělý) "Zobrazit/Skrýt dětem" — zkratka k témuž
    // hiddenPodcastIds, co jinak nastavuje sekce Profil → Podcasty pro Děti (rychlejší z gridu).
    // PROFIL (2026-08-16) — ostatní dospělí profilové → "Sdílet s…" akce, jedna na profil.
    val otherAdultProfiles by viewModel.otherAdultProfiles.collectAsStateWithLifecycle()
    actionCard?.let { card ->
        val absPodcastId = (card as? LibraryCard.Abs)?.podcast?.id
        val shareActions = if (card is LibraryCard.Plain || card is LibraryCard.Merged) {
            otherAdultProfiles.map { target ->
                val shared = viewModel.isSourceSharedWith(card.hideKeys, target)
                ListenEpisodeAction(
                    if (shared) Icons.Rounded.Visibility else Icons.Rounded.Share,
                    if (shared) "Přestat sdílet s ${target.name}" else "Sdílet s ${target.name}",
                ) { viewModel.setSourceSharedWith(card.hideKeys, target.id, !shared) }
            }
        } else emptyList()
        // User 2026-10-13 („ať je to stejné nehledě na typ zdroje, i ovládání") — stejné volby stažení jako u dětí.
        val shelfActions: com.github.jankoran90.showlyfin.feature.listen.KidsShelfActionsViewModel = hiltViewModel()
        val downloadTarget = when (card) {
            is LibraryCard.Plain -> SourceDownloadTarget(card.source, setOf(card.key), null, card.source.title)
            is LibraryCard.Merged -> SourceDownloadTarget(
                card.members.mapNotNull { k -> state.customSources.firstOrNull { it.key == k } }.sortedBy { it.type == "youtube" }.firstOrNull(),
                card.members.toSet(), null, card.title,
            )
            is LibraryCard.Abs -> null
        }
        val (downloadInfo, downloadActions) = downloadTarget
            ?.let { sourceDownloadActions(it, state.isOffline, shelfActions) } ?: ((null as String?) to emptyList<ListenEpisodeAction>())
        ListenEpisodeActionSheet(
            title = card.sortTitle,
            infoLine = if (card is LibraryCard.Plain || card is LibraryCard.Merged) {
                val owner = card.hideKeys.firstNotNullOfOrNull { viewModel.ownerOfSourceKey(it) }
                listOfNotNull(
                    viewModel.ownershipInfoLine(owner, otherAdultProfiles.filter { viewModel.isSourceSharedWith(card.hideKeys, it) }),
                    downloadInfo,
                ).joinToString(" · ")
            } else null,
            actions = downloadActions + listOfNotNull(
                (card as? LibraryCard.Plain)?.let { c ->
                    ListenEpisodeAction(Icons.Rounded.Link, "Propojit s jinou verzí (audio + video)") {
                        linkFor = c.source
                    }
                },
                if (absPodcastId != null && activeProfile?.isAdmin == true) {
                    val visibleToKids = "abs:$absPodcastId" in kidsVisibleSources
                    ListenEpisodeAction(
                        if (visibleToKids) Icons.Rounded.ChildCare else Icons.Rounded.Visibility,
                        if (visibleToKids) "Skrýt dětem" else "Zobrazit dětem",
                    ) { viewModel.setPodcastVisibleForKids(absPodcastId, !visibleToKids) }
                } else null,
                // SLOVO-KIDS-EPISODE — totéž pro vlastní zdroje (Plain/Merged), whitelist místo blacklistu.
                if ((card is LibraryCard.Plain || card is LibraryCard.Merged) && activeProfile?.isAdmin == true) {
                    // Prohlídka P2: schválená série / díl zdroje = dítě něco vidí → nabídka „Skrýt dětem“ (skryje vše).
                    val visibleToKids = card.hideKeys.any { k -> kidsVisibleSources.any { it == k || it.startsWith("$k#") } }
                    ListenEpisodeAction(
                        if (visibleToKids) Icons.Rounded.ChildCare else Icons.Rounded.Visibility,
                        if (visibleToKids) "Skrýt dětem" else "Zobrazit dětem",
                    ) { viewModel.setSourceVisibleForKids(card.hideKeys, !visibleToKids) }
                } else null,
            ) + shareActions + listOfNotNull(
                ListenEpisodeAction(Icons.Rounded.VisibilityOff, "Skrýt ve Sledovaných") {
                    viewModel.setHidden(card.hideKeys, timeline = false, hidden = true)
                },
                ListenEpisodeAction(Icons.Rounded.VisibilityOff, "Skrýt na časové ose") {
                    viewModel.setHidden(card.hideKeys, timeline = true, hidden = true)
                },
            ),
            onDismiss = { actionCard = null },
        )
    }

    // TWINE: dlouhý stisk karty → vyber druhou verzi pořadu k propojení (auto-návrh nahoře, potvrdí user).
    linkFor?.let { src ->
        SourceLinkSheet(
            source = src,
            candidates = viewModel.linkCandidates(src),
            suggested = viewModel.suggestLinkMatch(src),
            onLink = { target -> viewModel.linkSources(src, target) },
            onDismiss = { linkFor = null },
        )
    }
}

/** F6 / PO1: novinky nahoře a pod nimi nadpis sledovaných pořadů s počtem. */
@Composable
private fun FollowingHeader(top: @Composable () -> Unit, count: Int, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(modifier) {
        top()
        Text(
            "Sledované · $count",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.xs, vertical = com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.s),
        )
    }
}

/** Okraj mřížky sledovaných; v seznamu ho dostane hlavička (novinky + nadpis), aby okraje seděly. */
private val GRID_PADDING = com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.s
