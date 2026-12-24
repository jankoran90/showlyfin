package com.github.jankoran90.showlyfin.feature.listen.kit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseFacet
import com.github.jankoran90.showlyfin.feature.listen.search.FacetSheet
import com.github.jankoran90.showlyfin.feature.listen.search.multiLabel

/**
 * Čip lišty filtrů. [options] prázdné + [toggle] = přepínač bez výběru (Maty, V telefonu, Nepřehrané;
 * hodnota „1“). Jinak klep otevře výběr zespodu (víc hodnot naráz, když [multi]).
 * [hideWhenEmpty] = čip bez voleb a bez zvolené hodnoty se neukáže.
 */
data class FilterChipSpec(
    val key: String,
    val label: String,
    val options: List<BrowseFacet> = emptyList(),
    val multi: Boolean = true,
    val toggle: Boolean = false,
    val hideWhenEmpty: Boolean = true,
    /** Čip s hodnotou ukáže „Popisek: hodnota“ (Seskupit: Série), jinak jen hodnotu (Steinbeck). */
    val showLabel: Boolean = false,
    /** Výběr nabízí „Vše“ (zrušení); u voleb, které vždy něco platí (Seskupit), ne. */
    val allowAll: Boolean = true,
    /** false = volba žije mimo lištu (Vše · Audioknihy · Dramatizace), ale počítá se do „Pamatuju si“. */
    val inBar: Boolean = true,
    /** Lidský popisek uložené hodnoty pro „Pamatuju si“ (klíč „drama“ → „Dramatizace“). */
    val valueLabel: ((String) -> String)? = null,
    /** Pod volbami ve výběru (Procházet › Období: konkrétní rok nebo rozsah); [close] výběr zavře. */
    val footer: (@Composable (close: () -> Unit) -> Unit)? = null,
    /**
     * Katalog #25 OP5 (AU1, KN1): volba rozsahu jako sousední čipy ve stejné liště (Moje / Vše dostupné,
     * Dostupné / Vše) — dvojice (hodnota, popisek), null = výchozí. Vybraný je světlá pilulka (jako Vše ·
     * Audioknihy · Dramatizace), ne oranžový filtr; prázdné = obyčejný čip.
     */
    val choices: List<Pair<String?, String>> = emptyList(),
)

data class SortOption(val key: String, val label: String)

const val TOGGLE_ON = "1"

/**
 * FOLIANT (SHW-125) FL1 — JEDNA lišta filtrů pro celou appku: lupa (hledá jen v téhle obrazovce) ·
 * čipy (aktivní oranžový s ✕) · řazení vpravo; pod ní řádek „Pamatuju si …“ se zrušením všeho.
 * Stav a paměť drží [FilterBarState] (rememberFilterBarState(klíč obrazovky)).
 */
