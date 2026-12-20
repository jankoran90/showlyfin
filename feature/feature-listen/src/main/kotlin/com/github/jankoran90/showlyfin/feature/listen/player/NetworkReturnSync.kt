package com.github.jankoran90.showlyfin.feature.listen.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager
import com.github.jankoran90.showlyfin.feature.listen.stats.ListenStatsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * User 2026-12-18 14:12 („vjezd mimo signál: stažené ať hraje dál, a když dojedu na signál, ať se pošle stav
 * poslechu, i když už nehraju“). Stažené knihy a díly hrají offline už dnes; pozice se ale posílaly jen při
 * přehrávání, pauze a návratu appky do popředí. Teď i ve chvíli, kdy se vrátí internet: pozice dílů,
 * offline poslech knih z Audiobookshelf a statistiky poslechu.
 */
@Singleton
class NetworkReturnSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resumeStore: DirectResumeStore,
    private val audiobookDownloads: AudiobookDownloadManager,
    private val listenStats: ListenStatsStore,
    private val savedPeople: com.github.jankoran90.showlyfin.feature.listen.search.SavedPeopleStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false
    @Volatile private var wasOffline = false
    private var pending: Job? = null

    fun start() {
        if (started) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching {
            // Appka spuštěná bez signálu: onLost nepřijde, první síť se ale musí také počítat jako „návrat“.
            wasOffline = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    wasOffline = true
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    // Revize P2: síť zůstala, ale ztratila internet (bez onLost) → po návratu taky synchronizovat.
                    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) wasOffline = true
                    else if (wasOffline) {
                        wasOffline = false
                        syncSoon()
                    }
                }
            })
            started = true
        }.onFailure { Timber.w(it, "[SIGNAL] hlídání sítě nešlo zapnout") }
    }

    /** Síť po návratu chvíli „poskakuje“ → počkej, ať se jeden návrat neodešle několikrát. */
    private fun syncSoon() {
        pending?.cancel()
        pending = scope.launch {
            delay(SETTLE_MS)
            Timber.i("[SIGNAL] internet zpět → posílám stav poslechu")
            resumeStore.syncNow()
            listenStats.syncNow()
            savedPeople.syncNow()
            runCatching { withTimeoutOrNull(PUSH_TIMEOUT_MS) { audiobookDownloads.pushOfflineProgress() } }
                .onFailure { Timber.w(it, "[SIGNAL] offline poslech knih se neodeslal") }
        }
    }

    private companion object {
        const val SETTLE_MS = 5_000L
        const val PUSH_TIMEOUT_MS = 30_000L
    }
}
