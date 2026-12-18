package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.feature.listen.HomeLayoutPrefs
import com.github.jankoran90.showlyfin.feature.listen.HomeLayoutViewModel

/**
 * User (2026-09-29 13:12–13:14) — Nastavení → „Zobrazení Domů": mřížka (2 sloupce, dosavadní) nebo jeden
 * sloupec s popisem epizody a časovým údajem. Progressive disclosure: volby seznamu jen když je seznam zapnutý.
 */
@Composable
internal fun SlovoHomeLayoutSection(viewModel: HomeLayoutViewModel = hiltViewModel()) {
    val layout by viewModel.layout.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Katalog KO1: Pokračovat jako řada (výchozí), nebo dřívější mřížka / seznam přes celou obrazovku.
        SettingChips(
            label = "Pokračovat",
            subtitle = "Řada = rozposlouchané v jedné vodorovné řadě nahoře, pod ní Nové díly, Pokračovat děti a další police.",
            options = listOf("row", "grid", "list"),
            selected = when { layout.continueRow -> "row"; layout.list -> "list"; else -> "grid" },
            labelOf = { when (it) { "row" -> "Řada"; "list" -> "Seznam (1 sloupec)"; else -> "Mřížka (2 sloupce)" } },
            onSelect = { v -> viewModel.update { it.copy(continueRow = v == "row", list = v == "list") } },
        )
        SettingChips(
            label = "Rozposlouchané z jednoho pořadu nebo série",
            subtitle = "Sbalit = díly jednoho pořadu (Trabantem) a knihy jedné série (Harry Potter) pod jednou kartou s počtem; ťuk ji rozbalí, ▶ pokračuje naposled poslouchaným.",
            options = listOf(true, false),
            selected = layout.groupContinue,
            labelOf = { if (it) "Sbalit pod kartu" else "Každý zvlášť" },
            onSelect = { v -> viewModel.update { it.copy(groupContinue = v) } },
        )
        SettingChips(
            label = "Ťuk na díl podcastu",
            subtitle = "Otevřít pořad = díl se ukáže mezi ostatními (jako u audioknih), přehrát jde tlačítkem ▶ na kartě.",
            options = listOf(true, false),
            selected = layout.episodeTapOpensShow,
            labelOf = { if (it) "Otevřít pořad" else "Rovnou přehrát" },
            onSelect = { v -> viewModel.update { it.copy(episodeTapOpensShow = v) } },
        )
        SettingChips(
            label = "Série v pořadu",
            subtitle = "Kniha = jedna karta s kapitolami (díly), Přehrát pokračuje dalším dílem. Seznam = rozbalovací řádek s díly.",
            options = listOf(true, false),
            selected = layout.seriesAsBook,
            labelOf = { if (it) "Jako kniha" else "Rozbalit v seznamu" },
            onSelect = { v -> viewModel.update { it.copy(seriesAsBook = v) } },
        )
        if (layout.seriesAsBook) {
            SettingChips(
                label = "Díl ze série na Domů",
                subtitle = "Kniha = název knihy a „kapitola 2/13 · název dílu“, ťuk otevře knihu na té kapitole.",
                options = listOf(true, false),
                selected = layout.episodeAsBook,
                labelOf = { if (it) "Jako kniha" else "Jako díl" },
                onSelect = { v -> viewModel.update { it.copy(episodeAsBook = v) } },
            )
            SettingChips(
                label = "Pořad o jedné sérii",
                subtitle = "Třeba Trabantem Jižní Amerikou: otevřít rovnou knihu, nebo nejdřív kartu série.",
                options = listOf(true, false),
                selected = layout.singleSeriesOpensBook,
                labelOf = { if (it) "Rovnou kniha" else "Karta série" },
                onSelect = { v -> viewModel.update { it.copy(singleSeriesOpensBook = v) } },
            )
        }
        if (layout.list) {
            SettingChips(
                label = "Cover v seznamu",
                subtitle = "Velký = přes celou šířku, díl se vždy vejde celý na obrazovku. Malý = hustší seznam.",
                options = listOf(true, false),
                selected = layout.bigCover,
                labelOf = { if (it) "Velký" else "Malý vlevo" },
                onSelect = { v -> viewModel.update { it.copy(bigCover = v) } },
            )
            SettingChips(
                label = "Popis epizody",
                options = HomeLayoutPrefs.DESC_LINE_OPTIONS,
                selected = layout.descLines,
                labelOf = { n -> when { n == 0 -> "Skrýt"; n >= 5 -> "$n řádků"; else -> "$n řádky" } },
                onSelect = { v -> viewModel.update { it.copy(descLines = v) } },
            )
            SettingChips(
                label = "Časový údaj",
                options = listOf(true, false),
                selected = layout.remaining,
                labelOf = { if (it) "Zbývá do konce" else "Poslechnuto / celkem" },
                onSelect = { v -> viewModel.update { it.copy(remaining = v) } },
            )
        }
    }
}
