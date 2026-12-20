package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.github.jankoran90.showlyfin.feature.listen.kit.FilterBarState
import com.github.jankoran90.showlyfin.feature.listen.kit.FilterChipSpec
import com.github.jankoran90.showlyfin.feature.listen.kit.OPEN_SORT
import com.github.jankoran90.showlyfin.feature.listen.kit.SlovoFilterBar
import com.github.jankoran90.showlyfin.feature.listen.kit.SortOption
import com.github.jankoran90.showlyfin.feature.listen.kit.TOGGLE_ON
import com.github.jankoran90.showlyfin.feature.listen.kit.rememberFilterBarState

/** Filtry kategorie Procházet tak, jak je posílá jednotná lišta do [SpokenBrowseViewModel.applyFilters]. */
data class BrowseFilters(
    val genre: String? = null,
    val topic: String? = null,
    val decade: String? = null,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val actor: String? = null,
    val kind: String? = null,
    val forKids: Boolean = false,
    val sort: BrowseSort = BrowseSort.NEW,
)

/** Klíče lišty = id výběrů z lišty hlavní Hledat ([SpokenHomeFilterBar]), ať tamní klep otevře týž výběr. */
private object BrowseKeys {
    const val KAT = "kat"
    const val ZANR = "zanr"
    const val TEMA = "tema"
    const val HEREC = "herec"
    /** Desetiletí („1980–89|1990–99“) NEBO konkrétní rok / rozsah („1975“, „1970–1985“) — vylučují se. */
    const val OBDOBI = "dekada"
    const val MATY = KIDS_PICK
}

/** Rok nebo rozsah let uložený v čipu Období (desetiletí ze serveru mají za pomlčkou jen dvě číslice). */
private val YEARS = Regex("""^(\d{4})(?:–(\d{4}))?$""")

private fun yearsValue(from: Int?, to: Int?): String? = when {
    from == null && to == null -> null
    from != null && to != null -> when {
        from == to -> "$from"
        // Tester 2.0.6: vlastní 1960–1969 = dekáda 1960–69 → zaškrtne se řádek dekády (tvar jako server `_dekada`).
        from % 10 == 0 && to == from + 9 -> "$from–${from / 10 % 10}9"
        else -> "$from–$to"
    }
    // Prohlídka P2: jen „Do 1960“ = vše do roku 1960, ne jen rok 1960 (rozsah od nejstaršího možného roku).
    from == null -> "$OLDEST_YEAR–$to"
    else -> "$from"
}

private const val OLDEST_YEAR = 1900

private fun FilterBarState.toFilters(): BrowseFilters {
    val obdobi = splitMulti(value(BrowseKeys.OBDOBI))
    val years = obdobi.firstNotNullOfOrNull { YEARS.matchEntire(it) }
    val decades = obdobi.filter { YEARS.matchEntire(it) == null }
    return BrowseFilters(
        genre = value(BrowseKeys.ZANR),
        topic = value(BrowseKeys.TEMA),
        // Desetiletí mají přednost; zbylý rok z dřívějška lišta sama uklidí (viz LaunchedEffect níž).
        decade = decades.joinToString("|").ifEmpty { null },
        yearFrom = if (decades.isEmpty()) years?.groupValues?.get(1)?.toIntOrNull() else null,
        yearTo = if (decades.isEmpty()) years?.let { m -> m.groupValues[2].ifEmpty { m.groupValues[1] }.toIntOrNull() } else null,
        actor = value(BrowseKeys.HEREC),
        kind = value(BrowseKeys.KAT),
        forKids = value(BrowseKeys.MATY) == TOGGLE_ON,
        sort = BrowseSort.entries.firstOrNull { it.name == sort } ?: BrowseSort.NEW,
    )
}

/**
 * Katalog #20 FL1/Z2 — výsledek kategorie a stránka herce / autora mají JEDNU lištu jako Knihy a pořady
 * ([SlovoFilterBar] + [FilterBarState], „Pamatuju si“ pro každou kategorii zvlášť): počet · Maty (MA2, dřív
 * „Pro děti“) · Kategorie · Žánr · Téma · Hrají · Období (i konkrétní rok / rozsah) · řazení. Lišta je zdroj
 * pravdy, stav posílá do [viewModel] naráz. [ownSearch] = lupa v liště (stránka Procházet); v Hledat hledá
 * horní pole Hledat.
 */
@Composable
internal fun SpokenBrowseBar(
    state: SpokenBrowseViewModel.Category,
    viewModel: SpokenBrowseViewModel,
    ownSearch: Boolean,
    autoSheet: String? = null,
    onAutoSheet: () -> Unit = {},
) {
    // Paměť podle kategorie / člověka (náhradní hledání herce si drží jeho paměť, ne paměť „vše“).
    val screen = "prochazet:" + (state.fallbackFor ?: state.id ?: "")
    val bar = rememberFilterBarState(screen, defaultSort = BrowseSort.NEW.name)
    val filters = bar.toFilters()
    // Uklid: zvolené desetiletí ruší dřívější konkrétní rok (desetiletí a rok se vylučují).
    LaunchedEffect(bar.snapshot) {
        val obdobi = splitMulti(bar.value(BrowseKeys.OBDOBI))
        if (obdobi.size > 1 && obdobi.any { YEARS.matchEntire(it) != null }) {
            bar.set(BrowseKeys.OBDOBI, obdobi.filter { YEARS.matchEntire(it) == null }.joinToString("|").ifEmpty { null })
        }
    }
    // Při otevření kategorie (nové id) i po každé změně lišty; náhradní hledání herce nechává své hledání.
    LaunchedEffect(state.id, bar.snapshot) {
        viewModel.applyFilters(filters, query = bar.query.takeIf { ownSearch && !state.searchFallback })
    }
    // Klep na lištu hlavní Hledat: Maty rovnou zapne, ostatní otevře výběr.
    if (autoSheet == KIDS_PICK) LaunchedEffect(autoSheet) { bar.set(BrowseKeys.MATY, TOGGLE_ON); onAutoSheet() }
    val autoOpen = when (autoSheet) {
        null, KIDS_PICK -> null
        "sort" -> OPEN_SORT
        else -> autoSheet
    }
    val chips = buildList {
        if (!viewModel.kids && (state.forKids || state.forKidsCount > 0)) add(FilterChipSpec(BrowseKeys.MATY, "Maty", toggle = true))
        add(FilterChipSpec(BrowseKeys.KAT, "Kategorie", state.kinds))
        add(FilterChipSpec(BrowseKeys.ZANR, "Žánr", state.genres))
        add(FilterChipSpec(BrowseKeys.TEMA, "Téma", state.topics))
        add(FilterChipSpec(BrowseKeys.HEREC, "Hrají", state.actors))
        add(
            FilterChipSpec(BrowseKeys.OBDOBI, "Období", state.decades, footer = { close ->
                YearRange(filters.yearFrom, filters.yearTo) { f, t -> bar.set(BrowseKeys.OBDOBI, yearsValue(f, t)); close() }
            }),
        )
    }
    SlovoFilterBar(
        state = bar,
        chips = chips,
        sorts = BrowseSort.entries.map { SortOption(it.name, it.label) },
        searchHint = "Hledat v: " + state.title.ifBlank { "kategorii" },
        count = state.results.size.takeIf { !state.loading },
        scrollKey = state.id,
        showSearch = ownSearch,
        autoOpen = autoOpen,
        onAutoOpen = onAutoSheet,
    )
}
