package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.jankoran90.showlyfin.feature.listen.kit.FilterBarState
import com.github.jankoran90.showlyfin.feature.listen.kit.FilterChipSpec
import com.github.jankoran90.showlyfin.feature.listen.kit.SlovoFilterBar
import com.github.jankoran90.showlyfin.feature.listen.kit.SortOption
import com.github.jankoran90.showlyfin.feature.listen.kit.TOGGLE_ON
import com.github.jankoran90.showlyfin.feature.listen.kit.rememberFilterBarState

/**
 * DP1 + FL1 (katalog #20, 2026-12-18): lišta filtrů dílů v detailu pořadu — 🔍 díly · Nepřehrané ·
 * V telefonu · řazení Nejnovější / Nejstarší. Jeden klíč paměti pro všechny detaily pořadu (filtr
 * „Nepřehrané“ platí v každém pořadu, jak ho user nechal), paměť řídí Nastavení lišty filtrů.
 */
object ShowFilterKeys {
    const val SCREEN = "porad"
    const val UNPLAYED = "neprehrane"
    const val OFFLINE = "telefon"
    const val SORT_NEW = "new"
    const val SORT_OLD = "old"
}

@Composable
internal fun rememberShowFilter(): FilterBarState =
    rememberFilterBarState(ShowFilterKeys.SCREEN, defaultSort = ShowFilterKeys.SORT_NEW)

/**
 * Lišta nad díly. [canOffline] = zdroj umí stáhnout do telefonu (čip V telefonu).
 * [count] = počet dílů po filtru.
 */
@Composable
internal fun ShowFilterBar(state: FilterBarState, count: Int, modifier: Modifier = Modifier, canOffline: Boolean = true) {
    val chips = buildList {
        add(FilterChipSpec(ShowFilterKeys.UNPLAYED, "Nepřehrané", toggle = true, hideWhenEmpty = false))
        if (canOffline) add(FilterChipSpec(ShowFilterKeys.OFFLINE, "V telefonu", toggle = true, hideWhenEmpty = false))
    }
    SlovoFilterBar(
        state = state,
        chips = chips,
        modifier = modifier,
        sorts = listOf(SortOption(ShowFilterKeys.SORT_NEW, "Nejnovější"), SortOption(ShowFilterKeys.SORT_OLD, "Nejstarší")),
        searchHint = "Hledat v dílech",
        count = count,
    )
}

/**
 * Použije lištu na díly. Zdroj dodá díly v pořadí od nejnovějšího (feed, kanál, ČT, ABS);
 * „Nejstarší“ je obrátí. Hledá v názvu a popisu dílu, bez ohledu na velikost písmen a diakritiku.
 */
internal fun <T> List<T>.filterShow(
    state: FilterBarState,
    isFinished: (T) -> Boolean,
    isOffline: (T) -> Boolean,
    text: (T) -> String,
): List<T> {
    val unplayed = state.value(ShowFilterKeys.UNPLAYED) == TOGGLE_ON
    val offline = state.value(ShowFilterKeys.OFFLINE) == TOGGLE_ON
    val q = state.query.trim().foldCz()
    val out = filter { ep ->
        (!unplayed || !isFinished(ep)) &&
            (!offline || isOffline(ep)) &&
            (q.isEmpty() || q in text(ep).foldCz())
    }
    return if (state.sort == ShowFilterKeys.SORT_OLD) out.asReversed() else out
}

private fun String.foldCz(): String =
    java.text.Normalizer.normalize(lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
