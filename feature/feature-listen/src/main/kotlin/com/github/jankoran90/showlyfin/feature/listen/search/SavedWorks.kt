package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.CoverCard
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Přístup k [SavedWorksStore] z obrazovek (karty Procházet, detail díla, záložka Hry a humor). */
@HiltViewModel
class SavedWorksViewModel @Inject constructor(
    private val store: SavedWorksStore,
    profiles: com.github.jankoran90.showlyfin.core.data.ProfileRepository,
    private val sources: com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository,
) : ViewModel() {
    val works = store.works

    /** Díla z Matyho police (Hry a četba, klíče `typ:ytkniha:…` / `typ:cro:…` v configu dětského profilu),
     *  naposled přidané první — user 2026-12-17 „já ani Nela nevidíme Matyho pohádky, hry přidané přes Matyho polici“. */
    private val matyKeys = profiles.observeAll()
        .map { all ->
            all.firstOrNull { !it.isAdmin }
                ?.let { com.github.jankoran90.showlyfin.core.domain.ProfileConfig.fromJson(it.configJson).visibleForKidsSourceKeys }
                .orEmpty().filter { com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.isWorkKey(it) }.reversed()
        }
        .distinctUntilChanged()
    private val matyTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Znovu načíst Matyho polici (otevření záložky; po výpadku sítě — revize P2). */
    fun refreshMaty() { matyTick.value++ }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val matyWorks: kotlinx.coroutines.flow.StateFlow<List<SourceSearchResult>> = kotlinx.coroutines.flow.combine(matyKeys, matyTick) { k, _ -> k }
        .mapLatest { keys ->
            // Po dávkách 200 jako SavedWorksStore.refreshFromServer (limit serveru, revize P2).
            keys.chunked(200).flatMap { part ->
                runCatching { sources.browseCards(part.map { com.github.jankoran90.showlyfin.data.uploader.model.SavedWorkRef(it.substringAfter(':'), "") }) }
                    .getOrNull().orEmpty().filterNotNull()
            }
        }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())
    fun toggle(work: SourceSearchResult): Boolean? = store.toggle(work)
    val kids get() = store.kids
    fun refresh() = store.refreshFromServer()
    fun remove(work: SourceSearchResult) = store.remove(work)
}

