package com.github.jankoran90.showlyfin.data.uploader

import android.os.SystemClock
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap

/**
 * Slovo 2026-12-20 (user „Domů do 3 s“, měření na emulátoru): na studeném startu stahovaly Nové díly (limit 100)
 * a Pokračovat (limit 50) tytéž feedy dvakrát (~2,4 MB, GC 3,7 s, zasekané snímky). Krátká sdílená paměť
 * výsledku zdroje: souběžný i brzký další dotaz se stejným nebo menším limitem dostane výsledek prvního. Server
 * limit jen ořezává začátek seznamu (`episodes[:limit]`, ČT/YouTube od nejnovějšího), takže `take(limit)` je totéž.
 * Prázdný výsledek ani chyba se nepamatují. Načítání běží v [scope] — zrušení jednoho volajícího neruší ostatní.
 */
internal class EpisodesMemo(private val scope: CoroutineScope, private val ttlMs: Long = 30_000L) {
    private class Entry(val limit: Int, val at: Long, val job: Deferred<List<SourceEpisode>>)

    private val map = ConcurrentHashMap<String, Entry>()

    suspend fun get(key: String, limit: Int, load: suspend (Int) -> List<SourceEpisode>): List<SourceEpisode> {
        val now = SystemClock.elapsedRealtime()
        if (map.size > 64) map.entries.removeIf { now - it.value.at >= ttlMs && it.value.job.isCompleted }
        val entry = map.compute(key) { _, old ->
            old?.takeIf { it.limit >= limit && now - it.at < ttlMs && !it.job.isCancelled }
                ?: Entry(limit, now, scope.async { load(limit) })
        }!!
        val eps = try {
            entry.job.await()
        } catch (e: CancellationException) {
            // Zrušený volající (ne sdílené načítání) — položku nech ostatním.
            if (entry.job.isCancelled) map.remove(key, entry)
            throw e
        } catch (e: Exception) {
            map.remove(key, entry)
            throw e
        }
        if (eps.isEmpty()) map.remove(key, entry)
        return if (eps.size > limit) eps.take(limit) else eps
    }
}

/**
 * Slovo 2026-12-20 (měření: `/api/sources` 5–6× a vlastnictví knih 2× za studený start): sloučí souběžná
 * a brzká opakovaná obnovení téhož seznamu do jednoho dotazu. Klíč = adresa serveru (jiný server = vždy
 * znovu). Úspěch platí [freshMs]; neúspěch se nepamatuje. Vzor `AbsShortCache`.
 */
internal class SharedRefresh(private val scope: CoroutineScope, private val freshMs: Long = 5_000L) {
    private var job: Deferred<Boolean>? = null
    private var jobKey: String? = null
    private var okKey: String? = null
    private var okAt = 0L

    /** [block] vrací true při úspěchu. Čeká na doběhnutí (vlastního nebo už běžícího) obnovení. */
    suspend fun run(key: String, block: suspend () -> Boolean) {
        val j = synchronized(this) {
            if (okKey == key && SystemClock.elapsedRealtime() - okAt < freshMs) return
            job?.takeIf { it.isActive && jobKey == key } ?: scope.async {
                val ok = block()
                if (ok) synchronized(this@SharedRefresh) { okKey = key; okAt = SystemClock.elapsedRealtime() }
                ok
            }.also { job = it; jobKey = key }
        }
        j.await()
    }

    /** Změna seznamu jinou cestou (přidání / odebrání) — další obnovení jde znovu na server. */
    fun invalidate() = synchronized(this) { okKey = null }
}
