package com.github.jankoran90.showlyfin.feature.listen.ui

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.HomeViewModel.ContinueItem

/**
 * User 2026-11-23 („a co fronta, co ji propojovat s rozposlouchanými?“): pod frontou sekce Rozposlouchané
 * (stejná data jako Přehled › Pokračovat, bez toho, co už je ve frontě nebo hraje). Ťuk = pokračovat,
 * tah doprava = díl přehrát další (kniha do fronty nejde), tah doleva = ukončit poslech (s potvrzením),
 * podržení / ⋮ = nabídka.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun LazyListScope.continueSection(
    items: List<ContinueItem>,
    onPlay: (ContinueItem) -> Unit,
    onActions: (ContinueItem) -> Unit,
    /** Akce tahu podle Nastavení › Přehrávač › Fronta ([ContinueSwipe]). */
    swipeLeft: ContinueSwipe,
    swipeRight: ContinueSwipe,
    onSwipe: (ContinueItem, ContinueSwipe) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "continue_header") {
        Text(
            "Rozposlouchané",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = Spacing.l, top = Spacing.l, bottom = Spacing.xs),
        )
    }
    items(items, key = { "continue_" + it.continueKey() }) { item ->
        val left = swipeLeft.takeIf { it.appliesTo(item) } ?: ContinueSwipe.OFF
        val right = swipeRight.takeIf { it.appliesTo(item) } ?: ContinueSwipe.OFF
        val reach = QueuePrefs.swipeReach(LocalContext.current)
        val actionFor: (SwipeToDismissBoxValue) -> ContinueSwipe = { v ->
            when (v) {
                SwipeToDismissBoxValue.StartToEnd -> right
                SwipeToDismissBoxValue.EndToStart -> left
                else -> ContinueSwipe.OFF
            }
        }
        val state = rememberSwipeToDismissBoxState(
            positionalThreshold = { it * reach },
            confirmValueChange = { v -> v == SwipeToDismissBoxValue.Settled || actionFor(v) != ContinueSwipe.OFF },
        )
        // User 2026-12-18 21:30: odmítnutý stav (false) nechá M3 řádek viset v půlce → přijmout, provést, vrátit.
        // Položka se vždy vrátí; zmizí až po skutečné akci (fronta / ukončení).
        val swiped by rememberUpdatedState(item)
        LaunchedEffect(state.currentValue) {
            val v = state.currentValue
            if (v != SwipeToDismissBoxValue.Settled) {
                // Prohlídka 2026-12-19 (parita s frontou, tester 2.0.4): akce PŘED vrácením — reset() mění
                // currentValue, tím zruší tenhle efekt a akce by se nezavolala. Vrácení okamžité (snapTo),
                // ať si saveable stav „odtaženo“ nezapamatuje a akci po návratu položky nezopakuje.
                val action = actionFor(v)
                if (action != ContinueSwipe.OFF) onSwipe(swiped, action)
                state.snapTo(SwipeToDismissBoxValue.Settled)
            }
        }
        SwipeToDismissBox(
            state = state,
            enableDismissFromStartToEnd = right != ContinueSwipe.OFF,
            enableDismissFromEndToStart = left != ContinueSwipe.OFF,
            backgroundContent = {
                ContinueSwipeBackground(
                    state.dismissDirection,
                    if (state.dismissDirection == SwipeToDismissBoxValue.StartToEnd) right else left,
                )
            },
        ) {
            ContinueRow(item, onPlay, onActions, solid = state.dismissDirection != SwipeToDismissBoxValue.Settled)
        }
    }
}

/** Akce tahu u Rozposlouchaných (user 2026-11-23 09:54 „nastavení actions, co dělá doleva doprava“). */
enum class ContinueSwipe(val label: String) {
    OFF("Vypnuto"),
    PLAY_NEXT("Přehrát další"),
    QUEUE_END("Na konec fronty"),
    PLAY("Pokračovat"),
    END("Ukončit poslech");

    /** Knihu do fronty zařadit nejde (fronta = díly). */
    fun appliesTo(item: ContinueItem): Boolean = !(item is ContinueItem.Book && (this == PLAY_NEXT || this == QUEUE_END))
}

