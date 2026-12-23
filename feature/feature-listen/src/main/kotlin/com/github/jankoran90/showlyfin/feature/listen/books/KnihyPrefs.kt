package com.github.jankoran90.showlyfin.feature.listen.books

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing

/**
 * Katalog #25 RA3 — řady nahoře v Knihách: „Rozposlouchané“ a pod ní „Autoři a čtenáři“ (každá zvlášť
 * vypínatelná, výchozí obě zapnuté). Prázdná řada se schová sama.
 */
object KnihyPrefs {
    private const val PREFS = "slovo_knihy"
    private const val KEY_CONTINUE = "row_continue"
    private const val KEY_PEOPLE = "row_people"

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun showContinue(ctx: Context) = p(ctx).getBoolean(KEY_CONTINUE, true)
    fun setShowContinue(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_CONTINUE, v).apply()
    fun showPeople(ctx: Context) = p(ctx).getBoolean(KEY_PEOPLE, true)
    fun setShowPeople(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_PEOPLE, v).apply()
}

/** Nastavení › Řady v Knihách (RA3): dva přepínače, každá řada zvlášť. */
@Composable
fun KnihyRowsSettingsSection() {
    val ctx = LocalContext.current
    var cont by remember { mutableStateOf(KnihyPrefs.showContinue(ctx)) }
    var people by remember { mutableStateOf(KnihyPrefs.showPeople(ctx)) }
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.xs)) {
        SwitchRow("Rozposlouchané", "Nahoře v Knihách rozehrané knihy s procentem", cont) {
            KnihyPrefs.setShowContinue(ctx, it); cont = it
        }
        SwitchRow("Autoři a čtenáři", "Pod Rozposlouchanými lidé, které sis uložil do Knihovny", people) {
            KnihyPrefs.setShowPeople(ctx, it); people = it
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Spacing.m)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
