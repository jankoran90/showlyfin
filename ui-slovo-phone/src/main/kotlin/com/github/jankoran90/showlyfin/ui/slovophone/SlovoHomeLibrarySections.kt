package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.books.parovani.ForumAutoSavePrefs
import com.github.jankoran90.showlyfin.feature.listen.books.parovani.WorkAutoSavePrefs
import com.github.jankoran90.showlyfin.feature.listen.search.SearchPrefs
import com.github.jankoran90.showlyfin.feature.listen.ui.BookFilter
import com.github.jankoran90.showlyfin.feature.listen.ui.BookSort
import com.github.jankoran90.showlyfin.feature.listen.ui.HomeRow
import com.github.jankoran90.showlyfin.feature.listen.ui.HomeRowsPrefs
import com.github.jankoran90.showlyfin.feature.listen.ui.PodcastyPrefs
import com.github.jankoran90.showlyfin.feature.listen.ui.LibraryPrefs
import com.github.jankoran90.showlyfin.feature.listen.ui.RowSize
import com.github.jankoran90.showlyfin.feature.listen.ui.ShowFilter
import com.github.jankoran90.showlyfin.feature.listen.ui.ShowSort

/**
 * AMPHORA (SHW-124) F2 — Nastavení › Řady na Domů (DO1: které řady, pořadí, délka krátkého dílu)
 * a Nastavení › Knihovna (záložky Domů per profil, řazení, filtr, mřížka/seznam a velikost řádku — knihy i pořady). Bez VM, jako
 * [SlovoNavOrderSection]; projeví se při příštím otevření Domů / Knihovny.
 */
@Composable
fun SlovoHomeRowsSection() {
    val ctx = LocalContext.current
    var order by remember { mutableStateOf(HomeRowsPrefs.order(ctx)) }
    var hidden by remember { mutableStateOf(HomeRowsPrefs.hidden(ctx)) }
    var shortMin by remember { mutableStateOf(HomeRowsPrefs.shortMinutes(ctx)) }
    var newAsList by remember { mutableStateOf(HomeRowsPrefs.newAsList(ctx)) }
    var listCount by remember { mutableStateOf(HomeRowsPrefs.listCount(ctx)) }
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Text(
            "Řady pod sebou na Domů. Prázdná řada se sama skryje; Pokračovat zůstává vždy.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        order.forEachIndexed { i, row ->
            val visible = row == HomeRow.CONTINUE || row !in hidden
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (row == HomeRow.SHORT) "Krátké do $shortMin min" else row.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { HomeRowsPrefs.setHidden(ctx, row, hidden = visible); hidden = HomeRowsPrefs.hidden(ctx) },
                    enabled = row != HomeRow.CONTINUE,
                ) {
                    Icon(if (visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = if (visible) "Skrýt" else "Zobrazit")
                }
                IconButton(onClick = { order = order.swapped(i, i - 1).also { HomeRowsPrefs.setOrder(ctx, it) } }, enabled = i > 0) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Nahoru")
                }
                IconButton(onClick = { order = order.swapped(i, i + 1).also { HomeRowsPrefs.setOrder(ctx, it) } }, enabled = i < order.lastIndex) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Dolů")
                }
            }
        }
        SettingChips(
            label = "Krátký díl je do",
            options = HomeRowsPrefs.shortChoices,
            selected = shortMin,
            labelOf = { "$it min" },
            onSelect = { HomeRowsPrefs.setShortMinutes(ctx, it); shortMin = it },
        )
        var shortHidePromos by remember { mutableStateOf(HomeRowsPrefs.shortHidePromos(ctx)) }
        SettingSwitchRow(
            title = "Krátké bez reklam",
            subtitle = "Skryje upoutávky do 2,5 min a díly s reklamou (předplatné, sleva, e-shop…)",
            checked = shortHidePromos,
            onCheckedChange = { HomeRowsPrefs.setShortHidePromos(ctx, it); shortHidePromos = it },
        )
        // Katalog KO1: Nové díly jako pár řádků (výchozí) nebo řada karet
        SettingChips(
            label = "Nové díly",
            subtitle = "Řádky = pár nejnovějších dílů pod sebou (pořad, kdy, délka), celý seznam přes ›.",
            options = listOf(true, false),
            selected = newAsList,
            labelOf = { if (it) "Řádky" else "Karty v řadě" },
            onSelect = { HomeRowsPrefs.setNewAsList(ctx, it); newAsList = it },
        )
        if (newAsList) SettingChips(
            label = "Kolik řádků",
            options = HomeRowsPrefs.listCountChoices,
            selected = listCount,
            labelOf = { "$it" },
            onSelect = { HomeRowsPrefs.setListCount(ctx, it); listCount = it },
        )
    }
}

