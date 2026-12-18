package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.github.jankoran90.showlyfin.core.ui.CoverCard
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseCategory
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseFacet
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult

/**
 * Prázdné Hledat = seznam kategorií mluveného slova (police s „Vše ›“); nad nimi nedávná hledání jako chipy.
 * Klep na kategorii otevře [SpokenCategoryContent] v téže obrazovce (lišta pak hledá jen v kategorii).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SpokenBrowseHome(
    home: SpokenBrowseViewModel.Home,
    recent: List<String>,
    shelf: Int,
    onPickRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
    onOpenCategory: (BrowseCategory) -> Unit,
    onOpenWork: (SourceSearchResult) -> Unit,
    onOpenActor: (String) -> Unit,
    onOpenActors: () -> Unit,
    onRetry: () -> Unit,
    onFilter: (String) -> Unit,
    /** „Pro děti“ v liště jen mimo dětský profil (revize 2026-12-17). */
    showForKids: Boolean = true,
    /** F7: nad procházením „Naposledy otevřené“ a „Zkus“ (Hledat všude). */
    header: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {},
    /** false = kategorie jako kompaktní čipy s počtem (F7 „místo starých polic“), true = police s obaly. */
    shelves: Boolean = true,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
        header()
        if (!shelves && home.categories.isNotEmpty()) {
            item(key = "browse-h") {
                Text("Procházet", style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = Spacing.l, top = Spacing.m, bottom = Spacing.xs))
            }
        }
        item(key = "filters") { SpokenHomeFilterBar(onFilter, showForKids) }
        if (!shelves && home.categories.isNotEmpty()) item(key = "cat-chips") {
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                home.categories.forEach { c ->
                    AssistChip(onClick = { onOpenCategory(c) }, label = { Text("${c.title} ${c.count}") })
                }
            }
        }
        if (recent.isNotEmpty()) {
            item(key = "recent-h") {
                Row(
                    Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.s, top = Spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Nedávná hledání", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearRecent) { Text("Vymazat") }
                }
            }
            item(key = "recent-chips") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    recent.forEach { q ->
                        InputChip(
                            selected = false,
                            onClick = { onPickRecent(q) },
                            label = { Text(q) },
                            trailingIcon = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Odebrat „$q“",
                                    modifier = Modifier.size(Spacing.l).clickable { onRemoveRecent(q) },
                                )
                            },
                        )
                    }
                }
            }
        }
        when {
            home.categories.isEmpty() && home.loading -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(Spacing.xxl), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            home.categories.isEmpty() && home.failed -> item(key = "failed") {
                Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Kategorie se nepodařilo načíst.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onRetry) { Text("Zkusit znovu") }
                    }
                }
            }
        }
        if (home.actors.isNotEmpty()) {
            item(key = "actors-h") { ShelfHeader(com.github.jankoran90.showlyfin.feature.listen.kit.PEOPLE_INDEX_LABEL, null, false, onOpenActors) }
            item(key = "actors") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    home.actors.forEach { a ->
                        AssistChip(onClick = { onOpenActor(a.title) }, label = { Text("${a.title} ${a.count}") })
                    }
                }
            }
        }
        if (home.loadingMore) item(key = "more") {
            Text(
                "Doplňuji rozhlasové hry, četbu a pohádky z YouTube…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs),
            )
        }
        if (shelves) home.categories.forEach { c ->
            item(key = "h-" + c.id) { ShelfHeader(c.title, c.count, false) { onOpenCategory(c) } }
            item(key = "s-" + c.id) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Spacing.l),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    items(c.preview.take(shelf), key = { it.ref }) { w ->
                        WorkCard(w, Modifier.width(CoverSize.card)) { onOpenWork(w) }
                    }
                }
            }
        }
    }
}

