package com.github.jankoran90.showlyfin.feature.listen.books.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.ShareLinks
import com.github.jankoran90.showlyfin.core.ui.rememberKioskActive
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.DownloadState
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaPrefs
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaSuggestions
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaDruh
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaVerze
import com.github.jankoran90.showlyfin.feature.listen.books.VerzeZdroj
import com.github.jankoran90.showlyfin.feature.listen.books.delkaLabel
import com.github.jankoran90.showlyfin.feature.listen.books.peopleLabel
import com.github.jankoran90.showlyfin.feature.listen.books.peopleNames
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KnihaSerieBlock
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KnihaSerieMenu
import com.github.jankoran90.showlyfin.feature.listen.books.serie.KnihaSerieViewModel
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditRole
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditsLine
import com.github.jankoran90.showlyfin.feature.listen.kit.splitPeople
import com.github.jankoran90.showlyfin.feature.listen.search.WarforumDialogs
import com.github.jankoran90.showlyfin.feature.listen.search.WarforumSearchViewModel
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookDownloadRow
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenExpressiveTheme
import com.github.jankoran90.showlyfin.feature.listen.ui.SourceHero
import com.github.jankoran90.showlyfin.feature.listen.ui.cleanAudiobookDescription

// Části detailu knihy (úklid prohlídky 19. 12. — vyčleněno z KnihaDetailScreen.kt).

internal fun druhLabel(d: KnihaDruh) = if (d == KnihaDruh.DRAMA) "Dramatizace" else "Audioknihy"

/** „🎧 2 · 🎭 1“ — kolik verzí kterého druhu kniha má. */
internal fun badges(versions: List<KnihaVerze>): String? {
    val a = versions.count { it.druh != KnihaDruh.DRAMA }
    val d = versions.count { it.druh == KnihaDruh.DRAMA }
    return listOfNotNull(a.takeIf { it > 0 }?.let { "🎧 $it" }, d.takeIf { it > 0 }?.let { "🎭 $it" }).joinToString(" · ").ifBlank { null }
}

/** „Audiokniha · fórum“ — druh a zdroj verze (katalog #25 RD3: první řádek verze i pod Pustit). */
internal fun KnihaVerze.druhZdroj(): String =
    (if (druh == KnihaDruh.DRAMA) "Dramatizace" else "Audiokniha") + " · " + zdroj.label

/** „nahráno 1995 · 3 h 47 min“ (RD3: rok nahrávky jen u verze, rok díla je v hlavičce). */
internal fun KnihaVerze.nahranoDelka(): List<String> =
    listOfNotNull(year?.takeIf { it.isNotBlank() }?.let { "nahráno $it" }, durationSec?.let(::delkaLabel))

@Composable
internal fun PlayBlock(
    best: KnihaVerze?,
    searching: Boolean,
    onPlay: () -> Unit,
    onFromStart: (() -> Unit)?,
    /** Katalog #25 OP7 (C1): čtenář / herci jsou odkaz na stránku člověka; null = jen text (dětský profil). */
    onOpenPerson: ((cid: String, name: String) -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.m), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            best != null -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Button(onClick = onPlay, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text(if (best.inProgress) "Pokračovat" else "Pustit", modifier = Modifier.padding(start = Spacing.s))
                    }
                    // Od začátku (ze starého detailu) jen u rozposlouchané knihy z knihovny.
                    if (onFromStart != null) FilledTonalButton(onClick = onFromStart) {
                        Icon(Icons.Rounded.Replay, contentDescription = "Od začátku")
                    }
                }
                Text(
                    // User 17:21 (Ignis fatuus): u Pustit vidět, jestli hraje audiokniha, nebo dramatizace
                    (listOf(best.druhZdroj()) + best.nahranoDelka()).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xs),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // OP7 (C1, user 2026-12-18): „Čte Vladimír Čech“ na vlastním řádku, jméno = stránka čtenáře.
                val names = best.peopleNames()
                if (names.isNotEmpty()) CreditsLine(
                    if (best.druh == KnihaDruh.DRAMA) CreditRole.CAST else CreditRole.READS,
                    if (names.size > 3) names.take(3) else names,
                    onOpenPerson,
                    textAlign = TextAlign.Center,
                    trailing = " a další".takeIf { names.size > 3 },
                )
            }
            searching -> {
                Text("Hledám, kde je kniha k poslechu…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = Spacing.s))
            }
            else -> Text(
                "Zatím nikde k poslechu — v knihovně, v Rozhlasu, na YouTube ani na fóru.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun VerzeRow(v: KnihaVerze, recommended: Boolean, onPlay: () -> Unit, onDetail: (() -> Unit)?, onSaveToLibrary: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    Row(
        // Prohlídka 19. 12. (P2, pravidlo usera 18. 12.): ťuk nepouští — otevře podrobnosti verze, jinak nabídku.
        Modifier.fillMaxWidth().clickable { onDetail?.invoke() ?: run { menu = true } }.padding(start = Spacing.l, end = Spacing.xs, top = Spacing.s, bottom = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (v.druh == KnihaDruh.DRAMA) Icons.Rounded.TheaterComedy else Icons.Rounded.Headphones,
            contentDescription = druhLabel(v.druh),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Spacing.xl),
        )
        Column(Modifier.weight(1f).padding(start = Spacing.m)) {
            // Katalog #25 RD3: „Audiokniha · fórum“, pod tím „čte X · nahráno 1995 · 3 h 47 min“.
            Text(v.druhZdroj(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tags = listOfNotNull(
                "doporučeno".takeIf { recommended },
                v.takeIf { it.inProgress }?.let { "rozposlouchané ${(it.progress * 100).toInt()}\u00A0%" },
                "dohráno".takeIf { v.finished },
                "úryvek".takeIf { !v.complete },
            )
            // Kdo čte / hrají; neuvádí-li to zdroj, kanál YouTube (dozor 22. 12.: verze se jmenovaly stejně) nebo název nahrávky
            val who = v.peopleLabel() ?: v.work?.uploader?.takeIf { it.isNotBlank() }?.let { "nahrál $it" }
                ?: (v.forum?.title ?: v.work?.title)?.takeIf { v.zdroj != VerzeZdroj.KNIHOVNA }
            Text(
                (listOfNotNull(who) + v.nahranoDelka() + tags).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (recommended) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Možnosti verze") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Pustit") }, onClick = { menu = false; onPlay() })
                onDetail?.let { d -> DropdownMenuItem(text = { Text("Kapitoly a podrobnosti") }, onClick = { menu = false; d() }) }
                onSaveToLibrary?.let { save -> DropdownMenuItem(text = { Text("Přidat do knihovny") }, onClick = { menu = false; save() }) }
            }
        }
    }
}

@Composable
internal fun Annotation(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (expanded) Int.MAX_VALUE else 6,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = Spacing.l, vertical = Spacing.m),
    )
}
