package com.github.jankoran90.showlyfin.feature.listen.search

import com.github.jankoran90.showlyfin.feature.listen.kit.fadeEnd
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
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

/** Lišta filtrů na hlavní Hledat hned pod vyhledáváním (user 2026-12-16 09:57 „dej filtr lištu tu samou nahoru,
 *  hned za vyhledávání“): klep otevře všechna díla (Mluvené slovo) rovnou s výběrem dané volby. */
@Composable
internal fun SpokenHomeFilterBar(onPick: (String) -> Unit, showForKids: Boolean = true) {
    val scroll = rememberScrollState()
    Row(
        // Tester 2.0.37 (P3): pravý okraj se rozplyne jako v SlovoFilterBar (čipy pokračují)
        Modifier.fillMaxWidth().clipToBounds().fadeEnd(scroll).horizontalScroll(scroll)
            .padding(horizontal = Spacing.l, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Katalog #20 MA2: „Maty“ místo „Pro děti“ (jako čip v Knihách).
        (if (showForKids) listOf(KIDS_PICK to "Maty") else emptyList()).plus(listOf("kat" to "Kategorie", "zanr" to "Žánr", "tema" to "Téma", "herec" to "Hrají", "dekada" to "Období",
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

/** Klep na „Maty“ v liště hlavní Hledat: otevře všechna díla se zapnutým přepínačem (ne výběr). */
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
            // Tester 2.0.6: nadpis nalepený na první řádek → větší odstup dole.
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.s, bottom = Spacing.m),
        )
        // Tester 2.0.5: „Použít“ v Období zůstalo pod klávesnicí → seznam končí nad ní.
        LazyColumn(Modifier.fillMaxWidth().imePadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = Spacing.xl)) {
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
internal fun YearRange(from: Int?, to: Int?, onApply: (Int?, Int?) -> Unit) {
    var od by remember { mutableStateOf(from?.toString().orEmpty()) }
    var dO by remember { mutableStateOf(to?.toString().orEmpty()) }
    // Tester 2.0.6: „Použít“ se samo neposunulo nad klávesnici → po zaměření pole (a vyjetí klávesnice) ho přisuň.
    val bring = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val showButtons = Modifier.onFocusEvent { f ->
        if (f.isFocused) scope.launch { delay(350); bring.bringIntoView() }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)) {
        Text(
            "Konkrétní rok nebo rozsah",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = Spacing.s),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = od, onValueChange = { v -> od = v.filter(Char::isDigit).take(4) },
                label = { Text("Od") }, singleLine = true, modifier = Modifier.weight(1f).then(showButtons),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            OutlinedTextField(
                value = dO, onValueChange = { v -> dO = v.filter(Char::isDigit).take(4) },
                label = { Text("Do") }, singleLine = true, modifier = Modifier.weight(1f).then(showButtons),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        Row(
            Modifier.fillMaxWidth().bringIntoViewRequester(bring).padding(top = Spacing.s),
            horizontalArrangement = Arrangement.End,
        ) {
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
