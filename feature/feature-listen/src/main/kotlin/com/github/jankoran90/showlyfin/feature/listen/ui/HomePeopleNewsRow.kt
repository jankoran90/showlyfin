package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Person
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult
import com.github.jankoran90.showlyfin.data.uploader.warforum.PersonNews
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowseViewModel

/**
 * P209 / N62 (user 2026-12-20 22:12) — řada Domů „Novinky autorů a čtenářů“: co přibylo u lidí uložených
 * v Knihovně od posledního otevření jejich karty ([com.github.jankoran90.showlyfin.feature.listen.search.PeopleNewsStore]).
 * Ťuk = karta díla / knihy (nikdy nepouští, user 18. 12.), menu nabízí i kartu autora / čtenáře.
 */
class PeopleNewsNav(
    val openWork: (SourceSearchResult) -> Unit,
    val openKniha: (KnihaSeed) -> Unit,
    val openPerson: ((cid: String, name: String) -> Unit)?,
)

internal fun peopleNewsModel(n: PersonNews): SlovoMediaModel {
    val f = n.forum
    val w = n.work
    return SlovoMediaModel(
        title = f?.let { it.bookTitle ?: it.title } ?: w?.title.orEmpty(),
        subtitle = n.name,
        coverUrl = f?.let { it.bookCover ?: it.cover } ?: w?.thumbnail,
        meta = if (f != null) listOfNotNull("fórum", f.duration).joinToString(" · ") else w?.subtitle,
        badge = "NOVÉ",
        badgeAccent = true,
        placeholder = Icons.AutoMirrored.Rounded.MenuBook,
    )
}

internal fun openPersonNews(n: PersonNews, nav: PeopleNewsNav?) {
    nav ?: return
    n.work?.let { nav.openWork(it); return }
    n.forum?.let { nav.openKniha(KnihaSeed.of(it)) }
}

internal fun peopleNewsActions(n: PersonNews, nav: PeopleNewsNav?): List<ListenEpisodeAction> = listOfNotNull(
    ListenEpisodeAction(Icons.AutoMirrored.Rounded.MenuBook, "Otevřít", onClick = { openPersonNews(n, nav) }),
    nav?.openPerson?.let { open ->
        val label = if (n.cid.startsWith(SpokenBrowseViewModel.AUTHOR_PREFIX)) "Autor ${n.name}" else "Čte ${n.name}"
        ListenEpisodeAction(Icons.Rounded.Person, label, onClick = { open(n.cid, n.name) })
    },
)