/** Jedna kategorie: lišta filtrů ([SpokenFilterBar]) a díla v mřížce. */
@Composable
internal fun SpokenCategoryContent(
    state: SpokenBrowseViewModel.Category,
    onGenre: (String?) -> Unit,
    onTopic: (String?) -> Unit,
    onDecade: (String?) -> Unit,
    onYears: (Int?, Int?) -> Unit,
    onActor: (String?) -> Unit,
    onKind: (String?) -> Unit,
    onSort: (BrowseSort) -> Unit,
    onOpenWork: (SourceSearchResult) -> Unit,
    onRetry: () -> Unit,
    /** Stránka herce / autora: knihy z Audioteky (null = neukazovat). */
    onOpenAudioteka: ((com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook) -> Unit)? = null,
    autoSheet: String? = null,
    onAutoSheet: () -> Unit = {},
    /** Přepínač „Pro děti“ (null = neukazovat, dětský profil). */
    onForKids: ((Boolean) -> Unit)? = null,
) {
    val columns = browseGridColumns()
    val ctx = LocalContext.current
    val scrollTop = remember { SearchPrefs.browseScrollTop(ctx) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val showTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 3 } }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
        if (onOpenAudioteka != null && state.audioteka.isNotEmpty()) item(key = "audioteka") {
            com.github.jankoran90.showlyfin.feature.listen.audioteka.AtShelf(
                com.github.jankoran90.showlyfin.data.uploader.audioteka.AtSection("lector", "", "Z Audioteky", state.audioteka),
                onOpenAudioteka,
                Modifier.padding(horizontal = Spacing.s),
            )
        }
        item(key = "filters") {
            SpokenFilterBar(state, onKind, onGenre, onTopic, onActor, onDecade, onYears, onSort, autoSheet, onAutoSheet, onForKids)
        }
        when {
            state.failed && state.results.isEmpty() -> item(key = "failed") {
                Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Nepodařilo se načíst.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onRetry) { Text("Zkusit znovu") }
                    }
                }
            }
            !state.loading && state.results.isEmpty() -> item(key = "empty") {
                Text(
                    when {
                        state.searchFallback && state.query.trim() == state.title.trim() -> "„${state.title}“ v katalogu nemá vlastní stránku a hledání jména nic nenašlo."
                        state.query.isNotBlank() -> "V kategorii nic pro „${state.query.trim()}“."
                        else -> "Tady teď nic není."
                    },
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(Spacing.xxl),
                )
            }
            else -> items(state.results.chunked(columns), key = { r -> "w" + r.first().ref }) { r ->
                CardGridRow(r, columns) { w, m -> WorkCard(w, m, if (columns == 2) 3 else 2) { onOpenWork(w) } }
            }
        }
    }
    if (scrollTop && showTop) SmallFloatingActionButton(
        onClick = { scope.launch { listState.animateScrollToItem(0) } },
        modifier = Modifier.align(Alignment.BottomEnd)
            .padding(end = Spacing.l, bottom = Spacing.miniPlayerReserve + Spacing.s),
    ) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Nahoru") }
    }
}

@Composable
internal fun WorkCard(w: SourceSearchResult, modifier: Modifier, titleLines: Int = 2, onClick: () -> Unit) {
    // FOLIANT C3: podržení = nabídka (Otevřít, Uložit / Odebrat), nikdy tichá akce.
    val save = if (SavedWorksStore.canSave(w)) rememberWorkSaver() else null
    val saved = save != null && isSavedIn(rememberSavedRefs(), w)
    val ctx = LocalContext.current
    val aboutLines = remember { SearchPrefs.browseAboutLines(ctx) }
    var menu by remember { mutableStateOf(false) }
    if (menu) WorkActionSheet(
        work = w,
        saved = saved,
        onOpen = { menu = false; onClick() },
        onToggleSave = save?.let { s -> { menu = false; s(w) } },
        onDismiss = { menu = false },
    )
    CoverCard(
        title = w.title,
        subtitle = w.subtitle?.takeIf { it.isNotBlank() },
        imageUrl = w.thumbnail,
        onClick = onClick,
        onLongClick = { menu = true },
        modifier = modifier,
        placeholder = Icons.Rounded.TheaterComedy,
        titleLines = titleLines,
        subtitleLines = if (titleLines > 2) 2 else 1,
        description = w.about?.takeIf { it.isNotBlank() },
        descriptionLines = aboutLines,
        overlay = if (saved) ({
            Icon(
                Icons.Rounded.BookmarkAdded,
                contentDescription = "V knihovně",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xs),
            )
        }) else null,
    )
}

/** Rejstřík herců a čtenářů: jméno a počet děl; lišta nahoře hledá ve jménech. */
@Composable
internal fun SpokenActorList(
    state: SpokenBrowseViewModel.Actors,
    onOpenActor: (String) -> Unit,
    onRetry: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.miniPlayerReserve)) {
        when {
            state.actors.isEmpty() && state.loading -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(Spacing.xxl), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            state.actors.isEmpty() && state.failed -> item(key = "failed") {
                Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Nepodařilo se načíst.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onRetry) { Text("Zkusit znovu") }
                    }
                }
            }
            state.actors.isEmpty() -> item(key = "empty") {
                Text(
                    "Nikdo takový.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(Spacing.xxl),
                )
            }
            else -> items(state.actors, key = { "a" + it.title }) { a ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenActor(a.title) }
                        .padding(horizontal = Spacing.l, vertical = Spacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(a.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${a.count}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
