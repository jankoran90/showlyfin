package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel

private val SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 2f, 3f)
private val SLEEP_OPTIONS = listOf(5, 15, 30, 45, 60, 90, 120)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudiobookPlayerScreen(
    itemId: String?,
    fromStart: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    startSec: Double? = null,
    episodeId: String? = null,
    /** Matyho režim: audiokniha pod jeho ABS účtem (police Pokračovat děti / čip Maty). */
    asKid: Boolean = false,
    // PERCH (SHW-69): klik na cover → seznam dílů rodičovského pořadu/knihy (cíl odvodí VM ze zdroje).
    onOpenSource: (com.github.jankoran90.showlyfin.feature.listen.ListenSourceTarget) -> Unit = {},
    // SLOVO-KIDS-EPISODE: dětský profil = žádný přepínač na video (parita se zdrojovými obrazovkami).
    audioOnly: Boolean = false,
    // ADAPT (2026-09-04, user screenshot „chybí mi tam přepínač na verzi audio/video přímo ve
    // frontě"): přepnutí PRÁVĚ HRANÉ epizody z poslechu na video, se zachováním pozice.
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit = { _, _, _ -> },
    /** FOLIANT C1: klik na autora knihy → stránka člověka (cid `autor:…`, jméno). */
    onOpenPerson: ((String, String) -> Unit)? = null,
    /** „Verze ›“ u knihy z knihovny → karta knihy s Jinými verzemi (název, autor, ABS itemId, obal); null = štítek bez prokliku. */
    onOpenVersions: ((title: String, author: String?, itemId: String, cover: String?) -> Unit)? = null,
    viewModel: AudiobookPlayerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    // Revize (Codex+Claude): chyba Matyho účtu musí být vidět i v přehrávači (Domů/Knihy tu nejsou ve stromu).
    val kidCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.kidNotice.collect {
            android.widget.Toast.makeText(kidCtx, it, android.widget.Toast.LENGTH_LONG).show()
            // Prohlídka 2026-12-19: Matyho kniha se nespustila → přehrávač zavřít, jinak by ukazoval (a ovládal)
            // položku dospělého, jako by byla Matyho, nebo trvale „Načítám…“.
            if (itemId != null && asKid) onBack()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.notice.collect { android.widget.Toast.makeText(kidCtx, it, android.widget.Toast.LENGTH_LONG).show() }
    }
    var confirmClearAll by remember { mutableStateOf(false) }

    // itemId != null = otevřeno z detailu (spustit knihu / epizodu); null = expand z mini-playeru (už hraje).
    // Jen při PRVNÍM vstupu: návrat Zpět na tento krok (stav kroku drží SaveableStateProvider) nebo otočení
    // nesmí pozastavenou knihu znovu rozjet ani „Od začátku“ znovu přetočit na 0.
    var opened by rememberSaveable(itemId, episodeId, startSec) { mutableStateOf(false) }
    LaunchedEffect(itemId, episodeId, startSec) {
        if (itemId != null && !opened) {
            opened = true
            viewModel.open(itemId, fromStart, startSec, episodeId, asKid = asKid)
        }
    }

    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    // AMPHORA F5 / PR2: záložky právě hrané položky (značky na ose, seznam pod ovládáním).
    val allBookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val bookmarkKey = remember(state.currentItemId, state.currentEpisodeId) { viewModel.currentBookmarkKey() }
    val itemBookmarks = remember(allBookmarks, bookmarkKey) {
        allBookmarks.filter { it.itemKey == bookmarkKey }.sortedBy { it.posMs }
    }
    var showBookmarks by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf(0f) }
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }

    // CADENCE Fáze E: tah dolů (z horní lišty nebo coveru) sbalí přehrávač do mini-playeru (jako Deezer/Qobuz).
    val collapseOffset = remember { Animatable(0f) }
    val dragScope = rememberCoroutineScope()
    val collapseThresholdPx = with(LocalDensity.current) { 120.dp.toPx() }
    val collapseDrag = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onVerticalDrag = { change, dragAmount ->
                val newY = (collapseOffset.value + dragAmount).coerceAtLeast(0f)
                dragScope.launch { collapseOffset.snapTo(newY) }
                if (dragAmount > 0f) change.consume()
            },
            onDragEnd = {
                if (collapseOffset.value > collapseThresholdPx) onBack()
                else dragScope.launch { collapseOffset.animateTo(0f) }
            },
            onDragCancel = { dragScope.launch { collapseOffset.animateTo(0f) } },
        )
    }

    // AMPHORA F4 / PR3: pozadí podle barvy obalu (Nastavení › Přehrávač), jinak barvy motivu.
    val coverTint = rememberCoverTint(state.coverUrl, viewModel.playerPrefs.colorFromCover)

    ListenExpressiveTheme {
        PlayerStatusBarIcons(MaterialTheme.colorScheme.background)
        Column(
            modifier
                .fillMaxSize()
                .graphicsLayer { translationY = collapseOffset.value }
                .background(MaterialTheme.colorScheme.background)
                .then(
                    if (coverTint != null) Modifier.background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            // Záře jen v horní části (user 14. 12. 19:24: „neprotahuj ji tak dolů, nejde přečíst
                            // titulek toho, co hraje“) — fronta pod ovládáním zůstává na čistém pozadí.
                            0f to coverTint.copy(alpha = 0.5f),
                            0.4f to coverTint.copy(alpha = 0.15f),
                            0.55f to androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    ) else Modifier,
                )
                // Test F8 (P2): shell od F1 insety nedává → šipka Zpět ležela pod hodinami stavové lišty.
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Horní lišta = úchyt pro tah dolů (sbalit). IconButton = klasický „zpět".
            Row(
                Modifier.fillMaxWidth().then(collapseDrag),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět", tint = MaterialTheme.colorScheme.onBackground)
                }
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = "Sbalit přehrávač",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.size(40.dp))
            }

            if (error != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(error!!, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }

            // Prázdný přehrávač (po „Vymazat vše včetně přehrávaného") — nic nehraje, fronta prázdná.
            if (!state.isActive && itemId == null && !state.isBuffering) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Přehrávač je prázdný.\nVyber epizodu nebo audioknihu a začni poslouchat.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                return@Column
            }

            // Cover — menší, ať zbyde místo na seznam.
            // PERCH (SHW-69): klik na cover skočí na seznam dílů rodičovského pořadu/knihy (tah dolů
            // dál sbalí přehrávač — gesta koexistují: vertikální tah konzumuje collapseDrag, ťuk projde).
            // BUG (2026-09-29, user screenshot Cukrfree #74): YouTube/ČT náhled (4:3 hqdefault se
            // zapečenými černými pruhy) ve čtvercovém rámu = malý obrázek obklopený černou. Video
            // epizody teď mají širší 16:9 rám s ořezem (Crop odstřihne i zapečené pruhy).
            val wideCover = state.currentEpisodeId?.let { it.startsWith("yt:") || it.startsWith("ctv:") } == true
            Box(
                Modifier
                    .fillMaxWidth(if (wideCover) 0.72f else 0.42f)
                    .aspectRatio(if (wideCover) 16f / 9f else 1f)
                    .then(collapseDrag)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { viewModel.currentSourceTarget()?.let(onOpenSource) },
                contentAlignment = Alignment.Center,
            ) {
                if (state.coverUrl != null) {
                    AsyncImage(
                        model = state.coverUrl,
                        contentDescription = state.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = if (wideCover) ContentScale.Crop else ContentScale.Fit,
                    )
                }
                if (state.isBuffering) CircularProgressIndicator()
            }

            Spacer(Modifier.height(10.dp))
            // Host jako poutač nad titulkem i v now-playing (když je rozpoznán a zapnuto).
            state.guest?.takeIf { it.isNotBlank() && viewModel.episodeDisplay.highlightGuest }?.let { g ->
                Text(
                    g,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            // Název = proklik na kartu pořadu / knihy (jako obal); srdíčko vpravo = Oblíbené díly (user 2026-12-14 19:25–19:27).
            val favs by viewModel.favorites.collectAsStateWithLifecycle()
            val isEpisode = state.isPodcastEpisode && state.currentEpisodeId != null
            val isFav = isEpisode && favs.any { it.episodeId == state.currentEpisodeId }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (isEpisode) Spacer(Modifier.size(48.dp))
                Text(
                    state.title.ifBlank { "Načítám…" },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clickable { viewModel.currentSourceTarget()?.let(onOpenSource) },
                )
                if (isEpisode) IconButton(onClick = { viewModel.toggleFavoriteCurrent() }) {
                    Icon(
                        if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isFav) "Odebrat z oblíbených" else "Přidat do oblíbených",
                        tint = if (isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            PlayerBookCredits(
                state, onOpenPerson,
                onOpenVersions = onOpenVersions?.let { open ->
                    (viewModel.currentSourceTarget() as? com.github.jankoran90.showlyfin.feature.listen.ListenSourceTarget.Audiobook)
                        ?.let { t -> { open(state.title, state.author, t.itemId, state.coverUrl) } }
                },
            )
            state.currentChapterTitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            // ADAPT (2026-09-04): přepínač na video verzi PRÁVĚ HRANÉ epizody — jen YouTube/ČT
            // (RSS video jde přes jfItemId, ten fronta nenese), jen dospělý profil.
            if (!audioOnly && viewModel.hasVideoOption()) {
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        viewModel.switchToVideo()?.let { url -> onPlayVideo(url, state.title, state.coverUrl) }
                    },
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Přepnout na video", Modifier.padding(start = 6.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            val dur = state.durationMs.coerceAtLeast(1L)
            val sliderValue = if (scrubbing) scrubMs else state.positionMs.toFloat()
            if (!audioOnly && viewModel.playerPrefs.bookmarkMarks) BookmarkMarks(itemBookmarks, state.durationMs)
            Slider(
                value = sliderValue.coerceIn(0f, dur.toFloat()),
                onValueChange = { scrubbing = true; scrubMs = it },
                onValueChangeFinished = { viewModel.seekTo(scrubMs.toLong()); scrubbing = false },
                valueRange = 0f..dur.toFloat(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmt(sliderValue.toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val rightLabel = if (state.showRemainingTime) {
                    "-" + fmt((state.durationMs - sliderValue.toLong()).coerceAtLeast(0L))
                } else fmt(state.durationMs)
                Text(rightLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(6.dp))

            // Jedna řada ovládání: rychlost · ◀ · −seek · play · +seek · ▶ · časovač
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.showSpeedButton) {
                    Box {
                        IconButton(onClick = { speedMenu = true }, modifier = Modifier.size(40.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                // Tester 2.0.4: číslo přes ručičku tachometru zanikalo → jiná rychlost než 1× jen jako text.
                                if (kotlin.math.abs(state.speed - 1f) < 0.01f) {
                                    Icon(Icons.Rounded.Speed, contentDescription = "Rychlost", tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(24.dp))
                                } else {
                                    Text("${trimSpeed(state.speed)}×", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground)
                                }
                            }
                        }
                        DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            SPEEDS.forEach { sp ->
                                DropdownMenuItem(
                                    text = { Text("${trimSpeed(sp)}×") },
                                    onClick = { viewModel.setSpeed(sp); speedMenu = false },
                                    // Tester 2.0.4: nabídka ukazuje, která rychlost právě platí.
                                    trailingIcon = if (kotlin.math.abs(sp - state.speed) < 0.01f) ({ Icon(Icons.Rounded.Check, contentDescription = "Zvoleno") }) else null,
                                )
                            }
                        }
                    }
                }

                // Kniha bez kapitol: Předchozí/Další kapitola nemají kam skočit → neaktivní (tester P3).
                val canSkipPrev = state.isPodcastEpisode || chapters.isNotEmpty()
                IconButton(
                    onClick = { if (state.isPodcastEpisode) viewModel.playPrevInQueue() else viewModel.prevChapter() },
                    enabled = canSkipPrev,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = if (state.isPodcastEpisode) "Předchozí epizoda z fronty" else "Předchozí kapitola",
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (canSkipPrev) 1f else 0.3f),
                        modifier = Modifier.size(28.dp),
                    )
                }

                SeekButton(seconds = state.skipSeconds, forward = false) { viewModel.seekBy(-state.skipSeconds * 1000L) }

                FilledIconButton(
                    onClick = { viewModel.playPause() },
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pauza" else "Přehrát",
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }

                SeekButton(seconds = state.skipSeconds, forward = true) { viewModel.seekBy(state.skipSeconds * 1000L) }

                // Prohlídka 2026-12-19: hraný díl poslední ve frontě → ▶▶ nemá kam (playNextInQueue nic neudělá).
                val queueIdx = queue.indexOfFirst { it.episodeId == state.currentEpisodeId }
                val canSkipNext = if (state.isPodcastEpisode) {
                    if (queueIdx >= 0) queueIdx < queue.lastIndex else queue.isNotEmpty()
                } else chapters.isNotEmpty()
                IconButton(
                    onClick = { if (state.isPodcastEpisode) viewModel.playNextInQueue() else viewModel.nextChapter() },
                    enabled = canSkipNext,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = if (state.isPodcastEpisode) "Další epizoda z fronty" else "Další kapitola",
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (canSkipNext) 1f else 0.3f),
                        modifier = Modifier.size(28.dp),
                    )
                }

                if (state.showSleepButton) {
                    Box {
                        val sleepActive = state.sleepAtEnd || state.sleepMinutesLeft != null
                        IconButton(onClick = { sleepMenu = true }, modifier = Modifier.size(40.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Bedtime,
                                    contentDescription = "Časovač spánku",
                                    tint = if (sleepActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(24.dp),
                                )
                                state.sleepMinutesLeft?.let {
                                    Text("$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                            SLEEP_OPTIONS.forEach { min ->
                                DropdownMenuItem(text = { Text("$min min") }, onClick = { viewModel.setSleepTimer(min); sleepMenu = false })
                            }
                            DropdownMenuItem(
                                text = { Text(if (state.isPodcastEpisode) "Do konce epizody" else "Do konce kapitoly") },
                                onClick = { viewModel.setSleepEndOfCurrent(); sleepMenu = false },
                            )
                            DropdownMenuItem(text = { Text("Vypnout") }, onClick = { viewModel.setSleepTimer(null); sleepMenu = false })
                        }
                    }
                }
            }

            // AMPHORA F4 / PR1: Zesílit hlas · tento pořad, Ticho pryč, nabídka po spánku.
            PlayerExtrasRow(state, viewModel, canBookmark = !audioOnly)

            Spacer(Modifier.height(4.dp))

            // Subtilní seznam pod ovládáním: fronta (podcast) nebo kapitoly (audiokniha). Hrající zvýrazněno.
            // AMPHORA F5: má-li položka záložky, přepínač Kapitoly / Fronta ↔ Záložky (bez jiného seznamu rovnou záložky).
            val otherList = when {
                state.isPodcastEpisode && queue.isNotEmpty() -> "Fronta"
                !state.isPodcastEpisode && chapters.isNotEmpty() -> "Kapitoly"
                else -> null
            }
            val bookmarksShown = !audioOnly && itemBookmarks.isNotEmpty() && (showBookmarks || otherList == null)
            if (!audioOnly && itemBookmarks.isNotEmpty()) {
                PlayerListToggle(otherList, itemBookmarks.size, bookmarksShown) { showBookmarks = it }
            }
            if (bookmarksShown) {
                PlayerBookmarkList(
                    bookmarks = itemBookmarks,
                    onSeek = viewModel::seekToBookmark,
                    onSaveNote = { b, note -> viewModel.updateBookmarkNote(b.id, note) },
                    onDelete = { viewModel.deleteBookmark(it.id) },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            } else if (state.isPodcastEpisode && queue.isNotEmpty()) {
                InlineQueueList(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    queue = queue,
                    currentEpisodeId = state.currentEpisodeId,
                    display = viewModel.episodeDisplay,
                    swipeLeft = state.queueSwipeLeft,
                    swipeRight = state.queueSwipeRight,
                    // Právě hrající řádek = proklik na kartu pořadu (user 2026-12-14 19:26).
                    onPlay = { q ->
                        if (q.episodeId == state.currentEpisodeId) viewModel.currentSourceTarget()?.let(onOpenSource)
                        else viewModel.playQueued(q)
                    },
                    onSwipe = { ep, action -> viewModel.onQueueSwipe(ep, action) },
                    onMove = { from, to -> viewModel.moveQueueItem(from, to) },
                    // Prohlídka 2026-12-19: zastaví přehrávání a smaže celou frontu — jen po potvrzení.
                    onClear = { confirmClearAll = true },
                )
            } else if (chapters.isNotEmpty()) {
                InlineChapterList(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    chapters = chapters,
                    currentIndex = state.currentChapterIndex,
                    onSeek = { viewModel.seekToChapter(it) },
                )
            }
        }
    }
    if (confirmClearAll) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Vymazat vše?") },
            text = { Text("Zastaví se přehrávání a z fronty zmizí všechny díly včetně právě hraného. Stažené soubory ani pozice poslechu se nesmažou.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { confirmClearAll = false; viewModel.clearAll() }) { Text("Vymazat") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmClearAll = false }) { Text("Zrušit") } },
        )
    }
}

private fun trimSpeed(s: Float): String =
    if (s == s.toLong().toFloat()) s.toLong().toString() else s.toString().replace('.', ',')
