package com.github.jankoran90.showlyfin.data.uploader

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap

/**
 * Slovo 2026-12-21 (user „načítání karet a děl okamžité nebo do 3 s“; vzor audioman `req_coalesce` + `_inflight`):
 * krátká paměť výsledků dotazů, které karty autora a knihy opakují. Měření z NPM logu: karta autora a hned
 * otevřená karta knihy poslaly `warforum/search` i `prochazet/souvisejici` dvakrát, YouTube hledání knih trvá
 * za studena 3–13 s a každé nové otevření karty ho pouštělo znovu.
 *
 * - Souběžný dotaz se stejným klíčem čeká na běžící načítání (žádný druhý dotaz na server).
 * - Úspěšný výsledek, který projde [get]`(keep)`, platí [ttlMs]; chyba se nepamatuje.
 * - Načítání běží v [scope]: odchod z karty (zrušení volajícího) ho neruší, takže návrat na kartu nebo
 *   otevření knihy během předběžného načtení dostane už běžící / hotový výsledek.
 */
internal class RequestMemo<T>(
    private val scope: CoroutineScope,
    private val ttlMs: Long,
    private val maxEntries: Int = 96,
) {
    private class Entry<T>(val at: Long, val job: Deferred<T>)

    private val map = ConcurrentHashMap<String, Entry<T>>()

    suspend fun get(key: String, keep: (T) -> Boolean = { true }, load: suspend () -> T): T {
        val now = SystemClock.elapsedRealtime()
        trim(now)
        val entry = map.compute(key) { _, old ->
            // Zrušené / selhané načítání (isCancelled platí i pro výjimku) ani prošlý výsledek se nepoužije.
            old?.takeIf { !it.job.isCancelled && (!it.job.isCompleted || now - it.at < ttlMs) }
                ?: Entry(now, scope.async { load() })
        }!!
        val value = try {
            entry.job.await()
        } catch (e: CancellationException) {
            // Zrušený volající (ne sdílené načítání) — položku nech ostatním.
            if (entry.job.isCancelled) map.remove(key, entry)
            throw e
        } catch (e: Exception) {
            map.remove(key, entry)
            throw e
        }
        if (!keep(value)) map.remove(key, entry)
        return value
    }

    /** Prošlé hotové položky pryč; nad stropem i nejstarší hotové (běžící načítání se nikdy nezahodí). */
    private fun trim(now: Long) {
        if (map.size <= maxEntries) return
        map.entries.removeIf { it.value.job.isCompleted && now - it.value.at >= ttlMs }
        val over = map.size - maxEntries
        if (over <= 0) return
        map.entries.filter { it.value.job.isCompleted }.sortedBy { it.value.at }.take(over)
            .forEach { map.remove(it.key, it.value) }
    }
}
