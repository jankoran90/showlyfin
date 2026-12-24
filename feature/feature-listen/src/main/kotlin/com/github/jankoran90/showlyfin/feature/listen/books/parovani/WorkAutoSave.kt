package com.github.jankoran90.showlyfin.feature.listen.books.parovani

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.uploader.ZdrojDil
import com.github.jankoran90.showlyfin.data.uploader.ZdrojKnihovnaRepository
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * N85 (user 18. 12. 14:14 „ať to funguje vždy, nejen z fóra“): audiokniha z YouTube (`ytkniha:`) nebo dílo Rozhlasu
 * (`cro:`) se po [WorkAutoSavePrefs.minutes] minutách poslechu sama přidá do knihovny Audiobookshelf — server díly
 * stáhne a uloží (`/api/zdroj/knihovna`), appka pak do knihovní knihy přenese pozici a dál ji při pauze zrcadlí.
 * Stejná pravidla jako [ForumAutoSave]: jen dospělý profil, knihovna a majitel = profil, který poslouchal,
 * nejvýš [MAX_ATTEMPTS] přijatých pokusů na dílo. Dílo = zdroj položky fronty ([QueuedEpisode.itemId]).
 */
@Singleton
class WorkAutoSave @Inject constructor(
    @ApplicationContext private val context: Context,
    private val server: ZdrojKnihovnaRepository,
    private val abs: AbsRepository,
    private val profiles: ProfileRepository,
    private val ownLibrary: com.github.jankoran90.showlyfin.feature.listen.OwnAudiobookLibrary,
    private val resume: DirectResumeStore,
    private val downloads: com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var lastTickAt = 0L
    private var wasPlaying = false
    @Volatile private var pendingRef: String? = null
    /** N98 (revize 2.0.35 P1): profil, kterému patří [pendingMs] — po přepnutí profilu se mezisoučet uzavře pod ním. */
    private var pendingUuid: String? = null
    private var pendingMs = 0L
    private val running = mutableSetOf<String>()
    private val mirrorJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /** Revize N85 (P1): stav i odposlouchané minuty patří profilu (dva dospělí v jednom telefonu se nepletou). */
    private fun k(prefix: String, ref: String, uuid: String? = profiles.activeProfile.value?.profileUuid) = prefix + (uuid ?: "") + "|" + ref

    /** Volá přehrávač každý tik s právě hranou položkou fronty (null = nic nehraje nebo ABS kniha). */
    fun tick(episode: QueuedEpisode?, playing: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val delta = if (lastTickAt == 0L) 0L else (now - lastTickAt).coerceIn(0L, MAX_GAP_MS)
        lastTickAt = now
        val uuid = profiles.activeProfile.value?.profileUuid
        if (uuid != pendingUuid) { flush(); pendingUuid = uuid }
        val ref = workOf(episode)
        if (ref != pendingRef) { flush(); pendingRef?.let { mirror(it, now = true) } }
        val paused = ref != null && ref == pendingRef && wasPlaying && !playing
        pendingRef = ref
        if (ref != null && playing && wasPlaying) pendingMs += delta
        wasPlaying = playing && ref != null
        if (ref != null && (pendingMs >= FLUSH_MS || paused)) { flush(); mirror(ref) }
    }

    private fun flush() {
        val ref = pendingRef ?: return
        if (pendingMs <= 0L) return
        val owner = pendingUuid
        val total = prefs.getLong(k(LISTENED, ref, owner), 0L) + pendingMs
        pendingMs = 0L
        prefs.edit().putLong(k(LISTENED, ref, owner), total).apply()
        // Poslech předchozího profilu (přepnuto mezi tiky) nesmí spustit uložení do knihovny aktivního profilu.
        if (owner != profiles.activeProfile.value?.profileUuid) return
        val minutes = WorkAutoSavePrefs.minutes(context)
        if (minutes <= 0 || total < minutes * 60_000L) return
        if (prefs.getString(k(STATE, ref), null) == SAVED || ref in running) return
        if (prefs.getInt(k(ATTEMPTS, ref), 0) >= MAX_ATTEMPTS) return
        if (profiles.activeProfile.value?.isAdmin == false) return
        val profileUuid = profiles.activeProfile.value?.profileUuid   // profil, který poslouchal
        running += ref
        scope.launch {
            try {
                save(ref, profileUuid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[N85] %s", ref)
            } finally {
                withContext(Dispatchers.Main) { running -= ref }
            }
        }
    }

    private suspend fun save(ref: String, profileUuid: String?) {
        if (profileUuid.isNullOrBlank() || profiles.activeProfile.value?.profileUuid != profileUuid) {
            Timber.w("[N85] %s: profil se změnil nebo chybí, neukládám", ref); return
        }
        val target = ownLibrary.resolve()?.takeIf { it.owner == profileUuid }
            ?: run { Timber.w("[N85] %s: knihovna profilu neznámá, neukládám", ref); return }
        val lib = target.library
        // Proces mohl zemřít během minulého ukládání → nejdřív se zeptat serveru (hotovo = jen dokončit, běží = čekat).
        var st = server.status(ref, lib.id) ?: run { Timber.w("[N85] %s: bez signálu", ref); return }
        if (st.state == null || st.state == "chyba") {
            // Revize (P2): pokus se počítá i když server odmítne (4xx) — jinak by se zkoušel po každých 30 s navždy.
            prefs.edit().putInt(k(ATTEMPTS, ref, profileUuid), prefs.getInt(k(ATTEMPTS, ref, profileUuid), 0) + 1).apply()
            st = server.add(ref, lib.id, profileUuid) ?: run { Timber.w("[N85] %s: server odmítl nebo není signál", ref); return }
            toast("Přidávám do knihovny ${lib.name}, stahuju díly…")
        }
        var rounds = 0
        while (st.state != "hotovo") {
            if (st.state == "chyba") { toast("Do knihovny se nepřidalo: ${st.error ?: "neznámá chyba"}"); return }
            if (st.state == null) { Timber.w("[N85] %s: server úlohu nezná (restart?)", ref); return }
            if (++rounds > POLL_ROUNDS) { Timber.w("[N85] %s: ukládání nedoběhlo do 3 h", ref); return }
            delay(POLL_MS)
            st = server.status(ref, lib.id) ?: st
        }
        prefs.edit().putString(k(STATE, ref, profileUuid), SAVED).putString(k(LIB, ref, profileUuid), lib.id).apply()
        rememberParts(ref, st.parts, profileUuid)
        val itemId = st.itemId?.also { prefs.edit().putString(k(ITEM, ref, profileUuid), it).apply() }
        if (itemId != null && profiles.activeProfile.value?.profileUuid == profileUuid) {
            takeOverPosition(itemId, st.parts, tries = PROGRESS_TRIES, checkNewer = true)   // revize P2: i úloha z dřívějška
        }
        val download = itemId != null && ForumAutoSavePrefs.downloadAfter(context)
        if (download) downloads.download(itemId!!, st.title ?: "Audiokniha", author = null, coverUrl = null, libraryId = lib.id)
        toast(if (download) "Dílo je v knihovně ${lib.name}, stahuju" else "Dílo je v knihovně ${lib.name}")
    }

    /** Uložené dílo: pozice z proudu (YouTube / Rozhlas) se při pauze a odchodu zrcadlí do knihovní knihy. */
    private fun mirror(ref: String, now: Boolean = false) {
        val profileUuid = profiles.activeProfile.value?.profileUuid
        if (prefs.getString(k(STATE, ref, profileUuid), null) != SAVED) return
        if (profiles.activeProfile.value?.isAdmin == false) return
        mirrorJobs[ref]?.let { if (!now && it.isActive) return else it.cancel() }
        mirrorJobs[ref] = scope.launch {
            try {
                if (!now) {
                    delay(MIRROR_DELAY_MS)   // přehrávač ukládá pozici až po tiku → počkat na čerstvou značku
                    if (pendingRef != ref) return@launch
                }
                var itemId = prefs.getString(k(ITEM, ref, profileUuid), null)
                var parts = parts(ref, profileUuid)
                if (itemId == null || parts.isEmpty()) {
                    // Server knihu dohledal až po skenu ABS → dotaz jednou za čas (bez signálu tiše příště).
                    val lib = prefs.getString(k(LIB, ref, profileUuid), null) ?: return@launch
                    val st = server.status(ref, lib)?.takeIf { it.state == "hotovo" } ?: return@launch
                    itemId = st.itemId?.also { prefs.edit().putString(k(ITEM, ref, profileUuid), it).apply() } ?: return@launch
                    parts = st.parts.also { rememberParts(ref, it, profileUuid) }
                }
                if (profiles.activeProfile.value?.profileUuid != profileUuid) return@launch
                takeOverPosition(itemId, parts, tries = 1, checkNewer = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[N85] zrcadlení %s", ref)
            }
        }
    }

    private fun rememberParts(ref: String, parts: List<ZdrojDil>, uuid: String?) {
        if (parts.isNotEmpty() && parts.all { it.durationSec > 0.0 }) {
            prefs.edit().putString(k(PARTS, ref, uuid), parts.joinToString("\n") { "${it.key}\t${it.durationSec}" }).apply()
        }
    }

    private fun parts(ref: String, uuid: String?): List<ZdrojDil> =
        prefs.getString(k(PARTS, ref, uuid), null)?.lines()?.mapNotNull { l ->
            val (k, d) = l.split('\t').takeIf { it.size == 2 } ?: return@mapNotNull null
            d.toDoubleOrNull()?.let { ZdrojDil(k, it) }
        }.orEmpty()

    /** Pozice v knihovní knize = délky předchozích dílů + pozice v naposledy hraném dílu (díly v pořadí souborů). */
    private suspend fun takeOverPosition(itemId: String, parts: List<ZdrojDil>, tries: Int, checkNewer: Boolean): Boolean {
        if (parts.isEmpty() || parts.any { it.durationSec <= 0.0 }) return false
        val marks = resume.marks.value
        val last = parts.indices.mapNotNull { i -> marks[parts[i].key]?.let { i to it } }
            .maxByOrNull { it.second.updatedAt } ?: return false
        if (checkNewer) {   // knihovní kniha poslouchaná později se nepřepisuje
            // Revize (P1): průběh z ABS nejde načíst → radši nic nezapsat, než přepsat novější pozici.
            val progress = runCatching { abs.bookProgressByItem() }.getOrNull() ?: return false
            val lib = progress[itemId]?.lastUpdate
            if (lib != null && lib > last.second.updatedAt) return true
        }
        val pos = parts.take(last.first).sumOf { it.durationSec } +
            (last.second.posMs / 1000.0).coerceAtMost(parts[last.first].durationSec)
        val total = parts.sumOf { it.durationSec }
        repeat(tries) {
            val ok = runCatching { abs.pushBookProgress(itemId, pos, total, isFinished = false, serverFinished = false) }.getOrDefault(false)
            if (ok) return true
            delay(PROGRESS_RETRY_MS)   // ABS knihu po uložení teprve načítá
        }
        return false
    }

    private suspend fun toast(text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val PREFS = "work_autosave"
        private const val LISTENED = "ms:"
        private const val STATE = "st:"
        private const val ATTEMPTS = "n:"
        private const val SAVED = "ulozeno"
        private const val ITEM = "item:"
        private const val LIB = "lib:"
        private const val PARTS = "parts:"
        private const val MIRROR_DELAY_MS = 2_000L
        private const val MAX_ATTEMPTS = 3
        private const val MAX_GAP_MS = 5_000L
        private const val FLUSH_MS = 30_000L
        private const val POLL_MS = 10_000L
        private const val POLL_ROUNDS = 1080         // 3 h (dlouhá kniha z YouTube se stahuje po dílech)
        private const val PROGRESS_TRIES = 6
        private const val PROGRESS_RETRY_MS = 10_000L

        /** Dílo položky fronty: zdroj `ytkniha:…` / `cro:…` u přímého proudu; jiné položky null. */
        internal fun workOf(episode: QueuedEpisode?): String? =
            episode?.takeIf { it.direct != null }?.itemId?.takeIf { it.startsWith("ytkniha:") || it.startsWith("cro:") }
    }
}

/**
 * Nastavení › Knihovna: „Audioknihu z YouTube a dílo Rozhlasu přidat do knihovny po“ 5 / 10 / 30 min / nikdy.
 * Bez vlastní volby platí stejná jako u fóra (user: „ať to funguje vždy, nejen z fóra“).
 */
object WorkAutoSavePrefs {
    private const val PREFS = "work_autosave_prefs"
    val OPTIONS = ForumAutoSavePrefs.OPTIONS
    fun minutes(ctx: Context): Int = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getInt("minutes", -1).takeIf { it >= 0 } ?: ForumAutoSavePrefs.minutes(ctx)
    fun setMinutes(ctx: Context, v: Int) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("minutes", v).apply()
}
