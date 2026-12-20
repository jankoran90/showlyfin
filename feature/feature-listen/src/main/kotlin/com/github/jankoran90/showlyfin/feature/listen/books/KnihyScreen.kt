package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.OpenInNew
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeAction
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.CoverCard
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseFacet
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.feature.listen.ListenUiState
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel
import com.github.jankoran90.showlyfin.feature.listen.kit.FilterChipSpec
import com.github.jankoran90.showlyfin.feature.listen.kit.SlovoFilterBar
import com.github.jankoran90.showlyfin.feature.listen.kit.SortOption
import com.github.jankoran90.showlyfin.feature.listen.kit.TOGGLE_ON
import com.github.jankoran90.showlyfin.feature.listen.kit.rememberFilterBarState
import com.github.jankoran90.showlyfin.feature.listen.search.SavedWorksViewModel
import com.github.jankoran90.showlyfin.feature.listen.search.SearchPrefs
import com.github.jankoran90.showlyfin.feature.listen.search.WorkActionSheet
import com.github.jankoran90.showlyfin.feature.listen.search.splitMulti
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookCard
import com.github.jankoran90.showlyfin.feature.listen.ui.BookActionSheetHost
import com.github.jankoran90.showlyfin.feature.listen.ui.BookFilter
import com.github.jankoran90.showlyfin.feature.listen.ui.BookShelfItem
import com.github.jankoran90.showlyfin.feature.listen.ui.BookSort
import com.github.jankoran90.showlyfin.feature.listen.ui.CenteredMessage
import com.github.jankoran90.showlyfin.feature.listen.ui.LibraryPrefs
import com.github.jankoran90.showlyfin.feature.listen.ui.SeriesCard
import com.github.jankoran90.showlyfin.feature.listen.ui.SeriesVolumesSheet
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow
import com.github.jankoran90.showlyfin.feature.listen.ui.bookModel
import com.github.jankoran90.showlyfin.feature.listen.ui.seriesSummary

/**
 * FOLIANT (SHW-125) F3 — sekce Knihy (dospělý): audioknihy z knihovny a uložené rozhlasové hry a humor v jedné
 * mřížce (Z1: záložka Hry a humor zmizela). Nahoře Vše · Audioknihy · Dramatizace (KN1, výchozí Vše), pod tím
 * jedna lišta filtrů s pamětí (FL1): Autor · Žánr · Stav · Seskupit · Maty (MA2) · Knihovna, řazení a ⋮.
 */
