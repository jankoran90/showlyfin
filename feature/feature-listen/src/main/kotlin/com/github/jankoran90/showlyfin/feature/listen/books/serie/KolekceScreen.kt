package com.github.jankoran90.showlyfin.feature.listen.books.serie

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.serie.Kolekce
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenExpressiveTheme
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow

/**
 * Moje kolekce (user 2026-12-18 15:04–15:06 „vlastní kolekce jako třeba Oddech … kolekce čistě user“): přehled
 * kolekcí → ťuk = knihy v kolekci (ťuk na knihu = detail knihy). Knihy se přidávají z ⋮ v detailu knihy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KolekceScreen(
    library: List<Audiobook>,
    onBack: () -> Unit,
    onOpenKniha: (KnihaSeed) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: KolekceViewModel = hiltViewModel(key = "kolekce"),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { viewModel.load() }
    val all by viewModel.kolekce.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) { message?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); viewModel.consumeMessage() } }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val open = all?.firstOrNull { it.id == openId }
    BackHandler { if (open != null) openId = null else onBack() }
    var dialog by remember { mutableStateOf<NameDialog?>(null) }

    ListenExpressiveTheme {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(open?.nazev ?: "Moje kolekce") },
                    navigationIcon = {
                        IconButton(onClick = { if (open != null) openId = null else onBack() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět")
                        }
                    },
                    actions = {
                        if (open == null) IconButton(onClick = { dialog = NameDialog(null, "") }) { Icon(Icons.Rounded.Add, contentDescription = "Nová kolekce") }
                        else KolekceMenu(onRename = { dialog = NameDialog(open, open.nazev) }, onDelete = { viewModel.delete(open); openId = null })
                    },
                )
            },
        ) { pad ->
            LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
                when {
                    all == null && !failed -> item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(Spacing.l)) }
                    all == null -> item { Hint("Kolekce se nepodařilo načíst. Zkus to za chvíli.") }
                    open != null -> {
                        if (open.knihy.isEmpty()) item { Hint("Kolekce je prázdná. Knihy přidáš v detailu knihy přes ⋮ › Přidat do kolekce.") }
                        itemsIndexed(open.knihy, key = { i, k -> "$i|${k.nazev}|${k.autor}" }) { i, k ->
                            val book = library.firstOrNull { it.id == k.bookId } ?: library.firstOrNull { k.sameBook(it.title, it.author, it.id) }
                            SlovoMediaRow(
                                model = SlovoMediaModel(
                                    title = k.nazev,
                                    subtitle = listOfNotNull(k.autor, "v knihovně".takeIf { book != null }).joinToString(" · "),
                                    coverUrl = book?.coverUrl ?: k.obal,
                                    progress = book?.progress?.toFloat()?.takeIf { it > 0f },
                                    finished = book?.isFinished == true,
                                    placeholder = Icons.Rounded.MenuBook,
                                ),
                                onClick = { onOpenKniha(seedOf(k.nazev, k.autor, book)) },
                                trailing = {
                                    KnihaVKolekciMenu(
                                        canUp = i > 0, canDown = i < open.knihy.lastIndex,
                                        onUp = { viewModel.move(open, i, -1) }, onDown = { viewModel.move(open, i, 1) },
                                        onRemove = { viewModel.remove(open, k) },
                                    )
                                },
                            )
                        }
                    }
                    else -> {
                        if (all!!.isEmpty()) item { Hint("Zatím žádná kolekce. Založ si třeba Oddech přes + nahoře, nebo rovnou z detailu knihy.") }
                        items(all!!, key = { it.id }) { k ->
                            SlovoMediaRow(
                                model = SlovoMediaModel(
                                    title = k.nazev,
                                    subtitle = knih(k.knihy.size),
                                    coverUrl = k.knihy.firstNotNullOfOrNull { kn ->
                                        library.firstOrNull { it.id == kn.bookId }?.coverUrl ?: kn.obal
                                    },
                                    placeholder = Icons.Rounded.CollectionsBookmark,
                                ),
                                onClick = { openId = k.id },
                            )
                        }
                    }
                }
            }
        }
    }
    dialog?.let { d ->
        var text by remember(d) { mutableStateOf(d.name) }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(if (d.kolekce == null) "Nová kolekce" else "Přejmenovat kolekci") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Název") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    if (d.kolekce == null) viewModel.create(text) else viewModel.rename(d.kolekce, text)
                    dialog = null
                }) { Text(if (d.kolekce == null) "Založit" else "Uložit") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Zrušit") } },
        )
    }
}

private data class NameDialog(val kolekce: Kolekce?, val name: String)

@Composable
private fun Hint(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(Spacing.l),
)

@Composable
private fun KolekceMenu(onRename: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Volby kolekce") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Přejmenovat") }, onClick = { open = false; onRename() })
            DropdownMenuItem(text = { Text("Smazat kolekci") }, onClick = { open = false; confirm = true })
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Smazat kolekci?") },
        text = { Text("Knihy zůstanou v knihovně, zmizí jen tenhle seznam.") },
        confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("Smazat") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Zrušit") } },
    )
}

@Composable
private fun KnihaVKolekciMenu(canUp: Boolean, canDown: Boolean, onUp: () -> Unit, onDown: () -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Volby knihy v kolekci") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (canUp) DropdownMenuItem(text = { Text("Posunout výš") }, onClick = { open = false; onUp() })
            if (canDown) DropdownMenuItem(text = { Text("Posunout níž") }, onClick = { open = false; onDown() })
            DropdownMenuItem(text = { Text("Odebrat z kolekce") }, onClick = { open = false; onRemove() })
        }
    }
}

private fun knih(n: Int) = when {
    n == 1 -> "1 kniha"
    n in 2..4 -> "$n knihy"
    else -> "$n knih"
}
