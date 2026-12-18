package com.github.jankoran90.showlyfin.feature.listen.books.serie

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.serie.KolekceKniha
import com.github.jankoran90.showlyfin.data.uploader.serie.Serie

/**
 * ⋮ v detailu knihy: Přidat do kolekce… / Zařadit do série… / Vyřadit ze série (user 2026-12-18 15:04 „dovolit
 * přidat do série nebo upravit série“, kolekce čistě userovy). Dialogy i hlášky řeší tenhle soubor sám.
 */
@Composable
fun KnihaSerieMenu(vm: KnihaSerieViewModel, title: String, author: String?, cover: String?, bookId: String?) {
    val ctx = LocalContext.current
    val st by vm.state.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var kolekceOpen by remember { mutableStateOf(false) }
    var serieOpen by remember { mutableStateOf(false) }
    LaunchedEffect(st.message) {
        st.message?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); vm.consumeMessage() }
    }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Další volby knihy") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Přidat do kolekce…") }, onClick = { menu = false; vm.loadKolekce(); kolekceOpen = true })
            DropdownMenuItem(
                text = { Text(if (st.serie == null) "Zařadit do série…" else "Přesunout do jiné série…") },
                onClick = { menu = false; serieOpen = true },
            )
            st.serie?.let { s ->
                DropdownMenuItem(text = { Text("Vyřadit ze série ${s.nazev}") }, onClick = { menu = false; vm.removeFromSerie(title, author) })
            }
        }
    }
    if (kolekceOpen) {
        val kniha = KolekceKniha(title, author, obal = cover, bookId = bookId)
        KolekceDialog(vm, kniha, onDismiss = { kolekceOpen = false })
    }
    if (serieOpen) ZaraditDialog(vm, st, title, author, onDismiss = { serieOpen = false })
}

@Composable
private fun KolekceDialog(vm: KnihaSerieViewModel, kniha: KolekceKniha, onDismiss: () -> Unit) {
    val kolekce by vm.kolekce.collectAsStateWithLifecycle()
    var nova by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Přidat do kolekce") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when {
                    kolekce == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    kolekce!!.isEmpty() -> Text(
                        "Zatím žádná kolekce. Založ první, třeba Oddech.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                kolekce.orEmpty().forEach { k ->
                    val member = k.knihy.any { it.sameBook(kniha.nazev, kniha.autor, kniha.bookId) }
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.setInKolekce(k, kniha, !member) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = member, onCheckedChange = { vm.setInKolekce(k, kniha, it) })
                        Text("${k.nazev} (${k.knihy.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                OutlinedTextField(
                    value = nova,
                    onValueChange = { nova = it },
                    label = { Text("Nová kolekce") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.s),
                )
            }
        },
        confirmButton = {
            if (nova.isNotBlank()) TextButton(onClick = { vm.newKolekce(nova, kniha); nova = "" }) { Text("Založit a přidat") }
            else TextButton(onClick = onDismiss) { Text("Hotovo") }
        },
        dismissButton = { if (nova.isNotBlank()) TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

@Composable
private fun ZaraditDialog(vm: KnihaSerieViewModel, st: KnihaSerieViewModel.State, title: String, author: String?, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Serie?>(null) }
    var pos by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(picked?.let { "Do série ${it.nazev}" } ?: "Zařadit do série") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                val p = picked
                if (p == null) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it; vm.searchSerie(it) },
                        label = { Text("Název série") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (st.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = Spacing.s))
                    st.found.forEach { s ->
                        Column(
                            Modifier.fillMaxWidth().clickable { picked = s; pos = (s.pocet + 1).toString() }
                                .padding(vertical = Spacing.s),
                        ) {
                            Text(s.nazev, style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOfNotNull(s.autor, "${s.pocet} dílů").joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (query.trim().length >= 3 && !st.searching && st.found.isEmpty()) Text(
                        "Taková série zatím není. Můžeš ji založit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.s),
                    )
                } else {
                    Text("Kolikátý je to díl? Série má teď ${p.pocet} dílů.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = pos,
                        onValueChange = { v -> pos = v.filter(Char::isDigit).take(3) },
                        label = { Text("Pořadí") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().padding(top = Spacing.s),
                    )
                }
            }
        },
        confirmButton = {
            val p = picked
            when {
                p != null -> TextButton(onClick = {
                    vm.addToSerie(p, pos.toIntOrNull() ?: (p.pocet + 1), title, author); onDismiss()
                }) { Text("Zařadit") }
                query.trim().length >= 3 -> TextButton(onClick = { vm.newSerie(query, title, author); onDismiss() }) {
                    Text("Založit sérii „${query.trim()}“", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                else -> Unit
            }
        },
        dismissButton = { TextButton(onClick = { if (picked != null) picked = null else onDismiss() }) { Text(if (picked != null) "Zpět" else "Zrušit") } },
    )
}
