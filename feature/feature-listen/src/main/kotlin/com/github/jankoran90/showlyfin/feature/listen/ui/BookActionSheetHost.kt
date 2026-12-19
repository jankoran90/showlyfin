package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.feature.listen.ListenUiState
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel

/**
 * Nabídka knihy po podržení (stáhnout, upravit, průběh, sdílení, smazat) — sdílená Knihami (FOLIANT F3)
 * a dětským Poslechem ([BooksContent]).
 */
@Composable
fun BookActionSheetHost(
    book: Audiobook,
    state: ListenUiState,
    viewModel: ListenViewModel,
    onEditBook: (String, String, String?) -> Unit,
    onDismiss: () -> Unit,
    leadingActions: List<ListenEpisodeAction> = emptyList(),
    /** False = karta ukazuje průběh jiného účtu (Matyho čip) → bez Ukončit poslech / Poslechnuté (šly by dospělému). */
    progressActions: Boolean = true,
) {
    val otherAdults by viewModel.otherAdultProfiles.collectAsStateWithLifecycle()
    val kidsLibraryIds by viewModel.kidsLibraryIds.collectAsStateWithLifecycle()
    // User (2026-08-16 14:42, „Sdílet s Nel u dětské knihy nedává smysl") — vlastnictví/
    // sdílení se dětské knihovny netýká, sheet pro ni nenabídne žádné „Sdílet s…".
    val isKidsBook = book.libraryId in kidsLibraryIds
    // Prohlídka 2026-12-19: Knihy jsou i v dětském profilu — dítě metadata neupravuje ani knihy nemaže
    // (audit dětí 2026-10-12, parita s [KidsListenContent]); sdílení mezi dospělými ho netýká.
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val isKid = activeProfile?.isAdmin != true // neznámý profil (načítá se) = opatrně jako dítě
    AudiobookActionSheet(
        book = book,
        canDownload = !state.isOffline && book.id !in state.downloadedBookIds,
        onDownload = { viewModel.downloadBook(book) },
        isDownloaded = book.id in state.downloadedBookIds,
        onDeleteDownload = { viewModel.deleteBookDownload(book) },
        onRedownload = if (state.isOffline) null else ({ viewModel.redownloadBook(book) }),
        onEdit = if (isKid) null else ({ onEditBook(book.id, book.title, book.author) }),
        onResetProgress = if (progressActions) ({ viewModel.resetBookProgress(book) }) else null,
        onMarkFinished = if (progressActions) ({ viewModel.markBookFinished(book) }) else null,
        onDismiss = onDismiss,
        leadingActions = leadingActions,
        shareActions = if (isKidsBook || isKid) emptyList() else otherAdults.map { target ->
            val shared = viewModel.isBookSharedWith(book.id, target)
            ListenEpisodeAction(
                if (shared) Icons.Rounded.Visibility else Icons.Rounded.Share,
                if (shared) "Přestat sdílet s ${target.name}" else "Sdílet s ${target.name}",
            ) { viewModel.setBookSharedWith(book.id, target.id, !shared) }
        },
        infoLine = if (isKidsBook || isKid) null else viewModel.ownershipInfoLine(
            viewModel.ownerOfBook(book.id),
            otherAdults.filter { viewModel.isBookSharedWith(book.id, it) },
        ),
        onDelete = if (!isKid && viewModel.canDeleteBook(book.id)) {
            { viewModel.deleteBook(book); onDismiss() }
        } else null,
    )
}
