package com.github.jankoran90.showlyfin.feature.listen.books.parovani

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.kniha.KPotvrzeni
import com.github.jankoran90.showlyfin.data.uploader.kniha.KnihyDbRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * FOLIANT F5 / ID1 — fronta K potvrzení: nahrávky z fóra, u kterých server neví jistě, ke které knize patří
 * (sedí autor, ale název jen částečně, nebo víc kandidátů). Nic nejistého se nepřiřadí samo — ťuk na správnou
 * knihu, nebo ✕ „k žádné“. Řádek v Zdroje a účty, seznam v listu (bez nové obrazovky).
 */
@HiltViewModel
class KPotvrzeniViewModel @Inject constructor(private val repo: KnihyDbRepository) : ViewModel() {
    private val _items = MutableStateFlow<List<KPotvrzeni>>(emptyList())
    val items: StateFlow<List<KPotvrzeni>> = _items.asStateFlow()

    fun load() {
        viewModelScope.launch { repo.queue()?.let { _items.value = it } }
    }

    /** Odebere z fronty hned (server rozhodnutí uloží); při chybě se položka vrátí. */
    fun decide(item: KPotvrzeni, kniha: String?) {
        _items.update { list -> list.filterNot { it.id == item.id } }
        viewModelScope.launch {
            if (!repo.confirm(item.id, kniha)) _items.update { list -> if (list.any { it.id == item.id }) list else listOf(item) + list }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KPotvrzeniRow(modifier: Modifier = Modifier, vm: KPotvrzeniViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.load() }
    if (items.isEmpty() && !open) return
    ListItem(
        modifier = modifier.clickable { open = true },
        leadingContent = { Icon(Icons.Rounded.Link, contentDescription = null) },
        headlineContent = { Text("K potvrzení") },
        supportingContent = { Text(pocet(items.size) + " z fóra: ke které knize patří?") },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
    )
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            Text(
                "K potvrzení",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            )
            if (items.isEmpty()) {
                Text("Vše potvrzeno.", modifier = Modifier.padding(Spacing.l))
            }
            LazyColumn {
                items(items, key = { it.id }) { item ->
                    KPotvrzeniItem(item, onPick = { vm.decide(item, it) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun KPotvrzeniItem(item: KPotvrzeni, onPick: (String?) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.m)) {
        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val about = listOfNotNull(item.author, item.interpret?.let { "namluvil $it" }, item.kind, item.year).joinToString(" · ")
        if (about.isNotBlank()) {
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.padding(top = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            item.candidates.forEach { c ->
                OutlinedButton(onClick = { onPick(c.kniha) }, modifier = Modifier.fillMaxWidth()) {
                    Text(listOfNotNull(c.title, c.year).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onPick(null) }) {
                    Icon(Icons.Rounded.Close, contentDescription = null)
                    Text("Nepatří k žádné", modifier = Modifier.padding(start = Spacing.xs))
                }
            }
        }
    }
}

private fun pocet(n: Int): String = when {
    n == 1 -> "1 nahrávka"
    n in 2..4 -> "$n nahrávky"
    else -> "$n nahrávek"
}