/** F6 / PO1: blok Nové za týden nahoře v Podcastech (kolik řádků, za kolik dní). */
@Composable
fun SlovoPodcastyNewSection() {
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf(PodcastyPrefs.rows(ctx)) }
    var days by remember { mutableStateOf(PodcastyPrefs.days(ctx)) }
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SettingChips(
            label = "Kolik řádků novinek",
            subtitle = "Nespuštěné díly sledovaných pořadů nahoře v Podcastech, celý přehled přes ›.",
            options = PodcastyPrefs.ROW_CHOICES,
            selected = rows,
            labelOf = { "$it" },
            onSelect = { PodcastyPrefs.setRows(ctx, it); rows = it },
        )
        SettingChips(
            label = "Za jaké období",
            options = PodcastyPrefs.DAY_CHOICES,
            selected = days,
            labelOf = { if (it == 7) "Týden" else "$it dny" },
            onSelect = { PodcastyPrefs.setDays(ctx, it); days = it },
        )
    }
}

@Composable
fun SlovoLibrarySection() {
    val ctx = LocalContext.current
    var sort by remember { mutableStateOf(LibraryPrefs.sort(ctx)) }
    var filter by remember { mutableStateOf(LibraryPrefs.filter(ctx)) }
    var list by remember { mutableStateOf(LibraryPrefs.listMode(ctx)) }
    var rowSize by remember { mutableStateOf(LibraryPrefs.rowSize(ctx)) }
    var showSort by remember { mutableStateOf(LibraryPrefs.showSort(ctx)) }
    var showFilter by remember { mutableStateOf(LibraryPrefs.showFilter(ctx)) }
    var showList by remember { mutableStateOf(LibraryPrefs.showListMode(ctx)) }
    var showRow by remember { mutableStateOf(LibraryPrefs.showRowSize(ctx)) }
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        // FOLIANT JD1: jedna velikost mřížky pro Knihy i Procházet (dřív jen Nastavení › Hledání).
        var browseCols by remember { mutableStateOf(SearchPrefs.browseColumns(ctx)) }
        SettingChips(
            label = "Mřížka obalů (Knihy, Procházet): sloupců vedle sebe (méně = delší název)",
            options = listOf(2, 3, 4),
            selected = browseCols,
            labelOf = { "$it" },
            onSelect = { SearchPrefs.setBrowseColumns(ctx, it); browseCols = it },
        )
        // FOLIANT ZD3: nahrávka z fóra se po N min poslechu sama uloží do knihovny Audiobookshelf (s pozicí).
        var autoSaveMin by remember { mutableStateOf(ForumAutoSavePrefs.minutes(ctx)) }
        var workSaveMin by remember { mutableStateOf(WorkAutoSavePrefs.minutes(ctx)) }
        SettingChips(
            label = "Knihu z fóra přidat do knihovny po poslechu (natrvalo na server)",
            options = ForumAutoSavePrefs.OPTIONS,
            selected = autoSaveMin,
            labelOf = { if (it == 0) "nikdy" else "$it min" },
            onSelect = { ForumAutoSavePrefs.setMinutes(ctx, it); autoSaveMin = it; workSaveMin = WorkAutoSavePrefs.minutes(ctx) },
        )
        // N85: audiokniha z YouTube a dílo Rozhlasu taky (bez vlastní volby platí stejná jako u fóra).
        SettingChips(
            label = "Audioknihu z YouTube a dílo Rozhlasu přidat do knihovny po poslechu (server je stáhne)",
            options = WorkAutoSavePrefs.OPTIONS,
            selected = workSaveMin,
            labelOf = { if (it == 0) "nikdy" else "$it min" },
            onSelect = { WorkAutoSavePrefs.setMinutes(ctx, it); workSaveMin = it },
        )
        if (autoSaveMin > 0 || workSaveMin > 0) {
            var autoDownload by remember { mutableStateOf(ForumAutoSavePrefs.downloadAfter(ctx)) }
            SettingChips(
                label = "Po přidání do knihovny knihu stáhnout i do telefonu (poslech bez signálu)",
                options = listOf(false, true),
                selected = autoDownload,
                labelOf = { if (it) "stáhnout" else "nestahovat" },
                onSelect = { ForumAutoSavePrefs.setDownloadAfter(ctx, it); autoDownload = it },
            )
        }
        SettingChips(
            label = "Výchozí řazení knih (lišta v Knihách si pamatuje vlastní)",
            options = BookSort.entries.toList(),
            selected = sort,
            labelOf = { it.label },
            onSelect = { LibraryPrefs.setSort(ctx, it); sort = it },
        )
        SettingChips(
            label = "Ukázat knihy v Poslechu dětí",
            options = BookFilter.entries.toList(),
            selected = filter,
            labelOf = { it.label },
            onSelect = { LibraryPrefs.setFilter(ctx, it); filter = it },
        )
        SettingSwitchRow(
            title = "Knihy jako seznam",
            subtitle = "Vypnuto = mřížka obalů",
            checked = list,
            onCheckedChange = { LibraryPrefs.setListMode(ctx, it); list = it },
        )
        if (list) {
            SettingChips(
                label = "Velikost řádku knih",
                options = RowSize.entries.toList(),
                selected = rowSize,
                labelOf = { it.label },
                onSelect = { LibraryPrefs.setRowSize(ctx, it); rowSize = it },
            )
        }
        SettingChips(
            label = "Řazení pořadů",
            options = ShowSort.entries.toList(),
            selected = showSort,
            labelOf = { it.label },
            onSelect = { LibraryPrefs.setShowSort(ctx, it); showSort = it },
        )
        SettingChips(
            label = "Ukázat pořady",
            options = ShowFilter.entries.toList(),
            selected = showFilter,
            labelOf = { it.label },
            onSelect = { LibraryPrefs.setShowFilter(ctx, it); showFilter = it },
        )
        SettingSwitchRow(
            title = "Pořady jako seznam",
            subtitle = "Vypnuto = mřížka obalů",
            checked = showList,
            onCheckedChange = { LibraryPrefs.setShowListMode(ctx, it); showList = it },
        )
        if (showList) {
            SettingChips(
                label = "Velikost řádku pořadů",
                options = RowSize.entries.toList(),
                selected = showRow,
                labelOf = { it.label },
                onSelect = { LibraryPrefs.setShowRowSize(ctx, it); showRow = it },
            )
        }
    }
}

