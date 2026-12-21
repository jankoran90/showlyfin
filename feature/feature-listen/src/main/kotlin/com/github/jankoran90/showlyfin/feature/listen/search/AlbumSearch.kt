package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.ui.CoverCard
import com.github.jankoran90.showlyfin.core.ui.tokens.CoverSize
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hledat › Alba (user 2026-12-14 11:20: „jako když jsou výsledky z Audioteky, ať to vyplivne i alba … ať tam
 * není balast … potřebuji ověřený obsah“). Jen OFICIÁLNÍ alba vydavatelů z YouTube Music (server
 * `/api/sources/search?type=albums`). Album = YouTube zdroj s adresou playlistu → otevře se a sleduje jako pořad,
 * stopy jsou díly (pozice, stažení i fronta beze změny).
 */
@HiltViewModel
class AlbumSearchViewModel @Inject constructor(
    private val repo: PodcastSourcesRepository,
) : ViewModel() {

    data class State(val loading: Boolean = false, val results: List<SourceSearchResult> = emptyList())

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    /** Chyba sítě = prázdno; zrušení (nový dotaz) se propouští, ať starý dotaz nepřepíše stav nového. */
    private suspend fun searchOrEmpty(query: String, type: String): List<SourceSearchResult> = try {
        repo.search(query, type, shared = false)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    fun setQuery(q: String) {
        job?.cancel()
        val query = q.trim()
        if (query.length < 2) {
            _state.value = State()
            return
        }
        // Prohlídka P2: pod novým dotazem nezůstávají alba starého (ťuk by pustil nesouvisející).
        _state.value = State(loading = true)
        job = viewModelScope.launch {
            delay(500)
            // FÁZE 2 (2026-12-14): vedle alb YouTube Music i české audioknihy z YouTube složené z dílů a série
            // z Wikidat (`type=books`, první hledání trvá déle) — co přijde dřív, ukáže se hned; knihy první.
            var albums: List<SourceSearchResult>? = null
            var books: List<SourceSearchResult>? = null
            fun publish() {
                _state.value = State(
                    loading = albums == null || books == null,
                    results = (books.orEmpty() + albums.orEmpty()).distinctBy { it.ref },
                )
            }
            coroutineScope {
                launch { albums = searchOrEmpty(query, "albums"); publish() }
                launch { books = searchOrEmpty(query, "books"); publish() }
            }
        }
    }
}

/** Vodorovný pruh alb (obal, název, „Album · interpret · rok · N stop“); sledovaná alba mají štítek. */
@Composable
internal fun AlbumResultRow(
    albums: List<SourceSearchResult>,
    isFollowed: (SourceSearchResult) -> Boolean,
    onFollow: (SourceSearchResult) -> Unit,
    onOpen: (SourceSearchResult) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        items(albums, key = { it.ref }) { a -> AlbumCard(a, isFollowed(a), onFollow, onOpen, Modifier.width(CoverSize.card)) }
    }
}

/** Karta alba / audioknihy (police i mřížka zvolené skupiny). */
@Composable
internal fun AlbumCard(
    a: SourceSearchResult,
    followed: Boolean,
    onFollow: (SourceSearchResult) -> Unit,
    onOpen: (SourceSearchResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sub = a.subtitle?.removePrefix("Album · ")
    CoverCard(
        title = a.title,
        subtitle = if (followed) "Sleduješ · ${sub.orEmpty()}" else sub,
        imageUrl = a.thumbnail,
        onClick = { onOpen(a) },
        modifier = modifier,
        placeholder = Icons.Rounded.Album,
        overlay = {
            // Sledovat přímo z výsledků (detail YouTube zdroje tlačítko Sledovat nemá).
            FilledTonalIconButton(
                onClick = { if (!followed) onFollow(a) },
                modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.xs),
            ) {
                Icon(
                    if (followed) Icons.Rounded.Check else Icons.Rounded.Add,
                    contentDescription = if (followed) "Sleduješ" else "Sledovat album",
                )
            }
        },
    )
}
