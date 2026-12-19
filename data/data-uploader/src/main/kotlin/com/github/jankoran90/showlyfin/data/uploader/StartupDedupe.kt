package com.github.jankoran90.showlyfin.data.uploader

import android.os.SystemClock
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Slovo 2026-12-20 (user „Domů do 3 s“, měření na emulátoru): na studeném startu stahovaly Nové díly (limit 100)
 * a Pokračovat (limit 50) tytéž feedy dvakrát (~2,4 MB, GC 3,7 s, zasekané snímky). Krátká sdílená paměť
 * výsledku zdroje: souběžný i brzký další dotaz se stejným nebo menším limitem dostane výsledek prvního. Server
 * limit jen ořezává začátek seznamu (`episodes[:limit]`, ČT/YouTube od nejnovějšího), takže `take(limit)` je totéž.
 * Prázdný výsledek, chyba ani záloha z offline paměti (loader zavolá `onOffline`) se nepamatují. Načítání běží
 * v [scope] — zrušení jednoho volajícího neruší ostatní.
 */
internal class EpisodesMemo(private val scope: CoroutineScope, private val ttlMs: Long = 30_000L) {
    private class Entry(val limit: Int, val at: Long, val keep: AtomicBoolean, val job: Deferred<List<SourceEpisode>>)

    private val map = ConcurrentHashMap<String, Entry>()

    suspend fun get(
        key: String,
        limit: Int,
        load: suspend (limit: Int, onOffline: () -> Unit) -> List<SourceEpisode>,
    ): List<SourceEpisode> {
        val now = SystemClock.elapsedRealtime()
        if (map.size > 64) map.entries.removeIf { now - it.value.at >= ttlMs && it.value.job.isCompleted }
        val entry = map.compute(key) { _, old ->
            old?.takeIf { it.limit >= limit && now - it.at < ttlMs && !it.job.isCancelled }
                ?: AtomicBoolean(true).let { keep -> Entry(limit, now, keep, scope.async { load(limit) { keep.set(false) } }) }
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
        if (eps.isEmpty() || !entry.keep.get()) map.remove(key, entry)
        return if (eps.size > limit) eps.take(limit) else eps
    }
}

/**
 * Slovo 2026-12-20 (měření: `/api/sources` 5–6× a vlastnictví knih 2× za studený start): sloučí souběžná
 * a brzká opakovaná obnovení téhož seznamu do jednoho dotazu. Klíč = adresa serveru (jiný server = vždy
 * znovu). Úspěch platí [freshMs]; neúspěch se nepamatuje. Vzor `AbsShortCache`. Generace (revize 2.0.11): po
 * [invalidate] nebo dotazu na jiný server smí starší odpověď zjistit (`current()`), že už nemá nic přepisovat.
 */
internal class SharedRefresh(private val scope: CoroutineScope, private val freshMs: Long = 5_000L) {
    private var job: Deferred<Boolean>? = null
    private var jobKey: String? = null
    private var okKey: String? = null
    private var okAt = 0L
    private var gen = 0L

    /**
     * [block] vrací true při úspěchu; výsledek publikuje jen, dokud `current()` platí. Čeká na doběhnutí
     * (vlastního nebo už běžícího) obnovení.
     */
    suspend fun run(key: String, block: suspend (current: () -> Boolean) -> Boolean) {
        val j = synchronized(this) {
            if (okKey == key && SystemClock.elapsedRealtime() - okAt < freshMs) return
            job?.takeIf { it.isActive && jobKey == key } ?: start(key, block)
        }
        j.await()
    }

    /** Volá se pod zámkem. */
    private fun start(key: String, block: suspend (current: () -> Boolean) -> Boolean): Deferred<Boolean> {
        val myGen = ++gen
        val current = { synchronized(this) { gen == myGen } }
        return scope.async {
            val ok = block(current)
            if (ok) synchronized(this@SharedRefresh) {
                if (gen == myGen) { okKey = key; okAt = SystemClock.elapsedRealtime() }
            }
            ok
        }.also { job = it; jobKey = key }
    }

    /** Změna seznamu jinou cestou (přidání / odebrání): běžící starší dotaz nic nepřepíše, další jde na server. */
    fun invalidate() = synchronized(this) { okKey = null; gen++; job = null }
}
