package com.github.jankoran90.showlyfin.feature.listen.player

import com.github.jankoran90.showlyfin.core.domain.resume.LastPlaybackMode
import android.content.Context
import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.db.dao.PlaybackStateDao
import com.github.jankoran90.showlyfin.core.db.entity.PlaybackStateEntity
import com.github.jankoran90.showlyfin.core.db.sync.PlaybackStateSyncableDao
import com.github.jankoran90.showlyfin.core.db.sync.SyncEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * LEVER (SHW-61) L2b — paměť pozice přehrávání pro DIRECT epizody (RSS / YouTube / ČT).
 *
 * EXCISE (SHW-103) Fáze B: přepsáno na SUBSTRATE Room + delta sync (`playback_state`, doména
 * `playback-state`) → pozice je **cross-device** per profil (`slovo-main` u appky Slovo), ne jen na
 * telefonu. Veřejné API ([marks]/[get]/[save]/[clear]) beze změny — přehrávač/seznamy nesahám.
 *
 * ABS podcasty/audioknihy mají pozici na ABS serveru (cross-device zadarmo); tento store řeší JEN direct
 * epizody. Klíč = stabilní `mediaId` (`yt:<id>` / `rss:<id>` / `ctv:<id>`). Zápis pozice = optimistický +
 * `dirty=1`; push na server až na lifecycle ([syncNow]) — pozice se ukládá často, sync ať není chatty.
 */
