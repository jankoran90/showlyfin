package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode

@Composable
internal fun InlineChapterList(
    modifier: Modifier,
    chapters: List<com.github.jankoran90.showlyfin.data.abs.model.Chapter>,
    currentIndex: Int?,
    onSeek: (Double) -> Unit,
) {
    val listState = rememberLazyListState()
    val currentPos = chapters.indexOfFirst { it.index == currentIndex }
    LaunchedEffect(currentPos) {
        if (currentPos >= 0) runCatching { listState.scrollToItem(currentPos) }
    }
    Column(modifier) {
        ListHeader("Kapitoly · ${chapters.size}")
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(chapters, key = { _, ch -> ch.index }) { _, ch ->
                val isCur = ch.index == currentIndex
                val accent = MaterialTheme.colorScheme.primary
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSeek(ch.startSec) }
                        .background(if (isCur) accent.copy(alpha = 0.16f) else Color.Transparent)
                        .padding(horizontal = 6.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (isCur) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        ch.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isCur) accent else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    Text(
                        fmt((ch.startSec * 1000).toLong()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun InlineQueueList(
    modifier: Modifier,
    queue: List<QueuedEpisode>,
    currentEpisodeId: String?,
    display: EpisodeDisplaySettings,
    /** 0 vypnuto, 1 odebrat, 2 stáhnout, 3 přehrát, 4 na začátek (Nastavení → Přehrávač). */
    swipeLeft: Int,
    swipeRight: Int,
    onPlay: (QueuedEpisode) -> Unit,
    onSwipe: (QueuedEpisode, action: Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onClear: () -> Unit,
    /** AMPHORA F1: obrazovka Fronta má vlastní hlavičku (souhrn + akce) → tady bez. */
    showHeader: Boolean = true,
    /** „Vymazat frontu“ pod posledním dílem (user 19. 12. 08:34) — v přehrávači; obrazovka Fronta má akci v hlavičce. */
    clearAtEnd: Boolean = showHeader,
    contentPadding: PaddingValues = PaddingValues(),
    /** AMPHORA F1: druhý řádek s průběhem („zbývá 42 min“) a průběh 0..1 — jen kde je znám. */
    metaFor: (QueuedEpisode) -> String? = { null },
    progressFor: (QueuedEpisode) -> Float? = { null },
    /** User 2026-11-23 „ve frontě chybí větší správa… longpress“ — nabídka akcí dílu. */
    onLongPress: ((QueuedEpisode) -> Unit)? = null,
    /** Obrazovka Fronta: položky pod frontou (Rozposlouchané) ve stejném seznamu. */
    footer: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
) {
    val queueState = rememberUpdatedState(queue)
    val swipeReach = QueuePrefs.swipeReach(androidx.compose.ui.platform.LocalContext.current)
    val listState = rememberLazyListState()
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragAccum by remember { mutableStateOf(0f) }

    Column(modifier) {
        if (showHeader) {
            // User 19. 12. 08:34: bez počtu; Vymazat frontu až pod posledním dílem uprostřed (níž v seznamu).
            ListHeader("Fronta", Modifier.fillMaxWidth())
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth(), contentPadding = contentPadding) {
            itemsIndexed(queue, key = { _, q -> q.episodeId }) { _, q ->
                val isCur = q.episodeId == currentEpisodeId
                val isDragging = q.episodeId == draggingId
                // Tester 2.0.6 (P2): podržení úchytu spustilo i dlouhý stisk řádku → po přetažení se otevřela nabídka.
                // Prst na úchytu (zachyceno v průchodu Initial, dřív než řádek) dlouhý stisk řádku vypne.
                val handleDown = remember { mutableStateOf(false) }
                val accent = MaterialTheme.colorScheme.primary
                val actionFor: (SwipeToDismissBoxValue) -> Int = { v ->
                    when (v) {
                        SwipeToDismissBoxValue.EndToStart -> swipeLeft
                        SwipeToDismissBoxValue.StartToEnd -> swipeRight
                        else -> 0
                    }
                }
                val dismissState = rememberSwipeToDismissBoxState(
                    positionalThreshold = { it * swipeReach },
                    confirmValueChange = { v -> v == SwipeToDismissBoxValue.Settled || actionFor(v) != 0 },
                )
                // User 2026-12-18 21:30 („swipe nefunguje“, řádek zaseklý v půlce s Odebrat): odmítnutá změna stavu
                // v confirmValueChange nechá M3 řádek viset uprostřed. Proto stav vždy přijmout, akci provést tady
                // a řádek vrátit — po skutečném odebrání zmizí z kompozice dřív, než se vrátí.
                val swipedQ by rememberUpdatedState(q)
                LaunchedEffect(dismissState.currentValue) {
                    val v = dismissState.currentValue
                    if (v != SwipeToDismissBoxValue.Settled) {
                        // Tester 2.0.4: akce MUSÍ proběhnout před vrácením — reset() změní currentValue, tím se
                        // tenhle efekt zruší a akce by se nikdy nezavolala (řádek visel na „Odebrat“). Vrácení
                        // okamžitě (snapTo) ve stejném kroku, takže saveable stav si „odtaženo“ nezapamatuje.
                        val action = actionFor(v)
                        if (action != 0) onSwipe(swipedQ, action)
                        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                    }
                }
                SwipeToDismissBox(
                    state = dismissState,
                    // Díl knihy: swipe vypnutý (user 19. 12. 08:37), stejně jako úchyt.
                    enableDismissFromStartToEnd = swipeRight != 0 && !q.bookPart,
                    enableDismissFromEndToStart = swipeLeft != 0 && !q.bookPart,
                    modifier = Modifier
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) dragAccum else 0f },
                    backgroundContent = { QueueSwipeBackground(dismissState, swipeLeft, swipeRight) },
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                when {
                                    // Hrající řádek během tažení neprůhledně, jinak by jím prosvítalo pozadí akce (snímek 21:30).
                                    isCur && dismissState.dismissDirection == SwipeToDismissBoxValue.Settled && !isDragging -> accent.copy(alpha = 0.16f)
                                    isCur -> accent.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.background)
                                    // Průhledný řádek, ať barva z obalu v přehrávači projde až dolů (user 2026-11-21 21:02);
                                    // plné pozadí jen během tažení do strany, aby nebylo vidět barevné pozadí akce.
                                    dismissState.dismissDirection == SwipeToDismissBoxValue.Settled && !isDragging -> Color.Transparent
                                    else -> MaterialTheme.colorScheme.background
                                },
                            )
                            .combinedClickable(
                                onClick = { onPlay(q) },
                                onLongClick = onLongPress?.let { { if (!handleDown.value && draggingId == null) it(q) } },
                            )
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isCur) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = "Hraje", tint = accent, modifier = Modifier.size(18.dp))
                        } else {
                            QueueThumb(q.coverUrl, size = 36)
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            GuestBanner(q.guest, display)
                            Text(
                                q.queueTitle,
                                style = episodeTitleStyle(display),
                                // Právě hrající: akcent jako v detailu pořadu (user 19:28 „tady je to přehlednější“) + tučně;
                                // čitelnost řeší kratší záře přehrávače.
                                color = if (isCur) accent else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (isCur) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                                maxLines = display.titleLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // Tester FS1: podtitul, který jen opakuje název („Babička / Babička“), se nekreslí.
                            q.podcastTitle?.takeIf { it.isNotBlank() && !it.trim().equals(q.title.trim(), ignoreCase = true) }?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            metaFor(q)?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isCur) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            progressFor(q)?.takeIf { it > 0f }?.let { p ->
                                LinearProgressIndicator(
                                    progress = { p.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp),
                                    color = accent,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                )
                            }
                            EpisodeDescriptionText(description = q.description, display = display)
                        }
                        // Velký úchyt pro přetažení (změna pořadí) — long-press + tah nahoru/dolů.
                        // Díl knihy (kapitola série) úchyt nemá — pořadí je dané (user 19. 12. 08:36).
                        if (!q.bookPart) Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = "Přetáhnout pro změnu pořadí",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(40.dp)
                                .padding(start = 4.dp)
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                        handleDown.value = true
                                        try {
                                            // Revize 2.0.7: až do zvednutí prstu, i když sklouzne z úchytu (waitForUp
                                            // by skončilo při opuštění úchytu a dlouhý stisk řádku by nabídku otevřel).
                                            do {
                                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            } while (ev.changes.any { it.pressed })
                                        } finally {
                                            handleDown.value = false
                                        }
                                    }
                                }
                                .pointerInput(q.episodeId) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { draggingId = q.episodeId; dragAccum = 0f },
                                        onDragEnd = { draggingId = null; dragAccum = 0f },
                                        onDragCancel = { draggingId = null; dragAccum = 0f },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragAccum += amount.y
                                            val itemH = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
                                            if (itemH > 0) {
                                                val cur = queueState.value.indexOfFirst { it.episodeId == draggingId }
                                                // Tester 2.0.7: cizí díl přeskočí celou knihu (souvislé díly), nevloží se doprostřed.
                                                if (dragAccum > itemH && cur in 0 until queueState.value.lastIndex) {
                                                    val to = bookRunEnd(queueState.value, cur + 1, +1)
                                                    onMove(cur, to); dragAccum -= itemH // skok přes knihu: odečíst jen jeden řádek, jinak by se díl vracel zpět (kmitání)
                                                } else if (dragAccum < -itemH && cur > 0) {
                                                    val to = bookRunEnd(queueState.value, cur - 1, -1)
                                                    onMove(cur, to); dragAccum += itemH
                                                }
                                            }
                                        },
                                    )
                                },
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            }
            if (clearAtEnd && queue.isNotEmpty()) {
                item(key = "queue-clear") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        TextButton(onClick = onClear) { Text("Vymazat frontu") }
                    }
                }
            }
            footer?.invoke(this)
        }
    }
}

