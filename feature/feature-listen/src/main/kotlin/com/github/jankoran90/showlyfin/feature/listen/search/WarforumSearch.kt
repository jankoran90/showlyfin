package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaModel
import com.github.jankoran90.showlyfin.feature.listen.ui.SlovoMediaRow

/** Řádek nahrávky z fóra: ťuk = připravit a otevřít (Přehrát / Stáhnout do telefonu), ikona = do knihovny. */
@Composable
internal fun WarforumRow(rec: WfRecording, onOpen: () -> Unit, onAddToLibrary: () -> Unit) {
    SlovoMediaRow(
        model = SlovoMediaModel(
            title = rec.title,
            subtitle = listOfNotNull(rec.author, rec.interpret?.let { "čte $it" }).joinToString(" · ").ifBlank { null },
            // Obal knihy z Databáze knih (jisté párování) má přednost před náhledem z příspěvku.
            coverUrl = rec.bookCover ?: rec.cover,
            meta = listOfNotNull(
                if (rec.kind == "dramatizace") "hra" else "audiokniha",
                rec.duration, rec.year,
            ).joinToString(" · "),
            placeholder = Icons.Rounded.Forum,
        ),
        onClick = onOpen,
        trailing = {
            IconButton(onClick = onAddToLibrary) {
                Icon(Icons.Rounded.LibraryAdd, contentDescription = "Přidat do knihovny")
            }
        },
    )
}

/** Dialogy police „Z fóra“: příprava nahrávky (procenta / chyba), výběr knihovny, hlášky. */
@Composable
internal fun WarforumDialogs(vm: WarforumSearchViewModel, libraryFor: WfRecording?, onLibraryDone: () -> Unit) {
    val ctx = LocalContext.current
    val prep by vm.prep.collectAsStateWithLifecycle()
    val libraries by vm.libraries.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); vm.consumeMessage() }
    }
    LaunchedEffect(libraryFor) { if (libraryFor != null) vm.loadLibraries() }

    prep?.let { p ->
        AlertDialog(
            onDismissRequest = vm::cancelPrep,
            title = { Text(p.rec.title) },
            text = {
                Column {
                    if (p.error != null) {
                        Text(p.error, color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(
                            when (p.state) {
                                "rozbaluji" -> "Rozbaluji archiv…"
                                else -> "Stahuji z Webshare… ${p.progress} %"
                            },
                        )
                        LinearProgressIndicator(
                            progress = { if (p.state == "rozbaluji") 1f else p.progress / 100f },
                            modifier = Modifier.fillMaxWidth().padding(top = Spacing.m),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = vm::cancelPrep) { Text(if (p.error != null) "Zavřít" else "Zrušit") } },
        )
    }

    libraryFor?.let { rec ->
        AlertDialog(
            onDismissRequest = onLibraryDone,
            title = { Text("Přidat do knihovny") },
            text = {
                Column {
                    Text("„${rec.title}“ se stáhne z fóra a uloží do vybrané knihovny.", style = MaterialTheme.typography.bodyMedium)
                    if (libraries.isEmpty()) Text("Načítám knihovny…", modifier = Modifier.padding(top = Spacing.m))
                    libraries.forEach { lib ->
                        Text(
                            lib.name,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { vm.addToLibrary(rec, lib); onLibraryDone() }
                                .padding(vertical = Spacing.m),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onLibraryDone) { Text("Zrušit") } },
        )
    }
}
