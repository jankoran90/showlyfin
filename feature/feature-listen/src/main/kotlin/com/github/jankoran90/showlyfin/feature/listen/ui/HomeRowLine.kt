package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.search.SearchThumb
import java.util.Calendar

/**
 * Katalog #20 KO1 / C2 „stejný řádek všude“: řádek položky police (Nové díly na Domů) — obal, název,
 * „pořad · kdy · délka“. Ťuk = přehrát (jako karta), podržení = stejná nabídka akcí jako u karty.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeRowLine(model: SlovoMediaModel, timestampMs: Long?, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = Spacing.xs, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchThumb(model.coverUrl, circle = false, placeholder = model.placeholder)
        Column(Modifier.weight(1f).padding(horizontal = Spacing.m)) {
            Text(model.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val line = listOfNotNull(model.subtitle, timestampMs?.let(::whenLabel), model.meta).joinToString(" · ")
            if (line.isNotEmpty()) Text(
                line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (model.playing) Icon(Icons.Rounded.GraphicEq, contentDescription = "Hraje", tint = MaterialTheme.colorScheme.primary)
    }
}

/** dnes / včera / po … ne / 12. 12. */
private fun whenLabel(ms: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance()
    fun dayIndex(c: Calendar) = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
    val diff = dayIndex(today) - dayIndex(day)
    return when {
        diff <= 0 -> "dnes"
        diff == 1 -> "včera"
        diff < 7 -> DAYS[day.get(Calendar.DAY_OF_WEEK) - 1]
        else -> "${day.get(Calendar.DAY_OF_MONTH)}. ${day.get(Calendar.MONTH) + 1}."
    }
}

private val DAYS = listOf("ne", "po", "út", "st", "čt", "pá", "so")
