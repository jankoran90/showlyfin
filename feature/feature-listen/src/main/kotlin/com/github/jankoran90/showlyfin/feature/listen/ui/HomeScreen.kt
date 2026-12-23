package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.github.jankoran90.showlyfin.feature.listen.HomeLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import com.github.jankoran90.showlyfin.feature.listen.HomeGroupViewModel
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.HomeViewModel

/**
 * Domů (user 2026-08-15: „home obrazovka, co se vždy otevře, naposledy přehráno + pokračovat,
 * hezky v mřížce"). Sjednocené rozposlouchané napříč audioknihami i podcastovými epizodami
 * (viz [HomeViewModel]), seřazené podle posledního poslechu. Tap = otevře detail/kontext (stejná
 * konvence jako zbytek appky — nespouští playback rovnou z dlaždice).
 */
@Composable
fun HomeScreen(
    onOpenBook: (String) -> Unit,
    onOpenSourceEpisode: (sourceType: String, ref: String, title: String, episodeKey: String) -> Unit,
    modifier: Modifier = Modifier,
    /** Kniha z police Pokračovat děti → karta v Matyho režimu (Pustit pod jeho účtem, dozor 21:21). */
    onOpenKidBook: (String) -> Unit = onOpenBook,
    // ADAPT (2026-09-04, user „když spustím video a ukončím to, návratem z Domů se na video
    // nenaváže, jakoby náš přehrávač fronty neuměl spouštět video"): dřív „Pokračovat" VŽDY pustilo
    // jen audio frontu, i když video vedlo (delší pozice). Teď [HomeViewModel.videoLaunch] rozhodne
    // podle [HomeViewModel.ContinueItem.Episode.mode] — externí URL (YouTube/ČT) nebo JF video (RSS).
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit = { _, _, _ -> },
    onPlayJfVideo: (jfItemId: String, title: String, resumeKey: String) -> Unit = { _, _, _ -> },
    /** AMPHORA F2 / DO1: řady Nové díly, Další v sérii, Krátké, Nově v knihovně (dítě ne). */
    showRows: Boolean = false,
    onShowAllRow: (HomeRow) -> Unit = {},
    /** P209 / N62: řada Novinky autorů a čtenářů — karta díla / knihy z fóra / člověka. */
    peopleNav: PeopleNewsNav? = null,
    /** Katalog #25 C2: audiokniha z YouTube v Pokračovat → detail knihy; null = jako dřív (dětský profil). */
    onOpenKniha: ((com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed) -> Unit)? = null,
) {
    val vm: HomeViewModel = hiltViewModel()
    val items by vm.items.collectAsStateWithLifecycle()
    val isLoading by vm.isLoading.collectAsStateWithLifecycle()
    val playerState by vm.playerState.collectAsStateWithLifecycle()
    val layout by vm.layout.collectAsStateWithLifecycle()
    // Slovo 2026-10-13 — díl ze série = karta knihy (ruční knihy z pravidel, ČT řady, N/M, prefix).
    val bookVm: com.github.jankoran90.showlyfin.feature.listen.SeriesBookViewModel = hiltViewModel()
    val seriesRules by bookVm.seriesRules.collectAsStateWithLifecycle()
    // Sdílený (activity-scoped) přehrávač — stejný jako MiniPlayer; Play/Pauza z karty bez navigace.
    val playerVm: AudiobookPlayerViewModel = hiltViewModel()
    val otherAdultProfiles by vm.otherAdultProfiles.collectAsStateWithLifecycle()
    val kidsLibraryIds by vm.kidsLibraryIds.collectAsStateWithLifecycle()
    // PROFIL (2026-08-16) — dlouhý stisk epizody na Domů → „Sdílet s…" (celý zdroj epizody, ne jen tuhle).
    var shareEpisode by remember { mutableStateOf<HomeViewModel.ContinueItem.Episode?>(null) }
    var shareBook by remember { mutableStateOf<HomeViewModel.ContinueItem.Book?>(null) }
    // User 2026-11-19: rozposlouchané jednoho pořadu / série knih pod jednou hlavní kartou (Nastavení → Zobrazení Domů).
    val followedSources by vm.followedSourceKeys.collectAsStateWithLifecycle()
    val entries = remember(items, layout.groupContinue, followedSources) { groupHomeItems(items, layout.groupContinue, followedSources) }
    var expandedGroups by rememberSaveable { mutableStateOf(emptySet<String>()) }
    // User 2026-12-18 21:32 („snaží se to zobrazovat přes sebe“): v řadě Pokračovat je rozbalená vždy jen JEDNA
    // skupina (další ťuk ji vymění), stejné tlačítko ji zase sbalí.
    val toggleGroup: (String) -> Unit = { key ->
        expandedGroups = when {
            key in expandedGroups -> expandedGroups - key
            layout.continueRow -> setOf(key)
            else -> expandedGroups + key
        }
    }
    val rows = rememberHomeRowsState(showRows, playerVm, peopleNav)

    Box(modifier.fillMaxSize()) {
        when {
            isLoading && items.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            items.isEmpty() && rows.extra.isEmpty() -> Text(
                "Zatím nic rozposloucháno.\nZačni poslouchat audioknihu nebo epizodu a najdeš ji tady.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            else -> {
              // Jedna karta položky (samostatně i v rozbalené skupině) — tělo v [HomeContinueItemCard].
              val card: @Composable (HomeViewModel.ContinueItem) -> Unit = { item ->
                HomeContinueItemCard(
                    item = item, vm = vm, playerVm = playerVm, bookVm = bookVm, playerState = playerState,
                    layout = layout, seriesRules = seriesRules, otherAdultProfiles = otherAdultProfiles,
                    kidsLibraryIds = kidsLibraryIds, onOpenBook = onOpenBook, onOpenSourceEpisode = onOpenSourceEpisode,
                    followedSources = followedSources, onOpenKniha = onOpenKniha,
                    onPlayVideo = onPlayVideo, onPlayJfVideo = onPlayJfVideo,
                    onShareBook = { shareBook = it }, onShareEpisode = { shareEpisode = it },
                )
              }
              // Rozbalená skupina (pruh v [HomeGroupPanel]) = dlaždice i v seznamu → rozposlouchaná kniha v ní taky.
              val tileLayout = remember(layout) { layout.copy(list = false) }
              val tileCard: @Composable (HomeViewModel.ContinueItem) -> Unit = { item ->
                HomeContinueItemCard(
                    item = item, vm = vm, playerVm = playerVm, bookVm = bookVm, playerState = playerState,
                    layout = tileLayout, seriesRules = seriesRules, otherAdultProfiles = otherAdultProfiles,
                    kidsLibraryIds = kidsLibraryIds, onOpenBook = onOpenBook, onOpenSourceEpisode = onOpenSourceEpisode,
                    followedSources = followedSources, onOpenKniha = onOpenKniha,
                    onPlayVideo = onPlayVideo, onPlayJfVideo = onPlayJfVideo,
                    onShareBook = { shareBook = it }, onShareEpisode = { shareEpisode = it },
                )
              }
              // Rozbalená skupina = pruh přes celou šířku (hlavička + řada dílů).
              val groupPanel: @Composable (HomeEntry.Group) -> Unit = { entry ->
                HomeGroupPanel(
                    group = entry,
                    layout = layout,
                    onCollapse = { expandedGroups = expandedGroups - entry.key },
                    child = tileCard,
                    other = { e ->
                        when (e) {
                            is HomeGroupViewModel.Entry.Episode -> ContinueEpisodeCard(
                                episode = e.episode,
                                sourceTitle = e.sourceTitle,
                                progress = 0f,
                                onClick = {
                                    onOpenSourceEpisode(e.sourceType, e.sourceRef, e.sourceTitle, e.episode.resumeKey ?: e.episode.id)
                                },
                            )
                            is HomeGroupViewModel.Entry.Book -> AudiobookCard(book = e.book, onClick = { onOpenBook(e.book.id) })
                            is HomeGroupViewModel.Entry.Listened -> when (val it = e.item) {
                                is HomeViewModel.ContinueItem.Episode -> ContinueEpisodeCard(
                                    episode = it.episode,
                                    sourceTitle = it.sourceTitle,
                                    progress = it.progress,
                                    isPlaying = playerState.isActive &&
                                        playerState.currentEpisodeId == (it.episode.resumeKey ?: it.episode.id),
                                    onClick = {
                                        onOpenSourceEpisode(it.sourceType, it.sourceRef, it.sourceTitle, it.episode.resumeKey ?: it.episode.id)
                                    },
                                )
                                else -> tileCard(it)
                            }
                        }
                    },
                )
              }
              // Karta položky nebo sbalené skupiny (v mřížce i v řadě Pokračovat).
              val entryTile: @Composable (HomeEntry, HomeLayout) -> Unit = { entry, lay ->
                val one: @Composable (HomeViewModel.ContinueItem) -> Unit = if (lay.list) card else tileCard
                when {
                    entry is HomeEntry.Single -> one(entry.item)
                    entry is HomeEntry.Group && entry.items.size == 1 -> Column {
                        // Jedna rozposlouchaná ze série: běžná karta + „Celá série“ (rozbalí zbytek).
                        one(entry.latest)
                        val open = entry.key in expandedGroups
                        TextButton(onClick = { toggleGroup(entry.key) }) {
                            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                            Text(if (open) "Sbalit" else if (entry.isBooks) "Celá série" else "Všechny díly")
                        }
                    }
                    entry is HomeEntry.Group -> {
                        val expanded = entry.key in expandedGroups
                        val latest = entry.latest
                        val latestLoaded = playerState.isActive && when (latest) {
                            is HomeViewModel.ContinueItem.Book -> playerState.currentItemId == latest.book.id
                            is HomeViewModel.ContinueItem.Episode ->
                                playerState.currentEpisodeId == (latest.episode.resumeKey ?: latest.episode.id)
                        }
                        HomeGroupCard(
                            group = entry,
                            expanded = expanded,
                            layout = lay,
                            latestLoaded = latestLoaded,
                            playing = latestLoaded && playerState.isPlaying,
                            playerState = playerState,
                            onToggle = { toggleGroup(entry.key) },
                            // User 2026-12-18 21:31 („nejde vymazat z Pokračovat“): ✕ ukončí poslech všech dílů skupiny.
                            onEndListening = {
                                vm.endListeningGroup(entry.items)
                                expandedGroups = expandedGroups - entry.key
                            },
                            onPlayPause = {
                                when {
                                    latestLoaded -> playerVm.playPause()
                                    latest is HomeViewModel.ContinueItem.Book -> playerVm.open(latest.book.id, fromStart = false)
                                    latest is HomeViewModel.ContinueItem.Episode -> vm.playEpisode(latest)
                                }
                            },
                        )
                    }
                }
              }
              BoxWithConstraints(Modifier.fillMaxSize()) {
              // Stejný počet sloupců jako dřív GridCells.Adaptive(150.dp) (okraje 2×12, mezera 8) — známe ho kvůli
              // [orderForGrid] (rozbalený pruh nesmí nechat prázdnou půlku řady).
              val columns = if (layout.list && !layout.continueRow) 1 else ((maxWidth - 24.dp + 8.dp) / (150.dp + 8.dp)).toInt().coerceAtLeast(1)
              val shown = remember(entries, expandedGroups, columns) { orderForGrid(entries, expandedGroups, columns) }
              LazyVerticalGrid(
                // User (2026-09-29) — Nastavení → Zobrazení Domů: mřížka (default) nebo jeden sloupec.
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                // BUG (2026-09-29, user screenshot): bez spodní rezervy poslední řada zůstala napořád
                // schovaná pod mini-playerem — 96.dp stejně jako YoutubeChannelScreen aj.
                contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(if (layout.list) 18.dp else 14.dp),
            ) {
              rows.order.forEach { row ->
                if (row != HomeRow.CONTINUE) {
                  rows.data[row]?.takeIf { it.isNotEmpty() }?.let { data ->
                    item(key = "row:${row.name}", span = { GridItemSpan(maxLineSpan) }) {
                        HomeRowStrip(
                            title = rows.title(row),
                            items = data,
                            playingKey = rows.playingKey(playerState),
                            liveKeys = if (row == HomeRow.MATY) rows.liveKeys else emptySet(),
                            // Oblíbené díly nemají vlastní seznam (celé jsou ve Frontě) → bez „celý seznam“.
                            onShowAll = if (row == HomeRow.FAVORITES || row == HomeRow.PEOPLE_NEWS) null else ({ onShowAllRow(row) }),
                            onPlay = { rows.open(it, if (row == HomeRow.MATY) onOpenKidBook else onOpenBook, onOpenSourceEpisode) },
                            actionsFor = { rows.actionsFor(it, if (row == HomeRow.MATY) onOpenKidBook else onOpenBook, onOpenSourceEpisode, row) },
                            asList = row == HomeRow.NEW_EPISODES && rows.newAsList,
                            listCount = rows.listCount,
                        )
                    }
                  }
                } else {
                if ((rows.extra.isNotEmpty() || layout.continueRow) && shown.isNotEmpty()) {
                    item(key = "row:CONTINUE", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            HomeRow.CONTINUE.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        )
                    }
                }
                if (layout.continueRow) {
                    // Katalog KO1: Pokračovat = jedna vodorovná řada; rozbalená skupina = pruh pod řadou.
                    if (entries.isNotEmpty()) item(key = "continue-row", span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // (ne items(): jméno zakrývá stav `items` z VM)
                            entries.forEach { entry ->
                                item(key = entry.key) { Box(Modifier.width(CONTINUE_ROW_CARD)) { entryTile(entry, tileLayout) } }
                            }
                        }
                    }
                    entries.filterIsInstance<HomeEntry.Group>().filter { it.key in expandedGroups }.forEach { g ->
                        item(key = "group-panel:${g.key}", span = { GridItemSpan(maxLineSpan) }) { groupPanel(g) }
                    }
                } else shown.forEach { entry ->
                    when {
                        entry is HomeEntry.Group && entry.key in expandedGroups ->
                            // User 2026-11-19 17:33 („nepřijde mi to vůbec přehledné“): rozbalená skupina = pruh přes
                            // celou šířku (hlavička + řada dílů), ne díly rozsypané v mřížce vedle hlavní karty.
                            item(key = "group:${entry.key}", span = { GridItemSpan(maxLineSpan) }) { groupPanel(entry) }
                        else -> item(key = if (entry is HomeEntry.Group) "group:${entry.key}" else entry.key) { entryTile(entry, layout) }
                    }
                }
                }
              }
              }
            }
            }
        }
    }

    shareEpisode?.let { item ->
        val key = "${item.sourceType}:${item.sourceRef}"
        val owner = vm.ownerOfSourceKey(key)
        ListenEpisodeActionSheet(
            title = item.sourceTitle,
            infoLine = vm.ownershipInfoLine(owner, otherAdultProfiles.filter { vm.isSourceSharedWith(setOf(key), it) }),
            actions = otherAdultProfiles.map { target ->
                val shared = vm.isSourceSharedWith(setOf(key), target)
                ListenEpisodeAction(
                    if (shared) Icons.Rounded.Visibility else Icons.Rounded.Share,
                    if (shared) "Přestat sdílet s ${target.name}" else "Sdílet s ${target.name}",
                ) { vm.setSourceSharedWith(setOf(key), target.id, !shared) }
            },
            onDismiss = { shareEpisode = null },
        )
    }

    shareBook?.let { item ->
        val owner = vm.ownerOfBook(item.book.id)
        ListenEpisodeActionSheet(
            title = item.book.title,
            infoLine = vm.ownershipInfoLine(owner, otherAdultProfiles.filter { vm.isBookSharedWith(item.book.id, it) }),
            actions = otherAdultProfiles.map { target ->
                val shared = vm.isBookSharedWith(item.book.id, target)
                ListenEpisodeAction(
                    if (shared) Icons.Rounded.Visibility else Icons.Rounded.Share,
                    if (shared) "Přestat sdílet s ${target.name}" else "Sdílet s ${target.name}",
                ) { vm.setBookSharedWith(item.book.id, target.id, !shared) }
            },
            onDismiss = { shareBook = null },
        )
    }
}

/** Šířka karty v řadě Pokračovat (stejná jako dřívější sloupec mřížky). */
private val CONTINUE_ROW_CARD = 150.dp
