package com.github.jankoran90.showlyfin.feature.listen.books.parovani

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.warforum.WarforumRepository
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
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
 * FOLIANT F5 ZD3 — nahrávka z fóra se po [ForumAutoSavePrefs.minutes] minutách poslechu sama uloží do knihovny
 * Audiobookshelf (server ji stáhne z Webshare a uloží) a do knihovní knihy se přenese pozice, kde user skončil.
 * Do telefonu se nic nestahuje. Dětský profil nic neukládá. Každá nahrávka se pokusí nejvýš [MAX_ATTEMPTS]×.
 *
 * Klíč epizody z fóra je `rss:wf:<téma>.<příspěvek>.<n>#<stopa>` → nahrávka = část před `#`.
 */
@Singleton
class ForumAutoSave @Inject constructor(
    @ApplicationContext private val context: Context,
    private val forum: WarforumRepository,
    private val abs: AbsRepository,
    private val profiles: ProfileRepository,
    private val sources: PodcastSourcesRepository,
    private val resume: DirectResumeStore,
    private val downloads: com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var lastTickAt = 0L
    private var wasPlaying = false
    @Volatile private var pendingId: String? = null
    private var pendingMs = 0L
    private val running = mutableSetOf<String>()

    /** Volá přehrávač každý tik (~500 ms) s klíčem právě hrané epizody. */
    fun tick(episodeId: String?, playing: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val delta = if (lastTickAt == 0L) 0L else (now - lastTickAt).coerceIn(0L, MAX_GAP_MS)
        lastTickAt = now
        val rid = recordingOf(episodeId)
        if (rid != pendingId) { flush(); pendingId?.let { mirror(it, now = true) } }
        val paused = rid != null && rid == pendingId && wasPlaying && !playing
        pendingId = rid
        if (rid != null && playing && wasPlaying) pendingMs += delta
        wasPlaying = playing && rid != null
        if (rid != null && (pendingMs >= FLUSH_MS || paused)) { flush(); mirror(rid) }
    }

    /**
     * Ruční „Uložit do knihovny“ přijaté serverem → hlídání výsledku v rozsahu appky, ne obrazovky Hledat
     * (prohlídka P1/P2: odchod z Hledat dřív sledování zrušil a značka „uloženo“ zůstala i po chybě serveru).
     * Značka „uloženo“ platí hned (automat ji neuloží podruhé, zrcadlení si knihu dohledá samo); chyba serveru
     * ji zase sundá. Čeká se stejně dlouho jako automat (velký archiv až hodinu). Rozběhlé hlídání je zapsané
     * v prefs a po novém startu procesu pokračuje (revize Codex P1: smrt procesu nesmí nechat „uloženo“ po chybě).
     */
    fun watchManualSave(rid: String, title: String, libraryName: String) {
        watch(rid, title, libraryName, persist = true)
    }

    /** Jedno hlídání na nahrávku (revize 2.0.5: obnovené po startu + nové ruční uložení = dvojí toast). */
    private val watchJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    private fun watch(rid: String, title: String, libraryName: String, persist: Boolean = false) {
        lateinit var job: kotlinx.coroutines.Job
        job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                repeat(POLL_ROUNDS) {
                    delay(POLL_MS)
                    val st = runCatching { forum.status(rid, start = false) }.getOrNull() ?: return@repeat
                    when (st.libraryState) {
                        "hotovo" -> {
                            rememberItem(rid, st.libraryItemId)
                            toast("„$title“ je v knihovně $libraryName.")
                            return@launch
                        }
                        "chyba" -> {
                            unmarkSaved(rid)
                            toast("„$title“ se do knihovny neuložila: ${st.libraryError ?: "neznámá chyba"}")
                            return@launch
                        }
                    }
                }
            } finally {
                // Zrušené starší hlídání nesmaže záznam novějšího.
                synchronized(watchJobs) { if (watchJobs.remove(rid, job)) prefs.edit().remove(WATCH + rid).apply() }
            }
        }
        // Zápis do prefs a výměna hlídání atomicky vůči `finally` staršího (revize Codex: jinak smaže nový záznam).
        synchronized(watchJobs) {
            if (persist) prefs.edit().putString(STATE + rid, SAVED).putString(WATCH + rid, "$title\n$libraryName").apply()
            watchJobs.put(rid, job)?.cancel()
        }
        job.start()
    }

    init {
        // Hlídání ručních uložení přerušená smrtí procesu běží dál (viz [watchManualSave]).
        prefs.all.keys.filter { it.startsWith(WATCH) }.forEach { key ->
            val (title, lib) = (prefs.getString(key, null) ?: "").split("\n", limit = 2).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
            watch(key.removePrefix(WATCH), title, lib)
        }
    }

    /** Ruční přidání selhalo → automat ji zase smí uložit (revize P2). */
    fun unmarkSaved(rid: String) {
        prefs.edit().remove(STATE + rid).apply()
    }

    /** ID knihy v knihovně ABS, do které se nahrávka uložila (null = neuložená nebo ještě neznámá). */
    fun libraryItemOf(rid: String): String? = prefs.getString(ITEM + rid, null)

    /** Ruční přidání doběhlo → zapamatuj knihovní knihu (zrcadlení pozice, detail bez duplicitní verze z fóra). */
    fun rememberItem(rid: String, itemId: String?) {
        if (!itemId.isNullOrBlank()) prefs.edit().putString(ITEM + rid, itemId).apply()
    }

    private val mirrorJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /**
     * Tester ZD3 (P2): po přidání do knihovny se dál hraje stream z fóra a knihovní kniha zůstala na pozici
     * z okamžiku přidání. Uložená nahrávka teď pozici průběžně (co 30 s poslechu a při pauze) zrcadlí do
     * knihovní knihy, takže „Pokračovat“ v knihovně naváže tam, kde jsi na fóru skončil.
     */
    private fun mirror(rid: String, now: Boolean = false) {
        if (prefs.getString(STATE + rid, null) != SAVED || rid in running) return
        // Prohlídka 19. 12. (P2): dítě nezrcadlí svou pozici do knihovní knihy dospělého (jako flush neukládá).
        if (profiles.activeProfile.value?.isAdmin == false) return
        val profileUuid = profiles.activeProfile.value?.profileUuid
        // Odchod z nahrávky (now) zruší čekající zápis z pauzy a zapíše hned: značka z posledního tiku je čerstvá
        // a opožděný zápis by mohl přepsat novější pozici knihovní knihy, která mezitím začala hrát (revize P2).
        mirrorJobs[rid]?.let { if (!now && it.isActive) return else it.cancel() }
        mirrorJobs[rid] = scope.launch {
            try {
                if (!now) {
                    delay(MIRROR_DELAY_MS)   // pauza: přehrávač ukládá pozici stopy až po tiku → počkej na čerstvou značku
                    if (pendingId != rid) return@launch   // mezitím odešel jinam → zapsal to odchod
                }
                val itemId = prefs.getString(ITEM + rid, null)
                    ?: forum.status(rid, start = false)?.libraryItemId?.also { prefs.edit().putString(ITEM + rid, it).apply() }
                    ?: return@launch   // server knihu ještě ukládá → zkusí se při dalším tiku
                val durations = prefs.getString(DURATIONS + rid, null)?.split(',')?.mapNotNull { it.toDoubleOrNull() }
                    ?: runCatching { sources.loadRss(rid, limit = 500) }.getOrNull()?.episodes
                        ?.map { durationSec(it.duration) }?.also { rememberDurations(rid, it) }
                    ?: return@launch
                // Profil se mohl přepnout během prodlevy / načítání → pozici jen pod profilem, který poslouchal.
                if (profiles.activeProfile.value?.profileUuid != profileUuid) return@launch
                takeOverPosition(rid, itemId, durations, tries = 1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[ZD3] zrcadlení %s", rid)
            }
        }
    }

    private fun rememberDurations(rid: String, d: List<Double>) {
        if (d.isNotEmpty() && d.all { it > 0.0 }) prefs.edit().putString(DURATIONS + rid, d.joinToString(",")).apply()
    }

    private fun flush() {
        val rid = pendingId ?: return
        if (pendingMs <= 0L) return
        val total = prefs.getLong(LISTENED + rid, 0L) + pendingMs
        pendingMs = 0L
        prefs.edit().putLong(LISTENED + rid, total).apply()
        val minutes = ForumAutoSavePrefs.minutes(context)
        if (minutes <= 0 || total < minutes * 60_000L) return
        if (prefs.getString(STATE + rid, null) == SAVED || rid in running) return
        if (prefs.getInt(ATTEMPTS + rid, 0) >= MAX_ATTEMPTS) return
        if (profiles.activeProfile.value?.isAdmin == false) return
        // Prohlídka 19. 12. (P1): profil, který poslouchal — ne ten, který je aktivní po načtení knihoven a feedu.
        val profileUuid = profiles.activeProfile.value?.profileUuid
        running += rid
        scope.launch {
            try {
                save(rid, profileUuid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "[ZD3] %s", rid)
            } finally {
                withContext(Dispatchers.Main) { running -= rid }
            }
        }
    }

    private suspend fun save(rid: String, profileUuid: String?) {
        // Tester ZD3 (P1): první knihovna byla „děti“ → horor u dětí. Dětské knihovny (whitelist dětských profilů) nikdy.
        val kidsLibs = runCatching {
            profiles.getAll().filterNot { it.isAdmin }
                .flatMap { com.github.jankoran90.showlyfin.core.domain.ProfileConfig.fromJson(it.configJson).absLibraryWhitelist.orEmpty() }
                .toSet()
        }.getOrNull() ?: run { Timber.w("[ZD3] %s: neznám dětské knihovny, neukládám", rid); return }
        val libraries = runCatching { abs.getAudiobookLibraries() }.getOrDefault(emptyList()).filter { it.id !in kidsLibs }
        val lib = libraries.firstOrNull { it.id == ForumAutoSavePrefs.libraryId(context) } ?: libraries.firstOrNull()
        if (lib == null) { Timber.w("[ZD3] %s: žádná knihovna", rid); return }
        val feed = runCatching { sources.loadRss(rid, limit = 500) }.getOrNull()
        val name = feed?.title?.substringBefore(" — připravuji")?.takeIf { it.isNotBlank() } ?: "Nahrávka z fóra"
        // Prohlídka 19. 12. (P2): proces mohl zemřít během čekání na minulé uložení → nejdřív se zeptat serveru,
        // ať se nahrávka nepřidá podruhé (hotovo = jen zapamatovat; běží = jen počkat).
        val before = forum.status(rid, start = false)
        val savedItem = before?.libraryItemId
        // Hotovo už na serveru → projít stejným dokončením (pozice, stažení) bez nového přidání (revize ověření).
        val alreadyDone = before?.libraryState == "hotovo" && savedItem != null
        val beforeState = before?.libraryState
        val alreadyRunning = alreadyDone || (beforeState != null && beforeState != "chyba")
        if (!alreadyRunning) {
            if (!forum.addToLibrary(rid, lib.id, profileUuid)) {
                Timber.w("[ZD3] %s: server odmítl nebo není signál", rid); return
            }
            // Pokus se počítá, až ho server přijme (bez signálu se jen zkusí znovu při dalším poslechu).
            prefs.edit().putInt(ATTEMPTS + rid, prefs.getInt(ATTEMPTS + rid, 0) + 1).apply()
            toast("Přidávám „$name“ do knihovny ${lib.name}")
        }
        var itemId: String? = savedItem.takeIf { alreadyDone }
        var done = alreadyDone
        for (i in 0 until (if (alreadyDone) 0 else POLL_ROUNDS)) {
            delay(POLL_MS)
            val st = forum.status(rid, start = false) ?: continue
            when (st.libraryState) {
                "hotovo" -> { itemId = st.libraryItemId; done = true; break }
                "chyba" -> { toast("„$name“ nepřidána: ${st.libraryError ?: "neznámá chyba"}"); return }
                null -> { Timber.w("[ZD3] %s: server úlohu nezná (restart?)", rid); return }
            }
        }
        if (!done) { Timber.w("[ZD3] %s: ukládání nedoběhlo do hodiny", rid); return }
        prefs.edit().putString(STATE + rid, SAVED).apply()
        itemId?.let { prefs.edit().putString(ITEM + rid, it).apply() }
        feed?.episodes?.map { durationSec(it.duration) }?.let { rememberDurations(rid, it) }
        // Pozice jde pod aktivním ABS účtem → jen když je pořád aktivní profil, který poslouchal.
        if (itemId != null && profiles.activeProfile.value?.profileUuid == profileUuid) {
            takeOverPosition(rid, itemId, feed?.episodes?.map { durationSec(it.duration) }.orEmpty(), checkNewer = alreadyDone)
        }
        val download = itemId != null && ForumAutoSavePrefs.downloadAfter(context)
        if (download) downloads.download(itemId!!, name, author = null, coverUrl = feed?.image, libraryId = lib.id)
        toast(
            buildString {
                // Tester ZD3 (P3): Android toast ořízne na 2 řádky → krátce.
                append("„$name“ je v knihovně ${lib.name}")
                if (download) append(", stahuju")
            },
        )
    }

    /** Pozice v knihovní knize = délky předchozích stop + pozice v naposledy hrané stopě (stopy jdou v pořadí souborů). */
    private suspend fun takeOverPosition(
        rid: String,
        itemId: String,
        durations: List<Double>,
        tries: Int = PROGRESS_TRIES,
        checkNewer: Boolean = tries == 1,
    ): Boolean {
        if (durations.isEmpty() || durations.any { it <= 0.0 }) return false
        val marks = resume.marks.value
        val last = durations.indices
            .mapNotNull { i -> marks["rss:$rid#$i"]?.let { i to it } }
            .maxByOrNull { it.second.updatedAt } ?: return false
        // Zrcadlení (1 pokus): knihovní kniha poslouchaná později než fórum se nepřepisuje (revize P2).
        // Obnova už hotového uložení (po restartu) kontroluje totéž — kniha mohla mezitím hrát (revize ověření).
        if (checkNewer) {
            val lib = runCatching { abs.bookProgressByItem()[itemId]?.lastUpdate }.getOrNull()
            if (lib != null && lib > last.second.updatedAt) return true
        }
        val pos = durations.take(last.first).sum() + last.second.posMs / 1000.0
        val total = durations.sum()
        // ABS knihu po uložení teprve načítá → pár pokusů, než položka existuje.
        repeat(tries) {
            val ok = runCatching { abs.pushBookProgress(itemId, pos, total, isFinished = false, serverFinished = false) }.getOrDefault(false)
            if (ok) return true
            delay(PROGRESS_RETRY_MS)
        }
        return false
    }

    private suspend fun toast(text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val PREFS = "forum_autosave"
        private const val LISTENED = "ms:"
        private const val STATE = "st:"
        private const val WATCH = "watch:"
        private const val ATTEMPTS = "n:"
        private const val SAVED = "ulozeno"
        private const val ITEM = "item:"
        private const val DURATIONS = "d:"
        private const val MIRROR_DELAY_MS = 2_000L
        private const val MAX_ATTEMPTS = 2
        private const val MAX_GAP_MS = 5_000L
        private const val FLUSH_MS = 30_000L
        private const val POLL_MS = 10_000L
        private const val POLL_ROUNDS = 360          // 1 h (velký archiv z Webshare)
        private const val PROGRESS_TRIES = 6
        private const val PROGRESS_RETRY_MS = 10_000L

        /** `rss:wf:1728568.5102174.0#3` → `wf:1728568.5102174.0`; jiné epizody null. */
        internal fun recordingOf(episodeId: String?): String? =
            episodeId?.removePrefix("rss:")?.takeIf { it.startsWith("wf:") }?.substringBefore('#')

        /** „1:02:03“ / „12:30“ / „95“ → sekundy. */
        internal fun durationSec(d: String?): Double {
            val parts = d?.trim()?.split(":")?.map { it.toDoubleOrNull() ?: return 0.0 } ?: return 0.0
            return parts.fold(0.0) { acc, p -> acc * 60 + p }
        }
    }
}

/** Nastavení › Knihovna: „Přidat knihu z fóra do knihovny po“ 5 / 10 / 30 min / nikdy (0, výchozí — user 14:15). */
object ForumAutoSavePrefs {
    private const val PREFS = "forum_autosave_prefs"
    val OPTIONS = listOf(5, 10, 30, 0)
    fun minutes(ctx: Context): Int = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("minutes", 0)
    fun setMinutes(ctx: Context, v: Int) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("minutes", v).apply()
    /** Naposledy ručně zvolená knihovna (dialog Uložit do knihovny) — automat ukládá tam. */
    fun libraryId(ctx: Context): String? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("library", null)
    /** Po uložení do knihovny rovnou stáhnout do telefonu (user 14:14, výchozí vypnuto). */
    fun downloadAfter(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("download", false)
    fun setDownloadAfter(ctx: Context, v: Boolean) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("download", v).apply()
    fun setLibraryId(ctx: Context, id: String) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("library", id).apply()
}