@Composable
fun KnihyScreen(
    state: ListenUiState,
    viewModel: ListenViewModel,
    onOpenBook: (String) -> Unit,
    onEditBook: (String, String, String?) -> Unit,
    onOpenWork: (SourceSearchResult) -> Unit,
    modifier: Modifier = Modifier,
    /** FOLIANT F4 / AU1: karta autora → stránka autora; null = jako dřív vybere autora v čipu. */
    onOpenAuthorPage: ((String) -> Unit)? = null,
    /** Moje kolekce (⋮ v liště); null = bez položky. */
    onOpenCollections: (() -> Unit)? = null,
    /** S čipem Maty → karta v Matyho režimu (Pustit pod jeho účtem, dozor 21:21). */
    onOpenKidBook: (String) -> Unit = onOpenBook,
    /** N58: uložený autor / čtenář → jeho karta (cid kategorie Procházet, jméno); null = řada se neukáže. */
    onOpenPerson: ((String, String) -> Unit)? = null,
) {
    // Při každém otevření čerstvý průběh (poslech na jiném zařízení), vzor BooksContent.
    LifecycleResumeEffect(Unit) {
        viewModel.reloadBooksQuietly()
        onPauseOrDispose { }
    }
    val ctx = LocalContext.current
    val worksVm: SavedWorksViewModel = hiltViewModel(key = "saved-works")
    val knihyVm: KnihyViewModel = hiltViewModel()
    val playerVm: com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel = hiltViewModel()
    LaunchedEffect(playerVm) {
        playerVm.kidNotice.collect { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show() }
    }
    val works by worksVm.works.collectAsStateWithLifecycle()
    val peopleVm: com.github.jankoran90.showlyfin.feature.listen.search.SavedPeopleViewModel = hiltViewModel(key = "saved-people")
    val people by peopleVm.people.collectAsStateWithLifecycle()
    var removePerson by remember { mutableStateOf<com.github.jankoran90.showlyfin.feature.listen.search.SavedPerson?>(null) }
    val matyWorks by worksVm.matyWorks.collectAsStateWithLifecycle()
    val matyBooks by knihyVm.matyBooks.collectAsStateWithLifecycle()
    val matyLoading by knihyVm.matyLoading.collectAsStateWithLifecycle()
    val matyOwnAccount by knihyVm.matyOwnAccountFlow.collectAsStateWithLifecycle()
    val kidsLibs by viewModel.kidsLibraryIds.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val batch by viewModel.batchDownloadProgress.collectAsStateWithLifecycle()
    LaunchedEffect(worksVm) { worksVm.refresh(); worksVm.refreshMaty() }

    val bar = rememberFilterBarState(
        KnihyKeys.SCREEN,
        defaults = mapOf(KnihyKeys.GROUP to KnihyGroup.SERIE.label),
        defaultSort = LibraryPrefs.sort(ctx).name,
    )
    // F8 / KO1: přišlo z „›“ police Pokračovat děti → rovnou Matyho obsah.
    LaunchedEffect(Unit) {
        if (KnihyOpenRequest.maty) { KnihyOpenRequest.maty = false; bar.set(KnihyKeys.MATY, TOGGLE_ON) }
    }
    val maty = bar.value(KnihyKeys.MATY) == TOGGLE_ON
    LaunchedEffect(maty) { if (maty) knihyVm.loadMaty() }

    // Moje knihovny = bez dětských (Matyho police má vlastní čip). Volba Knihovna jen při víc vlastních.
    val ownLibs = state.libraries.filter { it.id !in kidsLibs }
    val libChoice = bar.value(KnihyKeys.KNIHOVNA)
    LaunchedEffect(libChoice, ownLibs, state.selectedLibraryId) {
        val want = ownLibs.firstOrNull { it.name == libChoice } ?: ownLibs.firstOrNull() ?: return@LaunchedEffect
        // Knihy ukazují vždy zvolenou (bez volby první) vlastní knihovnu: i po zrušení čipu Knihovna (revize P1)
        // a když je otevřená dětská ze staré volby záložek.
        if (want.id != state.selectedLibraryId) viewModel.selectLibrary(want.id)
    }

    val books = if (maty) matyBooks else state.books.filter { it.libraryId !in kidsLibs }
    // FOLIANT F5 (KN1): Vše dostupné = i knihy, které nemám, ale jsou spárované na fóru (obal z Databáze knih).
    val dostupne = !maty && bar.value(KnihyKeys.DOSTUPNE) == TOGGLE_ON
    LaunchedEffect(dostupne) { if (dostupne) knihyVm.loadAvailable() }
    val available by knihyVm.available.collectAsStateWithLifecycle()
    val shownWorks = when {
        maty -> matyWorks
        dostupne -> remember(works, books, available) {
            works + available.filter { a ->
                books.none { titleMatches(it.title, a.title) && authorMatches(it.author, a.author) } &&
                    works.none { titleMatches(it.title, a.title) && authorMatches(it.autor(), a.author) }
            }
        }
        else -> works
    }
    val ownRefs = remember(works, maty) { if (maty) emptySet() else works.mapTo(HashSet()) { it.ref } }
    val filter = KnihyFilter(
        druh = bar.value(KnihyKeys.DRUH),
        autori = splitMulti(bar.value(KnihyKeys.AUTOR)).toSet(),
        zanry = splitMulti(bar.value(KnihyKeys.ZANR)).toSet(),
        stav = BookFilter.entries.firstOrNull { it.label == bar.value(KnihyKeys.STAV) } ?: BookFilter.ALL,
        query = bar.query,
        sort = BookSort.entries.firstOrNull { it.name == bar.sort } ?: BookSort.RECENT,
        group = KnihyGroup.entries.firstOrNull { it.label == bar.value(KnihyKeys.GROUP) } ?: KnihyGroup.SERIE,
    )
    val shelf = remember(books, shownWorks, ownRefs, filter) { buildKnihyShelf(books, shownWorks, ownRefs, filter) }

    val chips = buildList {
        // Zapamatovaný zapnutý čip musí jít vypnout, i když Matyho police zrovna není (revize P2).
        if (maty || kidsLibs.isNotEmpty() || matyWorks.isNotEmpty()) add(FilterChipSpec(KnihyKeys.MATY, "Maty", toggle = true))
        if (!maty) add(FilterChipSpec(KnihyKeys.DOSTUPNE, "Vše dostupné", toggle = true))
        add(FilterChipSpec(KnihyKeys.AUTOR, "Autor", shelf.autorFacets))
        add(FilterChipSpec(KnihyKeys.ZANR, "Žánr", shelf.zanrFacets))
        add(FilterChipSpec(KnihyKeys.STAV, "Stav", BookFilter.entries.drop(1).map { BrowseFacet(it.label) }, multi = false))
        // Tester F4: „Seskupit: Série“ (samotné „Autor“ se pletlo s filtrem Autor), bez nesmyslného „Vše“.
        add(FilterChipSpec(KnihyKeys.GROUP, "Seskupit", KnihyGroup.entries.map { BrowseFacet(it.label) }, multi = false, showLabel = true, allowAll = false))
        if ((ownLibs.size > 1 || libChoice != null) && !maty) add(FilterChipSpec(KnihyKeys.KNIHOVNA, "Knihovna", ownLibs.map { BrowseFacet(it.name) }, multi = false))
        // Druh žije v řádku nad lištou, ale patří do „Pamatuju si“ (FL1).
        add(FilterChipSpec(KnihyKeys.DRUH, "Druh", inBar = false, valueLabel = { if (it == KnihyKeys.DRUH_DRAMA) "Dramatizace" else "Audioknihy" }))
    }

    var listMode by remember { mutableStateOf(LibraryPrefs.listMode(ctx)) }
    var rowSize by remember { mutableStateOf(LibraryPrefs.rowSize(ctx)) }
    var openSeries by remember { mutableStateOf<BookShelfItem.SeriesGroup?>(null) }
    var actionBook by remember { mutableStateOf<Audiobook?>(null) }
    var finishedForMaty by remember { mutableStateOf<String?>(null) }
    // MA2: ťuk s čipem Maty pustí knihu pod jeho účtem; dohranou až po potvrzení.
    // Tester 2.0.3: bez vlastního Matyho účtu nese matyBooks průběh dospělého → dialog „Maty má knihu dohranou“ by lhal.
    val playForMaty: (String) -> Unit = { id ->
        if (matyOwnAccount && books.firstOrNull { it.id == id }?.isFinished == true) finishedForMaty = id
        else playerVm.open(id, fromStart = false, asKid = true)
    }
    var actionWork by remember { mutableStateOf<KnihyItem.Work?>(null) }
    val notDownloaded = !maty && books.any { it.id !in state.downloadedBookIds }

    Column(modifier.fillMaxSize()) {
        DruhRow(selected = bar.value(KnihyKeys.DRUH), onSelect = { bar.set(KnihyKeys.DRUH, it) })
        SlovoFilterBar(
            state = bar,
            chips = chips,
            sorts = BookSort.entries.map { SortOption(it.name, it.label) },
            searchHint = "Hledat v knihách",
            count = shelf.count,
            scrollKey = bar.value(KnihyKeys.DRUH),
            trailing = {
                KnihyMoreMenu(
                    listMode = listMode,
                    rowSize = rowSize,
                    onView = { list, size ->
                        listMode = list; rowSize = size
                        LibraryPrefs.setListMode(ctx, list); LibraryPrefs.setRowSize(ctx, size)
                    },
                    batch = batch.takeIf { !state.isOffline },
                    onDownloadAll = if (!state.isOffline && notDownloaded) viewModel::downloadAllBooks else null,
                    onOpenCollections = onOpenCollections,
                )
            },
        )
        batch?.takeIf { it.total > 0 }?.let { p ->
            LinearProgressIndicator(
                progress = { p.completed.toFloat() / p.total },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.m),
            )
        }
        val matyLoaded by knihyVm.matyLoaded.collectAsStateWithLifecycle()
        // Před prvním načtením Matyho police spinner, ne „nic tu není“ (revize P3).
        val loading = (if (maty) matyLoading || !matyLoaded else state.isLoading) && books.isEmpty()
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            // Revize N58 P2: uložení autoři a čtenáři i bez knih na polici (prázdný profil, filtr bez výsledku).
            shelf.items.isNotEmpty() || (!maty && onOpenPerson != null && people.isNotEmpty()) -> KnihyItems(
                items = shelf.items,
                listMode = listMode,
                rowSize = rowSize,
                // Katalog #20 KN1: odznaky 🎧/🎭 jen ve Vše a jen když je na polici i dramatizace (jinak samé 🎧).
                showDruh = filter.druh == null && shelf.hasDrama,
                continueBooks = remember(books, filter) { rozposlouchane(books, filter) },
                state = state,
                playingId = playerState.currentItemId.takeIf { playerState.isActive },
                // MA2 (katalog #20): s čipem Maty ťuk pustí knihu pro Matyho (jeho účet a pozice), detail v ⋮.
                // User 18. 12. 20:02: ťuk otevře kartu knihy i s čipem Maty; Pustit pro Matyho je v ⋮.
                onOpenBook = if (maty) onOpenKidBook else onOpenBook,
                onBookActions = { actionBook = it },
                // Prohlídka 19. 12. (P1): s čipem Maty karty ukazují Matyho průběh, ale reset by šel účtu dospělého.
                onEndListening = if (maty) null else ({ viewModel.resetBookProgress(it) }),
                onOpenSeries = { openSeries = it },
                onOpenWork = onOpenWork,
                onWorkActions = { actionWork = it },
                onOpenAuthor = { a -> onOpenAuthorPage?.invoke(a) ?: bar.set(KnihyKeys.AUTOR, a) },
                // N58: s čipem Maty ne (jeho police), jinak řada autorů a čtenářů nad knihami
                people = if (maty || onOpenPerson == null) emptyList() else people,
                onOpenPerson = { p -> onOpenPerson?.invoke(p.cid, p.name) },
                onRemovePerson = { removePerson = it },
            )
            !state.isConfigured && !maty -> CenteredMessage("Poslech zatím není nastaven.\nPřihlas se k Audiobookshelf serveru v Nastavení.")
            state.error != null && books.isEmpty() && shownWorks.isEmpty() -> CenteredMessage(state.error)
            books.isEmpty() && shownWorks.isEmpty() -> CenteredMessage(
                when {
                    maty -> "Maty zatím nemá na polici žádnou knihu ani hru."
                    state.isOffline -> "Jsi offline a nemáš žádné stažené audioknihy."
                    else -> "Zatím tu nic není. Audioknihy přibudou v knihovně, rozhlasovou hru nebo humor uložíš v Hledat podržením karty."
                },
            )
            bar.value(KnihyKeys.DRUH) == KnihyKeys.DRUH_DRAMA && !shelf.hasDrama ->
                CenteredMessage("Žádnou dramatizaci tu zatím nemáš. Rozhlasové hry uložíš v Hledat › Procházet.")
            // Tester F4: „Zruš ho ✕ v liště“ lhalo, když byl řádek Pamatuju si vypnutý → tlačítko přímo tady.
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Nic neodpovídá filtrům.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = bar::clear) { Text("Zrušit filtry") }
            }
        }
    }

    removePerson?.let { p ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removePerson = null },
            title = { Text("Odebrat z Knihovny?") },
            text = { Text("${p.name} zmizí z řady Autoři a čtenáři. Jeho knihy v Knihovně zůstanou.") },
            confirmButton = { TextButton(onClick = { removePerson = null; peopleVm.toggle(p) }) { Text("Odebrat") } },
            dismissButton = { TextButton(onClick = { removePerson = null }) { Text("Zrušit") } },
        )
    }
    // Tester 2.0.2 P2: dohraná kniha by se Matymu pustila od začátku a ABS mu smaže stav Dohráno → zeptat se.
    finishedForMaty?.let { id ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { finishedForMaty = null },
            title = { Text("Maty má knihu dohranou") },
            text = { Text("Pustit ji znovu od začátku? Zmizí mu tím značka Dohráno.") },
            confirmButton = {
                TextButton(onClick = { finishedForMaty = null; playerVm.open(id, fromStart = false, asKid = true) }) { Text("Pustit od začátku") }
            },
            dismissButton = { TextButton(onClick = { finishedForMaty = null }) { Text("Zrušit") } },
        )
    }
    openSeries?.let { group ->
        SeriesVolumesSheet(
            group = group,
            downloadedBookIds = state.downloadedBookIds,
            onOpenBook = { id -> openSeries = null; if (maty) onOpenKidBook(id) else onOpenBook(id) },
            onLongClickBook = { book -> openSeries = null; actionBook = book },
            onDismiss = { openSeries = null },
            playingId = playerState.currentItemId.takeIf { playerState.isActive },
        )
    }
    actionBook?.let { book ->
        BookActionSheetHost(
            book, state, viewModel, onEditBook, onDismiss = { actionBook = null },
            progressActions = !maty,
            leadingActions = if (!maty) emptyList() else listOf(
                ListenEpisodeAction(Icons.Rounded.ChildCare, "Pustit pro Matyho") {
                    actionBook = null; playForMaty(book.id)
                },
                ListenEpisodeAction(Icons.Rounded.OpenInNew, "Otevřít detail") { actionBook = null; if (maty) onOpenKidBook(book.id) else onOpenBook(book.id) },
            ),
        )
    }
    actionWork?.let { item ->
        WorkActionSheet(
            work = item.work,
            saved = item.own,
            onOpen = { actionWork = null; onOpenWork(item.work) },
            // Matyho díla se odebírají v jeho polici, tady jen otevřít (jako dřív Hry a humor).
            onToggleSave = if (item.own) ({ actionWork = null; worksVm.remove(item.work) }) else null,
            onDismiss = { actionWork = null },
        )
    }
}

