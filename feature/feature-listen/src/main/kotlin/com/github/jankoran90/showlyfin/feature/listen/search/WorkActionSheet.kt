package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeAction
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeActionSheet

/**
 * FOLIANT (SHW-125) C3 — podržení karty díla (hra, humor, pohádka) VŽDY otevře nabídku, nikdy tichou
 * akci (dřív WorkCard podržením uložil a SavedWorks odebral). Stejná nabídka jako u knih a dílů.
 */
@Composable
internal fun WorkActionSheet(
    work: SourceSearchResult,
    saved: Boolean,
    onOpen: () -> Unit,
    /** null = dílo nejde uložit (jiná kategorie, dětský profil) → položka se nenabídne. */
    onToggleSave: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** Tester 2.0.34 (OP9): dlouhý stisk u knihy nabízí i Pustit; null = bez položky. */
    onPlay: (() -> Unit)? = null,
) {
    // MA2 (katalog #20): „Dát Matymu / Vzít Matymu“ = dílo do / z Matyho police (whitelist dětského profilu).
    val worksVm: SavedWorksViewModel = hiltViewModel(key = "saved-works")
    val matyAll by worksVm.matyAll.collectAsStateWithLifecycle()
    val matyKey = worksVm.matyKey(work)
    val forMaty = matyKey != null && matyAll?.contains(matyKey) == true
    val canMaty = !worksVm.kids && matyAll != null && matyKey != null
    val ctx = LocalContext.current
    ListenEpisodeActionSheet(
        title = work.title,
        infoLine = work.subtitle?.takeIf { it.isNotBlank() },
        onDismiss = onDismiss,
        actions = listOfNotNull(
            onPlay?.let { ListenEpisodeAction(Icons.Rounded.PlayArrow, "Pustit", onClick = it) },
            ListenEpisodeAction(Icons.Rounded.OpenInNew, "Otevřít", onClick = onOpen),
            onToggleSave?.let {
                if (saved) ListenEpisodeAction(
                    Icons.Rounded.BookmarkRemove, "Odebrat z knihovny",
                    confirmMessage = "Dílo zmizí z tvé knihovny. Najdeš ho dál v Hledat.",
                    onClick = it,
                ) else ListenEpisodeAction(Icons.Rounded.BookmarkAdd, "Uložit do knihovny", onClick = it)
            },
            if (!canMaty) null
            else if (forMaty) ListenEpisodeAction(
                Icons.Rounded.ChildCare, "Vzít Matymu",
                confirmMessage = "Dílo zmizí z Matyho police.",
                onClick = { worksVm.setForMaty(work, false); Toast.makeText(ctx, "Vzato Matymu", Toast.LENGTH_SHORT).show(); onDismiss() },
            ) else ListenEpisodeAction(Icons.Rounded.ChildCare, "Dát Matymu", onClick = { worksVm.setForMaty(work, true); Toast.makeText(ctx, "Dáno Matymu na polici", Toast.LENGTH_SHORT).show(); onDismiss() }),
        ),
    )
}