@OptIn(ExperimentalFoundationApi::class)
@androidx.compose.runtime.Composable
private fun ContinueRow(item: ContinueItem, onPlay: (ContinueItem) -> Unit, onActions: (ContinueItem) -> Unit, solid: Boolean) {
    val model = when (item) {
        is ContinueItem.Book -> bookModel(item.book)
        is ContinueItem.Episode -> SlovoMediaModel(
            title = item.episode.title,
            subtitle = item.sourceTitle,
            coverUrl = item.episode.imageUrl,
            progress = item.progress.takeIf { it > 0f },
            meta = remainingLabel(item.posMs, item.durMs),
            placeholder = Icons.Rounded.Headphones,
        )
    }
    SlovoMediaRow(
        model = model,
        onClick = { onPlay(item) },
        onLongClick = { onActions(item) },
        modifier = Modifier.background(if (solid) MaterialTheme.colorScheme.background else Color.Transparent),
        trailing = {
            IconButton(onClick = { onActions(item) }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Akce") }
        },
    )
}

@androidx.compose.runtime.Composable
private fun ContinueSwipeBackground(direction: SwipeToDismissBoxValue, action: ContinueSwipe) {
    if (direction == SwipeToDismissBoxValue.Settled || action == ContinueSwipe.OFF) { Box(Modifier.fillMaxSize()); return }
    val icon = when (action) {
        ContinueSwipe.PLAY_NEXT -> Icons.AutoMirrored.Rounded.PlaylistPlay
        ContinueSwipe.QUEUE_END -> Icons.AutoMirrored.Rounded.PlaylistAdd
        ContinueSwipe.PLAY -> Icons.Rounded.Headphones
        else -> Icons.Rounded.Close
    }
    val danger = action == ContinueSwipe.END
    val color = if (danger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val onColor = if (danger) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    val align = if (direction == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
    Box(Modifier.fillMaxSize().background(color).padding(horizontal = Spacing.xl), contentAlignment = align) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = onColor)
            Text(action.label, color = onColor, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = Spacing.s))
        }
    }
}

/** Klíč položky — kniha podle id, díl podle resume klíče (stejný jako ve frontě). */
internal fun ContinueItem.continueKey(): String = when (this) {
    is ContinueItem.Book -> "book:" + book.id
    is ContinueItem.Episode -> "ep:" + (episode.resumeKey ?: episode.id)
}

/** Nabídka položky Rozposlouchaných. */
internal fun continueActions(
    item: ContinueItem,
    onPlay: () -> Unit,
    onEnqueue: (atFront: Boolean) -> Unit,
    onOpen: () -> Unit,
    onEnd: () -> Unit,
): List<ListenEpisodeAction> = buildList {
    add(ListenEpisodeAction(Icons.Rounded.Headphones, "Pokračovat", onClick = onPlay))
    if (item is ContinueItem.Episode) {
        add(ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "Přehrát další") { onEnqueue(true) })
        add(ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Na konec fronty") { onEnqueue(false) })
    }
    add(ListenEpisodeAction(Icons.Rounded.OpenInNew, if (item is ContinueItem.Book) "Otevřít knihu" else "Otevřít pořad", onClick = onOpen))
    add(ListenEpisodeAction(Icons.Rounded.Close, "Ukončit poslech", confirmMessage = endMessage(item), onClick = onEnd))
}

internal fun endMessage(item: ContinueItem): String =
    if (item is ContinueItem.Book) "Kniha zmizí z Rozposlouchaných a uložená pozice se smaže."
    else "Díl zmizí z Rozposlouchaných a uložená pozice se smaže."

/** Volba „Rozposlouchané ve Frontě“ (Nastavení › Přehrávač), výchozí zapnuto. */
object QueuePrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("slovo_queue", Context.MODE_PRIVATE)
    fun showContinue(ctx: Context): Boolean = p(ctx).getBoolean("show_continue", true)
    fun setShowContinue(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_continue", v).apply()
    /** Oblíbené díly (srdíčko v přehrávači) jako sekce Fronty. */
    fun showFavorites(ctx: Context): Boolean = p(ctx).getBoolean("show_favorites", true)
    fun setShowFavorites(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_favorites", v).apply()
    fun swipeLeft(ctx: Context): ContinueSwipe = ContinueSwipe.entries.getOrElse(p(ctx).getInt("swipe_left", ContinueSwipe.END.ordinal)) { ContinueSwipe.END }
    fun setSwipeLeft(ctx: Context, v: ContinueSwipe) = p(ctx).edit().putInt("swipe_left", v.ordinal).apply()
    fun swipeRight(ctx: Context): ContinueSwipe = ContinueSwipe.entries.getOrElse(p(ctx).getInt("swipe_right", ContinueSwipe.PLAY_NEXT.ordinal)) { ContinueSwipe.PLAY_NEXT }
    fun setSwipeRight(ctx: Context, v: ContinueSwipe) = p(ctx).edit().putInt("swipe_right", v.ordinal).apply()
    /** Jak daleko táhnout do strany, než se akce provede (user 14. 12. 19:23: „chce víc natáhnout, ale už to víc
     *  nejde“): podíl šířky řádku. Výchozí krátký tah. */
    val SWIPE_REACH = listOf(0.2f to "Krátký", 0.35f to "Střední", 0.5f to "Dlouhý")
    fun swipeReach(ctx: Context): Float = SWIPE_REACH.getOrElse(p(ctx).getInt("swipe_reach", 0)) { SWIPE_REACH[0] }.first
    fun swipeReachIndex(ctx: Context): Int = p(ctx).getInt("swipe_reach", 0).coerceIn(0, SWIPE_REACH.lastIndex)
    fun setSwipeReach(ctx: Context, i: Int) = p(ctx).edit().putInt("swipe_reach", i).apply()
}