/** KN1: Vše · Audioknihy · Dramatizace nad lištou (výchozí Vše). */
@Composable
private fun DruhRow(selected: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        listOf(null to "Vše", KnihyKeys.DRUH_AUDIO to "Audioknihy", KnihyKeys.DRUH_DRAMA to "Dramatizace").forEach { (k, label) ->
            // Tester F4 vs KN1: vybraný druh = světlá pilulka (dřív skoro k nerozeznání).
            FilterChip(
                selected = selected == k,
                onClick = { onSelect(k) },
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                    selectedLabelColor = MaterialTheme.colorScheme.surface,
                ),
            )
        }
    }
}

@Composable
private fun KnihyItems(
    items: List<KnihyItem>,
    listMode: Boolean,
    rowSize: com.github.jankoran90.showlyfin.feature.listen.ui.RowSize,
    showDruh: Boolean,
    continueBooks: List<Audiobook>,
    state: ListenUiState,
    playingId: String?,
    onOpenBook: (String) -> Unit,
    onBookActions: (Audiobook) -> Unit,
    onEndListening: ((Audiobook) -> Unit)?,
    onOpenSeries: (BookShelfItem.SeriesGroup) -> Unit,
    onOpenWork: (SourceSearchResult) -> Unit,
    onWorkActions: (KnihyItem.Work) -> Unit,
    onOpenAuthor: (String) -> Unit,
    people: List<com.github.jankoran90.showlyfin.feature.listen.search.SavedPerson> = emptyList(),
    onOpenPerson: (com.github.jankoran90.showlyfin.feature.listen.search.SavedPerson) -> Unit = {},
    onRemovePerson: (com.github.jankoran90.showlyfin.feature.listen.search.SavedPerson) -> Unit = {},
) {
    if (listMode) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
            if (continueBooks.isNotEmpty()) item(key = "rozposlouchane") {
                RozposlouchaneRow(continueBooks, state.downloadedBookIds, playingId, showDruh, onOpenBook, onBookActions)
            }
            if (people.isNotEmpty()) item(key = "lide") { LideRow(people, onOpenPerson, onRemovePerson) }
            items(items, key = { it.key }) { item ->
                when (item) {
                    is KnihyItem.Shelf -> when (val s = item.item) {
                        is BookShelfItem.Standalone -> SlovoMediaRow(
                            model = bookModel(s.book, playing = s.book.id == playingId),
                            onClick = { onOpenBook(s.book.id) },
                            onLongClick = { onBookActions(s.book) },
                            coverSize = rowSize.cover,
                        )
                        is BookShelfItem.SeriesGroup -> SlovoMediaRow(
                            model = SlovoMediaModel(
                                title = s.seriesName,
                                subtitle = "série · " + seriesSummary(s),
                                coverUrl = s.books.firstOrNull { it.coverUrl != null }?.coverUrl,
                            ),
                            onClick = { onOpenSeries(s) },
                            coverSize = rowSize.cover,
                        )
                    }
                    is KnihyItem.Work -> SlovoMediaRow(
                        model = SlovoMediaModel(title = item.work.title, subtitle = item.work.subtitle, coverUrl = item.work.thumbnail, placeholder = Icons.Rounded.TheaterComedy),
                        onClick = { onOpenWork(item.work) },
                        onLongClick = { onWorkActions(item) },
                        coverSize = rowSize.cover,
                    )
                    is KnihyItem.Author -> SlovoMediaRow(
                        model = SlovoMediaModel(title = item.name, subtitle = knihCz(item.books), coverUrl = item.coverUrl, placeholder = Icons.Rounded.Person),
                        onClick = { onOpenAuthor(item.name) },
                        coverSize = rowSize.cover,
                    )
                }
            }
        }
        return
    }
    val cols = SearchPrefs.browseColumns(LocalContext.current)
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Spacing.s, top = Spacing.s, end = Spacing.s, bottom = Spacing.miniPlayerReserve),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        if (continueBooks.isNotEmpty()) item(key = "rozposlouchane", span = { GridItemSpan(maxLineSpan) }) {
            RozposlouchaneRow(continueBooks, state.downloadedBookIds, playingId, showDruh, onOpenBook, onBookActions)
        }
        if (people.isNotEmpty()) item(key = "lide", span = { GridItemSpan(maxLineSpan) }) {
            LideRow(people, onOpenPerson, onRemovePerson)
        }
        items(items, key = { it.key }) { item ->
            when (item) {
                is KnihyItem.Shelf -> when (val s = item.item) {
                    is BookShelfItem.Standalone -> AudiobookCard(
                        book = s.book,
                        onClick = { onOpenBook(s.book.id) },
                        downloaded = s.book.id in state.downloadedBookIds,
                        isPlaying = s.book.id == playingId,
                        onLongClick = { onBookActions(s.book) },
                        onEndListening = onEndListening?.let { f -> { f(s.book) } },
                        badge = if (showDruh) ({ DruhBadge(s.book.druh()) }) else null,
                    )
                    is BookShelfItem.SeriesGroup -> SeriesCard(group = s, onClick = { onOpenSeries(s) })
                }
                is KnihyItem.Work -> CoverCard(
                    title = item.work.title,
                    subtitle = item.work.subtitle?.takeIf { it.isNotBlank() },
                    imageUrl = item.work.thumbnail,
                    onClick = { onOpenWork(item.work) },
                    onLongClick = { onWorkActions(item) },
                    placeholder = Icons.Rounded.TheaterComedy,
                    titleLines = if (cols == 2) 3 else 2,
                    overlay = if (showDruh) ({ DruhBadge(item.work.druh()) }) else null,
                )
                is KnihyItem.Author -> CoverCard(
                    title = item.name,
                    subtitle = knihCz(item.books),
                    imageUrl = item.coverUrl,
                    onClick = { onOpenAuthor(item.name) },
                    placeholder = Icons.Rounded.Person,
                )
            }
        }
    }
}

internal fun knihCz(n: Int): String = when {
    n == 1 -> "1 kniha"
    n in 2..4 -> "$n knihy"
    else -> "$n knih"
}
