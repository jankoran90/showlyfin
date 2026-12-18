package com.github.jankoran90.showlyfin.feature.listen.books.serie

import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.uploader.serie.KolekceKniha
import com.github.jankoran90.showlyfin.data.uploader.serie.SerieDil
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.books.authorMatches
import com.github.jankoran90.showlyfin.feature.listen.books.matches
import java.text.Normalizer
import java.util.Locale

/**
 * Párování dílu série s knihou v knihovně (logika bez UI). Díl z Wikidat se jmenuje „Harry Potter a Tajemná
 * komnata“, kniha v knihovně třeba „Harry Potter 2 - Tajemná komnata“ → porovnají se slova názvu bez slov série
 * a bez čísel; autor musí sedět, chybí-li na jedné straně, stačí název (stejně jako server, services/serie_db.py).
 */
private val STOP = setOf("a", "i", "the", "of", "and", "aneb", "kniha", "dil", "cast", "audiokniha")

private fun fold(s: String?): String =
    Normalizer.normalize(s.orEmpty().lowercase(Locale("cs")), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

private fun tokens(s: String?): Set<String> = Regex("[0-9a-z]+").findAll(fold(s)).map { it.value }.filter { it !in STOP }.toSet()

private fun titleKey(title: String, serie: String): Set<String> {
    val drop = tokens(serie)
    return tokens(title).filter { it !in drop && !it.all(Char::isDigit) }.toSet()
}

fun dilMatchesTitle(dil: String, title: String, serie: String): Boolean {
    val a = titleKey(dil, serie)
    val b = titleKey(title, serie)
    return if (a.isEmpty() || b.isEmpty()) tokens(dil).isNotEmpty() && tokens(dil) == tokens(title) else a == b
}

fun dilMatches(dil: SerieDil, serie: String, title: String, author: String?): Boolean {
    if (KnihaSeed(dil.nazev, dil.autor).matches(title, author)) return true
    if (!dilMatchesTitle(dil.nazev, title, serie)) return false
    return dil.autor.isNullOrBlank() || author.isNullOrBlank() || authorMatches(dil.autor, author)
}

/** Kniha z knihovny, která je tímto dílem (nejdřív rozposlouchaná). */
fun SerieDil.inLibrary(serie: String, library: List<Audiobook>): Audiobook? =
    library.filter { dilMatches(this, serie, it.title, it.author) }.maxByOrNull { it.progress }

/** „Harry Potter a Kámen mudrců“ v sérii Harry Potter → „Kámen mudrců“ (do čipu); bez shody celý název. */
fun shortDil(nazev: String, serie: String): String {
    val stripped = Regex("^\\s*" + Regex.escape(serie) + "\\s*(a\\s+|[:\\-–,]\\s*|#?\\d+\\s*[-–:.]?\\s*)?", RegexOption.IGNORE_CASE)
        .replace(nazev, "").trim()
    return stripped.replaceFirstChar { it.titlecase(Locale("cs")) }.ifBlank { nazev }
}

/** Je kniha v kolekci? Stejná kniha z knihovny, jinak stejná slova názvu VČETNĚ čísel („Kniha 1“ ≠ „Kniha 2“) + autor. */
fun KolekceKniha.sameBook(title: String, author: String?, id: String? = null): Boolean =
    (id != null && bookId == id) ||
        (tokens(nazev).isNotEmpty() && tokens(nazev) == tokens(title) &&
            (autor.isNullOrBlank() || author.isNullOrBlank() || authorMatches(autor, author)))
