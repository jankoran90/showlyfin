package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing

/**
 * Katalog #25 OP4 (KN1) — prázdný stav Knih: vždy hláška (dřív výchozí „Moje“ ukázalo jen „0“, když nad
 * prázdnou mřížkou byla řada Autoři a čtenáři), případně jedna akce a spinner při načítání.
 */
data class KnihyEmpty(
    val text: String?,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val loading: Boolean = false,
)

@Composable
fun KnihyEmptyView(e: KnihyEmpty, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (e.loading) CircularProgressIndicator()
        e.text?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (e.actionLabel != null && e.onAction != null) TextButton(onClick = e.onAction) { Text(e.actionLabel) }
    }
}
