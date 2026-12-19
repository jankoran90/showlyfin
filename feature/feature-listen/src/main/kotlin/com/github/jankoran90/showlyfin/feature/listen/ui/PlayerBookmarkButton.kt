package com.github.jankoran90.showlyfin.feature.listen.ui

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.Bookmark
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.formatBookmarkTime

/**
 * Záložka vlevo od názvu, zrcadlo srdíčka vpravo (user 19. 12. 22:00: „záložka na levé straně jako je srdce
 * na pravé a vrátit uspávač“). Drží „Hned se zeptat na poznámku“; Zrušit u čerstvé záložky ji smaže (N56).
 */
@Composable
internal fun PlayerBookmarkButton(viewModel: AudiobookPlayerViewModel) {
    val ctx = LocalContext.current
    var noteFor by remember { mutableStateOf<Bookmark?>(null) }
    noteFor?.let { b ->
        BookmarkNoteDialog(
            initial = b.note, time = formatBookmarkTime(b.posMs),
            onSave = { viewModel.updateBookmarkNote(b.id, it); noteFor = null },
            onDismiss = { viewModel.deleteBookmark(b.id); noteFor = null },
        )
    }
    IconButton(onClick = {
        val b = viewModel.addBookmark()
        if (b != null && viewModel.playerPrefs.bookmarkAskNote) noteFor = b
        else Toast.makeText(
            ctx,
            if (b != null) "Záložka uložena v ${formatBookmarkTime(b.posMs)}" else "Tady záložku uložit nejde",
            Toast.LENGTH_SHORT,
        ).show()
    }) {
        Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Uložit záložku", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
