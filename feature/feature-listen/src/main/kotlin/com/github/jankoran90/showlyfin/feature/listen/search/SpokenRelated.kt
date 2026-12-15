package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.RelatedResponse
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/** Police souvisejících děl k titulu (`/api/prochazet/souvisejici`); chyba = nic (detail funguje dál). */
@HiltViewModel
class SpokenRelatedViewModel @Inject constructor(private val repo: PodcastSourcesRepository) : ViewModel() {
    private val _state = MutableStateFlow<RelatedResponse?>(null)
    val state: StateFlow<RelatedResponse?> = _state.asStateFlow()
    private var loadedKey: String? = null
    private var job: Job? = null

    fun load(title: String, author: String?, people: List<String>, ref: String?, kids: Boolean) {
        val key = listOf(title, author, people.joinToString(","), ref, kids).joinToString("|")
        if (key == loadedKey || (title.isBlank() && ref.isNullOrBlank())) return
        loadedKey = key
        // Revize P2: změna parametrů (doplněný autor / obsazení) zruší starší požadavek, ať nepřepíše novější police.
        job?.cancel()
        job = viewModelScope.launch {
            val res = try {
                repo.browseRelated(title, author, people, ref, kids)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[SOUVISEJICI] %s selhalo", title)
                null
            }
            if (key == loadedKey) _state.value = res
        }
    }

    /**
     * Zobrazit / skrýt dílo dětem (user 2026-12-15 13:57: „ať můžu dětem přidávat rozhlasové hry nebo scénky,
     * pohádky… vše nové ať má možnost zobrazit dětem“). Dětský přístup ho uvidí v Procházet › Vybráno pro děti.
     */
    fun setKids(work: SourceSearchResult, visible: Boolean, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = try {
                repo.setKidsWork(work.ref, work.title, visible)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[DETI] %s selhalo", work.title)
                false
            }
            if (ok) _state.value = _state.value?.let { r -> r.copy(work = r.work?.copy(kidsVisible = visible)) }
            done(ok)
        }
    }
}

/**
 * Související u titulu (user 2026-12-14 19:05–19:07): „K poslechu zdarma“ (táž kniha / hra z YouTube nebo ČRo
 * s důvodem shody, zatím VEDLE Audioteky), chipy hlavních herců, police „Hraje X“, „Další od autora“, kategorie —
 * každá s „Vše ›“ na stránku v Procházet ([onOpenBrowse] cid + titulek). Vypíná Nastavení › Hledání.
 */
@Composable
fun SpokenRelated(
    title: String,
    author: String?,
    onOpenWork: (SourceSearchResult) -> Unit,
    onOpenBrowse: (cid: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
    people: List<String> = emptyList(),
    ref: String? = null,
    kids: Boolean = false,
    showFree: Boolean = true,
    viewModel: SpokenRelatedViewModel = hiltViewModel(key = "related-${ref ?: title}|$author"),
) {
    // Vypnuté „Související u titulu“ skryje police, ale „Do knihovny“ zůstává (revize P2) → u díla se načítá vždy.
    val showShelves = SearchPrefs.showRelated(LocalContext.current)
    if (!showShelves && ref.isNullOrBlank()) return
    LaunchedEffect(title, author, ref, kids) { viewModel.load(title, author, people, ref, kids) }
    val r by viewModel.state.collectAsStateWithLifecycle()
    val data = r ?: return
    Column(modifier.fillMaxWidth()) {
        // Rozhlasová hra / humor → „Do knihovny“ (Domů › Hry a humor); dětský profil ne (pohádky jen dětem).
        if (!kids) data.work?.let { w ->
            val ctx = LocalContext.current
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                SaveWorkChip(w)
                val shown = w.kidsVisible == true
                // Pohádky děti vidí vždy (kategorie Pohádky) → přepínač by lhal (revize P2)
                if (w.kat != SavedWorksStore.KAT_POHADKY) FilterChip(
                    selected = shown,
                    onClick = {
                        viewModel.setKids(w, !shown) { ok ->
                            Toast.makeText(
                                ctx,
                                if (!ok) "Nepodařilo se, zkus to znovu" else if (!shown) "Děti ho uvidí v Procházet › Vybráno pro děti" else "Dětem skryto",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    label = { Text(if (shown) "Zobrazeno dětem" else "Zobrazit dětem") },
                    leadingIcon = { Icon(Icons.Rounded.ChildCare, contentDescription = null, modifier = Modifier.size(Spacing.l)) },
                    // „Do knihovny“ má vlastní okraje; bez něj (četba, povídky) okraj i zleva
                    modifier = Modifier.padding(start = if (SavedWorksStore.canSave(w)) 0.dp else Spacing.l, end = Spacing.l),
                )
            }
        }
        if (!showShelves) return@Column
        if (showFree && data.free.isNotEmpty()) {
            ShelfHeader("K poslechu zdarma", data.free.size, false, null)
            data.free.forEach { w ->
                Text(
                    w.matchReason.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.l),
                )
            }
            RelatedRow(data.free, onOpenWork)
        }
        if (data.actors.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.l, vertical = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                data.actors.forEach { a ->
                    AssistChip(
                        onClick = { onOpenBrowse(SpokenBrowseViewModel.ACTOR_PREFIX + a.title, a.title) },
                        label = { Text("${a.title} ${a.count}") },
                    )
                }
            }
        }
        data.shelves.forEach { s ->
            ShelfHeader(s.title, s.count, false) { onOpenBrowse(s.cid, s.title) }
            RelatedRow(s.items, onOpenWork)
        }
    }
}

/**
 * „Zobrazit dětem“ v liště detailu díla, stejně jako u pořadů (user 2026-12-15 14:39 „v menu není zobrazit dětem“).
 * Sdílí ViewModel s [SpokenRelated] (stejný klíč) → jeden dotaz, stav se po přepnutí ukáže v liště i dole.
 * Pohádky děti vidí vždy (kategorie Pohádky) → ikona svítí a klepnutí to jen řekne.
 */
@Composable
fun WorkKidsAction(
    title: String,
    ref: String,
    viewModel: SpokenRelatedViewModel = hiltViewModel(key = "related-$ref|null"),
) {
    LaunchedEffect(title, ref) { viewModel.load(title, null, emptyList(), ref, false) }
    val w = viewModel.state.collectAsStateWithLifecycle().value?.work ?: return
    val ctx = LocalContext.current
    val pohadka = w.kat == SavedWorksStore.KAT_POHADKY
    val shown = pohadka || w.kidsVisible == true
    IconButton(onClick = {
        if (pohadka) {
            Toast.makeText(ctx, "Pohádky děti vidí vždy v Procházet › Pohádky", Toast.LENGTH_SHORT).show()
        } else {
            viewModel.setKids(w, !shown) { ok ->
                Toast.makeText(
                    ctx,
                    if (!ok) "Nepodařilo se, zkus to znovu" else if (!shown) "Děti ho uvidí v Procházet › Vybráno pro děti" else "Dětem skryto",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }) {
        Icon(
            Icons.Rounded.ChildCare,
            contentDescription = if (shown) "Skrýt dětem" else "Zobrazit dětem",
            tint = if (shown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun RelatedRow(items: List<SourceSearchResult>, onOpen: (SourceSearchResult) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.l), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        items(items, key = { it.ref }) { w ->
            // Stejná karta jako v Procházet: celý název, autor na 2 řádky, „o čem to je“ (user 2026-12-15 05:23).
            WorkCard(w, Modifier.width(CoverSize.card), titleLines = 3) { onOpen(w) }
        }
    }
}
