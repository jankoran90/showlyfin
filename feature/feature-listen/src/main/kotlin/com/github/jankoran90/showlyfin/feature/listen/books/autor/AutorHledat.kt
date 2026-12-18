package com.github.jankoran90.showlyfin.feature.listen.books.autor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.matches
import com.github.jankoran90.showlyfin.feature.listen.search.WarforumDialogs
import com.github.jankoran90.showlyfin.feature.listen.search.WarforumRow
import com.github.jankoran90.showlyfin.feature.listen.search.WarforumSearchViewModel

/**
 * Katalog #20 AU1 — nedostupná kniha autora: ťuk / 🔍 ji rovnou hledá na fóru (nahrávky z Webshare) a nabídne
 * Pustit a Uložit do knihovny (user: „z nedostupné by se mohlo lehce stát dostupné“). Nahrávka patří ke knize
 * jen při shodě názvu A autora ([KnihaSeed.matches], dva signály), jinak se neukáže.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutorHledatSheet(
    kniha: AutorKniha,
    onDismiss: () -> Unit,
    onOpenBook: (KnihaSeed) -> Unit,
    onPlayForum: ((WfRecording) -> Unit)?,
    vm: WarforumSearchViewModel = hiltViewModel(key = "autor-hledat-${kniha.title}"),
) {
    LaunchedEffect(kniha.title) { vm.setQuery(kniha.title) }
    val st by vm.state.collectAsStateWithLifecycle()
    var libraryFor by remember { mutableStateOf<WfRecording?>(null) }
    // setQuery čeká 600 ms, než začne hledat → do prvního načítání ukazuj proužek (krátký název se nehledá).
    var started by remember { mutableStateOf(kniha.title.trim().length < 3) }
    LaunchedEffect(st.loading, st.failed) { if (st.loading || st.failed) started = true }
    val found = remember(st.results, kniha) { st.results.filter { kniha.seed.matches(it.bookTitle ?: it.title, it.author) } }
    WarforumDialogs(vm, libraryFor) { libraryFor = null }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.l)) {
            Text(
                "„${kniha.title}“ na fóru",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            )
            when {
                st.loading || !started ->
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s))
                st.failed -> Hint("Fórum teď neodpovídá. Zkus to za chvíli.")
                found.isEmpty() -> Hint("Na fóru ani na Webshare ji zatím nikdo nenahrál.")
                else -> {
                    Hint("Ulož ji do knihovny a bude k poslechu i bez fóra.")
                    found.forEach { rec ->
                        WarforumRow(
                            rec,
                            onOpen = { onDismiss(); onOpenBook(KnihaSeed.of(rec)) },
                            onAddToLibrary = { libraryFor = rec },
                            onPlay = onPlayForum?.let { play -> { vm.open(rec) { r -> onDismiss(); play(r) } } },
                        )
                    }
                }
            }
            TextButton(onClick = { onDismiss(); onOpenBook(kniha.seed) }, modifier = Modifier.padding(horizontal = Spacing.s)) {
                Text("Otevřít kartu knihy")
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
    )
}
