package com.github.jankoran90.showlyfin.core.db.sync

import java.util.concurrent.atomic.AtomicLong

/**
 * Čas `updatedAt` synchronizovaných řádků (2026-12-20, P3 z revize 2.0.5): `clearDirtyRowIfUnchanged` pozná
 * nezměněný řádek podle `updatedAt` v ms. Přidání a zrušení (srdíčko, fajfka, pozice) v téže ms dostalo stejný
 * čas → po potvrzení starého odeslání se `dirty` shodilo a novější změna nikdy neodešla. Tyhle hodiny v rámci
 * procesu nikdy nevrátí stejnou hodnotu dvakrát (nejvýš o pár ms napřed před skutečným časem).
 */
object SyncClock {
    private val last = AtomicLong(0L)

    fun now(): Long = reserve(1)

    /** Vyhradí [n] po sobě jdoucích hodnot a vrátí první (pořadí řádků `base + i`). */
    fun reserve(n: Int): Long {
        val count = n.coerceAtLeast(1).toLong()
        while (true) {
            val prev = last.get()
            val base = maxOf(System.currentTimeMillis(), prev + 1)
            if (last.compareAndSet(prev, base + count - 1)) return base
        }
    }
}
