package com.github.jankoran90.showlyfin.feature.listen.books.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.ShareLinks
import com.github.jankoran90.showlyfin.core.ui.rememberKioskActive
import com.github.jankoran90.showlyfin.feature.listen.ui.rememberShareAllowed
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.DownloadState
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaPrefs
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaSuggestions
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaDruh
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaVerze
import com.github.jankoran90.showlyfin.feature.listen.books.VerzeZdroj
import com.github.jankoran90.showlyfin.feature.listen.books.delkaLabel
import com.github.jankoran90.showlyfin.feature.listen.books.peopleLabel
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KnihaSerieBlock
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KnihaSerieMenu
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KnihaSerieViewModel
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditRole
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditsLine
import com.github.jankoran90.showlyfin.feature.listen.kit.splitPeople
import com.github.jankoran90.showlyfin.feature.listen.search.WarforumDialogs
import com.github.jankoran90.showlyfin.feature.listen.search.WarforumSearchViewModel
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookDownloadRow
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenExpressiveTheme
import com.github.jankoran90.showlyfin.feature.listen.ui.SourceHero
import com.github.jankoran90.showlyfin.feature.listen.ui.cleanAudiobookDescription

/**
 * FOLIANT (SHW-125) F4 / KD1 — jeden detail pro každou knihu (z knihovny, z fóra, z Rozhlasu i z YouTube):
 * obal, název, klikací autor, velké Pustit = doporučená verze bez ptaní (user 13:11 „ať nemusím vybírat, ale
 * jen mohu“), pod tím verze po druzích Audioknihy | Dramatizace, anotace a související police.
 * Katalog #20 KD1/JD1: jediný detail knihy i pro knihy z knihovny — převzal ze starého detailu audioknihy
 * kapitoly (ťuk = pustit odtud), záložky, stažení celé knihy, Od začátku, sdílení, úpravu, police Audioteky
 * a Matyho režim ([asKid]: Pustit pod jeho účtem a s jeho průběhem).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnihaDetailScreen(
    seed: KnihaSeed,
    library: List<Audiobook>,
    onBack: () -> Unit,
    /** Kniha z knihovny: přehrát od uložené pozice ([fromStart]) nebo od [startSec] (kapitola, záložka). */
    onPlayBook: (itemId: String, fromStart: Boolean, startSec: Double?) -> Unit,
    /** Jiná kniha z knihovny (verze z jiné položky) → její karta. */
    onOpenBook: (itemId: String) -> Unit,
    /** Dílo z katalogu jako kniha s kapitolami; [autoPlay] = rovnou pustit. */
    onOpenWork: (work: SourceSearchResult, autoPlay: Boolean) -> Unit,
    /** Nahrávka z fóra (už připravená na serveru) jako kniha s kapitolami. */
    onOpenForum: (rec: WfRecording, autoPlay: Boolean) -> Unit,
    onOpenPerson: (cid: String, name: String) -> Unit,
    modifier: Modifier = Modifier,
    /** Související police (Další od autora, herci, kategorie) pod anotací; [people] = čtenáři knihy z knihovny. */
    related: (@Composable (title: String, author: String?, people: List<String>) -> Unit)? = null,
    /** Série knihy (karta série); null = bez série a bez ⋮ kolekcí (dětský profil). */
    onOpenSerie: ((id: String, nazev: String) -> Unit)? = null,
    /** Jiný díl série → jeho detail. */
    onOpenKniha: (KnihaSeed) -> Unit = {},
    /** Matyho režim (police Pokračovat děti, čip Maty): Pustit / kapitola / záložka pod jeho účtem. */
    asKid: Boolean = false,
    /** Matyho knihy s JEHO průběhem; null = Děti nemají vlastní účet (průběh sdílený, bez štítku). */
    kidBooks: List<Audiobook>? = null,
    /** Police Audioteky u knihy z knihovny; null = neukazovat (děti, vypnuto v Nastavení). */
    onOpenAudioteka: ((AtBook) -> Unit)? = null,
    /** Úprava metadat a obalu knihy z knihovny; null = bez tlačítka. */
    onEditBook: ((id: String, title: String, author: String?) -> Unit)? = null,
    viewModel: KnihaDetailViewModel = hiltViewModel(key = "kniha-${seed.bookId ?: seed.work?.ref ?: seed.forum?.id ?: "${seed.title}|${seed.author}"}"),
    forumVm: WarforumSearchViewModel = hiltViewModel(key = "kniha-forum-${seed.bookId ?: seed.work?.ref ?: seed.forum?.id ?: seed.title}"),
    serieVm: KnihaSerieViewModel = hiltViewModel(key = "kniha-serie-${seed.bookId ?: "${seed.title}|${seed.author}"}"),
    knihovnaVm: KnihaKnihovnaViewModel = hiltViewModel(),
) {
    BackHandler(onBack = onBack)
    LaunchedEffect(seed, library) { viewModel.load(seed, library) }
    val st by viewModel.state.collectAsStateWithLifecycle()
    // Tester 2.0.3: otevřeno z Hledat bez ID → ID knihy z její verze v knihovně (Sdílet, Upravit, Stáhnout, kapitoly).
    val bookId = seed.bookId ?: st.libraryBookId
    val detail = st.book?.takeIf { it.book.id == bookId }
    // Název série z knihovny („Harry Potter #2“) pomůže serveru najít sérii i bez Wikidat podle názvu knihy.
    val seriesHint = remember(seed, library, detail) { library.firstOrNull { it.id == bookId }?.seriesName ?: detail?.book?.seriesName }
    // Katalog #20 KD1: kniha otevřená jen s ID má název až z detailu → série až pak.
    if (onOpenSerie != null) LaunchedEffect(st.title, st.author, seriesHint) {
        if (st.title.isNotBlank()) serieVm.load(st.title, st.author, seriesHint)
    }
    val serieSt by serieVm.state.collectAsStateWithLifecycle()
    var forumLibraryFor by remember { mutableStateOf<WfRecording?>(null) }
    WarforumDialogs(forumVm, forumLibraryFor) { forumLibraryFor = null }

    // Revize Matyho režimu (P1): v Matyho režimu karta ukazuje JEHO průběh (pozice, Dohráno), ne dospělého.
    val kb = kidBooks.takeIf { asKid }
    val versions = remember(st.versions, kb) {
        if (kb == null) st.versions
        else st.versions.map { v -> v.book?.let { b -> matyhoPrubeh(b, kb).let { k -> v.copy(progress = k.progress, finished = k.isFinished, book = k) } } ?: v }
    }
    var potvrzeni by remember { mutableStateOf<MatyPotvrzeni?>(null) }
    potvrzeni?.let { p -> MatyPotvrzeniDialog(p) { potvrzeni = null } }
    // Pustit / kapitola / záložka: Matymu dohranou knihu ani „od začátku“ nikdy bez dotazu (vzor KnihyScreen.playForMaty).
    val playBook: (String, Boolean, Double?) -> Unit = { id, fromStart, sec ->
        val go = { onPlayBook(id, fromStart, sec) }
        when {
            kb != null && versions.firstOrNull { it.book?.id == id }?.finished == true -> potvrzeni = MatyPotvrzeni(true, go)
            asKid && fromStart -> potvrzeni = MatyPotvrzeni(false, go)
            else -> go()
        }
    }

    val open: (KnihaVerze, Boolean) -> Unit = { v, play ->
        when {
            // Revize (P1): v Matyho režimu pod jeho účtem jen TA kniha z knihovny; jiná verze (katalog, fórum,
            // jiná kniha knihovny) by hrála pod účtem dospělého nebo pod dětským bez přístupu → jen otevřít kartu.
            asKid && (v.book == null || v.book.id != bookId) -> when {
                v.book != null -> onOpenBook(v.book.id)
                v.work != null -> onOpenWork(v.work, false)
                v.forum != null -> forumVm.open(v.forum) { onOpenForum(it, false) }
            }
            v.book != null -> if (play) playBook(v.book.id, false, null) else onOpenBook(v.book.id)
            v.work != null -> onOpenWork(v.work, play)
            v.forum != null -> forumVm.open(v.forum) { onOpenForum(it, play) }
        }
    }

    // Matyho režim pouští jen knihu z knihovny (pod jeho účtem), ne jinou verzi pod účtem dospělého.
    val best = if (asKid && bookId != null) versions.firstOrNull { it.book?.id == bookId } else versions.firstOrNull()
    val libBook = versions.firstOrNull { it.book?.id == bookId }?.book ?: detail?.book?.let { b -> kb?.let { matyhoPrubeh(b, it) } ?: b }
    val canRestart = libBook != null && best?.book?.id == libBook.id && libBook.currentTimeSec > 1.0 && !libBook.isFinished
    // Přehrát u dílu série (user 2026-12-18): až hledání verzí doběhne, pustí doporučenou; jednou na ťuk (i po návratu).
    LaunchedEffect(seed.autoPlay, st.searching, best?.key) {
        if (seed.autoPlay != 0L && !st.searching && best != null && viewModel.autoPlayed != seed.autoPlay) {
            viewModel.autoPlayed = seed.autoPlay
            open(best, true)
        }
    }
    val playerState by knihovnaVm.playerState.collectAsStateWithLifecycle()
    val downloadStates by knihovnaVm.downloadStates.collectAsStateWithLifecycle()
    val playingChapter = playerState.currentChapterIndex?.takeIf { playerState.isActive && playerState.currentItemId == bookId }
    val ctx = LocalContext.current
    val showRating = remember { com.github.jankoran90.showlyfin.feature.listen.search.SearchPrefs.showRating(ctx) }
    val showOriginal = remember { com.github.jankoran90.showlyfin.feature.listen.search.SearchPrefs.showOriginal(ctx) }
    // Záložky jen dvě (neznámý druh = audiokniha). User 17:19 (Ignis fatuus „Audioknihy 0“, přitom audiokniha hraje):
    // čipy počítají VŠECHNY verze včetně té v Pustit (v seznamu „doporučeno“); výchozí záložka = druh jiné verze.
    // Katalog #25 OP7 (KD1): řádek verze i u jediné verze (kdo čte, nahráno, délka, zdroj).
    val otherVersions = versions
    val druhy = versions.filter { it.key != best?.key }.map { it.druh == KnihaDruh.DRAMA }.distinct()
    var tab by rememberSaveable(seed.title) { mutableStateOf<Boolean?>(null) }
    // Revize F7 P3: zvolený čip, jehož druh po přenačtení verzí zmizel (nebo jiná kniha se stejným názvem), neplatí.
    val shownDrama = tab?.takeIf { t -> versions.any { (it.druh == KnihaDruh.DRAMA) == t } } ?: druhy.firstOrNull() ?: (best?.druh == KnihaDruh.DRAMA)

    ListenExpressiveTheme {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět") }
                    },
                    actions = {
                        if (bookId != null && rememberShareAllowed()) IconButton(onClick = {
                            ShareLinks.share(ctx, st.title.ifBlank { "Audiokniha" }, ShareLinks.audiobook(bookId))
                        }) { Icon(Icons.Rounded.Share, contentDescription = "Sdílet") }
                        if (bookId != null && onEditBook != null && st.title.isNotBlank()) IconButton(onClick = { onEditBook(bookId, st.title, st.author) }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Upravit knihu")
                        }
                        if (onOpenSerie != null) KnihaSerieMenu(serieVm, st.title, st.author, st.cover, bookId)
                    },
                )
            },
        ) { pad ->
            LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
                item {
                    SourceHero(coverUrl = st.cover, title = st.title, subtitle = null) {
                        CreditsLine(
                            CreditRole.AUTHOR, splitPeople(st.author), onOpenPerson, showLabel = false, textAlign = TextAlign.Center,
                            trailing = " ›".takeIf { onOpenPerson != null },
                        )
                        if (kb != null) MatyStitek()
                        // Fáze DK: hodnocení čtenářů Databáze knih v procentech jako na jejím webu (4,6 z 5 = 92 %)
                        val rating = st.rating?.takeIf { showRating }?.let { "★ ${Math.round(it * 20)} %" }
                        val meta = listOfNotNull(st.year, st.genres.take(2).joinToString(", ").ifBlank { null }, rating, badges(versions))
                        if (meta.isNotEmpty()) Text(
                            meta.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        // Původní název a světová série z Wikidat („Good Omens · Zeměplocha“), dá-li je katalog
                        val puvod = listOfNotNull(
                            st.originalTitle?.let { "Originál: $it" },
                            // N80: má-li kniha pod sebou blok Série, druhý řádek „Série:“ by se jen opakoval (Cizinec).
                            st.worldSeries?.takeIf { serieSt.serie == null || onOpenSerie == null }?.let { "Série: $it" },
                        ).takeIf { showOriginal }
                        if (!puvod.isNullOrEmpty()) Text(
                            puvod.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        // Stažení celé knihy (ze starého detailu); Matyho cesta stažené soubory nepoužije → skryto.
                        if (detail != null && bookId != null && !asKid) AudiobookDownloadRow(
                            state = downloadStates[bookId] ?: DownloadState(),
                            onDownload = { knihovnaVm.download(detail.book) },
                            onCancel = { knihovnaVm.cancel(bookId) },
                            onDelete = { knihovnaVm.delete(bookId) },
                        )
                    }
                }
                item {
                    PlayBlock(
                        best, st.searching,
                        onPlay = { best?.let { open(it, true) } },
                        onFromStart = libBook?.takeIf { canRestart }?.let { b -> { playBook(b.id, true, null) } },
                        onOpenPerson = onOpenPerson,
                    )
                }
                // User 19. 12. 08:41: kniha jen z fóra (jediná verze → bez řádku verze s menu) neměla „Přidat do knihovny“.
                val forumBest = best?.forum?.takeIf { !asKid }
                if (forumBest != null) item(key = "forum-library") {
                    Box(Modifier.fillMaxWidth().padding(top = Spacing.s), contentAlignment = Alignment.Center) {
                        AssistChip(
                            onClick = { forumLibraryFor = forumBest },
                            label = { Text("Přidat do knihovny") },
                            leadingIcon = { Icon(Icons.Rounded.LibraryAdd, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
                        )
                    }
                }
                val serie = serieSt.serie
                if (onOpenSerie != null && serie != null) item(key = "serie") {
                    KnihaSerieBlock(serie, serieSt.n, library, onOpenSerie, onOpenKniha)
                }
                // KD1 (tester F4): „Jiné verze“ + přepínač Audioknihy N | Dramatizace N vždy, doporučená je nahoře v Pustit.
                val others = otherVersions.filter { (it.druh == KnihaDruh.DRAMA) == shownDrama }
                if (otherVersions.isNotEmpty()) item {
                    Text(
                        "Verze",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.m),
                    )
                    // Čipy druhu až u víc verzí (jedna verze = jen její řádek).
                    if (otherVersions.size > 1) Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        // Tester 2.0.1 P3: čip s 0 verzemi pryč (zašedlé „Dramatizace 0“ jen překáželo)
                        listOf(false, true).forEach { drama ->
                            val n = otherVersions.count { (it.druh == KnihaDruh.DRAMA) == drama }
                            if (n > 0) FilterChip(
                                selected = shownDrama == drama,
                                onClick = { tab = drama },
                                label = { Text("${druhLabel(if (drama) KnihaDruh.DRAMA else KnihaDruh.AUDIO)} $n") },
                            )
                        }
                    }
                }
                items(others, key = { it.key }) { v ->
                    VerzeRow(
                        v = v,
                        recommended = v.key == best?.key,
                        onPlay = { open(v, true) },
                        // Kapitoly této knihy jsou přímo na kartě → u ní bez „Kapitoly a podrobnosti“.
                        onDetail = { open(v, false) }.takeIf { v.book == null || v.book.id != bookId },
                        onSaveToLibrary = v.forum?.let { r -> { forumLibraryFor = r } },
                    )
                }
                if (st.searching && st.versions.isNotEmpty()) item {
                    Text(
                        "Hledám další verze…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
                    )
                }
                // Katalog #25 OP7 (Z4): Audiotéka jako zdroj „Ke koupi“ s cenou, ne mezi verzemi k poslechu.
                if (onOpenAudioteka != null && st.title.isNotBlank()) item(key = "ke-koupi") {
                    KeKoupiBlock(st.title, st.author, onOpenAudioteka)
                }
                st.description?.let { d -> item { Annotation(cleanAudiobookDescription(d)) } }
                if (bookId != null && detail != null) knihovniKapitoly(bookId, detail.chapters, playingChapter) { sec -> playBook(bookId, false, sec) }
                // Kapitoly hned za anotací, police (Audioteka, související) až za nimi (user 19:58, tester 2.0.3).
                if (onOpenAudioteka != null && bookId != null && st.title.isNotBlank()) item(key = "audioteka") {
                    AudiotekaSuggestions(
                        title = st.title,
                        author = st.author,
                        currentItemId = bookId,
                        hideOwned = AudiotekaPrefs.hideOwned(ctx),
                        onOpen = onOpenAudioteka,
                        onOpenBrowse = onOpenPerson,
                        modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m),
                    )
                }
                val people = libBook?.narrator?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                related?.let { r -> if (st.title.isNotBlank()) item { r(st.title, st.author, people) } }
            }
        }
    }
}
