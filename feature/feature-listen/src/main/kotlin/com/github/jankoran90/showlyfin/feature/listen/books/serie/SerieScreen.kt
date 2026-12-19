package com.github.jankoran90.showlyfin.feature.listen.books.serie

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenExpressiveTheme
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow
import com.github.jankoran90.showlyfin.feature.listen.ui.SourceHero

/**
 * Karta série (user 2026-12-18 14:30 „karta série všech dílů“): všechny díly v pořadí z databáze nebo podle
 * userovy úpravy, u každého kde je k poslechu (knihovna, fórum, YouTube); ťuk = detail knihy, který najde všechny
 * verze. ⋮ Upravit sérii (název, pořadí, přidat, vyřadit), Vrátit podle databáze / Smazat sérii.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SerieScreen(
    id: String,
    nazev: String,
    library: List<Audiobook>,
    onBack: () -> Unit,
    onOpenKniha: (KnihaSeed) -> Unit,
    modifier: Modifier = Modifier,
    /** Proklik jména autora na jeho stránku (user 18:29 „ze série nejde proklik na autora“). */
    onOpenPerson: ((String, String) -> Unit)? = null,
    /** Díl z knihovny: rovnou přehrát (user 2026-12-18 „u dostupného dílu přímo Přehrát“); null = jen otevřít. */
    onPlayBook: ((itemId: String) -> Unit)? = null,
    viewModel: SerieViewModel = hiltViewModel(key = "serie-$id"),
) {
    val ctx = LocalContext.current
    LaunchedEffect(id) { viewModel.load(id, force = true) }   // revize P2: po úpravě jinde čerstvá
    val st by viewModel.state.collectAsStateWithLifecycle()
    BackHandler { if (st.edit != null) viewModel.cancelEdit() else onBack() }
    LaunchedEffect(st.message) { st.message?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); viewModel.consumeMessage() } }
    LaunchedEffect(st.deleted) { if (st.deleted) onBack() }
    val s = st.serie

    ListenExpressiveTheme {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { if (st.edit != null) Text("Úprava série") },
                    navigationIcon = {
                        if (st.edit != null) IconButton(onClick = viewModel::cancelEdit) { Icon(Icons.Rounded.Close, contentDescription = "Zahodit úpravu") }
                        else IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět") }
                    },
                    actions = {
                        when {
                            st.edit != null -> TextButton(onClick = viewModel::save, enabled = !st.saving) {
                                Icon(Icons.Rounded.Check, contentDescription = null)
                                Text("Uložit", modifier = Modifier.padding(start = Spacing.xs))
                            }
                            s != null -> SerieMenu(s, onEdit = viewModel::startEdit, onReset = viewModel::reset)
                        }
                    },
                )
            },
        ) { pad ->
            val edit = st.edit
            if (edit != null && s != null) {
                SerieEditList(
                    edit = edit,
                    onRename = viewModel::rename,
                    onMove = viewModel::move,
                    onRemove = viewModel::remove,
                    onAdd = viewModel::add,
                    modifier = Modifier.fillMaxSize().padding(pad),
                )
                return@Scaffold
            }
            LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
                val own = s?.dily.orEmpty().map { it.inLibrary(s!!.nazev, library) }
                item {
                    // Obal prvního dílu, který obal má (z knihovny, jinak z Databáze knih / fóra), jinak obal série.
                    val cover = s?.let { x -> x.dily.indices.firstNotNullOfOrNull { own[it]?.coverUrl ?: x.dily[it].obal } ?: x.obal }
                    SourceHero(coverUrl = cover, title = s?.nazev ?: nazev, subtitle = null, placeholder = Icons.Rounded.LibraryBooks) {
                        if (s != null) {
                            val ready = s.dily.indices.count { own[it] != null || s.dily[it].forum > 0 || s.dily[it].youtube }
                            com.github.jankoran90.showlyfin.feature.listen.kit.CreditsLine(
                                com.github.jankoran90.showlyfin.feature.listen.kit.CreditRole.AUTHOR,
                                com.github.jankoran90.showlyfin.feature.listen.kit.splitPeople(s.autor),
                                onOpenPerson,
                                showLabel = false, textAlign = TextAlign.Center, maxLines = 1,
                                trailing = " ›".takeIf { onOpenPerson != null },
                            )
                            Text(
                                listOfNotNull(
                                    dilu(s.dily.size),
                                    "$ready k poslechu".takeIf { ready > 0 },
                                    "tvoje úprava".takeIf { s.upraveno || s.userSerie },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                if (st.loading && s == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)) }
                if (st.failed && s == null) item {
                    Text(
                        "Sérii se nepodařilo načíst. Zkus to za chvíli.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.l),
                    )
                }
                if (s != null) itemsIndexed(s.dily, key = { i, d -> "$i|${d.nazev}" }) { i, d ->
                    val book = own[i]
                    val where = listOfNotNull(
                        book?.let { if (it.isFinished) "v knihovně · dohráno" else if (it.progress > 0) "v knihovně · ${(it.progress * 100).toInt()} %" else "v knihovně" },
                        "fórum".takeIf { d.forum > 0 },
                        "YouTube".takeIf { d.youtube },
                    )
                    val available = where.isNotEmpty()
                    SlovoMediaRow(
                        model = SlovoMediaModel(
                            title = "${d.n}. ${shortDil(d.nazev, s.nazev)}",
                            subtitle = where.joinToString(" · ").ifBlank { "hledat, kde je k poslechu" },
                            coverUrl = book?.coverUrl ?: d.obal,
                            progress = book?.progress?.toFloat()?.takeIf { it > 0f },
                            finished = book?.isFinished == true,
                            placeholder = Icons.Rounded.MenuBook,
                        ),
                        onClick = { onOpenKniha(seedOf(d.nazev, d.autor ?: s.autor, book)) },
                        modifier = Modifier.alpha(if (available) 1f else 0.6f),
                        // Dostupný díl = Přehrát (z knihovny hned, jinak detail knihy, který doporučenou verzi sám pustí);
                        // nedostupný = lupa „hledat, kde je k poslechu“ (ťuk na řádek otevře detail jako dosud).
                        trailing = {
                            if (available) IconButton(onClick = {
                                if (book != null && onPlayBook != null) onPlayBook(book.id)
                                else onOpenKniha(seedOf(d.nazev, d.autor ?: s.autor, book).copy(autoPlay = System.currentTimeMillis()))
                            }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Přehrát", tint = MaterialTheme.colorScheme.primary)
                            } else Icon(Icons.Rounded.Search, contentDescription = "Hledat nahrávku")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SerieMenu(s: Serie, onEdit: () -> Unit, onReset: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    // Prohlídka 19. 12. (P2): smazání / zahození úprav jedním ťukem bez potvrzení — jako u kolekcí se zeptat.
    var confirm by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Volby série") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Upravit sérii") }, onClick = { open = false; onEdit() })
            when {
                s.userSerie -> DropdownMenuItem(text = { Text("Smazat sérii") }, onClick = { open = false; confirm = true })
                s.upraveno -> DropdownMenuItem(text = { Text("Vrátit podle databáze") }, onClick = { open = false; confirm = true })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(if (s.userSerie) "Smazat sérii?" else "Vrátit podle databáze?") },
        text = {
            Text(
                if (s.userSerie) "Knihy zůstanou v knihovně, zmizí jen tahle série a její pořadí."
                else "Tvoje úpravy série (pořadí, přidané a vyřazené díly) se zahodí.",
            )
        },
        confirmButton = { TextButton(onClick = { confirm = false; onReset() }) { Text(if (s.userSerie) "Smazat" else "Vrátit") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Zrušit") } },
    )
}

internal fun dilu(n: Int) = when {
    n == 1 -> "1 díl"
    n in 2..4 -> "$n díly"
    else -> "$n dílů"
}