@Composable
fun SlovoFilterBar(
    state: FilterBarState,
    chips: List<FilterChipSpec>,
    modifier: Modifier = Modifier,
    sorts: List<SortOption> = emptyList(),
    searchHint: String = "Hledat tady",
    /** Počet výsledků vlevo (null = neukazovat). */
    count: Int? = null,
    /** Úplně vpravo (např. ⋮ se zobrazením a hromadnými akcemi obrazovky). */
    trailing: (@Composable () -> Unit)? = null,
    /** Změna klíče vrátí čipy na začátek (tester F4: posun lišty zůstával po přepnutí druhu). */
    scrollKey: Any? = null,
    /** false = bez lupy (obrazovka má vlastní hledací pole, Hledat › kategorie; katalog #20 Z2). */
    showSearch: Boolean = true,
    /** Klíč čipu (nebo [OPEN_SORT]), jehož výběr se má otevřít sám (klep na lištu hlavní Hledat); pak [onAutoOpen]. */
    autoOpen: String? = null,
    onAutoOpen: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val showMemory = remember { FilterMemoryPrefs.showMemoryRow(ctx) }
    var searching by rememberSaveable { mutableStateOf(state.query.isNotBlank()) }
    var open by remember { mutableStateOf<String?>(null) }
    val accent = MaterialTheme.colorScheme.primary
    LaunchedEffect(autoOpen) {
        if (autoOpen != null) {
            open = autoOpen
            onAutoOpen()
        }
    }

    Column(modifier.fillMaxWidth()) {
        if (searching && showSearch) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (state.query.isBlank()) focus.requestFocus() }
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = state::setQuery,
                    placeholder = { Text(searchHint) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                IconButton(onClick = { state.setQuery(""); searching = false }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Zavřít hledání")
                }
            }
        } else Row(
            Modifier.fillMaxWidth().padding(start = Spacing.s, end = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showSearch) IconButton(onClick = { searching = true }) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = "Hledat",
                    tint = if (state.query.isNotBlank()) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Odsazení VNĚ posuvné oblasti: čip se ořízne na okraji, nevleze pod řazení (user 13:16 „10laty“).
            // Počet jede s čipy (tester F4: stál vlevo a čipy pod ním mizely jako útržek „1 r“).
            val scroll = remember(scrollKey) { ScrollState(0) }
            Row(
                Modifier.weight(1f).padding(end = Spacing.s).clipToBounds().fadeEnd(scroll).horizontalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                count?.let {
                    Text("$it", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                chips.forEach { c ->
                    if (!c.inBar) return@forEach
                    val v = state.value(c.key)
                    if (c.choices.isNotEmpty()) {
                        // Tester 2.0.34 (OP5): vybraná nevýchozí volba (Vše dostupné, Vše) = oranžová s ✕ jako ostatní filtry.
                        c.choices.forEach { (value, label) ->
                            ChoiceChip(label, selected = v == value, accent = accent.takeIf { value != null && v == value }, onClear = { state.set(c.key, null) }) {
                                state.set(c.key, value)
                            }
                        }
                        return@forEach
                    }
                    if (c.hideWhenEmpty && !c.toggle && c.options.isEmpty() && v == null) return@forEach
                    val on = v != null && v != state.defaults[c.key]
                    // Katalog #25 OP5 (FL1): aktivní čip oranžový a ✕ u každého (i u přepínače Maty / V telefonu).
                    FilterChip(
                        selected = on,
                        onClick = {
                            if (c.toggle) state.set(c.key, if (v == TOGGLE_ON) null else TOGGLE_ON) else open = c.key
                        },
                        label = {
                            Text(
                                when {
                                    c.toggle || v == null -> c.label
                                    c.showLabel -> "${c.label}: ${multiLabel(v) ?: v}"
                                    else -> multiLabel(v) ?: c.label
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = if (on) ({
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Zrušit ${c.label}",
                                modifier = Modifier.size(Spacing.l).clickable { state.set(c.key, null) },
                            )
                        }) else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = on, selectedBorderColor = accent),
                    )
                }
            }
            // Řazení jen ikonou (dlouhý popisek „Naposledy poslouchané“ bral čipům půl řádku); jiné než výchozí = oranžová.
            if (sorts.isNotEmpty()) {
                val cur = sorts.firstOrNull { it.key == state.sort } ?: sorts.first()
                IconButton(onClick = { open = OPEN_SORT }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = "Řazení: ${cur.label}",
                        tint = if (state.snapshot.sort != null) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            trailing?.invoke()
        }
        if (showMemory && state.active) MemoryRow(state, chips, sorts)
    }

    when (val k = open) {
        null -> Unit
        OPEN_SORT -> FacetSheet(
            "Řazení",
            sorts.map { BrowseFacet(it.label, 0) },
            (sorts.firstOrNull { it.key == state.sort } ?: sorts.firstOrNull())?.label,
            { open = null },
            { l -> state.setSort(sorts.firstOrNull { it.label == l }?.key) },
            allowAll = false,
        )
        else -> chips.firstOrNull { it.key == k }?.let { c ->
            FacetSheet(
                c.label, c.options, state.value(c.key), { open = null }, { state.set(c.key, it) },
                allowAll = c.allowAll, multi = c.multi, footer = c.footer,
            )
        }
    }
}

/** Volba rozsahu ([FilterChipSpec.choices]): vybraná = světlá pilulka. */
@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    accent: androidx.compose.ui.graphics.Color? = null,
    onClear: () -> Unit = {},
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        trailingIcon = if (accent != null) ({
            Icon(
                Icons.Rounded.Close,
                contentDescription = "Zrušit $label",
                modifier = Modifier.size(Spacing.l).clickable(onClick = onClear),
            )
        }) else null,
        colors = if (accent != null) FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimary,
        ) else FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.onSurface,
            selectedLabelColor = MaterialTheme.colorScheme.surface,
        ),
        border = if (accent != null) FilterChipDefaults.filterChipBorder(enabled = true, selected = true, selectedBorderColor = accent) else FilterChipDefaults.filterChipBorder(enabled = true, selected = selected),
    )
}

/** Klíč výběru řazení pro [SlovoFilterBar] autoOpen. */
const val OPEN_SORT = "\u0000sort"

/** „Pamatuju si: Autor Steinbeck · Žánr Romány · hledám „myš“   ✕“ */
@Composable
private fun MemoryRow(state: FilterBarState, chips: List<FilterChipSpec>, sorts: List<SortOption>) {
    val parts = buildList {
        chips.forEach { c ->
            val v = state.snapshot.values[c.key] ?: return@forEach
            add(
                when {
                    c.toggle -> c.label
                    c.choices.isNotEmpty() -> c.choices.firstOrNull { it.first == v }?.second ?: v
                    c.valueLabel != null -> c.valueLabel.invoke(v)
                    else -> "${c.label} ${multiLabel(v) ?: v}"
                },
            )
        }
        state.snapshot.sort?.let { s -> sorts.firstOrNull { it.key == s }?.let { add(it.label) } }
        if (state.remembersQuery && state.query.isNotBlank()) add("„${state.query.trim()}“")
    }
    if (parts.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Pamatuju si: " + parts.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = state::clear) {
            Icon(Icons.Rounded.Close, contentDescription = "Zrušit všechny filtry", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * N101 (tester 2.0.35, 1080 px): poslední čip uříznutý ostrou hranou vypadal jako chyba — dokud jde lišta posunout
 * dál, pravý okraj se rozplyne (je vidět, že čipy pokračují). Na konci posunu bez přechodu.
 */
private fun Modifier.fadeEnd(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            val w = FADE_END.toPx().coerceAtMost(size.width)
            drawRect(
                brush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                topLeft = Offset(size.width - w, 0f),
                size = Size(w, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

private val FADE_END = 32.dp
