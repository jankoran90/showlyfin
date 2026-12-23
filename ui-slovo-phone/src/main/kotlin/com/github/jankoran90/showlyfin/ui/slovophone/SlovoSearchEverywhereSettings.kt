package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.github.jankoran90.showlyfin.feature.listen.search.SearchPrefs

/**
 * FOLIANT F7 Hledat všude — Nastavení › Hledat: nejlepší shoda, police Knihy k poslechu / Autoři / Čtou a hrají,
 * prázdné Hledat (Zkus, kategorie jako čipy nebo police) a pauza při psaní.
 */
@Composable
internal fun SlovoSearchEverywhereSettings() {
    val ctx = LocalContext.current
    var rowsInAll by remember { mutableStateOf(SearchPrefs.rowsInAll(ctx)) }
    SettingChips(
        label = "Řádků ve skupině ve Vše",
        subtitle = "Kolik výsledků ukáže každá skupina (Knihy, Díly…), zbytek pod „Vše ›“",
        options = listOf(3, 6, 10, 20),
        selected = rowsInAll,
        labelOf = { "$it" },
        onSelect = { SearchPrefs.setRowsInAll(ctx, it); rowsInAll = it },
    )
    var top by remember { mutableStateOf(SearchPrefs.showTop(ctx)) }
    SettingSwitchRow(
        title = "Nejlepší shoda nahoře",
        subtitle = "Velká karta autora, série, knihy nebo herce, která dotazu odpovídá nejvíc",
        checked = top,
        onCheckedChange = { SearchPrefs.setShowTop(ctx, it); top = it },
    )
    var books by remember { mutableStateOf(SearchPrefs.showCatalogBooks(ctx)) }
    SettingSwitchRow(
        title = "Police Knihy k poslechu",
        subtitle = "Knihy z katalogu (Databáze knih), ke kterým máme nahrávku z fóra, Rozhlasu nebo YouTube",
        checked = books,
        onCheckedChange = { SearchPrefs.setShowCatalogBooks(ctx, it); books = it },
    )
    var authors by remember { mutableStateOf(SearchPrefs.showAuthors(ctx)) }
    SettingSwitchRow(
        title = "Police Autoři",
        subtitle = "Fotka, jméno a kolik knih je k poslechu; ťuk otevře kartu autora (i bez háčků a s přechýlením)",
        checked = authors,
        onCheckedChange = { SearchPrefs.setShowAuthors(ctx, it); authors = it },
    )
    var people by remember { mutableStateOf(SearchPrefs.showPeople(ctx)) }
    SettingSwitchRow(
        title = "Police Čtou a hrají",
        subtitle = "Herci a čtenáři s počtem děl; ťuk ukáže všechno, kde hrají nebo čtou (jen se zapnutým Procházet)",
        checked = people,
        onCheckedChange = { SearchPrefs.setShowPeople(ctx, it); people = it },
    )
    var tryOn by remember { mutableStateOf(SearchPrefs.showTry(ctx)) }
    SettingSwitchRow(
        title = "Prázdné Hledat: Zkus",
        subtitle = "Nejčastější autoři a žánry tvé knihovny jako tipy na hledání",
        checked = tryOn,
        onCheckedChange = { SearchPrefs.setShowTry(ctx, it); tryOn = it },
    )
    var shelves by remember { mutableStateOf(SearchPrefs.browseShelves(ctx)) }
    SettingSwitchRow(
        title = "Prázdné Hledat: kategorie jako police s obaly",
        subtitle = "Vypnuto = kompaktní čipy s počtem děl (víc místa pro Naposledy otevřené)",
        checked = shelves,
        onCheckedChange = { SearchPrefs.setBrowseShelves(ctx, it); shelves = it },
    )
    var pause by remember { mutableStateOf(SearchPrefs.pauseMs(ctx)) }
    SettingChips(
        label = "Hledat při psaní po pauze",
        options = SearchPrefs.pauseChoices,
        selected = pause,
        labelOf = { "$it ms" },
        onSelect = { SearchPrefs.setPauseMs(ctx, it); pause = it },
    )
}
