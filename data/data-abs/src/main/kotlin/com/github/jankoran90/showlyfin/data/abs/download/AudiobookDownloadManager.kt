package com.github.jankoran90.showlyfin.data.abs.download

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.edit
import com.github.jankoran90.showlyfin.data.abs.AbsPreferences
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlayback
import com.github.jankoran90.showlyfin.data.abs.model.AbsTrack
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.AudiobookDownload
import com.github.jankoran90.showlyfin.data.abs.model.BatchDownloadProgress
import com.github.jankoran90.showlyfin.data.abs.model.DownloadState
import com.github.jankoran90.showlyfin.data.abs.model.DownloadStatus
import com.github.jankoran90.showlyfin.data.abs.model.LocalAudiobookTrack
import com.github.jankoran90.showlyfin.data.abs.model.displayCover
import com.github.jankoran90.showlyfin.data.abs.model.forAccount
import com.github.jankoran90.showlyfin.data.abs.model.slotOwner
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Offline stažení CELÉ audioknihy (Plan CADENCE Fáze D). Audiokniha má v ABS víc audio souborů
 * (stop) — stáhne je všechny do `filesDir/audiobooks/<itemId>/`, drží per-kniha stav ([states]),
 * perzistuje index (Gson) a po restartu ho obnoví (ověří existenci všech souborů). Při přehrávání
 * stažené knihy přehrávač použije lokální soubory → funguje offline vč. skoku na kapitolu
 * (viz [offlineAudiobookPlayback]).
 *
 * URL stop bereme z ABS play session ([AbsRepository.startPlayback]) — plné URL s tokenem, stejný
 * zdroj, jaký jinak streamuje přehrávač. Sourozenec [EpisodeDownloadManager] (per-epizoda).
 */
