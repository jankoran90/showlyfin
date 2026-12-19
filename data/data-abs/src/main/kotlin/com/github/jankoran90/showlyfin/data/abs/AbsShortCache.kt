package com.github.jankoran90.showlyfin.data.abs

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sloučení stejných čtení z ABS na pár sekund (dozor 19. 12.: studený start Domů volal `/api/me` 12× a
 * `/api/libraries` 4× — Domů, Knihy i Matyho police naráz). Souběžné dotazy počkají na jeden; výsledek platí
 * [ttlMs]. Chyba se neukládá (další dotaz to zkusí znovu). [clear] po každém zápisu průběhu, ať Domů
 * po „Ukončit poslech“ nevidí starý stav.
 */
internal class AbsShortCache<T>(private val ttlMs: Long = 3_000L) {
    private class Entry<T>(val key: String, val result: CompletableDeferred<T>, var doneAt: Long = 0L)

    private val lock = Mutex()
    private var entry: Entry<T>? = null

    suspend fun get(key: String, load: suspend () -> T): T {
        val (mine, owner) = lock.withLock {
            val e = entry
            val now = System.currentTimeMillis()
            val usable = e != null && e.key == key &&
                (!e.result.isCompleted || (now - e.doneAt < ttlMs && !e.result.isCancelled && e.result.getCompletionExceptionOrNull() == null))
            if (usable) e!! to false else Entry(key, CompletableDeferred<T>()).also { entry = it } to true
        }
        if (!owner) return mine.result.await()
        try {
            val v = load()
            mine.doneAt = System.currentTimeMillis()
            mine.result.complete(v)
            return v
        } catch (t: Throwable) {
            mine.result.completeExceptionally(t)
            lock.withLock { if (entry === mine) entry = null }
            throw t
        }
    }

    suspend fun clear() = lock.withLock { entry = null }
}
