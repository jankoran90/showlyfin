package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel

/**
 * Mini-player — kompaktní lišta nad spodní navigací. Klik → fullscreen player. Sdílí stav přes singleton
 * connection (AudiobookPlayerViewModel). Katalog #25 OP1: když nic nehraje, nabídne naposledy přehrávanou
 * položku (i po studeném startu, na všech záložkách); bez ní první díl fronty.
 */
@Composable
fun MiniPlayer(
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    isListenSection: Boolean = true,
    viewModel: AudiobookPlayerViewModel = hiltViewModel(),
    /** AMPHORA F4 / PR3: plovoucí karta nad obsahem (Nastavení › Přehrávač), jinak lišta přes celou šířku. */
    floating: Boolean = viewModel.playerPrefs.floatingMini,
    /** FOLIANT F2 (FS1): ikona fronty s počtem (fronta už není v liště); null = bez ikony. */
    onOpenQueue: (() -> Unit)? = null,
    /** OP1: nabízet naposledy přehrávanou položku (Slovo u dospělého; dětský profil a starý shell ne). */
    useLastPlayed: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val lastPlayed by viewModel.lastPlayed.collectAsStateWithLifecycle()
    // „Resume" režim = nic nehraje: poslední položka (OP1), jinak uložená fronta jen v sekci Poslech.
    // Aktivní přehrávání ukazuj všude (standardní mini-player).
    val resumeMode = !state.isActive
    val last = lastPlayed.takeIf { resumeMode && useLastPlayed }
    if (resumeMode && last == null && (queue.isEmpty() || !isListenSection)) return

    val first = queue.firstOrNull()
    val cover = when {
        last != null -> last.coverUrl
        resumeMode -> first?.coverUrl
        else -> state.coverUrl
    }
    val guest = when {
        last != null -> last.episode?.guest
        resumeMode -> first?.guest
        else -> state.guest
    }
    val mainTitle = when {
        last != null -> last.title
        resumeMode -> first?.title ?: "Fronta"
        else -> state.title
    }
    val subLine = when {
        last != null -> last.subtitle
        // Počet fronty nese odznak u ikony; v textu jen tehdy, když ikona fronty není (tester F4: zdvojené).
        // N96: audiokniha z YouTube „Autor · čte X“; název pořadu shodný s názvem dílu se neopakuje („Hrozny hněvu · Hrozny hněvu“).
        resumeMode -> listOfNotNull(
            first?.book?.credits ?: first?.podcastTitle?.takeIf { it.isNotBlank() && !it.equals(first.title, ignoreCase = true) },
            if (onOpenQueue != null) "Fronta" else "Fronta · ${queue.size}",
        ).joinToString(" · ")
        // N101 (tester 2.0.35): hraný díl podcastu ukáže název pořadu (shodný s názvem dílu se neopakuje).
        else -> state.currentChapterTitle ?: state.book?.credits ?: if (state.isPodcastEpisode) {
            state.showTitle?.takeIf { it.isNotBlank() && !it.equals(state.title, ignoreCase = true) }
        } else bookCredits(state.author, state.narrator)
    }
    val startOrToggle = {
        when {
            last != null -> viewModel.resumeLast(play = true)
            resumeMode -> first?.let { viewModel.playQueued(it) }
            else -> viewModel.playPause()
        }
    }
    // Ťuk = otevřít přehrávač; nic nehraje → položku jen připravit (user 2026-12-15: ať se hned nepřehrává).
    val prepareAndExpand = {
        when {
            last != null -> viewModel.resumeLast(play = false)
            resumeMode -> first?.let { viewModel.prepareQueued(it) }
        }
        onExpand()
    }

    // BUG (2026-09-29, user „lišta progresu je úplně nahoře, nad názvy sekcí"): Row + progress byly dva
    // sourozenci přímo v rodičovském Boxu — `modifier` (align BottomCenter) dostal jen Row, lišta spadla
    // do TopStart celé obrazovky. Teď jeden Column s `modifier`, lišta drží pod mini-playerem.
    ListenExpressiveTheme {
        val shell = if (floating) {
            Modifier
                .padding(horizontal = com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.s, vertical = com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.xs)
                .shadow(com.github.jankoran90.showlyfin.core.ui.tokens.Spacing.s, MaterialTheme.shapes.large)
                .clip(MaterialTheme.shapes.large)
        } else Modifier
        Column(modifier.fillMaxWidth().then(shell)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = { prepareAndExpand() })
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (cover != null) {
                        AsyncImage(
                            model = cover,
                            contentDescription = null,
                            modifier = Modifier.size(44.dp),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                ) {
                    guest?.takeIf { it.isNotBlank() && viewModel.episodeDisplay.highlightGuest }?.let { g ->
                        Text(
                            g,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        mainTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    subLine?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onOpenQueue != null) IconButton(onClick = onOpenQueue) {
                    BadgedBox(badge = {
                        // Akcent, ne barva chyby (tester F4).
                        if (queue.isNotEmpty()) Badge(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) { Text(if (queue.size > 99) "99+" else queue.size.toString()) }
                    }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "Fronta",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { startOrToggle() }) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pauza" else "Přehrát",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (!resumeMode) {
                val dur = state.durationMs.coerceAtLeast(1L)
                LinearProgressIndicator(
                    progress = { (state.positionMs.toFloat() / dur).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** „Autor · čte X“ (bez prázdných částí); null = nic známého. */
internal fun bookCredits(author: String?, narrator: String?): String? =
    listOfNotNull(author?.takeIf { it.isNotBlank() }, narrator?.takeIf { it.isNotBlank() }?.let { "čte $it" })
        .joinToString(" · ").ifBlank { null }
