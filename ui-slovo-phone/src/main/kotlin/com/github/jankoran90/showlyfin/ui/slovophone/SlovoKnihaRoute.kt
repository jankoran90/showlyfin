package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaPrefs
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.KnihyViewModel
import com.github.jankoran90.showlyfin.feature.listen.books.detail.KnihaDetailScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.AudiobookDetailScreen

/**
 * Katalog #20 KD1/JD1 — jeden detail knihy: každá kniha z knihovny (Knihy, Domů, Hledat, Fronta, Stažené,
 * dětská knihovna, čip Maty, přehrávač, Audioteka) vede na kartu knihy. Dětský profil má kartu schválně
 * vypnutou → jen jemu zůstává jednoduchý detail audioknihy ([SlovoDetailEntry.AudiobookDetail]).
 */
internal fun knihaEntry(itemId: String, library: List<Audiobook>, kidsProfile: Boolean, asKid: Boolean = false): SlovoDetailEntry {
    if (kidsProfile) return SlovoDetailEntry.AudiobookDetail(itemId)
    // Kniha mimo načtený seznam přijde jen s ID — název a autora doplní karta z ABS detailu.
    val seed = library.firstOrNull { it.id == itemId }?.let(KnihaSeed::of) ?: KnihaSeed(title = "", author = null, bookId = itemId)
    return SlovoDetailEntry.Kniha(seed, asKid)
}

/** Karta knihy se vším zapojením hostitele (přehrávač v Matyho režimu, Audioteka, úprava, související). */
@Composable
internal fun SlovoKnihaDetail(
    entry: SlovoDetailEntry.Kniha,
    library: List<Audiobook>,
    audioOnly: Boolean,
    isAdmin: Boolean,
    knihyVm: KnihyViewModel?,
    onPush: (SlovoDetailEntry) -> Unit,
    onPop: () -> Unit,
    openBrowse: (String, String) -> Unit,
    related: @Composable (title: String, author: String?, people: List<String>, ref: String?, free: Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    // Revize Matyho režimu (P1/P3): Matyho průběh jen s jeho vlastním účtem, jinak null (průběh sdílený, bez štítku).
    val matyBooks = knihyVm?.matyBooks?.collectAsStateWithLifecycle()?.value.orEmpty()
    val matyOwn = knihyVm?.matyOwnAccountFlow?.collectAsStateWithLifecycle()?.value == true
    KnihaDetailScreen(
        seed = entry.seed,
        library = library,
        onBack = onPop,
        // Matyho režim: Pustit / kapitola / záložka pod jeho účtem (dozor 21:21, třída záměny účtu).
        onPlayBook = { id, fromStart, sec -> onPush(SlovoDetailEntry.AudiobookPlayer(id, fromStart, sec, asKid = entry.asKid)) },
        onOpenBook = { id -> onPush(knihaEntry(id, library, audioOnly, entry.asKid)) },
        onOpenWork = { w, play -> onPush(workSourceEntry(w, audioOnly, asBook = true, autoPlay = play)) },
        onOpenForum = { r, play -> onPush(SlovoDetailEntry.RssPodcast(r.id, r.title, asBook = true, autoPlay = play)) },
        onOpenPerson = openBrowse,
        modifier = Modifier.fillMaxSize(),
        related = { t, a, ppl -> related(t, a, ppl, entry.seed.work?.ref, false) },
        // Série a kolekce jen dospělým (dětský profil = kiosek bez úprav).
        onOpenSerie = { id: String, nazev: String -> onPush(SlovoDetailEntry.Serie(id, nazev)) }.takeIf { !audioOnly },
        onOpenKniha = { onPush(SlovoDetailEntry.Kniha(it, asKid = entry.asKid)) },
        asKid = entry.asKid,
        kidBooks = matyBooks.takeIf { matyOwn },
        onOpenAudioteka = { b: AtBook -> onPush(audiotekaEntry(b)) }
            .takeIf { isAdmin && AudiotekaPrefs.suggestionsInBook(ctx) },
        onEditBook = { id: String, t: String, a: String? -> onPush(SlovoDetailEntry.AudiobookEdit(id, t, a)) }.takeIf { !audioOnly },
    )
}

/** Jednoduchý detail audioknihy — jen dětský profil (karta knihy je mu vypnutá). */
@Composable
internal fun SlovoKidAudiobookDetail(
    itemId: String,
    onPush: (SlovoDetailEntry) -> Unit,
    onPop: () -> Unit,
    openBrowse: (String, String) -> Unit,
    related: @Composable (title: String, author: String?, people: List<String>, ref: String?, free: Boolean) -> Unit,
) {
    AudiobookDetailScreen(
        itemId = itemId,
        onBack = onPop,
        onPlay = { id, fromStart, startSec -> onPush(SlovoDetailEntry.AudiobookPlayer(id, fromStart, startSec)) },
        modifier = Modifier.fillMaxSize(),
        // Audioteka jen dospělému správci → dítěti nikdy.
        onOpenAudioteka = null,
        onOpenBrowse = openBrowse,
        related = { t, a, ppl -> related(t, a, ppl, null, false) },
    )
}
