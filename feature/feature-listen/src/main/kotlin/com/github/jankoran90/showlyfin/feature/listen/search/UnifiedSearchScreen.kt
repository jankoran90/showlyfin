package com.github.jankoran90.showlyfin.feature.listen.search

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import kotlinx.coroutines.flow.first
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
import com.github.jankoran90.showlyfin.data.uploader.hledat.HledatTop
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
    /** Katalog #20 ID1: ▶ u nahrávky z fóra — připravená nahrávka rovnou hraje; null = tlačítko není. */
    onPlayForum: ((com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording) -> Unit)? = null,
    onOpenAudioteka: (AtBook) -> Unit,
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit,
    modifier: Modifier = Modifier,
    /** Dětský profil: bez videa, Audioteky a nových pořadů (kiosek). */
    isKidsProfile: Boolean = false,
    /** Klíč aktivního profilu (profileUuid) — Nedávná hledání a Naposledy otevřené jsou per profil (tester 2.0.6). */
    profileKey: String = "",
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
    /** F7: karta autora (jméno); null = bez autorů a nejlepší shody (dětský profil). */
    onOpenAuthor: ((String) -> Unit)? = null,
    hledatVm: HledatVsudeViewModel = hiltViewModel(key = "unified-search-vsude"),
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
    // F7 Hledat všude: autoři, knihy k poslechu, herci a nejlepší shoda ze serveru (dětem ne)
    val vsude = onOpenAuthor != null && !isKidsProfile
    val pauseMs = SearchPrefs.pauseMs(ctx).toLong()
    val showTop = vsude && SearchPrefs.showTop(ctx)
    val showAuthors = vsude && SearchPrefs.showAuthors(ctx)
    val showCatalogBooks = vsude && SearchPrefs.showCatalogBooks(ctx)
    val hledat by hledatVm.state.collectAsStateWithLifecycle()
    val tryList = remember(books, vsude) { if (vsude && SearchPrefs.showTry(ctx)) tryChips(books) else emptyList() }
    val forumState by forumVm.state.collectAsStateWithLifecycle()
    var forumLibraryFor by remember { mutableStateOf<com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording?>(null) }
    WarforumDialogs(forumVm, forumLibraryFor) { forumLibraryFor = null }
    // Dítě historii nemá (a nesmí převzít společnou z doby před 2.0.7) → prázdný klíč bez převzetí.
    val historyProfile = if (isKidsProfile) "" else profileKey
    var recent by remember(historyProfile) { mutableStateOf(SearchPrefs.recent(ctx, historyProfile)) }
    val query = epState.query
    // Procházet (2026-12-14): prázdné Hledat = kategorie mluveného slova; otevřená kategorie = lišta hledá jen v ní.
    // Dětský profil vidí jen Pohádky (user 2026-12-14 „dětský profil jen Pohádky“), bez herců a Audioteky.
    val showBrowse = SearchPrefs.showBrowse(ctx)
    // Revize F7 P2: karta herce / čtenáře je v Procházet → bez Procházet se lidé nenabízejí (ťuk by nic neudělal).
    val showPeople = vsude && showBrowse && SearchPrefs.showPeople(ctx)
    // Revize F7 P3: všechny skupiny serveru vypnuté → na server se vůbec neptá.
    val vsAsk = showTop || showAuthors || showPeople || showCatalogBooks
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
    val personCid = browseCat?.takeIf {
        inCategory && !isKidsProfile &&
            (it.startsWith(SpokenBrowseViewModel.ACTOR_PREFIX) || it.startsWith(SpokenBrowseViewModel.AUTHOR_PREFIX))
    }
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
        if (vsAsk) hledatVm.setQuery(q, pauseMs)
    }
    // Prohlídka P2: historie hledání je společná pro zařízení → dítě ji nevidí a jeho dotazy se do ní nepíšou
    // (dřív dítě vidělo dotazy dospělého a jeho dotazy se objevily dospělým).
    fun rememberQuery(text: String) { if (!isKidsProfile) recent = SearchPrefs.addRecent(ctx, historyProfile, text) }
    fun saveRecent() = rememberQuery(query)
    val shownRecent = if (isKidsProfile) emptyList() else recent
    // F7: co se z hledání otevřelo → „Naposledy otevřené“ v prázdném Hledat
    val visits = remember(historyProfile) { SearchVisits.visits(ctx, historyProfile) }.collectAsStateWithLifecycle().value.orEmpty().takeUnless { isKidsProfile }.orEmpty()
    // Revize F7 P3: co otevře dítě, se do Naposledy otevřené dospělého nepíše.
    fun visit(v: SearchVisit) { saveRecent(); if (!isKidsProfile) SearchVisits.add(ctx, historyProfile, v) }
    fun openWork(w: SourceSearchResult) { visit(SearchVisit.of(w)); onOpenNewShow(w) }
    fun openBook(b: Audiobook) { visit(SearchVisit.of(b)); onOpenBook(b.id) }
    fun openAuthor(name: String, foto: String?) {
        visit(SearchVisit(SearchVisit.AUTOR, name, name, image = foto)); onOpenAuthor?.invoke(name)
    }
    fun openPerson(name: String) { visit(SearchVisit(SearchVisit.CLOVEK, name, name)); pushBrowse(SpokenBrowseViewModel.ACTOR_PREFIX + name) }
    fun openSerie(id: String, nazev: String, autor: String?) {
        visit(SearchVisit(SearchVisit.SERIE, id, nazev, autor)); onOpenSerie?.invoke(id, nazev)
    }
    fun reopen(v: SearchVisit) {
        SearchVisits.add(ctx, historyProfile, v)
        when (v.kind) {
            SearchVisit.KNIHA -> onOpenBook(v.id)
            SearchVisit.AUTOR -> onOpenAuthor?.invoke(v.id)
            SearchVisit.CLOVEK -> pushBrowse(SpokenBrowseViewModel.ACTOR_PREFIX + v.id)
            SearchVisit.SERIE -> onOpenSerie?.invoke(v.id, v.title)
            else -> onOpenNewShow(v.asWork())
        }
    }
    // Revize P1: změna profilu (dospělý → dítě) = nové hledání s dětským omezením, staré výsledky pryč
    // Revize F7 P2: dítě → dospělý = Hledat všude a Série znovu pro týž text (dítěti se nehledaly).
    var lastKids by rememberSaveable { mutableStateOf(isKidsProfile) }
    LaunchedEffect(isKidsProfile) {
        if (showBrowse) spokenVm.setQuery(query, isKidsProfile)
        if (lastKids != isKidsProfile) {
            lastKids = isKidsProfile
            if (vsAsk) hledatVm.refresh(query)
            if (showSeries) serieVm.setQuery(query)
        }
    }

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
                Row {
                    if (text.isNotEmpty()) IconButton(onClick = {
                        when { inActors -> browseVm.setActorQuery(""); inCategory -> browseVm.setQuery(""); else -> setQuery("") }
                    }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Vymazat")
                    }
                    // N64 (tester 2.0.16): čtenář / herec otevřený z výsledků Hledat jde uložit do Knihovny přímo tady,
                    // stejně jako na jeho stránce v Procházet (dítě ne).
                    if (personCid != null) SavePersonButton(
                        cid = personCid,
                        name = browseCatState.title.ifBlank { personCid.substringAfter(':') },
                        photo = null,
                    )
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
        val epFailed = active && epState.failed && epState.query.trim() == q
        val atLoading = showAudioteka && atResult == AtLoad.Loading
        val albumsLoading = showAlbums && albumsState.loading
        val ytBooks = albums.filter { it.isYtBook() }
        val ytAlbums = albums.filterNot { it.isYtBook() }
        val spoken = spokenState.results
        val forum = if (showForum && active) forumState.results else emptyList()
        val forumLoading = showForum && active && forumState.loading
        val serieHits = serieVm.results.collectAsStateWithLifecycle().value.takeIf { showSeries && active }.orEmpty()
        // F7: výsledky serveru jen k aktuálnímu dotazu (pozdní odpověď staršího se neukáže)
        val vs = hledat.result.takeIf { vsAsk && active && hledat.query == q }
        val vsLoading = vsAsk && active && hledat.loading
        val vsFailed = vsAsk && active && hledat.failed && hledat.query == q
        val catAuthors = if (showAuthors) vs?.autori.orEmpty() else emptyList()
        val catPeople = if (showPeople) vs?.lide.orEmpty() else emptyList()
        val catBooks = if (showCatalogBooks) vs?.knihy.orEmpty() else emptyList()
        // Nejlepší shoda: ze serveru; série z Databáze knih se stejným názvem jako dotaz vyhraje nad knihou / hercem
        val exactSerie = serieHits.firstOrNull { it.nazev.normalizeForSearch() == norm }
        val top = if (!showTop) null else when {
            exactSerie != null && vs?.top !is HledatTop.Autor ->
                HledatTop.Serie(exactSerie.id, exactSerie.nazev, exactSerie.autor, exactSerie.pocet)
            else -> vs?.top
        }?.takeUnless { (it is HledatTop.Serie && !showSeries) || (it is HledatTop.Clovek && !showBrowse) }
        // Revize F7 P2: kniha z knihovny jen při shodě názvu I autora (jinak by ťuk otevřel cizí „Babičku“).
        val topLibraryBook = (top as? HledatTop.Kniha)?.let { t ->
            myBooks.firstOrNull {
                it.title.normalizeForSearch() == t.kniha.title.normalizeForSearch() && sameAuthor(it.author, t.kniha.author)
            }
        }
        // Tester P1: Série / nejlepší shoda doběhne později a vloží se nad viditelný začátek → vrátit seznam nahoru.
        // Tester 2.0.1 P1: nejlepší shoda, Autoři, Čtou a hrají se vloží nad už viditelné Hry a četba (víc než 2 položky)
        // → dokud user sám neposunul seznam, každé doběhnutí horních skupin vrátí seznam úplně nahoru.
        val resultsState = androidx.compose.foundation.lazy.rememberLazyListState()
        // Dozor 22. 12. (tester 14:49): po návratu z karty se efekty níž pouštěly znovu a vracely seznam nahoru →
        // „posunul“ i poslední skupina přežijí odchod na kartu (uložený stav), nahoru jen při skutečné změně.
        // Tester 2.0.32 (log HLEDAT_POS): rememberSaveable(q) dával s novým dotazem NOVÝ stav, ale sběrače níž
        // (LaunchedEffect(resultsState), běží dál) psaly posun do stavu PŘEDCHOZÍHO dotazu → první návrat z karty
        // po novém dotazu nenašel nic a skočil nahoru. Jeden stav pro všechny dotazy; nový dotaz ho jen vynuluje.
        var userScrolled by rememberSaveable { mutableStateOf(false) }
        var savedPos by rememberSaveable { mutableStateOf<String?>(null) }
        var posFor by rememberSaveable { mutableStateOf(q) }
        LaunchedEffect(q) {
            if (posFor != q) {
                posFor = q
                userScrolled = false
                savedPos = null
            }
        }
        LaunchedEffect(resultsState) {
            resultsState.interactionSource.interactions.collect {
                if (it is androidx.compose.foundation.interaction.DragInteraction.Start) userScrolled = true
            }
        }
        // Tester 2.0.32 (P1): první návrat z karty po novém dotazu skončil nahoře — výsledky se při návratu načtou
        // znovu, seznam se na chvíli zkrátí a pozici ztratí. Poslední pozici z userova posunu si proto pamatujeme
        // a po návratu ji vrátíme, jakmile je seznam zase dost dlouhý (jednou, a jen když user mezitím neposunul).
        LaunchedEffect(resultsState) {
            androidx.compose.runtime.snapshotFlow {
                Triple(resultsState.firstVisibleItemIndex, resultsState.firstVisibleItemScrollOffset, resultsState.isScrollInProgress)
            }.collect { (i, o, moving) -> if (moving) savedPos = "$i,$o" }
        }
        LaunchedEffect(Unit) {
            val p = savedPos?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 } ?: return@LaunchedEffect
            androidx.compose.runtime.snapshotFlow { resultsState.layoutInfo.totalItemsCount }.first { it > p[0] }
            if (!resultsState.isScrollInProgress && resultsState.firstVisibleItemIndex < p[0]) {
                userScrolled = true
                resultsState.scrollToItem(p[0], p[1])
            }
        }
        val headKey = listOf(top?.toString(), serieHits.isNotEmpty(), catBooks.isNotEmpty(), catAuthors.isNotEmpty(),
            catPeople.isNotEmpty(), vsFailed, vsLoading).joinToString()
        LaunchedEffect(headKey) { if (!userScrolled) resultsState.scrollToItem(0) }
        // Tester 2.0.17 P2: „Vše ›“ (a návrat na Vše) otevře skupinu od začátku, ne posunutou jako přehled.
        // Klíč dotaz + skupina (revize P2): nový dotaz z posunuté skupiny taky vrátí seznam nahoru.
        var scrolledFor by rememberSaveable { mutableStateOf("$q|${group.name}") }
        LaunchedEffect(q, group) {
            val key = "$q|${group.name}"
            if (scrolledFor != key) {
                scrolledFor = key
                resultsState.scrollToItem(0)
            }
        }
        val nothing = spoken.isEmpty() && !spokenState.loading && myBooks.isEmpty() && mySources.isEmpty() && epState.results.isEmpty() &&
            atBooks.isEmpty() && newShows.isEmpty() && albums.isEmpty() && !episodesLoading && !atLoading &&
            !showsState.searching && !albumsLoading && forum.isEmpty() && !forumLoading && serieHits.isEmpty() &&
            !vsLoading && !vsFailed && catAuthors.isEmpty() && catPeople.isEmpty() && catBooks.isEmpty() && top == null
        // Skupiny, které mají co ukázat (nebo se ještě hledají) — jen ty dostanou chip; pořadí = pořadí polic,
        // které se řídí nejlepší shodou (autor → napřed jeho knihy, série a fórum; user 2026-12-18).
        val order = groupOrder(top)
        val present = listOfNotNull(
            SearchGroup.MINE.takeIf { myBooks.isNotEmpty() || mySources.isNotEmpty() },
            SearchGroup.KNIHY.takeIf { catBooks.isNotEmpty() },
            SearchGroup.AUTORI.takeIf { catAuthors.isNotEmpty() },
            SearchGroup.LIDE.takeIf { catPeople.isNotEmpty() },
            SearchGroup.SERIE.takeIf { serieHits.isNotEmpty() },
            SearchGroup.SPOKEN.takeIf { showBrowse && (spokenState.loading || spoken.isNotEmpty()) },
            SearchGroup.NEW.takeIf { showNewShows && (showsState.searching || newShows.isNotEmpty()) },
            SearchGroup.EPISODES.takeIf { episodesLoading || epState.results.isNotEmpty() },
            SearchGroup.FORUM.takeIf { forumLoading || forum.isNotEmpty() },
            SearchGroup.BOOKS.takeIf { showAlbums && (albumsLoading || ytBooks.isNotEmpty()) },
            SearchGroup.ALBUMS.takeIf { showAlbums && (albumsLoading || ytAlbums.isNotEmpty()) },
            SearchGroup.AUDIOTEKA.takeIf { showAudioteka && (atLoading || atBooks.isNotEmpty()) },
        ).sortedBy { order.indexOf(it) }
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
                viewModel = browseVm,
                ownSearch = false,
                onOpenWork = { keyboard?.hide(); onOpenNewShow(it) },
                onRetry = browseVm::retry,
                autoSheet = autoSheet,
                onAutoSheet = { autoSheet = null },
            )
            showBrowse && q.isEmpty() -> SpokenBrowseHome(
                home = browseHome,
                recent = shownRecent,
                shelf = shelf,
                onPickRecent = { setQuery(it); rememberQuery(it) },
                onRemoveRecent = { recent = SearchPrefs.removeRecent(ctx, historyProfile, it) },
                onClearRecent = { SearchPrefs.clearRecent(ctx, historyProfile); recent = emptyList() },
                onOpenCategory = { pushBrowse(it.id) },
                onOpenWork = onOpenNewShow,
                onOpenActor = { pushBrowse(SpokenBrowseViewModel.ACTOR_PREFIX + it) },
                onOpenActors = { pushBrowse(SpokenBrowseViewModel.ACTORS_ID) },
                onRetry = { browseVm.loadHome(force = true) },
                onFilter = { autoSheet = it; pushBrowse(SpokenBrowseViewModel.ALL_ID) },
                showForKids = !browseVm.kids,
                header = {
                    searchStartItems(
                        visits = if (vsude) visits.filter { it.kind != SearchVisit.CLOVEK || showBrowse }.take(VISITS_SHOWN) else emptyList(),
                        tryList = tryList,
                        onVisit = ::reopen,
                        onRemove = { SearchVisits.remove(ctx, historyProfile, it.key) },
                        onClear = { SearchVisits.clear(ctx, historyProfile) },
                        onTry = { setQuery(it); rememberQuery(it) },
                    )
                },
                shelves = !vsude || SearchPrefs.browseShelves(ctx),
            )
            !active -> RecentSearches(
                recent = shownRecent,
                onPick = { setQuery(it); rememberQuery(it) },
                onRemove = { recent = SearchPrefs.removeRecent(ctx, historyProfile, it) },
                onClear = { SearchPrefs.clearRecent(ctx, historyProfile); recent = emptyList() },
                hint = if (q.isEmpty()) "Hledej v knihách, pořadech i epizodách (i v popisu)" +
                    (if (showAudioteka) ", v Audiotéce" else "") + (if (showAlbums) ", v audioknihách a albech" else "") +
                    (if (showNewShows) " a v nových pořadech." else ".")
                else "Napiš aspoň dvě písmena.",
                // Revize F7 P2/P3: Naposledy otevřené a Zkus i s vypnutým Procházet
                header = {
                    if (vsude && q.isEmpty()) searchStartItems(
                        visits = visits.filter { it.kind != SearchVisit.CLOVEK }.take(VISITS_SHOWN),
                        tryList = tryList,
                        onVisit = ::reopen,
                        onRemove = { SearchVisits.remove(ctx, historyProfile, it.key) },
                        onClear = { SearchVisits.clear(ctx, historyProfile) },
                        onTry = { setQuery(it); rememberQuery(it) },
                    )
                },
            )
            nothing && epFailed -> Column(Modifier.fillMaxSize().padding(top = Spacing.l)) {
                HledatStatusRow(failed = true, onRetry = episodesVm::retry, text = EP_FAILED)
            }
            nothing -> Box(Modifier.fillMaxSize().padding(Spacing.xxl), contentAlignment = Alignment.Center) {
                Text(
                    "Nic nenalezeno pro „$q“.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), state = resultsState, contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
                // Revize F7 P2/P3: chyba serveru = hláška se Zkusit znovu; čekání na server = proužek načítání
                // Prohlídka P2: díly sledovaných pořadů se nenačetly (síť/server) ≠ „nic není“
                if (epFailed) item(key = "ep-status") { HledatStatusRow(failed = true, onRetry = episodesVm::retry, text = EP_FAILED) }
                if (vsFailed || (vsLoading && top == null)) item(key = "vs-status") {
                    HledatStatusRow(failed = vsFailed, onRetry = hledatVm::retry)
                }
                // F7: nejlepší shoda nahoře (autor / série / kniha / herec), jen ve „Vše“
                if (all && top != null) item(key = "top") {
                    val cover = (top as? HledatTop.Serie)?.let { t -> serieHits.firstOrNull { it.id == t.id }?.let { serieCover(it, books) } }
                    TopMatchCard(top, inLibrary = topLibraryBook != null, serieCover = cover) {
                        when (top) {
                            is HledatTop.Autor -> openAuthor(top.autor.jmeno, top.autor.foto)
                            is HledatTop.Kniha -> topLibraryBook?.let(::openBook) ?: openWork(top.kniha)
                            is HledatTop.Clovek -> openPerson(top.clovek.jmeno)
                            is HledatTop.Serie -> openSerie(top.id, top.nazev, top.autor)
                        }
                    }
                }
                if (on(SearchGroup.MINE) && myBooks.isNotEmpty()) {
                    item(key = "h-books") { ShelfHeader("Moje audioknihy", myBooks.size, false, more(SearchGroup.MINE)) }
                    if (all) item(key = "books-shelf") { BookShelf(myBooks.take(shelf)) { openBook(it) } }
                    else items(myBooks, key = { "b" + it.id }) { b -> BookResultRow(b) { openBook(b) } }
                }
                if (on(SearchGroup.MINE) && mySources.isNotEmpty()) {
                    item(key = "h-sources") { ShelfHeader("Moje pořady", mySources.size, false, more(SearchGroup.MINE)) }
                    if (all) item(key = "sources-shelf") { SourceShelf(mySources.take(shelf)) { saveRecent(); onOpenSource(it) } }
                    else items(mySources, key = { "s" + it.key }) { s -> SourceResultRow(s) { saveRecent(); onOpenSource(s) } }
                }
                if (all && (myBooks.isNotEmpty() || mySources.isNotEmpty()) && present.any { it != SearchGroup.MINE }) {
                    item(key = "divider") {
                        Text(
                            "Ve všech zdrojích",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = Spacing.l, top = Spacing.l),
                        )
                    }
                }
                for (g in order) when (g) {
                    SearchGroup.KNIHY -> if (on(g) && catBooks.isNotEmpty()) {
                        item(key = "h-kat-books") { ShelfHeader("Knihy k poslechu", catBooks.size, false, more(SearchGroup.KNIHY)) }
                        if (all) item(key = "kat-books-row") { RelatedRow(catBooks.take(shelf)) { openWork(it) } }
                        else items(catBooks.chunked(GRID_COLUMNS), key = { r -> "kb" + r.first().ref }) { r ->
                            CardGridRow(r) { w, m -> WorkCard(w, m, titleLines = 3) { openWork(w) } }
                        }
                    }
                    SearchGroup.AUTORI -> if (on(g)) {
                        // User 18:31: autor jako nejlepší shoda se v Autorech neopakuje (nechat jen kartu nahoře).
                        val topAuthor = (top as? HledatTop.Autor)?.autor?.jmeno?.takeIf { all }
                        val shelfAuthors = if (topAuthor != null) catAuthors.filterNot { it.jmeno == topAuthor } else catAuthors
                        if (shelfAuthors.isNotEmpty()) {
                            item(key = "h-authors") { ShelfHeader("Autoři", shelfAuthors.size, false, more(SearchGroup.AUTORI)) }
                            if (all) item(key = "authors-row") { AuthorShelf(shelfAuthors.take(shelf)) { openAuthor(it.jmeno, it.foto) } }
                            else items(catAuthors, key = { "au" + it.jmeno }) { a -> AuthorRow(a) { openAuthor(a.jmeno, a.foto) } }
                        }
                    }
                    SearchGroup.LIDE -> if (on(g) && catPeople.isNotEmpty()) {
                        item(key = "h-people") { ShelfHeader("Čtou a hrají", catPeople.size, false, more(SearchGroup.LIDE)) }
                        items(if (all) catPeople.take(PEOPLE_IN_ALL) else catPeople, key = { "pe" + it.jmeno }) { p ->
                            PeopleRow(p) { openPerson(p.jmeno) }
                        }
                    }
                    SearchGroup.SERIE -> if (on(g)) {
                        val list = shelfSeries(serieHits, top, all)
                        serieGroup(list, list.size, books, more(g)) { openSerie(it.id, it.nazev, it.autor) }
                    }
                    SearchGroup.SPOKEN -> if (on(g) && showBrowse && (spokenState.loading || spoken.isNotEmpty())) {
                        item(key = "h-spoken") {
                            ShelfHeader("Hry a četba", spoken.size.takeIf { !spokenState.loading }, spokenState.loading, more(SearchGroup.SPOKEN))
                        }
                        if (all) item(key = "spoken-row") { RelatedRow(spoken.take(shelf)) { openWork(it) } }
                        else items(spoken.chunked(GRID_COLUMNS), key = { r -> "sp" + r.first().ref }) { r ->
                            CardGridRow(r) { w, m -> WorkCard(w, m, titleLines = 3) { openWork(w) } }
                        }
                    }
                    SearchGroup.NEW -> if (on(g) && showNewShows && (showsState.searching || newShows.isNotEmpty())) {
                        item(key = "h-new") {
                            ShelfHeader("Podcasty k odběru", newShows.size.takeIf { !showsState.searching }, showsState.searching, more(SearchGroup.NEW))
                        }
                        if (all) item(key = "new-shelf") {
                            NewShowShelf(newShows.take(shelf), onOpen = { saveRecent(); onOpenNewShow(it) }, onFollow = { saveRecent(); showsVm.add(it) })
                        } else items(newShows, key = { "n" + it.type + it.ref }) { r ->
                            NewShowRow(r, onOpen = { saveRecent(); onOpenNewShow(r) }, onFollow = { saveRecent(); showsVm.add(r) })
                        }
                    }
                    SearchGroup.EPISODES -> if (on(g) && (episodesLoading || epState.results.isNotEmpty())) {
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
                                onEnqueue = { saveRecent(); episodesVm.enqueue(it) },
                                onDownload = { saveRecent(); episodesVm.download(it) },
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
                    SearchGroup.FORUM -> if (on(g)) forumGroup(
                        if (all) forum.take(shelf) else forum, forum.size, forumLoading, more(g),
                        onOpen = { rec ->
                            saveRecent()
                            if (onOpenForumBook != null) onOpenForumBook(rec) else forumVm.open(rec) { r ->
                                onOpenNewShow(SourceSearchResult(type = "rss", ref = r.id, title = r.title, thumbnail = r.cover))
                            }
                        },
                        onAddToLibrary = { rec -> saveRecent(); forumLibraryFor = rec },
                        onPlay = onPlayForum?.let { play ->
                            { rec: com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording -> saveRecent(); forumVm.open(rec) { r -> play(r) } }
                        },
                    )
                    SearchGroup.BOOKS, SearchGroup.ALBUMS -> {
                        val (list, title) = if (g == SearchGroup.BOOKS) ytBooks to "Knihy z YouTube" else ytAlbums to "Desky z YouTube Music"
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
                    SearchGroup.AUDIOTEKA -> if (on(g) && showAudioteka && (atLoading || atBooks.isNotEmpty())) {
                        item(key = "h-audioteka") {
                            ShelfHeader("Ke koupi · Audiotéka", atBooks.size.takeIf { !atLoading }, atLoading, more(SearchGroup.AUDIOTEKA))
                        }
                        if (all) item(key = "audioteka-row") { AudiotekaResultRow(atBooks.take(shelf)) { saveRecent(); onOpenAudioteka(it) } }
                        else items(atBooks.chunked(GRID_COLUMNS), key = { r -> "at" + r.first().id + r.first().isSeries }) { r ->
                            CardGridRow(r) { b, m ->
                                com.github.jankoran90.showlyfin.feature.listen.audioteka.AtCoverCard(b, { saveRecent(); onOpenAudioteka(it) }, m)
                            }
                        }
                    }
                    else -> Unit   // ALL je čip, MINE je nahoře nad „Ve všech zdrojích“
                }
            }
        }
    }
}

/** Herců ve „Vše“ (zbytek pod čipem Čtou a hrají). */
private const val PEOPLE_IN_ALL = 3
/** Naposledy otevřených v prázdném Hledat. */
private const val VISITS_SHOWN = 6
private const val EP_FAILED = "Díly sledovaných pořadů se nenačetly (bez připojení nebo výpadek serveru)."