/**
 * Kam až doskočí přesouvaný díl: je-li na [idx] díl knihy ([QueuedEpisode.bookPart]), konec souvislé řady dílů
 * téže knihy ve směru [dir] (stejný pořad); jinak [idx]. Tak se kniha přetažením nerozdělí.
 */
internal fun bookRunEnd(queue: List<QueuedEpisode>, idx: Int, dir: Int): Int {
    val start = queue.getOrNull(idx) ?: return idx
    if (!start.bookPart) return idx
    var j = idx
    while (true) {
        val next = queue.getOrNull(j + dir) ?: break
        if (!next.bookPart || !sameBook(start, next)) break
        j += dir
    }
    return j
}

/** Táž kniha: podle [QueuedEpisode.bookId] (N54), u staré fronty bez něj podle pořadu. */
private fun sameBook(a: QueuedEpisode, b: QueuedEpisode): Boolean =
    if (a.bookId != null && b.bookId != null) a.bookId == b.bookId else a.podcastTitle == b.podcastTitle

/** Pozadí swipe gesta: akce podle Nastavení, „odebrat" červeně, ostatní v barvě akcentu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSwipeBackground(state: SwipeToDismissBoxState, swipeLeft: Int, swipeRight: Int) {
    val (action, align) = when (state.dismissDirection) {
        SwipeToDismissBoxValue.EndToStart -> swipeLeft to Alignment.CenterEnd
        SwipeToDismissBoxValue.StartToEnd -> swipeRight to Alignment.CenterStart
        else -> 0 to Alignment.Center
    }
    if (action == 0) { Box(Modifier.fillMaxSize()); return }
    val (icon, label) = when (action) {
        1 -> Icons.Rounded.Delete to "Odebrat"
        3 -> Icons.Rounded.PlayArrow to "Přehrát"
        // Akce 4 = moveAfterCurrent (za hraný díl) — popisek jako v Nastavení (prohlídka 2026-12-19).
        4 -> Icons.Rounded.ArrowUpward to "Přehrát další"
        else -> Icons.Rounded.CloudDownload to "Stáhnout"
    }
    val remove = action == 1
    SwipeBg(
        align = align,
        color = if (remove) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        icon = icon,
        label = label,
        onColor = if (remove) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
    )
}

@Composable
private fun SwipeBg(
    align: Alignment,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onColor: Color,
) {
    Box(Modifier.fillMaxSize().background(color).padding(horizontal = 20.dp), contentAlignment = align) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = label, tint = onColor, modifier = Modifier.size(20.dp))
            Text(label, color = onColor, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun ListHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(vertical = 6.dp, horizontal = 4.dp),
    )
}

/** Přeskok ◀▶ s konfigurovatelnou velikostí — generická ikona Replay (forward = zrcadlená) + číslo. */
@Composable
internal fun SeekButton(seconds: Int, forward: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(52.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.Replay,
                contentDescription = (if (forward) "+" else "−") + "$seconds s",
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = (if (forward) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier).size(38.dp),
            )
            Text(
                "$seconds",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun QueueThumb(coverUrl: String?, size: Int = 44) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (coverUrl != null) {
            AsyncImage(model = coverUrl, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
    }
}

internal fun fmt(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
