package com.github.jankoran90.showlyfin.feature.listen.search

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.db.sync.SyncEngine
import com.github.jankoran90.showlyfin.core.db.sync.SyncableDao
import com.github.jankoran90.showlyfin.data.uploader.model.DeltaRow
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Autor nebo čtenář / herec uložený do Knihovny; [cid] = kategorie Procházet („autor:…“, „herec:…“).
 * [seenAt] = kdy user naposled otevřel jeho kartu (ms) — novinky na Domů jsou nahrávky, které server poprvé
 * viděl až potom (P209 / N62). [addedAt] řadí Knihovnu, [updatedAt] = poslední změna (LWW na serveru).
 */
data class SavedPerson(
    val cid: String,
    val name: String,
    val photo: String? = null,
    val addedAt: Long = 0L,
    val seenAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val isAuthor: Boolean get() = cid.startsWith(SpokenBrowseViewModel.AUTHOR_PREFIX)
}

/**
 * N58 (user 2026-12-20 20:03 a 21:11: „chci mít možnost přidat do knihovny autora nebo vypravěče nebo další“) —
 * autoři a čtenáři v Knihovně, per profil, nejnovější první. P209 / N61 (user 22:12 Ano „na všech zařízeních“):
 * lokální kopie (SharedPreferences) + delta sync se serverem, doména `saved-people`, vzor [BookmarkStore]:
 * zápis optimistický, odeslání po každé změně, při startu a přepnutí profilu; konflikty LWW podle `updatedAt`;
 * odebrání = tombstone, ať se nevrátí z jiného telefonu.
 */
