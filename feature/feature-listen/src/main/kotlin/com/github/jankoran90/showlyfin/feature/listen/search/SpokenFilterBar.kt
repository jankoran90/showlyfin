package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.model.BrowseFacet

/**
 * Filtry kategorie v JEDNÉ liště (user 2026-12-16 09:24: „do jedné lišty, ať nepřelévá obrazovku, jednoduše
 * přehledně s počtem výsledků a kombinovatelností, neukazovat s nulou“): Kategorie (u herce) · Žánr · Téma ·
 * Hrají · Období · Řazení · počet. Klep otevře výběr zespodu; počty voleb počítá server podle ostatních filtrů (nuly nevrací).
 */
@Composable
internal fun SpokenFilterBar(
    state: SpokenBrowseViewModel.Category,
    onKind: (String?) -> Unit,
    onGenre: (String?) -> Unit,
    onTopic: (String?) -> Unit,
    onActor: (String?) -> Unit,
    onDecade: (String?) -> Unit,
    onYears: (Int?, Int?) -> Unit,
    onSort: (BrowseSort) -> Unit,
    /** Výběr, který se má otevřít sám (klep na lištu na hlavní Hledat, [SpokenHomeFilterBar]), až se načtou volby. */
    autoSheet: String? = null,
    onAutoSheet: () -> Unit = {},
    /** Přepínač „Pro děti“ (user 2026-12-17); null = neukazovat (dětský profil). */
    onForKids: ((Boolean) -> Unit)? = null,
) {
    var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(autoSheet, state.loading) {
        if (autoSheet != null && !state.loading) {
            if (autoSheet == KIDS_PICK) onForKids?.invoke(true) else open = autoSheet
            onAutoSheet()
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.l, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Počet výsledků první (user 2026-12-16 09:58 „počet výsledků je schovaný až úplně vzadu“)
        if (state.loading) CircularProgressIndicator(Modifier.size(Spacing.l), strokeWidth = Spacing.xxs)
        else Text(
            "${state.results.size}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // „Pro děti“ jako samostatný přepínač — kombinuje se s žánry (user 17. 12. „nepřijít o kombinaci žánrů“).
        if (onForKids != null && (state.forKids || state.forKidsCount > 0)) FilterChip(
            selected = state.forKids,
            onClick = { onForKids(!state.forKids) },
            label = { Text(if (state.forKids) "Pro děti" else "Pro děti ${state.forKidsCount}", maxLines = 1) },
            leadingIcon = kidsCheck(state.forKids),
        )
        if (state.kinds.isNotEmpty() || state.kind != null) FilterDrop("Kategorie", multiLabel(state.kind)) { open = "kat" }
        if (state.genres.isNotEmpty() || state.genre != null) FilterDrop("Žánr", multiLabel(state.genre)) { open = "zanr" }
        if (state.topics.isNotEmpty() || state.topic != null) FilterDrop("Téma", multiLabel(state.topic)) { open = "tema" }
        if (state.actors.isNotEmpty() || state.actor != null) FilterDrop("Hrají", multiLabel(state.actor)) { open = "herec" }
        val years = yearsLabel(state.yearFrom, state.yearTo)
        if (state.decades.isNotEmpty() || state.decade != null || years != null)
            FilterDrop("Období", multiLabel(state.decade) ?: years) { open = "dekada" }
        FilterDrop(state.sort.label, null, highlight = false) { open = "sort" }
    }
    when (open) {
        "kat" -> FacetSheet("Kategorie", state.kinds, state.kind, { open = null }, onKind, multi = true)
        "zanr" -> FacetSheet("Žánr", state.genres, state.genre, { open = null }, onGenre, multi = true)
        "tema" -> FacetSheet("Téma", state.topics, state.topic, { open = null }, onTopic, multi = true)
        "herec" -> FacetSheet("Hrají", state.actors, state.actor, { open = null }, onActor, multi = true)
        "dekada" -> FacetSheet("Období", state.decades, state.decade, { open = null }, onDecade, multi = true, footer = { close ->
            YearRange(state.yearFrom, state.yearTo) { f, t -> onYears(f, t); close() }
        })
        "sort" -> FacetSheet(
            "Řazení",
            BrowseSort.entries.map { BrowseFacet(it.label, 0) },
            state.sort.label,
            { open = null },
            { l -> BrowseSort.entries.firstOrNull { it.label == l }?.let(onSort) },
            allowAll = false,
        )
    }
}

/** Lišta filtrů na hlavní Hledat hned pod vyhledáváním (user 2026-12-16 09:57 „dej filtr lištu tu samou nahoru,
 *  hned za vyhledávání“): klep otevře všechna díla (Mluvené slovo) rovnou s výběrem dané volby. */
@Composable
internal fun SpokenHomeFilterBar(onPick: (String) -> Unit, showForKids: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.l, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (if (showForKids) listOf(KIDS_PICK to "Pro děti") else emptyList()).plus(listOf("kat" to "Kategorie", "zanr" to "Žánr", "tema" to "Téma", "herec" to "Hrají", "dekada" to "Období",
            "sort" to "Řazení")).forEach { (id, label) -> FilterDrop(label, null, highlight = false) { onPick(id) } }
    }
}

/** Chip filtru: „Žánr ▾“, se zvolenou hodnotou „Krimi ▾“ (zvýrazněný). */
@Composable
private fun FilterDrop(label: String, value: String?, highlight: Boolean = true, onClick: () -> Unit) {
    FilterChip(
        selected = highlight && value != null,
        onClick = onClick,
        label = { Text(value ?: label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null) },
    )
}

private fun kidsCheck(on: Boolean): (@Composable () -> Unit)? =
    if (on) { { Icon(Icons.Rounded.Check, contentDescription = null) } } else null

/** Klep na „Pro děti“ v liště hlavní Hledat: otevře všechna díla se zapnutým přepínačem (ne výběr). */
internal const val KIDS_PICK = "deti"

/** Víc hodnot jedné fasety (user 2026-12-17 „multiple values from same filter“): server bere „A|B“ = A nebo B. */
private const val SEP = "|"

internal fun splitMulti(v: String?): List<String> = v?.split(SEP)?.filter { it.isNotBlank() }.orEmpty()

/** „Krimi“, „Krimi + 2“; null = nic nevybráno. */
internal fun multiLabel(v: String?): String? = splitMulti(v).let { l ->
    when (l.size) { 0 -> null; 1 -> l[0]; else -> "${l[0]} + ${l.size - 1}" }
}

/** Výběr zespodu: „Vše“ + volby s počtem; zvolená má fajfku. [multi] = klep přidá / odebere a výběr zůstane otevřený. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FacetSheet(
    title: String,
    facets: List<BrowseFacet>,
    selected: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
    allowAll: Boolean = true,
    multi: Boolean = false,
    footer: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
    val chosen = if (multi) splitMulti(selected) else listOfNotNull(selected)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = facets.size < 12)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
        )
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = Spacing.xl)) {
            if (allowAll) item(key = "all") { FacetRow("Vše", null, chosen.isEmpty()) { onSelect(null); onDismiss() } }
            // Zvolené hodnoty, které s ostatními filtry už nic nemají, zůstanou vidět (ať jdou zrušit).
            val missing = if (allowAll) chosen.filter { c -> facets.none { it.title == c } } else emptyList()
            val list = missing.map { BrowseFacet(it, 0) } + facets
            items(list, key = { "f" + it.title }) { f ->
                val on = f.title in chosen
                FacetRow(f.title, f.count.takeIf { it > 0 }, on) {
                    if (multi) {
                        val next = if (on) chosen - f.title else chosen + f.title
                        onSelect(next.joinToString(SEP).ifEmpty { null })
                    } else { onSelect(f.title); onDismiss() }
                }
            }
            if (footer != null) item(key = "footer") { footer(onDismiss) }
        }
    }
}

@Composable
private fun FacetRow(title: String, count: Int?, checked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Spacing.l, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (count != null) Text(
            "$count",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (checked) Icon(
            Icons.Rounded.Check,
            contentDescription = "Zvoleno",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = Spacing.s),
        )
    }
}

/** „1975“ (jeden rok), „1970–1985“, „od 1990“, „do 1960“; null = bez rozsahu. */
internal fun yearsLabel(from: Int?, to: Int?): String? = when {
    from != null && to != null -> if (from == to) "$from" else "$from–$to"
    from != null -> "od $from"
    to != null -> "do $to"
    else -> null
}

/** Konkrétní rok nebo rozsah (user 2026-12-16 09:30 „konkrétně a rozsah“): dvě pole Od / Do; stejný rok = jeden rok. */
@Composable
private fun YearRange(from: Int?, to: Int?, onApply: (Int?, Int?) -> Unit) {
    var od by remember { mutableStateOf(from?.toString().orEmpty()) }
    var dO by remember { mutableStateOf(to?.toString().orEmpty()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)) {
        Text(
            "Konkrétní rok nebo rozsah",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = Spacing.s),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = od, onValueChange = { v -> od = v.filter(Char::isDigit).take(4) },
                label = { Text("Od") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            OutlinedTextField(
                value = dO, onValueChange = { v -> dO = v.filter(Char::isDigit).take(4) },
                label = { Text("Do") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = Spacing.s), horizontalArrangement = Arrangement.End) {
            if (from != null || to != null) TextButton(onClick = { onApply(null, null) }) { Text("Zrušit") }
            Button(onClick = {
                val f = od.toIntOrNull()?.takeIf { it in 1900..2100 }
                // Jen „Od“ vyplněné a „Do“ prázdné = ten jeden rok (nejčastější případ „konkrétně“)
                val t = dO.toIntOrNull()?.takeIf { it in 1900..2100 } ?: f
                onApply(f?.let { a -> t?.let { b -> minOf(a, b) } ?: a }, t?.let { b -> f?.let { a -> maxOf(a, b) } ?: b })
            }) { Text("Použít") }
        }
    }
}
