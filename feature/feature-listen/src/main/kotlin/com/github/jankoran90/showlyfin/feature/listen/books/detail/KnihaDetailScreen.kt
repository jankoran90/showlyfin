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
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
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
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenExpressiveTheme
import com.github.jankoran90.showlyfin.feature.listen.ui.SourceHero

/**
 * FOLIANT (SHW-125) F4 / KD1 — jeden detail pro každou knihu (z knihovny, z fóra, z Rozhlasu i z YouTube):
 * obal, název, klikací autor, velké Pustit = doporučená verze bez ptaní (user 13:11 „ať nemusím vybírat, ale
 * jen mohu“), pod tím verze po druzích Audioknihy | Dramatizace, anotace a související police.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnihaDetailScreen(
    seed: KnihaSeed,
    library: List<Audiobook>,
    onBack: () -> Unit,
    /** Kniha z knihovny: přehrát od uložené pozice. */
    onPlayBook: (itemId: String) -> Unit,
    /** Kniha z knihovny: kapitoly, stažení, záložky (dosavadní detail audioknihy). */
    onOpenBook: (itemId: String) -> Unit,
    /** Dílo z katalogu jako kniha s kapitolami; [autoPlay] = rovnou pustit. */
    onOpenWork: (work: SourceSearchResult, autoPlay: Boolean) -> Unit,
    /** Nahrávka z fóra (už připravená na serveru) jako kniha s kapitolami. */
    onOpenForum: (rec: WfRecording, autoPlay: Boolean) -> Unit,
    onOpenPerson: (cid: String, name: String) -> Unit,
    modifier: Modifier = Modifier,
    /** Související police (Další od autora, herci, kategorie) pod anotací. */
    related: (@Composable (title: String, author: String?) -> Unit)? = null,
    /** Série knihy (karta série); null = bez série a bez ⋮ kolekcí (dětský profil). */
    onOpenSerie: ((id: String, nazev: String) -> Unit)? = null,
    /** Jiný díl série → jeho detail. */
    onOpenKniha: (KnihaSeed) -> Unit = {},
    viewModel: KnihaDetailViewModel = hiltViewModel(key = "kniha-${seed.bookId ?: seed.work?.ref ?: seed.forum?.id ?: "${seed.title}|${seed.author}"}"),
    forumVm: WarforumSearchViewModel = hiltViewModel(key = "kniha-forum-${seed.title}"),
    serieVm: KnihaSerieViewModel = hiltViewModel(key = "kniha-serie-${seed.bookId ?: "${seed.title}|${seed.author}"}"),
) {
    BackHandler(onBack = onBack)
    LaunchedEffect(seed, library) { viewModel.load(seed, library) }
    // Název série z knihovny („Harry Potter #2“) pomůže serveru najít sérii i bez Wikidat podle názvu knihy.
    val seriesHint = remember(seed, library) { library.firstOrNull { it.id == seed.bookId }?.seriesName }
    if (onOpenSerie != null) LaunchedEffect(seed, seriesHint) { serieVm.load(seed.title, seed.author, seriesHint) }
    val serieSt by serieVm.state.collectAsStateWithLifecycle()
    val st by viewModel.state.collectAsStateWithLifecycle()
    var forumLibraryFor by remember { mutableStateOf<WfRecording?>(null) }
    WarforumDialogs(forumVm, forumLibraryFor) { forumLibraryFor = null }

    val open: (KnihaVerze, Boolean) -> Unit = { v, play ->
        when {
            v.book != null -> if (play) onPlayBook(v.book.id) else onOpenBook(v.book.id)
            v.work != null -> onOpenWork(v.work, play)
            v.forum != null -> forumVm.open(v.forum) { onOpenForum(it, play) }
        }
    }

    val best = st.versions.firstOrNull()
    // Přehrát u dílu série (user 2026-12-18): až hledání verzí doběhne, pustí doporučenou; jednou na ťuk (i po návratu).
    LaunchedEffect(seed.autoPlay, st.searching, best?.key) {
        if (seed.autoPlay != 0L && !st.searching && best != null && viewModel.autoPlayed != seed.autoPlay) {
            viewModel.autoPlayed = seed.autoPlay
            open(best, true)
        }
    }
    // Záložky jen dvě (neznámý druh = audiokniha). User 17:19 (Ignis fatuus „Audioknihy 0“, přitom audiokniha hraje):
    // čipy počítají VŠECHNY verze včetně té v Pustit (v seznamu „doporučeno“); výchozí záložka = druh jiné verze.
    val otherVersions = if (st.versions.size > 1) st.versions else emptyList()
    val druhy = st.versions.filter { it.key != best?.key }.map { it.druh == KnihaDruh.DRAMA }.distinct()
    var tab by rememberSaveable(seed.title) { mutableStateOf<Boolean?>(null) }
    // Revize F7 P3: zvolený čip, jehož druh po přenačtení verzí zmizel (nebo jiná kniha se stejným názvem), neplatí.
    val shownDrama = tab?.takeIf { t -> st.versions.any { (it.druh == KnihaDruh.DRAMA) == t } } ?: druhy.firstOrNull() ?: false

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
                        if (onOpenSerie != null) KnihaSerieMenu(serieVm, seed.title, seed.author, st.cover, seed.bookId)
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
                        val meta = listOfNotNull(st.year, st.genres.take(2).joinToString(", ").ifBlank { null }, badges(st.versions))
                        if (meta.isNotEmpty()) Text(
                            meta.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                item { PlayBlock(best, st.searching, onPlay = { best?.let { open(it, true) } }) }
                val serie = serieSt.serie
                if (onOpenSerie != null && serie != null) item(key = "serie") {
                    KnihaSerieBlock(serie, serieSt.n, library, onOpenSerie, onOpenKniha)
                }
                // KD1 (tester F4): „Jiné verze“ + přepínač Audioknihy N | Dramatizace N vždy, doporučená je nahoře v Pustit.
                val others = otherVersions.filter { (it.druh == KnihaDruh.DRAMA) == shownDrama }
                if (otherVersions.isNotEmpty()) item {
                    Text(
                        "Jiné verze",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.m),
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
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
                        onDetail = { open(v, false) },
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
                st.description?.let { d -> item { Annotation(d) } }
                related?.let { r -> item { r(st.title, st.author) } }
            }
        }
    }
}