/** Uloží / odebere dílo s krátkým potvrzením; null = dětský profil (záložku Hry a humor nemá, revize P2). */
@Composable
fun rememberWorkSaver(): ((SourceSearchResult) -> Unit)? {
    val vm: SavedWorksViewModel = hiltViewModel(key = "saved-works")
    val ctx = LocalContext.current
    if (vm.kids) return null
    return remember(vm) {
        { w: SourceSearchResult ->
            val msg = when (vm.toggle(w)) {
                true -> "Uloženo do Hry a humor"
                false -> "Odebráno z knihovny"
                null -> "Do knihovny jdou jen rozhlasové hry a humor"
            }
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }
}

/** Klíče uložených děl (ref i název+autor) pro odznak na kartě / stav tlačítka — viz [isSavedIn]. */
@Composable
fun rememberSavedRefs(): Set<String> {
    val vm: SavedWorksViewModel = hiltViewModel(key = "saved-works")
    val works by vm.works.collectAsStateWithLifecycle()
    return remember(works) { works.flatMapTo(HashSet()) { listOfNotNull(it.ref, SavedWorksStore.identity(it)?.let { id -> "id:$id" }) } }
}

/** Je dílo mezi uloženými (podle ref, nebo název+autor, když se ref změnil). */
fun isSavedIn(keys: Set<String>, w: SourceSearchResult): Boolean =
    w.ref in keys || SavedWorksStore.identity(w)?.let { "id:$it" in keys } == true

/** Tlačítko v detailu hry / humoru: „Do knihovny“ ↔ „V knihovně“. */
@Composable
fun SaveWorkChip(work: SourceSearchResult, modifier: Modifier = Modifier) {
    if (!SavedWorksStore.canSave(work)) return
    val saved = isSavedIn(rememberSavedRefs(), work)
    val toggle = rememberWorkSaver() ?: return
    FilterChip(
        selected = saved,
        onClick = { toggle(work) },
        label = { Text(if (saved) "V knihovně" else "Do knihovny") },
        leadingIcon = {
            Icon(if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(Spacing.l))
        },
        modifier = modifier.padding(horizontal = Spacing.l),
    )
}

/**
 * Záložka Domů › Hry a humor: uložené rozhlasové hry a humor v mřížce, nahoře Vše · Hry · Humor.
 * Ťuk = detail díla, podržení = odebrat z knihovny (s potvrzením). Počet sloupců jako Procházet (Nastavení › Hledání).
 */
private const val MATY = "maty"

@Composable
fun SavedWorksContent(onOpenWork: (SourceSearchResult) -> Unit, modifier: Modifier = Modifier) {
    val vm: SavedWorksViewModel = hiltViewModel(key = "saved-works")
    val works by vm.works.collectAsStateWithLifecycle()
    val maty by vm.matyWorks.collectAsStateWithLifecycle()
    LaunchedEffect(vm, works.isNotEmpty()) { vm.refresh(); vm.refreshMaty() }
    val toggle = rememberWorkSaver()
    val ctx = LocalContext.current
    val columns = remember { SearchPrefs.browseColumns(ctx) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    // Podržení neodebírá hned (user 2026-12-15 14:19: „dlouhý stisk odebral z knihovny, to nechci“) → potvrzení.
    var removing by remember { mutableStateOf<SourceSearchResult?>(null) }
    removing?.let { w ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Odebrat z knihovny?") },
            text = { Text(w.title) },
            confirmButton = { TextButton(onClick = { removing = null; vm.remove(w) }) { Text("Odebrat") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Ponechat") } },
        )
    }
    if (works.isEmpty() && maty.isEmpty()) {
        Box(modifier.fillMaxSize().padding(Spacing.xl), contentAlignment = Alignment.Center) {
            Text(
                "Zatím tu nic není. Rozhlasovou hru nebo humor uložíš v Hledat › Procházet podržením karty, " +
                    "nebo v detailu díla tlačítkem Do knihovny.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    // Police se vyprázdnila (synchronizace z jiného zařízení) → zpět na Vše (revize P2).
    LaunchedEffect(maty.isEmpty()) { if (maty.isEmpty() && filter == MATY) filter = null }
    val hasBoth = works.any { it.kat == SavedWorksStore.KAT_HRY } && works.any { it.kat == SavedWorksStore.KAT_HUMOR }
    // „Maty“ = co má Maty na polici (jen k prohlížení a poslechu; odebírá se v Matyho polici, ne tady).
    val shown = when {
        filter == MATY -> maty
        filter == null && works.isEmpty() -> maty
        filter == null || !hasBoth -> works
        else -> works.filter { it.kat == filter }
    }
    val chips = buildList {
        add(null to "Vše")
        if (hasBoth) { add(SavedWorksStore.KAT_HRY to "Hry"); add(SavedWorksStore.KAT_HUMOR to "Humor") }
        if (maty.isNotEmpty()) add(MATY to "Maty ${maty.size}")
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
        if (chips.size > 1) item(key = "filter") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l, vertical = Spacing.s),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                chips.forEach { (k, label) ->
                    FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(label) })
                }
            }
        }
        items(shown.chunked(columns), key = { row -> row.first().ref }) { row ->
            CardGridRow(row, columns) { w, m ->
                    CoverCard(
                        title = w.title,
                        subtitle = w.subtitle?.takeIf { it.isNotBlank() },
                        imageUrl = w.thumbnail,
                        onClick = { onOpenWork(w) },
                        onLongClick = { if (toggle != null && filter != MATY && works.isNotEmpty()) removing = w },
                        modifier = m,
                        placeholder = Icons.Rounded.TheaterComedy,
                        titleLines = if (columns == 2) 3 else 2,
                        subtitleLines = if (columns == 2) 2 else 1,
                    )
            }
        }
    }
}
