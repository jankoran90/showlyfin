package com.github.jankoran90.showlyfin.feature.listen.search

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.domain.normalizeForSearch
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.feature.listen.PodcastSearchViewModel
import com.github.jankoran90.showlyfin.feature.listen.SourceManagerViewModel
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AtLoad
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaSearchViewModel

/**
 * AMPHORA (SHW-124) F3 / HL1 — JEDNO hledání pro všechno: jedno pole řídí lokální filtr (moje knihy,
 * moje pořady) a tři serverová hledání, která už existovala (díly napříč zdroji, Audioteka, nové
 * pořady k odběru). Výsledky po skupinách; prázdné pole ukáže nedávná hledání. Hledání v jednom
 * zdroji (lupa na kartě pořadu) zůstává [com.github.jankoran90.showlyfin.feature.listen.ui.PodcastSearchScreen].
 * ViewModely mají vlastní klíč, aby nesdílely dotaz s Katalogem, Zdroji ani hledáním ve zdroji.
 */
@Composable
fun UnifiedSearchScreen(
    books: List<Audiobook>,
    sources: List<PodcastSource>,
    onOpenBook: (String) -> Unit,
    onOpenSource: (PodcastSource) -> Unit,
    onOpenNewShow: (SourceSearchResult) -> Unit,
    /** FOLIANT F4: nahrávka z fóra → detail knihy (Pustit / Uložit do knihovny); null = jako dřív rovnou pořad. */
    onOpenForumBook: ((com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording) -> Unit)? = null,
    onOpenAudioteka: (AtBook) -> Unit,
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit,
    modifier: Modifier = Modifier,
    /** Dětský profil: bez videa, Audioteky a nových pořadů (kiosek). */
    isKidsProfile: Boolean = false,
    episodesVm: PodcastSearchViewModel = hiltViewModel(key = "unified-search-episodes"),
    audiotekaVm: AudiotekaSearchViewModel = hiltViewModel(key = "unified-search-audioteka"),
    showsVm: SourceManagerViewModel = hiltViewModel(key = "unified-search-shows"),
    albumsVm: AlbumSearchViewModel = hiltViewModel(key = "unified-search-albums"),
    spokenVm: SpokenSearchViewModel = hiltViewModel(key = "unified-search-spoken"),
    browseVm: SpokenBrowseViewModel = hiltViewModel(key = "unified-search-browse"),
    forumVm: WarforumSearchViewModel = hiltViewModel(key = "unified-search-forum"),
    /** Karta série (Hledat › Série); null = bez série (dětský profil). */
    onOpenSerie: ((id: String, nazev: String) -> Unit)? = null,
    serieVm: com.github.jankoran90.showlyfin.feature.listen.books.serie.SerieSearchViewModel = hiltViewModel(key = "unified-search-serie"),
) {
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val epState by episodesVm.state.collectAsStateWithLifecycle()
    val atResult by audiotekaVm.result.collectAsStateWithLifecycle()
    val showsState by showsVm.state.collectAsStateWithLifecycle()
    val albumsState by albumsVm.state.collectAsStateWithLifecycle()
    val spokenState by spokenVm.state.collectAsStateWithLifecycle()
    val browseHome by browseVm.home.collectAsStateWithLifecycle()
    val browseCatState by browseVm.category.collectAsStateWithLifecycle()
    val showAudioteka = !isKidsProfile && SearchPrefs.showAudioteka(ctx)
    val showNewShows = !isKidsProfile && SearchPrefs.showNewShows(ctx)
    val showAlbums = !isKidsProfile && SearchPrefs.showAlbums(ctx)
    val showForum = !isKidsProfile && SearchPrefs.showForum(ctx)
    val showSeries = onOpenSerie != null && !isKidsProfile && SearchPrefs.showSeries(ctx)
    val forumState by forumVm.state.collectAsStateWithLifecycle()
    var forumLibraryFor by remember { mutableStateOf<com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording?>(null) }
    WarforumDialogs(forumVm, forumLibraryFor) { forumLibraryFor = null }
    var recent by remember { mutableStateOf(SearchPrefs.recent(ctx)) }
    val query = epState.query
    // Procházet (2026-12-14): prázdné Hledat = kategorie mluveného slova; otevřená kategorie = lišta hledá jen v ní.
    // Dětský profil vidí jen Pohádky (user 2026-12-14 „dětský profil jen Pohádky“), bez herců a Audioteky.
    val showBrowse = SearchPrefs.showBrowse(ctx)
    // Cesta procházení (kategorie / herci / herec) jako zásobník — zpět vrací o krok, ne až na kategorie.
    var browsePath by rememberSaveable { mutableStateOf("") }
    // Revize P1: jiný profil = jiný katalog → VM se vyprázdní a cesta procházení začne od kategorií.
    if (browseVm.kids != isKidsProfile) {
        browseVm.kids = isKidsProfile
        browsePath = ""
    }
    val browseStack = browsePath.split("\n").filter { it.isNotEmpty() }
    val browseCat = browseStack.lastOrNull()
    var autoSheet by remember { mutableStateOf<String?>(null) }   // výběr filtru z lišty na hlavní Hledat
    fun pushBrowse(id: String) { keyboard?.hide(); browsePath = (browseStack + id).joinToString("\n") }
    fun popBrowse() { browsePath = browseStack.dropLast(1).joinToString("\n") }
    val inCategory = showBrowse && browseCat != null
    val inActors = inCategory && browseCat == SpokenBrowseViewModel.ACTORS_ID
    val actorsState by browseVm.actors.collectAsStateWithLifecycle()
    LaunchedEffect(showBrowse, isKidsProfile) { if (showBrowse) browseVm.loadHome() }
    LaunchedEffect(browseCat, showBrowse, isKidsProfile) {
        when {
            !showBrowse || browseCat == null -> browseVm.close()
            browseCat == SpokenBrowseViewModel.ACTORS_ID -> browseVm.loadActors()
            else -> browseVm.open(browseCat)
        }
    }
    BackHandler(enabled = inCategory) { popBrowse() }

    LaunchedEffect(Unit) { episodesVm.setScope(null) }
    LaunchedEffect(showsState.message) {
        showsState.message?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); showsVm.consumeMessage() }
    }

    fun setQuery(q: String) {
        episodesVm.setQuery(q)
        if (showAudioteka) audiotekaVm.setQuery(q)
        if (showNewShows) showsVm.onQueryChange(q)
        if (showAlbums) albumsVm.setQuery(q)
        if (showForum) forumVm.setQuery(q)
        if (showBrowse) spokenVm.setQuery(q, isKidsProfile)
        if (showSeries) serieVm.setQuery(q)
    }
    fun saveRecent() { recent = SearchPrefs.addRecent(ctx, query) }
    // Revize P1: změna profilu (dospělý → dítě) = nové hledání s dětským omezením, staré výsledky pryč
    LaunchedEffect(isKidsProfile) { if (showBrowse) spokenVm.setQuery(query, isKidsProfile) }

    val q = query.trim()
    val norm = q.normalizeForSearch()
    val active = q.length >= 2
    val myBooks = remember(books, norm) { if (active) matchBooks(books, norm) else emptyList() }
    val mySources = remember(sources, norm) {
        if (active) sources.filter { episodesVm.isSourceVisible(it) && it.title.normalizeForSearch().contains(norm) } else emptyList()
    }
    val newShows = if (showNewShows && active) showsState.results.filterNot(showsVm::isAdded) else emptyList()
    val atBooks = (atResult as? AtLoad.Ready)?.data.orEmpty()
    val albums = if (showAlbums && active) albumsState.results else emptyList()
    // Zvolená skupina (chip); nové hledání začíná zase od „Vše“.
    var group by rememberSaveable(q) { mutableStateOf(SearchGroup.ALL) }

    Column(modifier.fillMaxSize()) {
        TextField(
            value = when { inActors -> actorsState.query; inCategory -> browseCatState.query; else -> query },
            onValueChange = {
                when { inActors -> browseVm.setActorQuery(it); inCategory -> browseVm.setQuery(it); else -> setQuery(it) }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
            placeholder = {
                Text(
                    when {
                        inActors -> "Hledat herce nebo čtenáře"
                        inCategory -> "Hledat v: " + browseCatState.title.ifBlank { "kategorie" }
                        isKidsProfile -> "Hledat v pořadech a knihách"
                        else -> "Knihy, pořady, epizody, Audioteka…"
                    },
                    maxLines = 1,
                )
            },
            singleLine = true,
            shape = MaterialTheme.shapes.extraLarge,
            leadingIcon = {
                if (inCategory) IconButton(onClick = ::popBrowse) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět")
                } else Icon(Icons.Rounded.Search, contentDescription = null)
            },
            trailingIcon = {
                val text = when { inActors -> actorsState.query; inCategory -> browseCatState.query; else -> query }
                if (text.isNotEmpty()) IconButton(onClick = {
                    when { inActors -> browseVm.setActorQuery(""); inCategory -> browseVm.setQuery(""); else -> setQuery("") }
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Vymazat")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (!inCategory) saveRecent(); keyboard?.hide() }),
            colors = TextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedIndicatorColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
            ),
        )

        val episodesLoading = epState.loading || !epState.searched
        val atLoading = showAudioteka && atResult == AtLoad.Loading
        val albumsLoading = showAlbums && albumsState.loading
        val ytBooks = albums.filter { it.isYtBook() }
        val ytAlbums = albums.filterNot { it.isYtBook() }
        val spoken = spokenState.results
        val forum = if (showForum && active) forumState.results else emptyList()
        val forumLoading = showForum && active && forumState.loading
        val serieHits = serieVm.results.collectAsStateWithLifecycle().value.takeIf { showSeries && active }.orEmpty()
        // Tester P1: Série doběhne později a vloží se nad viditelný začátek → vrátit seznam nahoru, ať je vidět.
        val resultsState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(serieHits.isNotEmpty()) { if (serieHits.isNotEmpty() && resultsState.firstVisibleItemIndex <= 2) resultsState.scrollToItem(0) }
        val nothing = spoken.isEmpty() && !spokenState.loading && myBooks.isEmpty() && mySources.isEmpty() && epState.results.isEmpty() &&
            atBooks.isEmpty() && newShows.isEmpty() && albums.isEmpty() && !episodesLoading && !atLoading &&
            !showsState.searching && !albumsLoading && forum.isEmpty() && !forumLoading && serieHits.isEmpty()
        // Skupiny, které mají co ukázat (nebo se ještě hledají) — jen ty dostanou chip.
        val present = listOfNotNull(
            SearchGroup.MINE.takeIf { myBooks.isNotEmpty() || mySources.isNotEmpty() },
            SearchGroup.SPOKEN.takeIf { showBrowse && (spokenState.loading || spoken.isNotEmpty()) },
            SearchGroup.EPISODES.takeIf { episodesLoading || epState.results.isNotEmpty() },
            SearchGroup.AUDIOTEKA.takeIf { showAudioteka && (atLoading || atBooks.isNotEmpty()) },
            SearchGroup.FORUM.takeIf { forumLoading || forum.isNotEmpty() },
            SearchGroup.BOOKS.takeIf { showAlbums && (albumsLoading || ytBooks.isNotEmpty()) },
            SearchGroup.ALBUMS.takeIf { showAlbums && (albumsLoading || ytAlbums.isNotEmpty()) },
            SearchGroup.NEW.takeIf { showNewShows && (showsState.searching || newShows.isNotEmpty()) },
        )
        val shown = if (group in present) group else SearchGroup.ALL
        val all = shown == SearchGroup.ALL
        val shelf = SearchPrefs.shelfSize(ctx)
        fun on(g: SearchGroup) = all || shown == g
        fun more(g: SearchGroup): (() -> Unit)? = if (all) ({ group = g }) else null
        // I u jediné skupiny: po „Vše ›“ musí jít zpět na Vše (revize P2).
        if (!inCategory && active && !nothing && (present.size > 1 || !all)) {
            SearchGroupChips(listOf(SearchGroup.ALL) + present, shown) { group = it }
        }
        when {
            inActors -> SpokenActorList(
                state = actorsState,
                onOpenActor = { pushBrowse(SpokenBrowseViewModel.ACTOR_PREFIX + it) },
                onRetry = { browseVm.loadActors() },
            )
            inCategory -> SpokenCategoryContent(
                state = browseCatState,
                onGenre = browseVm::setGenre,
                onTopic = browseVm::setTopic,
                onDecade = browseVm::setDecade,
                onYears = browseVm::setYears,
                onActor = browseVm::setActor,
                onKind = browseVm::setKind,
                onSort = browseVm::setSort,
                onOpenWork = { keyboard?.hide(); onOpenNewShow(it) },
                onRetry = browseVm::retry,
                autoSheet = autoSheet,
                onAutoSheet = { autoSheet = null },
                onForKids = if (browseVm.kids) null else browseVm::setForKids,
            )
            showBrowse && q.isEmpty() -> SpokenBrowseHome(
                home = browseHome,
                recent = recent,
                shelf = shelf,
                onPickRecent = { setQuery(it); recent = SearchPrefs.addRecent(ctx, it) },
                onRemoveRecent = { recent = SearchPrefs.removeRecent(ctx, it) },
                onClearRecent = { SearchPrefs.clearRecent(ctx); recent = emptyList() },
                onOpenCategory = { pushBrowse(it.id) },
                onOpenWork = onOpenNewShow,
                onOpenActor = { pushBrowse(SpokenBrowseViewModel.ACTOR_PREFIX + it) },
                onOpenActors = { pushBrowse(SpokenBrowseViewModel.ACTORS_ID) },
                onRetry = { browseVm.loadHome(force = true) },
                onFilter = { autoSheet = it; pushBrowse(SpokenBrowseViewModel.ALL_ID) },
                showForKids = !browseVm.kids,
            )
            !active -> RecentSearches(
                recent = recent,
                onPick = { setQuery(it); recent = SearchPrefs.addRecent(ctx, it) },
                onRemove = { recent = SearchPrefs.removeRecent(ctx, it) },
                onClear = { SearchPrefs.clearRecent(ctx); recent = emptyList() },
                hint = if (q.isEmpty()) "Hledej v knihách, pořadech i epizodách (i v popisu)" +
                    (if (showAudioteka) ", v Audiotéce" else "") + (if (showAlbums) ", v audioknihách a albech" else "") +
                    (if (showNewShows) " a v nových pořadech." else ".")
                else "Napiš aspoň dvě písmena.",
            )
            nothing -> Box(Modifier.fillMaxSize().padding(Spacing.xxl), contentAlignment = Alignment.Center) {
                Text(
                    "Nic nenalezeno pro „$q“.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), state = resultsState, contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
                // Tester HP (P1): „Harry Potter“ = nejdřív karta série se všemi díly.
                if (all && serieHits.isNotEmpty()) {
                    item(key = "h-serie") { ShelfHeader("Série", serieHits.size, false, null) }
                    items(serieHits, key = { "serie-" + it.id }) { s ->
                        com.github.jankoran90.showlyfin.feature.listen.books.serie.SerieResultRow(s) { saveRecent(); onOpenSerie?.invoke(s.id, s.nazev) }
                    }
                }
                if (on(SearchGroup.MINE) && myBooks.isNotEmpty()) {
                    item(key = "h-books") { ShelfHeader("Moje audioknihy", myBooks.size, false, more(SearchGroup.MINE)) }
                    if (all) item(key = "books-shelf") { BookShelf(myBooks.take(shelf)) { saveRecent(); onOpenBook(it.id) } }
                    else items(myBooks, key = { "b" + it.id }) { b -> BookResultRow(b) { saveRecent(); onOpenBook(b.id) } }
                }
                if (on(SearchGroup.MINE) && mySources.isNotEmpty()) {
                    item(key = "h-sources") { ShelfHeader("Moje pořady", mySources.size, false, more(SearchGroup.MINE)) }
                    if (all) item(key = "sources-shelf") { SourceShelf(mySources.take(shelf)) { saveRecent(); onOpenSource(it) } }
                    else items(mySources, key = { "s" + it.key }) { s -> SourceResultRow(s) { saveRecent(); onOpenSource(s) } }
                }
                if (on(SearchGroup.EPISODES) && (episodesLoading || epState.results.isNotEmpty())) {
                    item(key = "h-episodes") {
                        ShelfHeader(
                            "Díly mých pořadů", epState.results.size.takeIf { !episodesLoading }, episodesLoading,
                            more(SearchGroup.EPISODES),
                        )
                    }
                    if (all) item(key = "episodes-shelf") {
                        EpisodeShelf(
                            epState.results.take(shelf),
                            onPlay = { saveRecent(); episodesVm.play(it) },
                            onMore = { group = SearchGroup.EPISODES },
                        )
                    } else {
                        if (epState.results.size > 1) item(key = "ep-sort") { EpisodeSortChips(epState.sort, episodesVm::setSort) }
                        items(epState.results, key = { "e" + (it.resumeKey ?: it.id) }) { ep ->
                            com.github.jankoran90.showlyfin.feature.listen.ui.EpisodeSearchResult(
                                ep, episodesVm, audioOnly = isKidsProfile, onPlayVideo = onPlayVideo, onBeforeAction = ::saveRecent,
                            )
                        }
                    }
                }
                if (on(SearchGroup.SPOKEN) && showBrowse && (spokenState.loading || spoken.isNotEmpty())) {
                    item(key = "h-spoken") {
                        ShelfHeader("Hry a četba", spoken.size.takeIf { !spokenState.loading }, spokenState.loading, more(SearchGroup.SPOKEN))
                    }
                    if (all) item(key = "spoken-row") { RelatedRow(spoken.take(shelf)) { saveRecent(); onOpenNewShow(it) } }
                    else items(spoken.chunked(GRID_COLUMNS), key = { r -> "sp" + r.first().ref }) { r ->
                        CardGridRow(r) { w, m -> WorkCard(w, m, titleLines = 3) { saveRecent(); onOpenNewShow(w) } }
                    }
                }
                if (on(SearchGroup.AUDIOTEKA) && showAudioteka && (atLoading || atBooks.isNotEmpty())) {
                    item(key = "h-audioteka") {
                        ShelfHeader("Audiotéka · ke koupi", atBooks.size.takeIf { !atLoading }, atLoading, more(SearchGroup.AUDIOTEKA))
                    }
                    if (all) item(key = "audioteka-row") { AudiotekaResultRow(atBooks.take(shelf)) { saveRecent(); onOpenAudioteka(it) } }
                    else items(atBooks.chunked(GRID_COLUMNS), key = { r -> "at" + r.first().id + r.first().isSeries }) { r ->
                        CardGridRow(r) { b, m ->
                            com.github.jankoran90.showlyfin.feature.listen.audioteka.AtCoverCard(b, { saveRecent(); onOpenAudioteka(it) }, m)
                        }
                    }
                }
                if (on(SearchGroup.FORUM) && (forumLoading || forum.isNotEmpty())) {
                    item(key = "h-forum") {
                        ShelfHeader("Z fóra · přehrát nebo uložit", forum.size.takeIf { !forumLoading }, forumLoading, more(SearchGroup.FORUM))
                    }
                    items(if (all) forum.take(shelf) else forum, key = { "wf" + it.id }) { rec ->
                        WarforumRow(
                            rec,
                            onOpen = {
                                saveRecent()
                                if (onOpenForumBook != null) onOpenForumBook(rec) else forumVm.open(rec) { r ->
                                    onOpenNewShow(SourceSearchResult(type = "rss", ref = r.id, title = r.title, thumbnail = r.cover))
                                }
                            },
                            onAddToLibrary = { saveRecent(); forumLibraryFor = rec },
                        )
                    }
                }
                for ((g, list, title) in listOf(
                    Triple(SearchGroup.BOOKS, ytBooks, "Knihy z YouTube"),
                    Triple(SearchGroup.ALBUMS, ytAlbums, "Desky z YouTube Music"),
                )) {
                    if (on(g) && showAlbums && (albumsLoading || list.isNotEmpty())) {
                        item(key = "h-" + g.name) {
                            ShelfHeader(title, list.size.takeIf { !albumsLoading }, albumsLoading, more(g))
                        }
                        // Množina z collectnutého stavu → karta se po Sledovat hned přepne na „Sleduješ“.
                        val followed = { r: SourceSearchResult -> showsState.sources.any { it.type == r.type && it.ref == r.ref } }
                        if (all) item(key = "row-" + g.name) {
                            AlbumResultRow(
                                list.take(shelf),
                                isFollowed = followed,
                                onFollow = { saveRecent(); showsVm.add(it) },
                            ) { saveRecent(); onOpenNewShow(it) }
                        } else items(list.chunked(GRID_COLUMNS), key = { r -> "al" + r.first().ref }) { r ->
                            CardGridRow(r) { a, m ->
                                AlbumCard(a, followed(a), { saveRecent(); showsVm.add(it) }, { saveRecent(); onOpenNewShow(it) }, m)
                            }
                        }
                    }
                }
                if (on(SearchGroup.NEW) && showNewShows && (showsState.searching || newShows.isNotEmpty())) {
                    item(key = "h-new") {
                        ShelfHeader("Pořady k odběru", newShows.size.takeIf { !showsState.searching }, showsState.searching, more(SearchGroup.NEW))
                    }
                    if (all) item(key = "new-shelf") {
                        NewShowShelf(newShows.take(shelf), onOpen = { saveRecent(); onOpenNewShow(it) }, onFollow = { saveRecent(); showsVm.add(it) })
                    } else items(newShows, key = { "n" + it.type + it.ref }) { r ->
                        NewShowRow(r, onOpen = { saveRecent(); onOpenNewShow(r) }, onFollow = { saveRecent(); showsVm.add(r) })
                    }
                }
            }
        }
    }
}

private const val MAX_LOCAL = 20

/** Knihy podle názvu, autora, interpreta i série; shoda na začátku názvu první. */
private fun matchBooks(books: List<Audiobook>, norm: String): List<Audiobook> = books
    .filter { b ->
        listOfNotNull(b.title, b.author, b.narrator, b.seriesName).any { it.normalizeForSearch().contains(norm) }
    }
    .sortedWith(
        compareByDescending<Audiobook> { it.title.normalizeForSearch().startsWith(norm) }
            .thenByDescending { it.title.normalizeForSearch().contains(norm) }
            .thenByDescending { it.lastUpdate ?: 0L },
    )
