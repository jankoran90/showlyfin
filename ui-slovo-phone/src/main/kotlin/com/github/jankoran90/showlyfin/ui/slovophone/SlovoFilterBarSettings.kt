package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.kit.FilterMemoryPrefs

/** FOLIANT (SHW-125) FL1 — Nastavení › Lišta filtrů: paměť filtrů na obrazovku a řádek „Pamatuju si“. */
@Composable
fun SlovoFilterBarSettingsSection() {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(FilterMemoryPrefs.mode(ctx)) }
    var row by remember { mutableStateOf(FilterMemoryPrefs.showMemoryRow(ctx)) }
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        SettingChips(
            label = "Pamatovat filtry, řazení a hledaný text (každá obrazovka zvlášť)",
            options = listOf(FilterMemoryPrefs.MODE_ALWAYS, FilterMemoryPrefs.MODE_SESSION, FilterMemoryPrefs.MODE_OFF),
            selected = mode,
            labelOf = { FilterMemoryPrefs.modeLabels[it] },
            onSelect = { FilterMemoryPrefs.setMode(ctx, it); mode = it },
        )
        SettingSwitchRow(
            title = "Řádek „Pamatuju si“",
            subtitle = "Pod lištou ukáže, co je zapnuté, a jedním ✕ to zruší",
            checked = row,
            onCheckedChange = { FilterMemoryPrefs.setShowMemoryRow(ctx, it); row = it },
        )
    }
}
