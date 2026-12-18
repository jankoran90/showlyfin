package com.github.jankoran90.showlyfin.feature.listen.search

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.CoverCard
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Přístup k [SavedWorksStore] z obrazovek (karty Procházet, detail díla, záložka Hry a humor). */
@HiltViewModel
class SavedWorksViewModel @Inject constructor(
    private val store: SavedWorksStore,
    private val profiles: com.github.jankoran90.showlyfin.core.data.ProfileRepository,
    private val sources: com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository,
) : ViewModel() {
    val works = store.works

    /** Díla z Matyho police (Hry a četba, klíče `typ:ytkniha:…` / `typ:cro:…` v configu dětského profilu),
     *  naposled přidané první — user 2026-12-17 „já ani Nela nevidíme Matyho pohádky, hry přidané přes Matyho polici“. */
    private val matyKeys = profiles.observeAll()
        .map { all ->
            all.firstOrNull { !it.isAdmin }
                ?.let { com.github.jankoran90.showlyfin.core.domain.ProfileConfig.fromJson(it.configJson).visibleForKidsSourceKeys }
                .orEmpty().filter { com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.isWorkKey(it) }.reversed()
        }
        .distinctUntilChanged()
    private val matyTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Znovu načíst Matyho polici (otevření záložky; po výpadku sítě — revize P2). */
    fun refreshMaty() { matyTick.value++ }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val matyWorks: kotlinx.coroutines.flow.StateFlow<List<SourceSearchResult>> = kotlinx.coroutines.flow.combine(matyKeys, matyTick) { k, _ -> k }
        .mapLatest { keys ->
            // Po dávkách 200 jako SavedWorksStore.refreshFromServer (limit serveru, revize P2).
            keys.chunked(200).flatMap { part ->
                runCatching { sources.browseCards(part.map { com.github.jankoran90.showlyfin.data.uploader.model.SavedWorkRef(it.substringAfter(':'), "") }) }
                    .getOrNull().orEmpty().filterNotNull()
            }
        }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())
    /** MA2 (katalog #20): klíče Matyho police (celý whitelist dětského profilu) — stav „Dát / Vzít Matymu“. */
    val matyAll: kotlinx.coroutines.flow.StateFlow<Set<String>?> = profiles.observeAll()
        .map { all ->
            all.firstOrNull { !it.isAdmin }
                ?.let { com.github.jankoran90.showlyfin.core.domain.ProfileConfig.fromJson(it.configJson).visibleForKidsSourceKeys.toSet() }
        }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), null)

    /** Klíč díla v Matyho polici (`typ:ref`); null = dílo do police nejde (není z Her a četby). */
    fun matyKey(work: SourceSearchResult): String? =
        "${work.type}:${work.ref}".takeIf { com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess.isWorkKey(it) }

    /** Dát / vzít dílo Matymu (whitelist dětského profilu, stejně jako Matyho police). */
    fun setForMaty(work: SourceSearchResult, give: Boolean) {
        val key = matyKey(work) ?: return
        viewModelScope.launch {
            val kids = profiles.getAll().firstOrNull { !it.isAdmin } ?: return@launch
            profiles.updateConfig(kids.id) { cfg ->
                val keys = cfg.visibleForKidsSourceKeys.toMutableSet().also { if (give) it.add(key) else it.remove(key) }
                cfg.copy(visibleForKidsSourceKeys = keys)
            }
        }
    }

    fun toggle(work: SourceSearchResult): Boolean? = store.toggle(work)
    val kids get() = store.kids
    fun refresh() = store.refreshFromServer()
    fun remove(work: SourceSearchResult) = store.remove(work)
}

/** Uloží / odebere dílo s krátkým potvrzením; null = dětský profil (záložku Hry a humor nemá, revize P2). */
@Composable
fun rememberWorkSaver(): ((SourceSearchResult) -> Unit)? {
    val vm: SavedWorksViewModel = hiltViewModel(key = "saved-works")
    val ctx = LocalContext.current
    if (vm.kids) return null
    return remember(vm) {
        { w: SourceSearchResult ->
            val msg = when (vm.toggle(w)) {
                true -> "Uloženo do Knih"
                false -> "Odebráno z knihovny"
                null -> "Do knihovny jdou jen rozhlasové hry a humor"
            }
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }
}

/** Klíče uložených děl (ref i název+autor) pro odznak na kartě / stav tlačítka — viz [isSavedIn]. */
@Composable
fun rememberSavedRefs(): Set<String> {
    val vm: SavedWorksViewModel = hiltViewModel(key = "saved-works")
    val works by vm.works.collectAsStateWithLifecycle()
    return remember(works) { works.flatMapTo(HashSet()) { listOfNotNull(it.ref, SavedWorksStore.identity(it)?.let { id -> "id:$id" }) } }
}

/** Je dílo mezi uloženými (podle ref, nebo název+autor, když se ref změnil). */
fun isSavedIn(keys: Set<String>, w: SourceSearchResult): Boolean =
    w.ref in keys || SavedWorksStore.identity(w)?.let { "id:$it" in keys } == true

/** Tlačítko v detailu hry / humoru: „Do knihovny“ ↔ „V knihovně“. */
@Composable
fun SaveWorkChip(work: SourceSearchResult, modifier: Modifier = Modifier) {
    if (!SavedWorksStore.canSave(work)) return
    val saved = isSavedIn(rememberSavedRefs(), work)
    val toggle = rememberWorkSaver() ?: return
    FilterChip(
        selected = saved,
        onClick = { toggle(work) },
        label = { Text(if (saved) "V knihovně" else "Do knihovny") },
        leadingIcon = {
            Icon(if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(Spacing.l))
        },
        modifier = modifier.padding(horizontal = Spacing.l),
    )
}
