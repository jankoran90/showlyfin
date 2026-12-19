package com.github.jankoran90.showlyfin.feature.listen.ui

import android.widget.Toast
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.feature.listen.ShowFollowViewModel

/** Odkud pořad je — `type:ref` zdroje (Sledovat) a štítky zdrojů v hlavičce. */
data class ShowSourceRef(val type: String, val ref: String)

/** Štítek zdroje podle typu (RSS, YouTube, ČT, ABS). */
fun sourceLabel(type: String): String = when (type) {
    "youtube" -> "YouTube"
    "ctv" -> "ČT"
    "rss" -> "RSS"
    "abs" -> "Audiobookshelf"
    else -> type.uppercase()
}

/**
 * DP1 (katalog #20, 2026-12-18): JEDNA hlavička detailu pořadu pro všechny zdroje, stavbou jako
 * detail knihy: obal jako hrdina, název, autor/stanice, štítky zdrojů, meta řádek (počet dílů…),
 * pod tím Sledovat · Auto do telefonu (+ [extra] čipy zdroje) a popis s rozbalením.
 *
 * [follow] = zdroj, který jde sledovat (RSS/YouTube/ČT); null = bez tlačítka (ABS, sloučený pořad).
 * [autoDownloadOn] = null → bez čipu Auto do telefonu (umí ho zatím jen ABS).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShowHeader(
    cover: String?,
    title: String,
    author: String?,
    sources: List<String>,
    meta: String?,
    description: String?,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    follow: ShowSourceRef? = null,
    autoDownloadOn: Boolean? = null,
    onToggleAutoDownload: () -> Unit = {},
    extra: @Composable FlowRowScope.() -> Unit = {},
) {
    SourceHero(coverUrl = cover, title = title, subtitle = author, modifier = modifier, wide = wide) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            sources.distinct().forEach { SourceTag(it) }
        }
        if (!meta.isNullOrBlank()) {
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
        ) {
            if (follow != null) FollowChip(follow, title, cover)
            if (autoDownloadOn != null) {
                FilterChip(
                    selected = autoDownloadOn,
                    onClick = onToggleAutoDownload,
                    label = { Text("Auto do telefonu") },
                    leadingIcon = { Icon(Icons.Rounded.DownloadForOffline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
            extra()
        }
        if (!description.isNullOrBlank()) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.xs)
                    .clickable { expanded = !expanded },
            )
        }
    }
}

@Composable
private fun SourceTag(label: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = Spacing.s, vertical = Spacing.xxs),
        )
    }
}

@Composable
private fun FollowChip(ref: ShowSourceRef, title: String, cover: String?) {
    val vm: ShowFollowViewModel = hiltViewModel()
    val list by vm.sources.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val canFollow by vm.canFollowState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val source = vm.sourceOf(list, ref.type, ref.ref)
    val followed = source != null
    var confirm by remember { mutableStateOf(false) }
    // Dítě nesleduje (zdroje schvaluje rodič) → u sledovaného jen informativní štítek, jinak nic.
    if (!canFollow && !followed) return
    FilterChip(
        selected = followed,
        enabled = !busy && canFollow && source?.premium != true,
        onClick = {
            if (followed) {
                confirm = true
            } else {
                vm.follow(ref.type, ref.ref, title, cover) { ok ->
                    Toast.makeText(context, if (ok) "Sleduješ: $title" else "Sledování se nepovedlo", Toast.LENGTH_SHORT).show()
                }
            }
        },
        label = { Text(if (followed) "Sledováno" else "Sledovat") },
        leadingIcon = {
            Icon(if (followed) Icons.Rounded.Check else Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        },
    )
    if (confirm && source != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Přestat sledovat?") },
            // Prohlídka P2: starý společný pořad (bez majitele) zmizí celé rodině — dialog to musí říct.
            text = {
                Text(
                    when {
                        source.addedBy.isNullOrBlank() -> "„$title“ je společný pořad celé rodiny — zmizí ze sledovaných všem."
                        source.addedBy == vm.myProfileUuid() -> "„$title“ zmizí ze sledovaných — i těm, komu jsi ho sdílel, a dětem."
                        else -> "„$title“ zmizí z tvých sledovaných pořadů (sdílel ti ho jiný dospělý)."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    vm.unfollow(source) { ok ->
                        if (!ok) Toast.makeText(context, "Odebrání se nepovedlo", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Přestat sledovat") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Zpět") } },
        )
    }
}
