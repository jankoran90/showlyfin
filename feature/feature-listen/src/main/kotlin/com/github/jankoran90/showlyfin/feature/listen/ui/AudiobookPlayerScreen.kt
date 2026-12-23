package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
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
    onOpenVersions: ((com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed) -> Unit)? = null,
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

    // Katalog #25 OP2 („obal se ukáže hned, ne až po načtení“): start z karty — dokud nehraje tahle položka,
    // obal knihy z mezipaměti (stejná adresa jako v knihovně) místo šedého čtverce nebo obalu předchozí položky.
    var awaiting by rememberSaveable(itemId, episodeId, startSec) { mutableStateOf(itemId != null) }
    val arrived = itemId != null && state.currentItemId == itemId && (episodeId == null || state.currentEpisodeId == episodeId)
    LaunchedEffect(arrived, error) { if (arrived || error != null) awaiting = false }
    LaunchedEffect(awaiting) {
        if (awaiting) { kotlinx.coroutines.delay(AWAIT_START_MS); awaiting = false }
    }
    val pendingCover = remember(itemId, episodeId) { if (itemId != null && episodeId == null) viewModel.coverFor(itemId) else null }
    val showingOther = awaiting && !arrived
    val coverShown = if (showingOther) pendingCover ?: state.coverUrl.takeIf { !state.isActive } else state.coverUrl
    val titleOverride = if (showingOther && state.isActive) "" else null

    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    // AMPHORA F5 / PR2: záložky právě hrané položky (značky na ose, seznam pod ovládáním).
    val allBookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val bookmarkKey = remember(state.currentItemId, state.currentEpisodeId) { viewModel.currentBookmarkKey() }
    val itemBookmarks = remember(allBookmarks, bookmarkKey) {
        allBookmarks.filter { it.itemKey == bookmarkKey }.sortedBy { it.posMs }
    }
    var showBookmarks by remember { mutableStateOf(false) }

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
            // OP1: připravená poslední položka (název z mini přehrávače) už prázdná není.
            if (!state.isActive && itemId == null && !state.isBuffering && state.title.isBlank()) {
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

            // Cover — menší, ať zbyde místo na seznam. Ťuk = karta pořadu / knihy, tah dolů dál sbalí přehrávač.
            val wideCover = state.wideCover()
            val openSource = { viewModel.currentSourceTarget()?.let(onOpenSource); Unit }
            val versions = rememberVersions(state, viewModel, onOpenVersions).takeIf { !showingOther }
            val info: @Composable () -> Unit = {
                PlayerInfo(state, viewModel, audioOnly, onOpenSource, onOpenPerson, onOpenVersions.takeIf { !showingOther }, onPlayVideo, titleOverride)
            }
            val controls: @Composable () -> Unit = {
                PlayerSeekAndControls(state, chapters, queue, viewModel, audioOnly, itemBookmarks, versions)
            }
            val list: @Composable ColumnScope.() -> Unit = {
                PlayerBottomList(
                    state, chapters, queue, viewModel, audioOnly, itemBookmarks,
                    showBookmarks = showBookmarks, onShowBookmarks = { showBookmarks = it },
                    onOpenSource = onOpenSource, onClearAll = { confirmClearAll = true },
                )
            }
            // N55 (user 19. 12.): na šířku obal a název vlevo, posuvník, ovládání a seznam vpravo — dřív posuvník
            // přejel přes obal a ovládání se nevešlo na obrazovku.
            val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            if (landscape) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(
                        Modifier.weight(0.42f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        PlayerCover(
                            state, openSource,
                            Modifier.fillMaxWidth(if (wideCover) 1f else 0.6f)
                                .aspectRatio(if (wideCover) 16f / 9f else 1f)
                                .then(collapseDrag),
                            coverUrl = coverShown,
                        )
                        Spacer(Modifier.height(8.dp))
                        info()
                    }
                    Column(Modifier.weight(0.58f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        controls()
                        Spacer(Modifier.height(4.dp))
                        list()
                    }
                }
            } else {
                PlayerCover(
                    state, openSource,
                    Modifier.fillMaxWidth(if (wideCover) 0.72f else 0.42f)
                        .aspectRatio(if (wideCover) 16f / 9f else 1f)
                        .then(collapseDrag),
                    coverUrl = coverShown,
                )
                Spacer(Modifier.height(10.dp))
                info()
                Spacer(Modifier.height(10.dp))
                controls()
                Spacer(Modifier.height(4.dp))
                list()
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

/** Jak dlouho nejvýš čekat na start položky z karty, než přehrávač ukáže, co opravdu hraje (OP2). */
private const val AWAIT_START_MS = 15_000L
