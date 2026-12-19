package com.github.jankoran90.showlyfin.data.abs

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sloučení stejných čtení z ABS na pár sekund (dozor 19. 12.: studený start Domů volal `/api/me` 12× a
 * `/api/libraries` 4× — Domů, Knihy i Matyho police naráz). Souběžné dotazy počkají na jeden; výsledek platí
 * [ttlMs]. Chyba se neukládá. [clear] před zápisem průběhu i po něm: čtení rozběhnuté před [clear]
 * se už nikomu dalšímu nepůjčí (generace), ať Domů po „Ukončit poslech“ nevidí starý stav.
 * Zrušení prvního volajícího (opuštěná obrazovka) neruší ostatní — ti si dotaz zopakují.
 */
internal class AbsShortCache<T>(private val ttlMs: Long = 3_000L) {
    private class Entry<T>(val key: String, val gen: Long, val result: CompletableDeferred<T>, @Volatile var doneAt: Long = 0L)

    private val lock = Mutex()
    private var entry: Entry<T>? = null
    private var gen = 0L

    suspend fun get(key: String, load: suspend () -> T): T {
        val (mine, owner) = lock.withLock {
            val e = entry
            val now = System.currentTimeMillis()
            val usable = e != null && e.key == key && e.gen == gen &&
                (!e.result.isCompleted || (now - e.doneAt < ttlMs && e.result.getCompletionExceptionOrNull() == null))
            if (usable) e!! to false else Entry(key, gen, CompletableDeferred<T>()).also { entry = it } to true
        }
        if (!owner) {
            return try {
                mine.result.await()
            } catch (c: CancellationException) {
                currentCoroutineContext().ensureActive()   // zrušen jsem já → ven; zrušen jen vlastník → znovu
                get(key, load)
            }
        }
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

    suspend fun clear() = lock.withLock {
        gen++
        entry = null
    }
}
