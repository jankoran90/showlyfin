package com.github.jankoran90.showlyfin.feature.listen.books.autor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.bezDiakritiky
import com.github.jankoran90.showlyfin.feature.listen.kit.FilterChipSpec
import com.github.jankoran90.showlyfin.feature.listen.kit.SlovoFilterBar
import com.github.jankoran90.showlyfin.feature.listen.kit.SortOption
import com.github.jankoran90.showlyfin.feature.listen.kit.TOGGLE_ON
import com.github.jankoran90.showlyfin.feature.listen.kit.rememberFilterBarState
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenExpressiveTheme
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow
import com.github.jankoran90.showlyfin.feature.listen.ui.SourceHero
import java.text.Collator
import java.util.Locale

private const val VSE = "vse"
private const val SORT_YEAR = "rok"
private const val SORT_TITLE = "nazev"

/**
 * FOLIANT (SHW-125) F4 / AU1 — stránka autora: foto, jméno, roky, životopis, počty; pod tím jeho knihy
 * s odznaky verzí 🎧/🎭, výchozí jen Dostupné (čip Vše ukáže i nedostupné zašedlé), řazení rok / název
 * (paměť lišty jako všude, klíč „autor“). Ťuk na knihu = detail knihy; zašedlá kniha → hledání na fóru (AU1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutorScreen(
    name: String,
    library: List<Audiobook>,
    onBack: () -> Unit,
    onOpenBook: (KnihaSeed) -> Unit,
    modifier: Modifier = Modifier,
    /** Katalog #20 AU1: ▶ u nahrávky z fóra v hledání nedostupné knihy; null = jen Uložit / otevřít kartu. */
    onPlayForum: ((com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording) -> Unit)? = null,
    viewModel: AutorViewModel = hiltViewModel(key = "autor-$name"),
) {
    BackHandler(onBack = onBack)
    LaunchedEffect(name) { viewModel.load(name, library) }
    val st by viewModel.state.collectAsStateWithLifecycle()
    // Tester 2.0.3: „Krakatit“ zadaný u Čapka zůstal u Steinbecka → paměť lišty zvlášť pro každého autora
    // a hledaný text se nepamatuje vůbec (patří jen k právě otevřené kartě).
    val bar = rememberFilterBarState("autor:${bezDiakritiky(name.trim())}", defaultSort = SORT_YEAR, rememberQuery = false)
    val showAll = bar.value(VSE) == TOGGLE_ON
    // Čapek pod 3 s: filtr + řazení s collatorem jen při změně knih / lišty, ne při každém překreslení.
    val collator = remember { Collator.getInstance(Locale("cs")) }
    val books = st.books
    val sort = bar.sort
    val query = bar.query
    val shown = remember(books, showAll, sort, query) {
        books.filter { showAll || it.available }.let { list ->
            if (sort == SORT_TITLE) list.sortedWith(compareBy(collator) { it.title })
            else list.sortedWith(compareBy<AutorKniha> { it.year ?: Int.MAX_VALUE }.thenBy(collator) { it.title })
        }.let { list ->
            // Bez diakritiky jako jinde v hledání: „vychod“ najde „Na východ od ráje“.
            val q = bezDiakritiky(query.trim())
            if (q.isEmpty()) list else list.filter { bezDiakritiky(it.title).contains(q) }
        }
    }
    val info = st.info
    // Katalog #25 OP6: počet „k poslechu“ = stejné číslo jako Hledat (server k_poslechu), jinak spočítané z karet.
    // N101 (tester 2.0.35, Čapek 26 vs 24): po načtení karet = počet z karet, ať hlavička sedí se seznamem pod filtrem
    // (stránka slučuje verze a schová kusy YouTube knih, server je počítá zvlášť). Serverové číslo jen během načítání.
    val availableCount = remember(books, st.info, st.loading) {
        val local = books.count { it.available }
        if (!st.loading && books.isNotEmpty()) local else st.info?.playableCount ?: local
    }
    // Tester 2.0.37 (P2): totéž číslo pak ukáže autor v Hledat (AutorPocty); jen úplné načtení (bez výpadku fóra).
    LaunchedEffect(name, availableCount, st.loading, st.forumFailed) {
        if (!st.loading && !st.forumFailed && books.isNotEmpty()) AutorPocty.put(name, availableCount)
    }
    // AU1: nedostupná kniha → rovnou hledání na fóru s Uložit do knihovny (ne až v kartě knihy).
    var hledat by remember { mutableStateOf<AutorKniha?>(null) }
    hledat?.let { k -> AutorHledatSheet(k, onDismiss = { hledat = null }, onOpenBook = onOpenBook, onPlayForum = onPlayForum) }

    ListenExpressiveTheme {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět") } },
                    // N58: autor do Knihovny (user 20. 12.)
                    actions = {
                        com.github.jankoran90.showlyfin.feature.listen.search.SavePersonButton(
                            cid = com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowseViewModel.AUTHOR_PREFIX + name,
                            name = info?.name ?: name,
                            photo = info?.photo,
                        )
                    },
                )
            },
        ) { pad ->
            LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
                item {
                    SourceHero(coverUrl = info?.photo, title = info?.name ?: name, subtitle = null, placeholder = Icons.Rounded.Person) {
                        val life = listOfNotNull(info?.nation, info?.years).joinToString(", ")
                        if (life.isNotBlank()) Text(life, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val a = st.books.sumOf { it.audio }
                        val d = st.books.sumOf { it.drama }
                        // Tester: než se knihy načtou, svítilo ~1 s „0 knih k poslechu“ → při načítání se nula neukáže (načítání ukazuje proužek níž)
                        if ((!st.loading && !st.forumFailed) || availableCount > 0) Text(
                            listOfNotNull(
                                "${knih(availableCount)} k poslechu",
                                st.books.size.takeIf { it > availableCount }?.let { "celkem ${knih(it)}" },
                                a.takeIf { it > 0 }?.let { "🎧 $it" },
                                d.takeIf { it > 0 }?.let { "🎭 $it" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                info?.bio?.let { bio -> item { Bio(bio) } }
                item {
                    SlovoFilterBar(
                        state = bar,
                        // Počet ukazuje lišta vlevo; číslo v čipu se s ním rozcházelo (tester F4: Milne 9 vs 10).
                        // Tester ZD3: „Vše“ vypadalo stejně pro jen dostupné i všechny → čip říká, co přidá.
                        // Katalog #25 OP5 (AU1): místo přepínače „I nedostupné“ volba Dostupné / Vše ve stejné liště.
                        chips = listOf(
                            FilterChipSpec(
                                VSE, "Rozsah",
                                choices = listOf(null to "Dostupné", TOGGLE_ON to (if (st.books.size > availableCount) "Vše ${st.books.size}" else "Vše")),
                            ),
                        ),
                        sorts = listOf(SortOption(SORT_YEAR, "Rok"), SortOption(SORT_TITLE, "Název")),
                        searchHint = "Hledat v knihách autora",
                        count = shown.size.takeIf { !st.loading || it > 0 },
                    )
                }
                if (st.forumFailed && !st.loading) item {
                    // N57: výpadek fóra nahlas — dřív to vypadalo, že autor nemá nic k poslechu.
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Fórum neodpovědělo, knihy z něj chybí.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::retryForum) { Text("Zkusit znovu") }
                    }
                }
                // Měření 2.0.20 (P3): po zmizení proužku seznam poskočil nahoru → místo zůstává, proužek jen zprůhlední.
                item {
                    val m = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)
                    if (st.loading || st.forumLoading) LinearProgressIndicator(m)
                    else LinearProgressIndicator(progress = { 0f }, modifier = m.alpha(0f)) // statický, neanimuje
                }
                items(shown, key = { "${it.title}|${it.year}" }) { k ->
                    SlovoMediaRow(
                        model = SlovoMediaModel(
                            title = k.title,
                            subtitle = listOfNotNull(
                                k.year?.toString(),
                                k.audio.takeIf { it > 0 }?.let { "🎧 $it" },
                                k.drama.takeIf { it > 0 }?.let { "🎭 $it" },
                                "zatím nikde k poslechu".takeIf { !k.available },
                            ).joinToString(" · "),
                            coverUrl = k.cover,
                            placeholder = Icons.Rounded.MenuBook,
                        ),
                        onClick = { if (k.available) onOpenBook(k.seed) else hledat = k },
                        modifier = Modifier.alpha(if (k.available) 1f else 0.5f),
                        trailing = if (k.available) null else ({
                            IconButton(onClick = { hledat = k }) { Icon(Icons.Rounded.Search, contentDescription = "Hledat nahrávku na fóru") }
                        }),
                    )
                }
                if (!st.loading && !st.forumLoading && shown.isEmpty()) item {
                    Text(
                        when {
                            st.forumFailed && !showAll -> "Mimo fórum nic k poslechu. Čip Vše ukáže všechny jeho knihy."
                            showAll || st.books.isEmpty() -> "Od autora zatím nic nenacházím."
                            else -> "Nic k poslechu. Čip Vše ukáže všechny jeho knihy."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.l),
                    )
                }
            }
        }
    }
}

private fun knih(n: Int) = when {
    n == 1 -> "1 kniha"
    n in 2..4 -> "$n knihy"
    else -> "$n knih"
}

@Composable
private fun Bio(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = Spacing.l, vertical = Spacing.s)) {
        // Tester F4: životopis končil prázdným řádkem a „…“ → oříznout okraje a zdvojené prázdné řádky.
        val clean = remember(text) { text.trim().replace(Regex("\\n\\s*\\n+"), "\n") }
        Text(clean, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        if (!expanded) Text("Číst víc", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
