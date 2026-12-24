package com.github.jankoran90.showlyfin.feature.listen.ui

import com.github.jankoran90.showlyfin.feature.listen.HomeViewModel
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.player.EpisodeBook

/**
 * Katalog #25 C2 / OP8 (2026-12-23): audiokniha z YouTube v Pokračovat (tester: „Babička – Božena Němcová |
 * Audiokniha | eKnihyZdarma.cz“ z nesledovaného kanálu) se ukazovala syrovým názvem videa a ťuk otevřel kartu
 * videa s tlačítkem Kanál. Teď název knihy a ťuk = detail knihy (verze si detail najde sám podle názvu a autora).
 * Jen zobrazení a navigace — nic se nezapisuje, chybný odhad = jen jiný titulek.
 */
internal data class HomeYtBook(val title: String, val author: String?, val credits: String? = author, val cover: String? = null) {
    fun seed(cover: String?) = KnihaSeed(title, author, cover = cover)
}

/** [stored] = kniha dílu zapsaná při přehrání (N96: „Autor · čte X“ podle alba knihy, ne odhad z názvu videa). */
internal fun homeYtBookOf(item: HomeViewModel.ContinueItem.Episode, stored: EpisodeBook? = null): HomeYtBook? {
    if (item.sourceType != "youtube") return null
    stored?.let { return HomeYtBook(it.title, it.author, it.credits, it.cover) }
    val raw = item.episode.title
    val isWork = item.sourceRef.startsWith("ytkniha:")
    if (!isWork && !AUDIOBOOK_MARK.containsMatchIn(raw)) return null
    if (isWork) return HomeYtBook(item.sourceTitle.ifBlank { raw }, null)
    // „Název – Autor | Audiokniha | web“ → první část před „|“, pak „Název – Autor“.
    val head = raw.split('|').first().replace(AUDIOBOOK_MARK, "").trim(' ', '-', '–', '—', ':', '(', ')', '[', ']')
    val parts = head.split(DASH, limit = 2).map { it.trim() }.filter { it.isNotEmpty() }
    val title = parts.firstOrNull()?.takeIf { it.length >= 2 } ?: return null
    val author = parts.getOrNull(1)?.takeIf { it.split(' ').size in 2..4 && it.first().isUpperCase() }
    return HomeYtBook(title, author)
}

private val AUDIOBOOK_MARK = Regex("audio ?kniha|audiobook", RegexOption.IGNORE_CASE)
private val DASH = Regex("\\s[–—-]\\s")
