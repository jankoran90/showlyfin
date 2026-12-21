package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.jankoran90.showlyfin.feature.listen.OwnAudiobookLibrary

/**
 * Volba, komu nová kniha patří (nahrání souborů, dovoz z Audioteky; user 21. 12. 06:33 „komu: uživateli Nel,
 * Honza a pak dětské účty – sdílené“). Prázdné [choices] = volby se načítají / nenačetly → [emptyText].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookOwnerChips(
    choices: List<OwnAudiobookLibrary.Choice>,
    selected: OwnAudiobookLibrary.Recipient?,
    onSelect: (OwnAudiobookLibrary.Choice) -> Unit,
    modifier: Modifier = Modifier,
    emptyText: String = "Volby se načítají, bez volby patří kniha přihlášenému profilu.",
    /** Tester 2.0.19 (P3): v dialogu s vlastním titulkem nadpis neopakovat. */
    showTitle: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showTitle) Text("Komu kniha patří", style = MaterialTheme.typography.labelLarge)
        if (choices.isEmpty()) {
            Text(emptyText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { c ->
                FilterChip(selected = selected == c.recipient, onClick = { onSelect(c) }, label = { Text(c.label) })
            }
        }
        val hint = when (selected) {
            OwnAudiobookLibrary.Recipient.Kids -> "Dětskou knihovnu vidí všechny dětské profily i dospělí."
            is OwnAudiobookLibrary.Recipient.Adult -> "Knihu uvidí jen zvolený profil."
            null -> null
        }
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
