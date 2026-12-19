package com.github.jankoran90.showlyfin.data.abs.download

import com.github.jankoran90.showlyfin.data.abs.AbsPreferences
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.model.AudiobookDownload
import com.github.jankoran90.showlyfin.data.abs.model.accountKeyOf
import com.github.jankoran90.showlyfin.data.abs.model.forAccount
import com.github.jankoran90.showlyfin.data.abs.model.slotOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Lokální (offline) pozice stažených audioknih a jejich sladění se serverem ABS — vyčleněno z
 * [AudiobookDownloadManager] (úklid prohlídky 19. 12.). Pracuje nad jeho indexem; po změně zavolá [onChanged]
 * (uložení indexu + obnovení seznamu). Pozice je per ABS účet: slot přihlášeného účtu je v polích záznamu,
 * sloty ostatních odložené ([forAccount]).
 */
internal class OfflineBookProgress(
    private val index: MutableMap<String, AudiobookDownload>,
    private val absPrefs: AbsPreferences,
    private val repo: AbsRepository,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    @Volatile private var lastPushAttemptAt = 0L
    private val pushMutex = Mutex()

    /**
     * Prohlídka 19. 12. (P0): slot přihlášeného účtu dopředu, ostatní odložit. Volá se při přepnutí účtu
     * a před každým čtením/zápisem pozice. Bez změny nic nezapíše.
     */
    @Synchronized
    fun activateCurrentAccount() {
        // Synchronized + účet čtený až uvnitř: starší souběžná aktivace nesmí po novější vrátit slot předchozího
        // účtu (revize ověření P1). Stejný účet jako naposled → index už je jeho (zápisy jdou přes forAccount).
        val user = absPrefs.username
        val server = absPrefs.baseUrl
        val key = accountKeyOf(user, server) ?: NO_ACCOUNT
        if (key == activatedFor) return
        var changed = false
        for (id in index.keys) {
            index.computeIfPresent(id) { _, dl -> dl.forAccount(user, server).also { if (it !== dl) changed = true } }
        }
        activatedFor = key
        if (changed) onChanged()
    }

    /** Účet, pro který je index naposled aktivovaný (null = ještě nikdy, po startu). */
    @Volatile private var activatedFor: String? = null

    /**
     * User (2026-08-16 17:38/17:56, „offline nezaznamenává změny") — periodický + na-dohrání zápis
     * pozice OFFLINE přehrávané stažené knihy (viz `AudiobookPlayerConnection.pushState`/
     * `onPlaybackEnded`). No-op, pokud kniha není (už) stažená — nepřidává nový záznam.
     */
    fun updateLocalProgress(itemId: String, positionSec: Double, isFinished: Boolean) {
        // Slot jiného účtu se odloží, nepřepíše (prohlídka 19. 12., P0). Pod stejným zámkem jako aktivace a s účtem
        // čteným uvnitř: zápis se starým účtem nesmí doběhnout až po aktivaci nového (revize ověření P1).
        synchronized(this) {
            val user = absPrefs.username
            val server = absPrefs.baseUrl
            index.computeIfPresent(itemId) { _, dl ->
                dl.forAccount(user, server).copy(
                    localPositionSec = positionSec,
                    localUpdatedAt = System.currentTimeMillis(),
                    localIsFinished = isFinished,
                    localUser = user.takeIf { it.isNotBlank() },
                    localServer = server.takeIf { it.isNotBlank() },
                )
            }
        } ?: return
        onChanged()
        // Síť se mohla vrátit uprostřed offline poslechu (lokální session nemá serverový sync) →
        // občas zkusit odeslat i během hraní, ne jen při návratu do popředí / startu knihy.
        val now = System.currentTimeMillis()
        if (now - lastPushAttemptAt >= PUSH_DURING_PLAY_INTERVAL_MS) {
            lastPushAttemptAt = now
            scope.launch { runCatching { pushOfflineProgress() } }
        }
    }

    /** Záznam patří aktuálnímu ABS účtu (jméno + server) — jen takový se odesílá / přebírá. */
    private fun AudiobookDownload.ownedByCurrentAccount(): Boolean {
        val account = absPrefs.accountKey() ?: return false
        return slotOwner == account
    }

    /** Lokální (offline) pozice knihy, která ještě není na serveru — přehrávač pak nevěří pozici ze serveru. */
    fun hasUnsyncedLocalProgress(itemId: String): Boolean {
        activateCurrentAccount()
        val dl = index[itemId] ?: return false
        return dl.ownedByCurrentAccount() && dl.localUpdatedAt > (dl.localSyncedAt ?: 0L)
    }

    /**
     * Dětský telefon (2026-11-19, předání dellhome „stažené knihy úplně bez sítě"): offline poslech
     * se dřív zapsal jen do telefonu a po návratu online ho přepsala starší serverová pozice. Teď pro
     * záznamy AKTUÁLNÍHO ABS účtu (jméno + server):
     *  - neodeslaná lokální pozice vyhrává, pokud se serverová od posledního sladění nezměnila
     *    (porovnání hodnot, ne hodin — dětský telefon bez sítě může mít posunutý čas); změnil-li ji
     *    mezitím někdo jiný, rozhodne novější čas změny;
     *  - jinak se novější serverová pozice převezme (offline pak navazuje tam, kde se poslouchalo online).
     * Bez sítě selže čtení ze serveru → nic se nemění. Volá přehrávač před startem stažené knihy,
     * aktivita při návratu do popředí a [updateLocalProgress] občas během hraní. Vrací počet odeslaných.
     */
    suspend fun pushOfflineProgress(): Int = pushMutex.withLock {
        activateCurrentAccount()
        val account = absPrefs.accountKey() ?: return@withLock 0
        val mine = index.values.filter { it.ownedByCurrentAccount() && it.localUpdatedAt > 0L }
        if (mine.isEmpty()) return@withLock 0
        val server = runCatching { repo.bookProgressByItem() }
            .onFailure {
                if (it is CancellationException) throw it
                Timber.d("[ABS] offline progres: server nedostupný (${it.javaClass.simpleName})")
            }
            .getOrNull() ?: return@withLock 0
        var pushed = 0
        var changed = false
        for (dl in mine) {
            // Prohlídka 19. 12. (P0): během čekání na síť se mohl přepnout profil (zápis by šel cizímu účtu)
            // nebo změnit/smazat pozice (starý snímek by ji vrátil) → jen nezměněný záznam stále téhož účtu.
            if (absPrefs.accountKey() != account) {
                Timber.i("[ABS] offline progres: účet se během synchronizace změnil → přerušuji")
                break
            }
            val now = index[dl.itemId]
            if (now == null || now.localUpdatedAt != dl.localUpdatedAt || now.slotOwner != account) continue
            val sp = server[dl.itemId]
            val serverAt = sp?.lastUpdate ?: 0L
            val pending = dl.localUpdatedAt > (dl.localSyncedAt ?: 0L)
            val serverPos = sp?.currentTime ?: 0.0
            val serverFinished = sp?.isFinished == true
            // Server od posledního sladění nikdo jiný nezměnil (stejné hodnoty jako naposled odeslané/převzaté).
            val serverUntouched = sp == null || (
                dl.syncedPositionSec != null &&
                    kotlin.math.abs(serverPos - dl.syncedPositionSec) <= SAME_POSITION_TOLERANCE_SEC &&
                    serverFinished == dl.syncedFinished
                )
            val sameAsServer = sp != null && serverFinished == dl.localIsFinished &&
                kotlin.math.abs(serverPos - dl.localPositionSec) <= SAME_POSITION_TOLERANCE_SEC
            when {
                pending && sameAsServer -> {
                    // Nic k odeslání (typicky poslech online se serverovou session) → jen označit sladěné.
                    if (markSynced(dl, serverPos, serverFinished)) changed = true
                }
                pending && (serverUntouched || dl.localUpdatedAt > serverAt) -> {
                    val ok = runCatching {
                        repo.pushBookProgress(
                            itemId = dl.itemId,
                            currentTimeSec = dl.localPositionSec,
                            durationSec = dl.durationSec,
                            isFinished = dl.localIsFinished,
                            serverFinished = serverFinished,
                        )
                    }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
                    if (ok) {
                        pushed++
                        if (markSynced(dl, dl.localPositionSec, dl.localIsFinished)) changed = true
                        Timber.i("[ABS] offline progres odeslán: ${dl.itemId} ${dl.localPositionSec.toInt()} s finished=${dl.localIsFinished}")
                    }
                }
                sp != null && !sameAsServer -> {
                    // Server se změnil (poslech online / jiné zařízení) a lokálně nic novějšího → převzít.
                    if (pending) Timber.i("[ABS] offline progres: ${dl.itemId} na serveru změněn jinde a novější → přebírám serverový")
                    index.computeIfPresent(dl.itemId) { _, cur ->
                        if (cur.localUpdatedAt == dl.localUpdatedAt && cur.slotOwner == dl.slotOwner) {
                            changed = true
                            cur.copy(
                                localPositionSec = serverPos,
                                localIsFinished = serverFinished,
                                localUpdatedAt = dl.localUpdatedAt + 1,
                                localSyncedAt = dl.localUpdatedAt + 1,
                                syncedPositionSec = serverPos,
                                syncedFinished = serverFinished,
                            )
                        } else cur
                    }
                }
            }
        }
        if (changed) onChanged()
        pushed
    }

    /** Označí záznam jako sladěný se serverem — jen když se mezitím nezapsala novější lokální pozice. */
    private fun markSynced(dl: AudiobookDownload, pos: Double, finished: Boolean): Boolean {
        var done = false
        index.computeIfPresent(dl.itemId) { _, cur ->
            if (cur.localUpdatedAt == dl.localUpdatedAt && cur.slotOwner == dl.slotOwner) {
                done = true
                cur.copy(localSyncedAt = dl.localUpdatedAt, syncedPositionSec = pos, syncedFinished = finished)
            } else cur
        }
        return done
    }

    /** „Ukončit poslech"/reset u stažené knihy — smaže lokální pozici přihlášeného účtu (mirror server DELETE). */
    fun clearLocalProgress(itemId: String) {
        activateCurrentAccount()
        var cleared = false
        index.computeIfPresent(itemId) { _, dl ->
            if (dl.localPositionSec == 0.0 && !dl.localIsFinished) return@computeIfPresent dl
            cleared = true
            dl.copy(
                localPositionSec = 0.0, localUpdatedAt = 0L, localIsFinished = false, localUser = null, localServer = null,
                localSyncedAt = null, syncedPositionSec = null, syncedFinished = null,
            )
        }
        if (cleared) onChanged()
    }

    private companion object {
        const val NO_ACCOUNT = "-" // klíč účtu vždy obsahuje „|“, nekoliduje
        const val PUSH_DURING_PLAY_INTERVAL_MS = 2 * 60_000L
        const val SAME_POSITION_TOLERANCE_SEC = 3.0
    }
}