private fun druhLabel(d: KnihaDruh) = if (d == KnihaDruh.DRAMA) "Dramatizace" else "Audioknihy"

/** „🎧 2 · 🎭 1“ — kolik verzí kterého druhu kniha má. */
internal fun badges(versions: List<KnihaVerze>): String? {
    val a = versions.count { it.druh != KnihaDruh.DRAMA }
    val d = versions.count { it.druh == KnihaDruh.DRAMA }
    return listOfNotNull(a.takeIf { it > 0 }?.let { "🎧 $it" }, d.takeIf { it > 0 }?.let { "🎭 $it" }).joinToString(" · ").ifBlank { null }
}

@Composable
private fun PlayBlock(best: KnihaVerze?, searching: Boolean, onPlay: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.m), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            best != null -> {
                Button(onClick = onPlay, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Text(if (best.inProgress) "Pokračovat" else "Pustit", modifier = Modifier.padding(start = Spacing.s))
                }
                Text(
                    // User 17:21 (Ignis fatuus): u Pustit vidět, jestli hraje audiokniha, nebo dramatizace
                    listOfNotNull(if (best.druh == KnihaDruh.DRAMA) "Dramatizace" else "Audiokniha", best.zdroj.label, best.year,
                        best.durationSec?.let(::delkaLabel))
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xs),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // User 2026-12-18: kdo knihu čte, na vlastním řádku pod „Audiokniha · fórum“
                best.peopleLabel()?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            searching -> {
                Text("Hledám, kde je kniha k poslechu…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = Spacing.s))
            }
            else -> Text(
                "Zatím nikde k poslechu — v knihovně, v Rozhlasu, na YouTube ani na fóru.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun VerzeRow(v: KnihaVerze, recommended: Boolean, onPlay: () -> Unit, onDetail: () -> Unit, onSaveToLibrary: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(start = Spacing.l, end = Spacing.xs, top = Spacing.s, bottom = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (v.druh == KnihaDruh.DRAMA) Icons.Rounded.TheaterComedy else Icons.Rounded.Headphones,
            contentDescription = druhLabel(v.druh),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Spacing.xl),
        )
        Column(Modifier.weight(1f).padding(start = Spacing.m)) {
            Text(
                // Kdo čte („namluvil …“ / „hrají …“); neuvádí-li to zdroj, název nahrávky
                v.peopleLabel() ?: when (v.zdroj) {
                    // Tester 2.0.3: kniha z knihovny se žánrem dramatizace (ABS „Rozhlasová dramatizace…“)
                    // je v záložce Dramatizace s ikonou masek — popisek nesmí tvrdit „Audiokniha“.
                    VerzeZdroj.KNIHOVNA -> if (v.druh == KnihaDruh.DRAMA) "Dramatizace z knihovny" else "Audiokniha z knihovny"
                    VerzeZdroj.FORUM -> v.forum?.title ?: "Nahrávka"
                    else -> v.work?.title ?: "Nahrávka"
                },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val tags = listOfNotNull(
                "doporučeno".takeIf { recommended },
                v.takeIf { it.inProgress }?.let { "rozposlouchané ${(it.progress * 100).toInt()}\u00A0%" },
                "dohráno".takeIf { v.finished },
                "úryvek".takeIf { !v.complete },
            )
            Text(
                (listOf(v.year, v.durationSec?.let(::delkaLabel), v.zdroj.label) + tags)
                    .filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (recommended) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Možnosti verze") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Pustit") }, onClick = { menu = false; onPlay() })
                DropdownMenuItem(text = { Text("Kapitoly a podrobnosti") }, onClick = { menu = false; onDetail() })
                onSaveToLibrary?.let { save -> DropdownMenuItem(text = { Text("Přidat do knihovny") }, onClick = { menu = false; save() }) }
            }
        }
    }
}

@Composable
private fun Annotation(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (expanded) Int.MAX_VALUE else 6,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = Spacing.l, vertical = Spacing.m),
    )
}
