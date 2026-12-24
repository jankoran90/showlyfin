package com.github.jankoran90.showlyfin.feature.listen.books.autor

import androidx.compose.runtime.mutableStateMapOf
import com.github.jankoran90.showlyfin.feature.listen.books.bezDiakritiky

/**
 * Tester 2.0.37 (P2, Čapek: Hledat „26 knih k poslechu“ × stránka autora 23): server počítá všechny uložené
 * nahrávky a názvy, stránka karty po sloučení verzí (číslo knihy z Databáze knih, kusy YouTube knih, Audioteka).
 * Pravdu má stránka (N101) → po načtení si počet karet zapamatuje a Hledat ho pak ukáže místo serverového čísla.
 * Jen v paměti běhu appky; stav Compose, takže se karta v Hledat po návratu ze stránky sama překreslí.
 */
internal object AutorPocty {
    private val counts = mutableStateMapOf<String, Int>()

    private fun key(name: String) = bezDiakritiky(name.trim()).lowercase()

    fun put(name: String, count: Int) {
        counts[key(name)] = count
    }

    fun get(name: String): Int? = counts[key(name)]
}
