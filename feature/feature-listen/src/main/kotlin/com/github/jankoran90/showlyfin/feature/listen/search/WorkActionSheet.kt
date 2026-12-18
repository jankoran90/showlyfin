package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.OpenInNew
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
) {
    ListenEpisodeActionSheet(
        title = work.title,
        infoLine = work.subtitle?.takeIf { it.isNotBlank() },
        onDismiss = onDismiss,
        actions = listOfNotNull(
            ListenEpisodeAction(Icons.Rounded.OpenInNew, "Otevřít", onClick = onOpen),
            onToggleSave?.let {
                if (saved) ListenEpisodeAction(
                    Icons.Rounded.BookmarkRemove, "Odebrat z knihovny",
                    confirmMessage = "Dílo zmizí z tvé knihovny. Najdeš ho dál v Hledat.",
                    onClick = it,
                ) else ListenEpisodeAction(Icons.Rounded.BookmarkAdd, "Uložit do knihovny", onClick = it)
            },
        ),
    )
}
