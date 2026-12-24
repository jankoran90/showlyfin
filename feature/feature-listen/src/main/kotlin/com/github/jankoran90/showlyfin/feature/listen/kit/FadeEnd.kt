package com.github.jankoran90.showlyfin.feature.listen.kit

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

// Tester 2.0.37 (P3): sdílené pro všechny vodorovné lišty čipů (SlovoFilterBar, úvod Hledat).
/**
 * N101 (tester 2.0.35, 1080 px): poslední čip uříznutý ostrou hranou vypadal jako chyba — dokud jde lišta posunout
 * dál, pravý okraj se rozplyne (je vidět, že čipy pokračují). Na konci posunu bez přechodu.
 */
internal fun Modifier.fadeEnd(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            val w = FADE_END.toPx().coerceAtMost(size.width)
            drawRect(
                brush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                topLeft = Offset(size.width - w, 0f),
                size = Size(w, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

private val FADE_END = 32.dp
