package com.github.jankoran90.showlyfin.feature.listen.books.serie

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing

/** Úprava série: název, díly v pořadí (↑ ↓ ✕) a přidat díl názvem knihy. Ukládá [SerieScreen] tlačítkem Uložit. */
@Composable
internal fun SerieEditList(
    edit: SerieViewModel.Edit,
    onRename: (String) -> Unit,
    onMove: (index: Int, by: Int) -> Unit,
    onRemove: (index: Int) -> Unit,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var novy by rememberSaveable { mutableStateOf("") }
    val add = { onAdd(novy); novy = "" }
    LazyColumn(modifier.imePadding(), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
        item {
            OutlinedTextField(
                value = edit.nazev,
                onValueChange = onRename,
                label = { Text("Název série") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
            )
        }
        itemsIndexed(edit.dily, key = { i, d -> "$i|${d.nazev}" }) { i, d ->
            Row(Modifier.fillMaxWidth().padding(start = Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${i + 1}. ${d.nazev}",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onMove(i, -1) }, enabled = i > 0) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Posunout výš")
                }
                IconButton(onClick = { onMove(i, 1) }, enabled = i < edit.dily.lastIndex) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Posunout níž")
                }
                IconButton(onClick = { onRemove(i) }) { Icon(Icons.Rounded.Close, contentDescription = "Vyřadit ze série") }
            }
        }
        item {
            OutlinedTextField(
                value = novy,
                onValueChange = { novy = it },
                label = { Text("Přidat díl (název knihy)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                trailingIcon = { IconButton(onClick = add, enabled = novy.isNotBlank()) { Icon(Icons.Rounded.Add, contentDescription = "Přidat díl") } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.m),
            )
            Text(
                "Tvoje úprava má přednost před databází. Vrátit ji jde v ⋮ na kartě série.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.l),
            )
        }
    }
}
