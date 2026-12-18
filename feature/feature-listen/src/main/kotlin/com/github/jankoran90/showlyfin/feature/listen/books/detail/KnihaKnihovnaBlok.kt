package com.github.jankoran90.showlyfin.feature.listen.books.detail

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.Chapter
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.BookmarkOpeners
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.ItemBookmarksSection
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.bookmarkKeyFor
import com.github.jankoran90.showlyfin.feature.listen.ui.ChapterRow

/**
 * Katalog #20 KD1 — části starého detailu audioknihy přenesené do karty knihy (jeden detail pro všechny):
 * záložky knihy, kapitoly s ťukem na kapitolu, Matyho štítek a potvrzení Matyho přehrání.
 */

/** Záložky knihy (ťuk = přehrát odtud) + kapitoly; [onPlayAt] pustí knihu od dané sekundy. */
internal fun LazyListScope.knihovniKapitoly(
    bookId: String,
    chapters: List<Chapter>,
    playingChapterIndex: Int?,
    onPlayAt: (Double) -> Unit,
) {
    item(key = "bookmarks") {
        val openers = remember(onPlayAt) { BookmarkOpeners(onOpenAt = { _, _, sec -> onPlayAt(sec) }, onOpenPlayer = {}) }
        ItemBookmarksSection(itemKey = bookmarkKeyFor("book", bookId, null), openers = openers)
    }
    if (chapters.isEmpty()) return
    item(key = "chapters-title") {
        Text(
            "Kapitoly",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.m, bottom = Spacing.xs),
        )
    }
    items(chapters, key = { "ch-${it.index}" }) { ch ->
        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = Spacing.m)) {
            ChapterRow(ch, isCurrent = ch.index == playingChapterIndex, onClick = { onPlayAt(ch.startSec) })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** Matyho režim: karta řekne, že se pustí pod jeho účtem (jen když Děti mají vlastní účet). */
@Composable
internal fun MatyStitek() {
    Text(
        "Pro Matyho · pustí se pod jeho účtem, od jeho místa",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
    )
}

/** Čeká na potvrzení Matyho přehrání: [finished] = má knihu dohranou, jinak „od začátku“. */
internal data class MatyPotvrzeni(val finished: Boolean, val play: () -> Unit)

/** Vzor KnihyScreen.playForMaty: dohraná kniha by mu smazala Dohráno, od začátku by přišel o místo → zeptat se. */
@Composable
internal fun MatyPotvrzeniDialog(p: MatyPotvrzeni, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (p.finished) "Maty má knihu dohranou" else "Pustit Matymu od začátku?") },
        text = {
            Text(
                if (p.finished) "Pustit ji znovu? Zmizí mu tím značka Dohráno."
                else "Přijde tím o místo, kde v knize skončil.",
            )
        },
        confirmButton = { TextButton(onClick = { onDismiss(); p.play() }) { Text(if (p.finished) "Pustit znovu" else "Od začátku") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/** Matyho průběh knihy [b] z jeho účtu ([kidBooks]); kniha, kterou nemá rozposlouchanou, je bez průběhu. */
internal fun matyhoPrubeh(b: Audiobook, kidBooks: List<Audiobook>): Audiobook {
    val k = kidBooks.firstOrNull { it.id == b.id }
    val pos = k?.currentTimeSec ?: 0.0
    val dur = k?.durationSec?.takeIf { it > 0.0 } ?: b.durationSec
    return b.copy(
        // Tester 2.0.3: průběh z Matyho pozice a délky (jako police Pokračovat děti), pole progress jen bez nich.
        progress = if (pos > 0.0 && dur > 0.0) (pos / dur).coerceIn(0.0, 1.0) else k?.progress ?: 0.0,
        currentTimeSec = pos,
        isFinished = k?.isFinished ?: false,
        lastUpdate = k?.lastUpdate,
    )
}