/** AMPHORA F3 — Nastavení › Hledání: skupiny výsledků, počet dílů hned, nedávná hledání. */
@Composable
fun SlovoSearchSettingsSection() {
    val ctx = LocalContext.current
    var audioteka by remember { mutableStateOf(SearchPrefs.showAudioteka(ctx)) }
    var newShows by remember { mutableStateOf(SearchPrefs.showNewShows(ctx)) }
    var albums by remember { mutableStateOf(SearchPrefs.showAlbums(ctx)) }
    var shelf by remember { mutableStateOf(SearchPrefs.shelfSize(ctx)) }
    var browse by remember { mutableStateOf(SearchPrefs.showBrowse(ctx)) }
    var rememberRecent by remember { mutableStateOf(SearchPrefs.rememberRecent(ctx)) }
    var recentCount by remember { mutableStateOf(SearchPrefs.recentCountAll(ctx)) }
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        SlovoSearchEverywhereSettings()
        SettingSwitchRow(
            title = "Police Audiotéka · ke koupi",
            subtitle = "Knihy a série z katalogu Audiotéky pod vlastními výsledky",
            checked = audioteka,
            onCheckedChange = { SearchPrefs.setShowAudioteka(ctx, it); audioteka = it },
        )
        var serie by remember { mutableStateOf(SearchPrefs.showSeries(ctx)) }
        SettingSwitchRow(
            title = "Police Série",
            subtitle = "Knižní série (Harry Potter…) se všemi díly v pořadí, nahoře ve výsledcích",
            checked = serie,
            onCheckedChange = { SearchPrefs.setShowSeries(ctx, it); serie = it },
        )
        var forum by remember { mutableStateOf(SearchPrefs.showForum(ctx)) }
        SettingSwitchRow(
            title = "Police Ke stažení z fóra",
            subtitle = "Audioknihy a hry z war-forum (Webshare): přehrát, stáhnout do telefonu nebo uložit do knihovny",
            checked = forum,
            onCheckedChange = { SearchPrefs.setShowForum(ctx, it); forum = it },
        )
        SettingSwitchRow(
            title = "Police Knihy z YouTube a Desky z YouTube Music",
            subtitle = "České audioknihy z YouTube složené z dílů a oficiální alba z YouTube Music (scénky, mluvené slovo)",
            checked = albums,
            onCheckedChange = { SearchPrefs.setShowAlbums(ctx, it); albums = it },
        )
        SettingSwitchRow(
            title = "Police Podcasty k odběru",
            subtitle = "Podcasty a kanály, které ještě nesleduješ, s tlačítkem Sledovat",
            checked = newShows,
            onCheckedChange = { SearchPrefs.setShowNewShows(ctx, it); newShows = it },
        )
        SettingSwitchRow(
            title = "Na prázdném Hledat ukázat kategorie",
            subtitle = "Rozhlasové hry, četba, pohádky, povídky… z Českého rozhlasu; v kategorii hledá lišta jen v ní",
            checked = browse,
            onCheckedChange = { SearchPrefs.setShowBrowse(ctx, it); browse = it },
        )
        var aboutLines by remember { mutableStateOf(SearchPrefs.browseAboutLines(ctx)) }
        SettingChips(
            label = "Díla v kategorii: řádků „o čem to je“ pod názvem",
            options = listOf(0, 2, 3, 4),
            selected = aboutLines,
            labelOf = { if (it == 0) "Skrýt" else "$it" },
            onSelect = { SearchPrefs.setBrowseAboutLines(ctx, it); aboutLines = it },
        )
        var scrollTop by remember { mutableStateOf(SearchPrefs.browseScrollTop(ctx)) }
        SettingSwitchRow(
            title = "Šipka nahoru v kategorii",
            subtitle = "Po odscrollování mřížky děl tlačítko zpět na začátek",
            checked = scrollTop,
            onCheckedChange = { SearchPrefs.setBrowseScrollTop(ctx, it); scrollTop = it },
        )
        var related by remember { mutableStateOf(SearchPrefs.showRelated(ctx)) }
        SettingSwitchRow(
            title = "Související u titulu",
            subtitle = "V detailu knihy, hry i Audioteky police „Hraje…“, „Další od autora“, kategorie a „K poslechu zdarma“ s proklikem",
            checked = related,
            onCheckedChange = { SearchPrefs.setShowRelated(ctx, it); related = it },
        )
        var rating by remember { mutableStateOf(SearchPrefs.showRating(ctx)) }
        SettingSwitchRow(
            title = "Hodnocení z Databáze knih",
            subtitle = "V detailu knihy hodnocení čtenářů (★ 92 %) vedle roku a žánru; z našeho katalogu, bez čekání na web",
            checked = rating,
            onCheckedChange = { SearchPrefs.setShowRating(ctx, it); rating = it },
        )
        var original by remember { mutableStateOf(SearchPrefs.showOriginal(ctx)) }
        SettingSwitchRow(
            title = "Původní název a světová série",
            subtitle = "V detailu cizí knihy řádek „Originál: Good Omens · Série: …“ z Wikidat",
            checked = original,
            onCheckedChange = { SearchPrefs.setShowOriginal(ctx, it); original = it },
        )
        SettingChips(
            label = "Karet v polici (ve „Vše“; celou skupinu ukáže její chip)",
            options = SearchPrefs.shelfChoices,
            selected = shelf,
            labelOf = { "$it" },
            onSelect = { SearchPrefs.setShelfSize(ctx, it); shelf = it },
        )
        SettingSwitchRow(
            title = "Pamatovat hledání a naposledy otevřené",
            subtitle = "Vypnutím se uložená hledání i Naposledy otevřené smažou",
            checked = rememberRecent,
            onCheckedChange = {
                SearchPrefs.setRememberRecent(ctx, it); rememberRecent = it
                recentCount = SearchPrefs.recentCountAll(ctx)
            },
        )
        if (recentCount > 0) {
            TextButton(onClick = { SearchPrefs.clearRecentAll(ctx); recentCount = 0 }) {
                Text("Vymazat nedávná hledání všech profilů ($recentCount)")
            }
        }
    }
}

private fun <T> List<T>.swapped(a: Int, b: Int): List<T> = toMutableList().also {
    val t = it[a]; it[a] = it[b]; it[b] = t
}