@Singleton
class DirectResumeStore @Inject constructor(
    @ApplicationContext context: Context,
    private val dao: PlaybackStateDao,
    private val syncableDao: PlaybackStateSyncableDao,
    private val syncEngine: SyncEngine,
    private val profileRepository: ProfileRepository,
    @param:Named("traktPreferences") private val appPrefs: SharedPreferences,
) {
    /** Pozice + (známá) délka v ms pro jednu direct epizodu. [updatedAt] = čas posledního zápisu (epoch ms). */
    data class Mark(val posMs: Long, val durMs: Long, val updatedAt: Long = 0L) {
        /**
         * User (2026-08-16, „doposlouchané epizody ať se označí jako poslechnuté a zmizí z Domů,
         * všude bude vidět znak poslechnuto") — než dohraje, [posMs] doběhne až k [durMs] (v rámci
         * [FINISH_TAIL_MS] ocasu). Dřív se v tu chvíli mark celý SMAZAL ([clear]) → dohraná epizoda
         * nebyla od nikdy-nespuštěné k rozeznání. Teď [save] mark místo smazání ponechá s pozicí na
         * konci, takže „poslechnuto" jde poznat i zpětně (UI badge, filtr Domů).
         */
        val isFinished: Boolean get() = durMs > 0 && posMs >= durMs - FINISH_TAIL_MS
    }

    private val legacyPrefs = context.getSharedPreferences("direct_resume", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()

    /**
     * Prohlídka přehrávače 2026-12-18 (P0): zápisy pozic dřív běžely v nezávislých korutinách → starší upsert
     * mohl doběhnout po novějším (nebo po smazání / dohrání) a přepsat ho, a nový dirty zápis během syncu
     * potvrdilo `clearDirty` spolu s odeslanými. Teď jeden sériový zapisovač ve frontě pořadí volání a pod
     * [syncMutex] (Mutex je férový → pořadí zůstane), takže během syncu žádný nový dirty řádek nevznikne.
     * Paměť [_marks] se mění hned (UI), Room až v pořadí.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val writer = Dispatchers.IO.limitedParallelism(1)

    private fun write(block: suspend () -> Unit) {
        scope.launch(writer) { syncMutex.withLock { runCatching { block() }.onFailure { Timber.w(it, "[SUBSTRATE] zápis pozice selhal") } } }
    }

    private val _marks = MutableStateFlow<Map<String, Mark>>(emptyMap())
    /** mediaId → [Mark]; reaktivní (seznamy ukáží progres/„Pokračovat" bez pollingu). */
    val marks: StateFlow<Map<String, Mark>> = _marks.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeUuidFlow = profileRepository.activeProfile
        .map { it?.profileUuid?.takeIf { uuid -> uuid.isNotBlank() } }
        .distinctUntilChanged()

    init {
        // Zrcadli Room (aktivní profil) do _marks — přepne se sám při změně profilu.
        scope.launch {
            activeUuidFlow.flatMapLatest { key ->
                if (key == null) flowOf(emptyList())
                else dao.observe(key)
            }.collect { rows ->
                _marks.value = rows.associate { it.mediaKey to Mark(it.posMs, it.durMs, it.updatedAt) }
            }
        }
        // Po přiřazení profilu: jednorázová migrace lokálních prefs → Room + pull ze serveru (cross-device).
        scope.launch {
            activeUuidFlow.collect { key ->
                if (key != null) {
                    migrateFromPrefsIfNeeded(key)
                    syncNow(key)
                }
            }
        }
    }

    fun get(mediaId: String): Mark? = _marks.value[mediaId]

    /**
     * Ulož pozici. Pod [MIN_RESUME_MS] neukládáme. Blízko konce ([FINISH_TAIL_MS]) — 2026-08-16:
     * mark se PONECHÁ (pozice zarovnaná na [durMs]), NE smaže jako dřív — jinak „poslechnuto" nešlo
     * odlišit od „nikdy nespuštěno" (viz [Mark.isFinished]). Explicitní reset stále dělá [clear].
     * Optimisticky do [_marks] (snappy UI + [get]) + `dirty=1` do Room; server push řeší [syncNow] na lifecycle.
     */
    fun save(mediaId: String, posMs: Long, durMs: Long) {
        val mark = remember(mediaId, posMs, durMs) ?: return
        val key = activeKey() ?: return
        write { dao.upsert(entity(key, mediaId, mark)) }
    }

    /** Pozice do paměti ([marks]); null = beze změny / pod prahem (nic nezapisovat). */
    private fun remember(mediaId: String, posMs: Long, durMs: Long): Mark? {
        if (mediaId.isBlank()) return null
        if (posMs < MIN_RESUME_MS) return null
        val finished = durMs > 0 && posMs >= durMs - FINISH_TAIL_MS
        val effectivePos = if (finished) durMs else posMs
        val cur = _marks.value[mediaId]
        if (cur != null && cur.posMs == effectivePos && cur.durMs == durMs) return null
        // 2026-09-29: sdílená pozice s videem — zapamatuj, že naposled hrálo AUDIO (viz [LastPlaybackMode]).
        // Až ZA kontrolou změny: stojící (pozastavené) audio nesmí přebít režim, když mezitím hraje video.
        LastPlaybackMode.mark(appPrefs, mediaId, LastPlaybackMode.AUDIO)
        val mark = Mark(effectivePos, durMs, System.currentTimeMillis())
        _marks.update { it + (mediaId to mark) }
        return mark
    }

    private fun entity(profileKey: String, mediaId: String, mark: Mark) = PlaybackStateEntity(
        profileKey = profileKey, mediaKey = mediaId, posMs = mark.posMs, durMs = mark.durMs,
        updatedAt = mark.updatedAt, dirty = 1, deleted = 0,
    )

    fun clear(mediaId: String) {
        if (mediaId.isBlank()) return
        // Prohlídka (P3): hned po startu / přepnutí profilu ještě [_marks] z Room nedorazily → dřív se smazání
        // tiše přeskočilo a „Ukončit poslech“ se neprojevil. Smaž v Room vždy (neexistující řádek = nic).
        _marks.update { it - mediaId }
        val key = activeKey() ?: return
        val now = System.currentTimeMillis()
        write { dao.markDeleted(key, mediaId, now) }
    }

    /**
     * User (2026-08-16, „chci volbu, která označí jako poslechnuto") — ruční „Označit jako
     * poslechnuté" pro direct epizody (analogie `AbsRepository.setBookFinished` u audioknih).
     * Na rozdíl od [save] obchází [MIN_RESUME_MS] (pos=dur může být klidně 0..pár sekund).
     * [durMsHint] = známá délka epizody (feed), použije se jen když ještě neexistuje mark s délkou.
     */
    fun markFinished(mediaId: String, durMsHint: Long = 0L) {
        if (mediaId.isBlank()) return
        val cur = _marks.value[mediaId]
        val durMs = cur?.durMs?.takeIf { it > 0 } ?: durMsHint.takeIf { it > 0 } ?: DEFAULT_FINISH_DUR_MS
        val now = System.currentTimeMillis()
        _marks.update { it + (mediaId to Mark(durMs, durMs, now)) }
        val key = activeKey() ?: return
        write {
            dao.upsert(
                PlaybackStateEntity(
                    profileKey = key, mediaKey = mediaId, posMs = durMs, durMs = durMs,
                    updatedAt = now, dirty = 1, deleted = 0,
                ),
            )
        }
    }

    /** Push dirty pozic + pull ze serveru (lifecycle: příchod appky do popředí / pauza přehrávání). */
    fun syncNow(key: String? = activeKey()) {
        val k = key ?: return
        scope.launch {
            val base = baseUrl(); val cookie = cookie()
            if (base.isBlank()) return@launch
            syncMutex.withLock {
                runCatching { syncEngine.sync(DOMAIN, syncableDao, k, base, cookie) }
                    .onFailure { Timber.w(it, "[SUBSTRATE] sync pozic selhal") }
            }
        }
    }

    /**
     * SPOJKA (2026-12-06): push + pull pozic a POČKEJ na výsledek (předání mezi Slovem a Filmy — druhá appka čte
     * pozici hned). true = sync proběhl; false = bez profilu / serveru, chyba nebo nestihl [timeoutMs].
     */
    suspend fun syncAwait(timeoutMs: Long = 6_000L): Boolean {
        val k = activeKey() ?: return false
        val base = baseUrl()
        if (base.isBlank()) return false
        val cookie = cookie()
        val ok = withTimeoutOrNull(timeoutMs) {
            syncMutex.withLock {
                // Prohlídka: chyba serveru výjimku nehází → úspěch jen při true ze [SyncEngine.sync].
                runCatching { syncEngine.sync(DOMAIN, syncableDao, k, base, cookie) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    .onFailure { Timber.w(it, "[SPOJKA] sync pozic selhal") }
                    .getOrDefault(false)
            }
        }
        if (ok == null) Timber.w("[SPOJKA] sync pozic nestihl %d ms", timeoutMs)
        return ok == true
    }

    /**
     * SPOJKA: ulož pozici HNED do Room (ne přes asynchronní [save]) — před předáním do Filmů musí být řádek
     * zapsaný dřív, než [syncAwait] posílá dirty řádky na server.
     */
    suspend fun saveNow(mediaId: String, posMs: Long, durMs: Long) {
        if (mediaId.isBlank() || posMs < MIN_RESUME_MS) return
        // Jediný čekaný zápis (revize 14. 12.: dřív i asynchronní upsert ze [save], který mohl doběhnout po
        // syncu a vrátit starou pozici jako dirty / přepsat čerstvě staženou).
        val mark = remember(mediaId, posMs, durMs) ?: _marks.value[mediaId] ?: return
        val key = activeKey() ?: return
        // Prohlídka: přes sériový zapisovač — dřív zařazený starší zápis nesmí doběhnout až po tomhle.
        // Revize 2.0.4 (P2): běžící sync drží zámek po celé síťové volání → na pomalé síti by předání do Filmů
        // stálo. Po limitu se zápis zařadí do fronty (pořadí drží) a předání jede dál.
        val done = kotlinx.coroutines.withTimeoutOrNull(SAVE_NOW_LOCK_MS) {
            kotlinx.coroutines.withContext(writer) {
                syncMutex.withLock {
                    runCatching { dao.upsert(entity(key, mediaId, mark)) }
                        .onFailure { Timber.w(it, "[SPOJKA] zápis pozice před předáním selhal") }
                }
            }
        }
        if (done == null) {
            Timber.w("[SPOJKA] sync drží zámek — pozice se zapíše ve frontě")
            write { dao.upsert(entity(key, mediaId, mark)) }
        }
    }

    /**
     * SPOJKA: pozice dílu přímo z Room po ČERSTVÉM syncu — vstup z Filmů („Poslouchat ve Slovu“): Filmy právě
     * zapsaly pozici videa na server, lokální [marks] ji ještě nemají. null = sync neproběhl nebo pozice není →
     * volající nechá rozhodnout běžné navázání (nesmí vynutit 0 a přepsat novější serverovou pozici, revize P2).
     * Dohraný díl = od začátku (0).
     */
    suspend fun freshPositionMs(mediaId: String, timeoutMs: Long = 6_000L): Long? {
        if (!syncAwait(timeoutMs)) return null
        val k = activeKey() ?: return null
        val row = runCatching { dao.get(k, mediaId) }.getOrNull()?.takeIf { it.deleted == 0 } ?: return null
        return if (row.durMs > 0 && row.posMs >= row.durMs - FINISH_TAIL_MS) 0L else row.posMs
    }

    private fun activeKey(): String? =
        profileRepository.activeProfile.value?.profileUuid?.takeIf { it.isNotBlank() }

    /** Jednorázově naseeduj pozice ze starého prefs blobu `direct_resume` (dirty=1 → propagace na server). */
    private suspend fun migrateFromPrefsIfNeeded(key: String) {
        if (appPrefs.getBoolean(KEY_MIGRATED, false)) return
        val json = legacyPrefs.getString(LEGACY_KEY, "").orEmpty()
        if (json.isNotBlank()) {
            runCatching {
                val obj = JSONObject(json)
                val existing = dao.getAll(key).map { it.mediaKey }.toSet()
                val seed = buildList {
                    obj.keys().forEach { id ->
                        if (id !in existing) {
                            val o = obj.getJSONObject(id)
                            add(
                                PlaybackStateEntity(
                                    profileKey = key, mediaKey = id,
                                    posMs = o.optLong("p", 0L), durMs = o.optLong("d", 0L),
                                    updatedAt = o.optLong("u", System.currentTimeMillis()),
                                    dirty = 1, deleted = 0,
                                ),
                            )
                        }
                    }
                }
                if (seed.isNotEmpty()) {
                    dao.upsertAll(seed)
                    Timber.i("[SUBSTRATE] migrace direct_resume→Room: %d pozic (profil %s)", seed.size, key)
                }
            }.onFailure { Timber.w(it, "[SUBSTRATE] parse legacy direct_resume") }
        }
        appPrefs.edit().putBoolean(KEY_MIGRATED, true).apply()
    }

    private fun baseUrl(): String = appPrefs.getString("uploader_base_url", "").orEmpty()
    private fun cookie(): String = appPrefs.getString("uploader_session_cookie", "").orEmpty()

    companion object {
        const val MIN_RESUME_MS = 5_000L
        const val FINISH_TAIL_MS = 15_000L
        private const val DEFAULT_FINISH_DUR_MS = 60_000L
        private const val SAVE_NOW_LOCK_MS = 2_000L
        private const val DOMAIN = "playback-state"
        private const val LEGACY_KEY = "marks"
        private const val KEY_MIGRATED = "substrate_playback_migrated"
    }
}
