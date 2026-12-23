package com.github.jankoran90.showlyfin.feature.listen.audioteka

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.jankoran90.showlyfin.feature.listen.AudiobookUploadManager
import com.github.jankoran90.showlyfin.feature.listen.OwnAudiobookLibrary
import com.github.jankoran90.showlyfin.feature.listen.ui.BookOwnerChips

/**
 * Pruh nad stránkou Audioteky: komu se kniha po zaplacení doveze (user 2026-11-18 19:53: „návrh pro jaký profil
 * … už u platby"). [text] = doplňující hláška (např. „Zaplaceno — otevírám Poličku").
 */
@Composable
internal fun ImportTargetBar(
    target: AudiotekaImporter.ImportTarget?,
    auto: Boolean,
    text: String?,
    onChange: () -> Unit,
    onClose: () -> Unit,
) {
    val main = when {
        target == null -> "Po stažení se zeptám, komu kniha patří."
        auto -> "Po zaplacení dovezu, kniha bude patřit: ${target.label}" + (target.reason?.let { ", podle kategorie $it" } ?: "") + "."
        else -> "Po stažení navrhnu, komu kniha patří: ${target.label}" + (target.reason?.let { ", podle kategorie $it" } ?: "") + "."
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
            Text(main, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onChange) { Text(if (target == null) "Vybrat" else "Změnit") }
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Skrýt") }
    }
}

/**
 * Košík / pokladna: Google Pay ve Slovu Google odmítá (OR_BIBED_11) → zaplatit v Chrome, kde jde; po návratu
 * do Slova se kniha stáhne a doveze sama.
 */
@Composable
internal fun PayInChromeBar(onPay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Google Pay jde jen v Chrome. Otevřu tam stránku knihy (přihlas se stejným účtem), kup ji a vrať se do Slova, knihu stáhnu sám.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = onPay) { Text("Zaplatit v Chrome") }
    }
}

/** Volba komu předem (z pruhu nad stránkou). */
@Composable
internal fun OwnerPickDialog(
    owners: List<OwnAudiobookLibrary.Choice>,
    selected: OwnAudiobookLibrary.Recipient?,
    onPick: (OwnAudiobookLibrary.Choice) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Komu knihu dovézt") },
        text = { BookOwnerChips(owners, selected, onPick, emptyText = OWNERS_MISSING, showTitle = false) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}

@Composable
internal fun ImportStatusCard(
    importState: AudiotekaImporter.State,
    upload: AudiobookUploadManager.UploadState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (text, progress, action) = when (importState) {
        is AudiotekaImporter.State.Downloading -> Triple(
            "Stahuji z Audiotéky: ${importState.name} (${importState.bytes / 1_000_000} MB)",
            importState.progress ?: -1f,
            "Zrušit" to onCancel,
        )
        is AudiotekaImporter.State.Importing -> {
            val mine = importState.uploadId != 0L && upload.uploadId == importState.uploadId
            // User 2026-11-19 16:25 („visí to nekonečně?“): po odeslání všech dat server ještě až ~45 s ukládá knihu
            // do knihovny a dohledává údaje → jiný text a neurčitý průběh, ať pruh na 100 % nevypadá zaseklý.
            if (mine && upload.progress >= 0.999f) Triple(
                "Soubory odeslané, server ukládá knihu do knihovny (komu: ${importState.target.label}), do minuty…",
                -1f,
                null,
            ) else Triple(
                "Nahrávám do knihovny (komu: ${importState.target.label})…",
                upload.progress.takeIf { mine && it > 0f } ?: -1f,
                null,
            )
        }
        is AudiotekaImporter.State.Done -> Triple(
            "Hotovo, kniha je v knihovně (komu: ${importState.ownerLabel}). Najdeš ji ve Slovu mezi audioknihami.",
            null,
            "OK" to onDismiss,
        )
        is AudiotekaImporter.State.Failed -> Triple(importState.message, null, "OK" to onDismiss)
        else -> return
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            when {
                progress == null -> Unit
                progress < 0f -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            action?.let { (label, fn) ->
                TextButton(onClick = fn, modifier = Modifier.align(Alignment.End)) { Text(label) }
            }
        }
    }
}

/** Volba komu po stažení (když ji Slovo nenavrhlo, nebo je dovoz bez ptaní vypnutý). */
@Composable
internal fun ImportDialog(
    ready: AudiotekaImporter.State.Ready,
    owners: List<OwnAudiobookLibrary.Choice>,
    /** Přihlášený profil (dítě → Děti), předvybraný, když chybí návrh. */
    fallback: OwnAudiobookLibrary.Recipient?,
    onImport: (target: AudiotekaImporter.ImportTarget, title: String, author: String) -> Unit,
    onCancel: () -> Unit,
) {
    // Předvybraný návrh (dětská kategorie → Děti), jinak přihlášený profil.
    var selected by remember(owners, ready) {
        mutableStateOf(
            listOfNotNull(ready.suggestion?.recipient, fallback).firstOrNull { r -> owners.any { it.recipient == r } }
                ?: owners.singleOrNull()?.recipient,
        )
    }
    var title by remember(ready) { mutableStateOf(ready.titleHint.orEmpty()) }
    var author by remember(ready) { mutableStateOf(ready.authorHint.orEmpty()) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Dovézt do Slova") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Staženo: ${ready.name} (${ready.file.length() / 1_000_000} MB)", style = MaterialTheme.typography.bodySmall)
                ready.note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                BookOwnerChips(owners, selected, { selected = it.recipient }, emptyText = OWNERS_MISSING)
                ready.suggestion?.reason?.takeIf { selected == ready.suggestion?.recipient }?.let {
                    Text("Navrženo podle kategorie Audiotéky: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(title, { title = it }, label = { Text("Název (prázdné = dohledá server)") }, singleLine = true)
                OutlinedTextField(author, { author = it }, label = { Text("Autor") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = selected != null, onClick = {
                val c = owners.firstOrNull { it.recipient == selected } ?: return@TextButton
                val reason = ready.suggestion?.reason?.takeIf { c.recipient == ready.suggestion?.recipient }
                onImport(AudiotekaImporter.ImportTarget(c.recipient, c.label, reason), title, author)
            }) { Text("Dovézt") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Zahodit") } },
    )
}

private const val OWNERS_MISSING = "Profily nebo knihovny se nenačetly. Zkontroluj přihlášení k audioknihám v Nastavení."