@Singleton
class AudiobookDownloadManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repo: AbsRepository,
    private val absPrefs: AbsPreferences,
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
    private val gson: Gson,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val gate by lazy { Semaphore(absPrefs.maxConcurrentDownloads.coerceIn(1, 5)) }

    private val client by lazy {
        OkHttpClient.Builder()
            .readTimeout(Duration.ofMinutes(10))
            .writeTimeout(Duration.ofMinutes(10))
            .build()
    }

    private val dir: File by lazy { File(context.filesDir, "audiobooks").apply { mkdirs() } }

    /** Index stažených audioknih (itemId → záznam). */
    private val index: MutableMap<String, AudiobookDownload> = ConcurrentHashMap(loadIndex())

    /** Probíhající stahování (itemId → Job) pro zrušení. */
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _states = MutableStateFlow<Map<String, DownloadState>>(
        index.mapValues { DownloadState(DownloadStatus.DOWNLOADED) },
    )
    /** Per-kniha stav stažení (UI řádek v detailu). */
    val states = _states.asStateFlow()

    private val _downloads = MutableStateFlow(sortedDownloads())
    /** Seznam všech stažených audioknih (offline police v Poslechu, Plan CASTAWAY CA-2). */
    val downloads = _downloads.asStateFlow()

    /** Přepnutí ABS účtu (profilu) → aktivní slot pozice každé stažené knihy patří novému účtu. Silná reference (SharedPreferences drží slabě). */
    private val accountListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (absPrefs.isAccountPrefKey(key)) scope.launch { activateCurrentAccount() }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(accountListener)
        scope.launch { activateCurrentAccount() }
    }

    /**
     * Prohlídka 19. 12. (P0): pozice stažené knihy je per účet — slot přihlášeného účtu dopředu, ostatní odložit
     * (viz [forAccount]). Volá se při přepnutí účtu a před každým čtením/zápisem pozice. Bez změny nic nezapíše.
     */
    private fun activateCurrentAccount() {
        val user = absPrefs.username
        val server = absPrefs.baseUrl
        var changed = false
        for (id in index.keys) {
            index.computeIfPresent(id) { _, dl -> dl.forAccount(user, server).also { if (it !== dl) changed = true } }
        }
        if (changed) {
            persistIndex()
            refreshDownloads()
        }
    }

    private val _batchProgress = MutableStateFlow<BatchDownloadProgress?>(null)
    /** User (2026-08-15) „Stáhnout vše" — souhrnný postup dávky (null = žádná dávka neběží). */
    val batchProgress = _batchProgress.asStateFlow()

    /**
     * „Stáhnout vše" — spustí [download] pro všechny zatím nestažené knihy a sleduje souhrnný
     * postup přes [states] (per-knihu joby v [scope] běží nezávisle, tohle jen počítá dokončené).
     */
    fun downloadAll(books: List<Audiobook>) {
        val targets = books.filter { !isDownloaded(it.id) }
        if (targets.isEmpty()) return
        val pending = targets.map { it.id }.toMutableSet()
        _batchProgress.value = BatchDownloadProgress(0, targets.size)
        // Nejdřív zařadit (stav DOWNLOADING hned) — sběr pak smí brát NONE/chybějící stav jako konec.
        targets.forEach { download(it.id, it.title, it.author, it.coverUrl, it.libraryId, it.seriesName) }
        scope.launch {
            // takeWhile ukončí sběr sám, jakmile poslední kniha dojde (bez ruční Job.cancel() —
            // ta uvnitř collect lambdy narazí na přetíženou členskou fun cancel(itemId), ne na Job).
            // Prohlídka 19. 12. (P1): zrušená/smazaná kniha (NONE) nebo „Smazat vše“ (stav zmizí) dávku taky
            // uzavře — dřív zůstala viset „X/Y“ i s notifikací na popředí do zabití appky.
            states.takeWhile { current ->
                val justDone = pending.filter { id ->
                    current[id]?.status.let { it == null || it == DownloadStatus.NONE || it in TERMINAL_STATUSES }
                }
                if (justDone.isNotEmpty()) {
                    pending.removeAll(justDone.toSet())
                    _batchProgress.value =
                        if (pending.isEmpty()) null else BatchDownloadProgress(targets.size - pending.size, targets.size)
                }
                pending.isNotEmpty()
            }.collect {}
        }
    }

    fun stateFor(itemId: String): DownloadState = _states.value[itemId] ?: DownloadState()

    fun isDownloaded(itemId: String): Boolean = offlineAudiobookPlayback(itemId) != null

    /** Lokální záznam stažené knihy (pro offline detail), nebo null. */
    fun downloadRecord(itemId: String): AudiobookDownload? = index[itemId]

    /** Spustí stažení celé audioknihy (idempotentně — už stažená/stahující se přeskočí). */
    fun download(
        itemId: String,
        title: String,
        author: String?,
        coverUrl: String?,
        libraryId: String? = null,
        seriesName: String? = null,
    ) {
        if (isDownloaded(itemId)) return
        if (jobs[itemId]?.isActive == true) return
        setState(itemId, DownloadState(DownloadStatus.DOWNLOADING, 0f))
        jobs[itemId] = scope.launch {
            val me = coroutineContext[Job]
            runCatching { doDownload(itemId, title, author, coverUrl, libraryId, seriesName) }
                .onSuccess { dl ->
                    // Smazáno/zrušeno těsně před koncem → nevzkřísit záznam ke smazané složce (prohlídka 19. 12.).
                    if (jobs[itemId] !== me) return@onSuccess
                    index[itemId] = dl
                    persistIndex()
                    setState(itemId, DownloadState(DownloadStatus.DOWNLOADED))
                    refreshDownloads()
                }
                .onFailure { e ->
                    // Zrušeno (Zrušit / Smazat) → stav už nastavil ten, kdo rušil; nepřepsat ho na „Selhalo“
                    // a nesmazat složku, do které mezitím stahuje znovu zařazená úloha téhož titulu.
                    if (e is CancellationException || !isActive) {
                        // cancel() úlohu z [jobs] už odebral → uklidit, pokud tam není NOVÁ úloha.
                        if (jobs[itemId].let { it == null || it === me }) itemDir(itemId).deleteRecursively()
                        return@onFailure
                    }
                    itemDir(itemId).deleteRecursively()
                    Timber.w(e, "[ABS] stažení audioknihy '%s' selhalo", title)
                    setState(itemId, DownloadState(DownloadStatus.FAILED))
                }
            if (jobs[itemId] === me) jobs.remove(itemId)
        }
    }

    private suspend fun doDownload(
        itemId: String,
        title: String,
        author: String?,
        coverUrl: String?,
        libraryId: String?,
        seriesName: String?,
    ): AudiobookDownload = withContext(Dispatchers.IO) {
        if (absPrefs.downloadWifiOnly && !isOnWifi()) {
            error("Stahování je povolené jen přes Wi-Fi (viz Nastavení → Poslech).")
        }
        gate.withPermit { downloadLocked(itemId, title, author, coverUrl, libraryId, seriesName) }
    }

    private suspend fun downloadLocked(
        itemId: String,
        title: String,
        author: String?,
        coverUrl: String?,
        libraryId: String?,
        seriesName: String?,
    ): AudiobookDownload = withContext(Dispatchers.IO) {
        val pb = repo.startPlayback(itemId, forDownload = true)
        // FIX (2026-08-15, incident „audioknihy nedrží pozici při stahování více kusů") — startPlayback
        // otevře na serveru ABS ostrou play session (jen kvůli URL stop na stažení), ale nikdy se
        // nezavírala → při dalším SKUTEČNÉM přehrání ABS log „Closing open session" tuhle zapomenutou
        // session zavíral MÍSTO uložené pozice z předchozího poslechu, takže appka „zapomněla", kde
        // uživatel skončil. Zavři ji hned zpátky se STEJNOU pozicí, jakou server vrátil (no-op posun),
        // ať nezůstává viset a nic nepřepíše.
        runCatching { repo.closeSession(pb.sessionId, pb.startPositionSec, 0.0, pb.durationSec) }
            .onFailure { Timber.w(it, "[ABS] uzavření download session selhalo") }
        require(pb.tracks.isNotEmpty()) { "Audiokniha nemá audio stopu." }
        val target = itemDir(itemId).apply { mkdirs() }
        // Progres vážíme délkou stop, aby ukazatel rostl plynule přes celou knihu.
        val totalDur = pb.tracks.sumOf { it.durationSec }.coerceAtLeast(1.0)
        var doneDur = 0.0
        val local = pb.tracks.map { t ->
            val out = File(target, "track_${t.index}.audio")
            val tmp = File(target, "track_${t.index}.part")
            downloadFile(t.url, tmp, out) { frac ->
                val overall = ((doneDur + frac * t.durationSec) / totalDur).coerceIn(0.0, 1.0)
                setState(itemId, DownloadState(DownloadStatus.DOWNLOADING, overall.toFloat()))
            }
            doneDur += t.durationSec
            LocalAudiobookTrack(t.index, out.absolutePath, t.startOffsetSec, t.durationSec)
        }
        // Plan CASTAWAY CA-4 — obal stáhnout lokálně, ať je vidět i offline (best-effort).
        val localCover = coverUrl?.let {
            runCatching { downloadCover(it, File(target, "cover.img")) }.getOrNull()
        }
        AudiobookDownload(
            itemId = itemId,
            title = title,
            author = author,
            coverUrl = coverUrl,
            durationSec = pb.durationSec,
            chapters = pb.chapters,
            tracks = local,
            sizeBytes = local.sumOf { File(it.filePath).length() },
            localCoverPath = localCover,
            libraryId = libraryId,
            seriesName = seriesName,
        )
    }

    /** Stáhne obal do [out], vrátí absolutní cestu (Plan CASTAWAY CA-4). */
    private fun downloadCover(url: String, out: File): String {
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body ?: error("Prázdná odpověď serveru.")
            out.outputStream().use { os -> body.byteStream().use { it.copyTo(os) } }
        }
        return out.absolutePath
    }

    /** Stáhne jeden soubor do [tmp], po dokončení přejmenuje na [out]. [onProgress] = 0..1 pro stopu. */
    private suspend fun downloadFile(url: String, tmp: File, out: File, onProgress: (Float) -> Unit) {
        val ctx = currentCoroutineContext()
        // Prohlídka Slova 19. 12.: zrušení (Zrušit / Smazat) přeruší i blokující čtení, ne až konec souboru.
        client.executeCancellable(Request.Builder().url(url).build()) { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body ?: error("Prázdná odpověď serveru.")
            val total = body.contentLength()
            tmp.outputStream().use { os ->
                body.byteStream().use { ins ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var read = ins.read(buf)
                    while (read != -1) {
                        ctx.ensureActive()
                        os.write(buf, 0, read)
                        done += read
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        read = ins.read(buf)
                    }
                }
            }
        }
        ctx.ensureActive()
        if (!tmp.renameTo(out)) {
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
        }
    }

    fun cancel(itemId: String) {
        jobs.remove(itemId)?.cancel()
        itemDir(itemId).deleteRecursively()
        setState(itemId, DownloadState(DownloadStatus.NONE))
    }

    fun delete(itemId: String) {
        jobs.remove(itemId)?.cancel()
        index.remove(itemId)
        itemDir(itemId).deleteRecursively()
        persistIndex()
        setState(itemId, DownloadState(DownloadStatus.NONE))
        refreshDownloads()
    }

    /**
     * User (2026-08-16 17:38/17:56, „offline nezaznamenává změny") — periodický + na-dohrání zápis
     * pozice OFFLINE přehrávané stažené knihy (viz `AudiobookPlayerConnection.pushState`/
     * `onPlaybackEnded`). No-op, pokud kniha není (už) stažená — nepřidává nový záznam.
     */
    fun updateLocalProgress(itemId: String, positionSec: Double, isFinished: Boolean) {
        val user = absPrefs.username
        val server = absPrefs.baseUrl
        // Slot jiného účtu se odloží, nepřepíše (prohlídka 19. 12., P0).
        index.computeIfPresent(itemId) { _, dl ->
            dl.forAccount(user, server).copy(
                localPositionSec = positionSec,
                localUpdatedAt = System.currentTimeMillis(),
                localIsFinished = isFinished,
                localUser = user.takeIf { it.isNotBlank() },
                localServer = server.takeIf { it.isNotBlank() },
            )
        } ?: return
        persistIndex()
        refreshDownloads()
        // Síť se mohla vrátit uprostřed offline poslechu (lokální session nemá serverový sync) →
        // občas zkusit odeslat i během hraní, ne jen při návratu do popředí / startu knihy.
        val now = System.currentTimeMillis()
        if (now - lastPushAttemptAt >= PUSH_DURING_PLAY_INTERVAL_MS) {
            lastPushAttemptAt = now
            scope.launch { runCatching { pushOfflineProgress() } }
        }
    }

    @Volatile private var lastPushAttemptAt = 0L

    /** Záznam patří aktuálnímu ABS účtu (jméno + server) — jen takový se odesílá / přebírá. */
    private fun AudiobookDownload.ownedByCurrentAccount(): Boolean {
        val user = absPrefs.username.takeIf { it.isNotBlank() } ?: return false
        return localUser == user && localServer == absPrefs.baseUrl
    }

    /** Lokální (offline) pozice knihy, která ještě není na serveru — přehrávač pak nevěří pozici ze serveru. */
    fun hasUnsyncedLocalProgress(itemId: String): Boolean {
        activateCurrentAccount()
        val dl = index[itemId] ?: return false
        return dl.ownedByCurrentAccount() && dl.localUpdatedAt > (dl.localSyncedAt ?: 0L)
    }

    private val pushMutex = Mutex()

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
        if (changed) {
            persistIndex()
            refreshDownloads()
        }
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

    /** „Ukončit poslech"/reset u stažené knihy — smaže i lokálně uloženou pozici (mirror server DELETE). */
    fun clearLocalProgress(itemId: String) {
        activateCurrentAccount()
        val dl = index[itemId] ?: return
        if (dl.localPositionSec == 0.0 && !dl.localIsFinished) return
        index[itemId] = dl.copy(
            localPositionSec = 0.0, localUpdatedAt = 0L, localIsFinished = false, localUser = null, localServer = null,
            localSyncedAt = null, syncedPositionSec = null, syncedFinished = null,
        )
        persistIndex()
        refreshDownloads()
    }

    /**
     * Dopočte `libraryId`/`seriesName` do JIŽ staženého záznamu ze síťově načtené knihy
     * ([HomeViewModel.doRefresh]/`ListenViewModel.refresh`) — `download()` sama tahle pole zná jen
     * v okamžiku stažení; starší záznamy (před 1.0.48) je mají `null`, nově stažené z detailu
     * (`AudiobookDetailViewModel`) můžou mít `libraryId=""` (ABS detail response ho nevrací). Levné
     * no-op, když se nic nezměnilo — nezápíše zbytečně na disk při každém refreshi.
     */
    fun backfillMetadata(book: Audiobook) {
        val dl = index[book.id] ?: return
        val needsLibrary = book.libraryId.isNotBlank() && dl.libraryId != book.libraryId
        val needsSeries = !book.seriesName.isNullOrBlank() && dl.seriesName != book.seriesName
        if (!needsLibrary && !needsSeries) return
        index[book.id] = dl.copy(
            libraryId = if (needsLibrary) book.libraryId else dl.libraryId,
            seriesName = if (needsSeries) book.seriesName else dl.seriesName,
        )
        persistIndex()
        refreshDownloads()
    }

    fun deleteAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        index.clear()
        dir.listFiles()?.forEach { it.deleteRecursively() }
        persistIndex()
        _states.value = emptyMap()
        refreshDownloads()
    }

    /**
     * Čistě lokální play session pro offline přehrání audioknihy. Vrátí null, pokud kniha není
     * stažená nebo některý soubor chybí. `sessionId == ""` → service nesynchronizuje pozici (offline).
     */
    fun offlineAudiobookPlayback(itemId: String): AbsPlayback? {
        activateCurrentAccount()
        val dl = index[itemId] ?: return null
        val tracks = dl.tracks.map { lt ->
            val f = File(lt.filePath).takeIf(File::exists) ?: return null
            AbsTrack(
                index = lt.index,
                url = Uri.fromFile(f).toString(),
                startOffsetSec = lt.startOffsetSec,
                durationSec = lt.durationSec,
            )
        }
        if (tracks.isEmpty()) return null
        return AbsPlayback(
            sessionId = "",
            title = dl.title,
            author = dl.author,
            coverUrl = dl.displayCover(),
            tracks = tracks,
            // User (2026-08-16 17:38, „spustil jsem 17. kapitolu, appka to nezaznamenala") — dřív
            // natvrdo 0.0 → KAŽDÉ znovuotevření trvale offline knihy skočilo na začátek, i po
            // rozposlouchání. Teď navazuje na [updateLocalProgress] (dohráno → 0, viz [clearLocalProgress]).
            startPositionSec = if (dl.localIsFinished) 0.0 else dl.localPositionSec,
            durationSec = dl.durationSec,
            chapters = dl.chapters,
        )
    }

    private fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun setState(id: String, s: DownloadState) {
        _states.update { it + (id to s) }
    }

    private fun refreshDownloads() {
        _downloads.value = sortedDownloads()
    }

    private fun sortedDownloads(): List<AudiobookDownload> =
        index.values.sortedWith(compareBy({ it.author ?: "" }, { it.title }))

    private fun itemDir(itemId: String) = File(dir, itemId.replace(Regex("[^A-Za-z0-9_-]"), "_"))

    private fun loadIndex(): Map<String, AudiobookDownload> {
        val json = prefs.getString(KEY_INDEX, null) ?: return emptyMap()
        return runCatching {
            val type = object : TypeToken<Map<String, AudiobookDownload>>() {}.type
            gson.fromJson<Map<String, AudiobookDownload>>(json, type)
                .filterValues { dl -> dl.tracks.isNotEmpty() && dl.tracks.all { File(it.filePath).exists() } }
        }.getOrElse { emptyMap() }
    }

    /** Serializováno: souběžné zápisy by jinak mohly uložit starší snímek jako poslední (prohlídka 19. 12.). */
    @Synchronized
    private fun persistIndex() {
        prefs.edit { putString(KEY_INDEX, gson.toJson(index)) }
    }

    companion object {
        private const val KEY_INDEX = "abs_audiobook_downloads"
        private const val PUSH_DURING_PLAY_INTERVAL_MS = 2 * 60_000L
        private const val SAME_POSITION_TOLERANCE_SEC = 3.0
        private val TERMINAL_STATUSES = setOf(DownloadStatus.DOWNLOADED, DownloadStatus.FAILED)
    }
}