@Singleton
class SavedPeopleStore @Inject constructor(
    @ApplicationContext context: Context,
    private val syncEngine: SyncEngine,
    private val profileRepository: ProfileRepository,
    private val gson: Gson,
    @param:Named("traktPreferences") private val appPrefs: SharedPreferences,
    private val clock: com.github.jankoran90.showlyfin.data.uploader.warforum.WarforumRepository,
) {
    private data class Row(val p: SavedPerson, val dirty: Boolean = false, val deleted: Boolean = false, val version: Long = 0L)

    private val prefs = context.getSharedPreferences("slovo_saved_people", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val syncMutex = Mutex()
    private val cache = HashMap<String, MutableList<Row>>()
    private val rowsType = object : TypeToken<List<Row>>() {}.type
    private val legacyType = object : TypeToken<List<SavedPerson>>() {}.type
    private val seenType = object : TypeToken<Map<String, Long>>() {}.type
    /** Profil, jehož seznam je právě v [people] (toggle během přepnutí profilu nesmí číst cizí seznam). */
    @Volatile private var publishedKey: String? = null
    /**
     * Kdy user na TOMHLE telefonu naposled otevřel kartu (čas serveru) — jen místně, neposílá se: odeslaný řádek
     * by LWW přebil smazání z jiného telefonu (revize P209 P2). Novinky = max(tohle, `seenAt` z uložení).
     */
    private val seenCache = HashMap<String, MutableMap<String, Long>>()

    private val _people = MutableStateFlow<List<SavedPerson>>(emptyList())
    val people: StateFlow<List<SavedPerson>> = _people.asStateFlow()

    fun isSaved(cid: String): Boolean = _people.value.any { it.cid == cid }

    /** Přidá / odebere; true = teď je v Knihovně, null = bez profilu (nebo se právě přepíná). */
    fun toggle(person: SavedPerson): Boolean? {
        val key = activeKey() ?: return null
        if (key != publishedKey) return null
        val exists = isSaved(person.cid)
        // Viděno / přidáno / updatedAt = čas serveru (společný základ pro konflikty mezi telefony); updatedAt jen
        // rostoucí, protože posun serveru se během běhu upřesňuje (revize kola 3 a 4). Razítka pro server se dávají
        // až ve frontě, po ověření hodin serveru (kolo 5 P1); tady jen okamžité zobrazení.
        val shown = clock.serverNowMs()
        _people.value = if (exists) _people.value.filterNot { it.cid == person.cid }
        else listOf(person.copy(addedAt = shown, seenAt = shown)) + _people.value
        mutate(key) { rows ->
            val now = clock.serverNowMs()
            // Místní portrét patří k minulému uložení — nový záznam (nebo odebrání) ho nesmí dál přebíjet (kolo 5 P2/P3).
            if (photos(key).remove(person.cid) != null) prefs.edit().putString("photo:$key", gson.toJson(photos(key))).apply()
            val i = rows.indexOfFirst { it.p.cid == person.cid }
            val ts = maxOf(now, (rows.getOrNull(i)?.p?.updatedAt ?: 0L) + 1)
            val next = if (exists) {
                rows.getOrNull(i)?.let { it.copy(p = it.p.copy(updatedAt = ts), dirty = true, deleted = true) }
            } else {
                Row(person.copy(addedAt = now, seenAt = now, updatedAt = ts), dirty = true, version = rows.getOrNull(i)?.version ?: 0L)
            }
            if (next != null) { if (i >= 0) rows[i] = next else rows += next }
        }
        Timber.i("[LIDE] %s %s", if (exists) "odebráno" else "uloženo", person.cid)
        return !exists
    }

    /**
     * Karta autora načetla portrét později než uložení → doplnit ho do Knihovny. Jen místně (jako „viděno“):
     * odeslaný řádek by LWW přebil smazání z jiného telefonu (revize kolo 3).
     */
    fun updatePhoto(cid: String, photo: String?) {
        val key = activeKey() ?: return
        if (photo.isNullOrBlank() || key != publishedKey || _people.value.none { it.cid == cid && it.photo != photo }) return
        mutate(key, sync = false) { _ ->
            photos(key)[cid] = photo
            prefs.edit().putString("photo:$key", gson.toJson(photos(key))).apply()
        }
    }

    /** User otevřel kartu uloženého člověka → jeho novinky jsou na tomhle telefonu viděné (místně, viz [seenCache]). */
    fun markSeen(cid: String) {
        val key = activeKey() ?: return
        val now = clock.serverNowMs()
        if (key != publishedKey || _people.value.none { it.cid == cid && now - it.seenAt > SEEN_GRACE_MS }) return
        mutate(key, sync = false) { _ ->
            seen(key)[cid] = now
            prefs.edit().putString("seen:$key", gson.toJson(seen(key))).apply()
        }
    }

    private fun seen(key: String): MutableMap<String, Long> = seenCache.getOrPut(key) {
        prefs.getString("seen:$key", null)?.let { json ->
            runCatching { gson.fromJson<Map<String, Long>>(json, seenType)?.toMutableMap() }.getOrNull()
        } ?: mutableMapOf()
    }

    private val photoCache = HashMap<String, MutableMap<String, String>>()
    private val photoType = object : TypeToken<Map<String, String>>() {}.type
    private fun photos(key: String): MutableMap<String, String> = photoCache.getOrPut(key) {
        prefs.getString("photo:$key", null)?.let { json ->
            runCatching { gson.fromJson<Map<String, String>>(json, photoType)?.toMutableMap() }.getOrNull()
        } ?: mutableMapOf()
    }

    /** Odešle rozpracované a stáhne změny z jiných zařízení. */
    fun syncNow(key: String? = activeKey()) {
        val k = key ?: return
        scope.launch {
            val base = appPrefs.getString("uploader_base_url", "").orEmpty()
            val cookie = appPrefs.getString("uploader_session_cookie", "").orEmpty()
            if (base.isBlank()) return@launch
            syncMutex.withLock {
                runCatching { syncEngine.sync(DOMAIN, syncAdapter, k, base, cookie) }
                    .onFailure { Timber.w(it, "[LIDE] sync selhal") }
            }
        }
    }

    private fun activeKey(): String? =
        profileRepository.activeProfile.value?.profileUuid?.takeIf { it.isNotBlank() }

    /** Změny jdou jednou frontou v pořadí volání (odebrání hned po uložení se neztratí). */
    private class Op(val key: String, val sync: Boolean, val block: (MutableList<Row>) -> Unit)
    private val ops = Channel<Op>(Channel.UNLIMITED)

    /** [sync] = false: jen místní údaj (viděno, portrét), na server nic. */
    private fun mutate(key: String, sync: Boolean = true, block: (MutableList<Row>) -> Unit) {
        ops.trySend(Op(key, sync, block))
    }

    private suspend fun applyOps() {
        for (op in ops) {
            if (op.sync) clock.ensureServerClock()   // razítko pro LWW z hodin serveru, ne telefonu (kolo 5 P1)
            mutex.withLock {
                val rows = load(op.key)
                op.block(rows)
                if (op.sync) save(op.key, rows)
                publish(op.key)
            }
            if (op.sync) syncNow(op.key)
        }
    }

    /**
     * Řádky profilu; poprvé převezme seznam z 2.0.15 (`p:<profil>`, jen v telefonu) jako nové řádky k odeslání.
     * Čas viděno = teď: starší nahrávky jeho autorů se nevydávají za novinky (žádná zpětná heuristika).
     */
    private fun load(key: String): MutableList<Row> = cache.getOrPut(key) {
        prefs.getString("rows:$key", null)?.let { json ->
            runCatching { gson.fromJson<List<Row>>(json, rowsType)?.mapNotNull { r -> sanitized(r.p)?.let { r.copy(p = it) } }?.toMutableList() }
                .onFailure { Timber.w(it, "[LIDE] čtení selhalo") }
                .getOrNull()
        } ?: run {
            val now = clock.serverNowMs()
            val legacy = prefs.getString("p:$key", null)?.let { json ->
                runCatching { gson.fromJson<List<SavedPerson>>(json, legacyType) }.getOrNull()
            }.orEmpty().mapNotNull(::sanitized)
            // Pořadí z 2.0.15 (nejnovější první) zachovat: starším o milisekundu dřívější addedAt.
            legacy.mapIndexed { i, p -> Row(p.copy(addedAt = now - i, seenAt = now, updatedAt = now), dirty = true) }
                .toMutableList()
                .also {
                    if (it.isNotEmpty()) save(key, it)
                    // Prázdný starý seznam taky pryč, jinak by se převzetí (a dotaz na čas) zkoušelo při každém přepnutí (kolo 6 P3).
                    if (it.isNotEmpty() || prefs.getString("p:$key", null)?.trim() == "[]") prefs.edit().remove("p:$key").apply()
                }
        }
    }

    private fun save(key: String, rows: List<Row>) {
        prefs.edit().putString("rows:$key", gson.toJson(rows)).apply()
    }

    /** Zveřejní lidi profilu [key], jen když je pořád aktivní; `seenAt` = později z uložení a z tohoto telefonu. */
    private fun publish(key: String?) {
        if (activeKey() != key) return
        _people.value = if (key == null) emptyList() else {
            val local = seen(key)
            load(key).filter { !it.deleted }.map { r ->
                r.p.copy(seenAt = maxOf(r.p.seenAt, local[r.p.cid] ?: 0L), photo = photos(key)[r.p.cid] ?: r.p.photo)
            }
                .sortedByDescending { it.addedAt }
        }
        publishedKey = key
    }

    /** Adaptér pro [SyncEngine]: identita řádku = cid. */
    private val syncAdapter = object : SyncableDao {
        /** cid → updatedAt odeslané verze; po ACK se smaže dirty JEN když se řádek mezitím nezměnil. */
        private val pushed = HashMap<String, Long>()

        override suspend fun dirtyRows(profileKey: String): List<DeltaRow> {
            // Sync po startu může jako první načíst řádky a převzít seznam z 2.0.15 → razítka až po čase serveru (kolo 6 P2).
            clock.ensureServerClock()
            return dirtyRowsLocked(profileKey)
        }

        private suspend fun dirtyRowsLocked(profileKey: String): List<DeltaRow> = mutex.withLock {
            pushed.clear()
            load(profileKey).filter { it.dirty }.onEach { pushed[it.p.cid] = it.p.updatedAt }.map { r ->
                DeltaRow(
                    rowId = r.p.cid, payload = gson.toJsonTree(r.p), updatedAt = r.p.updatedAt,
                    version = r.version, deleted = if (r.deleted) 1 else 0,
                )
            }
        }

        override suspend fun applyServerRows(profileKey: String, rows: List<DeltaRow>) = mutex.withLock {
            val local = load(profileKey)
            for (row in rows) {
                val i = local.indexOfFirst { it.p.cid == row.rowId }
                val cur = local.getOrNull(i)
                // Rozdělaná lokální změna stejně nová nebo novější → nech ji, odejde příštím pushem.
                if (cur != null && cur.dirty && cur.p.updatedAt >= row.updatedAt) continue
                val p = row.payload?.takeUnless { it.isJsonNull }
                    ?.let { json -> runCatching { gson.fromJson(json, SavedPerson::class.java) }.getOrNull() }
                    ?.let(::sanitized)
                    ?.takeIf { it.cid == row.rowId }
                    ?: cur?.p
                    ?: continue
                // Viděno se nevrací zpět (karta otevřená na tomhle telefonu po té změně jinde).
                val seen = maxOf(p.seenAt, cur?.p?.seenAt ?: 0L)
                val next = Row(p.copy(seenAt = seen, updatedAt = row.updatedAt), dirty = false, deleted = row.deleted == 1, version = row.version)
                if (i >= 0) local[i] = next else local += next
            }
            save(profileKey, local)
            publish(profileKey)
        }

        override suspend fun clearDirty(profileKey: String, versions: Map<String, Long>) = mutex.withLock {
            val local = load(profileKey)
            for (i in local.indices) {
                val v = versions[local[i].p.cid] ?: continue
                if (pushed[local[i].p.cid] != local[i].p.updatedAt) continue
                local[i] = local[i].copy(dirty = false, version = v)
            }
            save(profileKey, local)
        }
    }

    // init AŽ po všech vlastnostech (ops, syncAdapter) — korutiny na IO je čtou hned po startu.
    init {
        scope.launch { applyOps() }
        scope.launch {
            profileRepository.activeProfile
                .map { it?.profileUuid?.takeIf { uuid -> uuid.isNotBlank() } }
                .distinctUntilChanged()
                .collect { key ->
                    // Převzetí seznamu z 2.0.15 razítkuje časem serveru → nejdřív ho zjistit (kolo 5 P2).
                    if (key != null && prefs.contains("p:$key") && !prefs.contains("rows:$key")) clock.ensureServerClock()
                    mutex.withLock { publish(key) }
                    if (key != null) syncNow(key)
                }
        }
    }

    /** Gson obchází Kotlin null-safety: payload z jiné verze appky může pole vynechat. */
    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    private fun sanitized(p: SavedPerson?): SavedPerson? {
        if (p == null || p.cid == null || p.cid.isBlank()) return null
        if (!p.cid.startsWith(SpokenBrowseViewModel.AUTHOR_PREFIX) && !p.cid.startsWith(SpokenBrowseViewModel.ACTOR_PREFIX)) return null
        return p.copy(name = p.name ?: p.cid.substringAfter(':'))
    }

    companion object {
        private const val DOMAIN = "saved-people"
        /** Opakované otevření karty do minuty nic neposílá. */
        private const val SEEN_GRACE_MS = 60_000L
    }
}

@HiltViewModel
class SavedPeopleViewModel @Inject constructor(private val store: SavedPeopleStore) : ViewModel() {
    val people: StateFlow<List<SavedPerson>> = store.people
    fun toggle(person: SavedPerson): Boolean? = store.toggle(person)
    fun updatePhoto(cid: String, photo: String?) = store.updatePhoto(cid, photo)
    fun markSeen(cid: String) = store.markSeen(cid)
}
