package com.github.jankoran90.showlyfin.feature.listen.books

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.data.entity.ProfileEntity
import com.github.jankoran90.showlyfin.core.db.model.PlaybackStateItem
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.core.domain.ProfileConfigGateway
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.UploaderRemoteDataSource
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.SavedWorkRef
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess
import com.github.jankoran90.showlyfin.feature.listen.kids.KidsWorkCache
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.google.gson.Gson
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named

/**
 * Katalog #20 KO1 / MA1 (dozor 21:21): Matyho rozposlouchané DÍLY pro polici Pokračovat děti — Hry a četba
 * (Panáček / Procházet), YouTube a podcasty z dětského profilu.
 *
 * Pozice dílů ukládá Matyho telefon do serverové domény `playback-state` pod klíčem profilu Děti (profileUuid
 * je pevné napříč zařízeními). Čte se ODTUD a jen čte (GET, `since=0` = celý snímek): nic se nezapisuje na
 * server ani do místní Room, ať se Matyho pozice nikdy nesmíchají s pozicemi dospělého. Název a obal dílu
 * z feedů zdrojů, které má profil Děti schválené (serverový config Dětí, záloha místní kopie).
 */
class KidEpisodeProgress @Inject constructor(
    private val profiles: ProfileRepository,
    private val uploaderDs: UploaderRemoteDataSource,
    private val sourcesRepo: PodcastSourcesRepository,
    private val configGateway: ProfileConfigGateway,
    private val gson: Gson,
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    /** Jeden Matyho rozposlouchaný díl; [posMs]/[updatedAt] jsou MATYHO (ze serveru), ne dospělého. */
    data class KidEpisode(
        val sourceType: String,
        val sourceRef: String,
        val sourceTitle: String,
        val episode: SourceEpisode,
        val posMs: Long,
        val durMs: Long,
        val updatedAt: Long,
        val key: String,
    ) {
        val progress: Float get() = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
    }

    private data class Resolved(val episode: SourceEpisode, val source: PodcastSource?)

    private val mutex = Mutex()
    /** Dohledané díly (klíč pozice → díl + zdroj) — feedy se tahají jen pro nové klíče. */
    private val resolved = HashMap<String, Resolved>()
    /** Nedohledané klíče — znovu se zkusí jen při úplném načtení ([load] `full`). */
    private val unresolved = HashSet<String>()

    /**
     * Matyho rozposlouchané díly, naposled poslouchané první. null = server nedostupný (volající nechá, co má).
     * [full] = obnovit i schválené zdroje a zkusit znovu dřív nedohledané díly (dražší, feedy zdrojů).
     */
    suspend fun load(full: Boolean): List<KidEpisode>? = mutex.withLock {
        val kids = profiles.getAll().filterNot { it.isAdmin }
        if (kids.isEmpty()) return@withLock emptyList()
        val marks = kidMarks(kids) ?: return@withLock null
        val recent = marks.entries
            .filter { (k, m) -> k.substringBefore(':', "") in PREFIXES && !m.isFinished && m.posMs >= STARTED_MIN_MS }
            .sortedByDescending { it.value.updatedAt }
            // Revize: nedohledatelné díly se níž zahodí → kandidátů víc, limit až na dohledaných.
            .take(LIMIT * 3)
        if (full) unresolved.clear()
        val missing = recent.map { it.key }.filter { it !in resolved && it !in unresolved }
        if (missing.isNotEmpty()) resolve(kids, missing)
        recent.mapNotNull { (key, m) ->
            val r = resolved[key] ?: return@mapNotNull null
            val src = r.source
            // Bez zdroje nejde otevřít karta (a pouštět se odsud nesmí) → díl se v polici neukáže.
            val ref = src?.ref ?: r.episode.sourceKey?.substringAfter(':')?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            KidEpisode(
                sourceType = src?.type ?: "youtube",
                sourceRef = ref,
                sourceTitle = src?.title ?: r.episode.subtitle ?: "YouTube",
                episode = r.episode,
                posMs = m.posMs,
                durMs = m.durMs.takeIf { it > 0 } ?: (r.episode.durationSec * 1000).toLong(),
                updatedAt = m.updatedAt,
                key = key,
            )
        }.take(LIMIT)
    }

    /** Pozice všech dětských profilů ze serveru; stejný díl u víc dětí = novější zápis. */
    private suspend fun kidMarks(kids: List<ProfileEntity>): Map<String, DirectResumeStore.Mark>? {
        val base = prefs.getString("uploader_base_url", "").orEmpty()
        val cookie = prefs.getString("uploader_session_cookie", "").orEmpty()
        if (base.isBlank()) return null
        val uuids = kids.mapNotNull { it.profileUuid.takeIf { u -> u.isNotBlank() } }.distinct()
        if (uuids.isEmpty()) return emptyMap()
        val parts = coroutineScope {
            uuids.map { u -> async { uploaderDs.getProfileDelta(base, cookie, u, DOMAIN, 0L) } }.awaitAll()
        }
        if (parts.all { it == null }) return null
        val out = HashMap<String, DirectResumeStore.Mark>()
        parts.filterNotNull().flatMap { it.rows }.forEach { row ->
            if (row.deleted == 1) return@forEach
            val p = row.payload?.takeIf { !it.isJsonNull } ?: return@forEach
            val item = runCatching { gson.fromJson(p, PlaybackStateItem::class.java) }.getOrNull() ?: return@forEach
            // Gson smí nechat pole null i u nenulového typu → bezpečně přes String?.
            val key = (item.mediaKey as String?)?.takeIf { it.isNotBlank() } ?: row.rowId.takeIf { it.isNotBlank() } ?: return@forEach
            val at = maxOf(item.updatedAt, row.updatedAt)
            if ((out[key]?.updatedAt ?: -1L) < at) out[key] = DirectResumeStore.Mark(item.posMs, item.durMs, at)
        }
        return out
    }

    /** Dohledá díly [keys] ve feedech zdrojů schválených Dětem; YouTube mimo okno feedu jednotlivě. */
    private suspend fun resolve(kids: List<ProfileEntity>, keys: List<String>) {
        val sourceKeys = kidsSourceKeys(kids).map(KidsSourceAccess::sourceOf).toSet()
        val neededTypes = keys.mapNotNullTo(HashSet()) { TYPE_OF_PREFIX[it.substringBefore(':', "")] }
        runCatching { sourcesRepo.refresh() }
        val subscribed = sourcesRepo.sources.value.filter { it.key in sourceKeys && it.type in neededTypes }
        val have = subscribed.mapTo(HashSet()) { it.key }
        val workKeys = sourceKeys.filter { KidsSourceAccess.isWorkKey(it) && it !in have && it.substringBefore(':') in neededTypes }
        val works = workSources(workKeys)
        val wanted = keys.toHashSet()
        coroutineScope {
            (subscribed + works).map { src ->
                // Dílo (Hry a četba) celé — rozposlouchaný díl může být za oknem 50 (vzor HomeViewModel).
                async { src to runCatching { sourcesRepo.loadEpisodes(src, limit = if (src in works) 500 else 50) }.getOrDefault(emptyList()) }
            }.awaitAll()
        }.forEach { (src, episodes) ->
            episodes.forEach { ep -> ep.resumeKey?.takeIf { it in wanted && it !in resolved }?.let { resolved[it] = Resolved(ep, src) } }
        }
        val leftYt = keys.filter { it !in resolved && it.startsWith("yt:") }
        val extra = coroutineScope {
            leftYt.map { k -> async { k to runCatching { sourcesRepo.resolveYoutubeEpisode(k.removePrefix("yt:")) }.getOrNull() } }.awaitAll()
        }
        extra.forEach { (k, ep) -> if (ep != null) resolved[k] = Resolved(ep, null) }
        keys.filterTo(unresolved) { it !in resolved }
    }

    /** Schválené klíče všech dětských profilů: serverový config (čerstvý) ∪ místní kopie (záloha offline). */
    private suspend fun kidsSourceKeys(kids: List<ProfileEntity>): Set<String> {
        val local = kids.flatMap { ProfileConfig.fromJson(it.configJson).visibleForKidsSourceKeys }
        val server = coroutineScope {
            kids.map { k ->
                async {
                    runCatching { withTimeoutOrNull(5_000) { configGateway.fetchConfig(k.jellyfinUserId.ifBlank { k.profileUuid }) } }
                        .onFailure { Timber.w(it, "[Maty] config Dětí") }.getOrNull()
                }
            }.awaitAll()
        }.filterNotNull().filter { it.isNotBlank() }.flatMap { ProfileConfig.fromJson(it).visibleForKidsSourceKeys }
        return (local + server).toSet()
    }

    /** Karty děl: místní kopie, chybějící z katalogu (jen čtení — kopie v telefonu se tu nemění). */
    private suspend fun workSources(keys: List<String>): List<PodcastSource> {
        if (keys.isEmpty()) return emptyList()
        val cached = KidsWorkCache.load(prefs)
        val missing = keys.filter { it !in cached }
        val fetched = if (missing.isEmpty()) emptyList() else runCatching {
            sourcesRepo.browseCards(missing.map { SavedWorkRef(it.substringAfter(':'), "") })
        }.getOrDefault(emptyList())
        val got = missing.zip(fetched).mapNotNull { (k, c) ->
            c?.let { PodcastSource(id = "", type = k.substringBefore(':'), ref = k.substringAfter(':'), title = it.title, thumbnail = it.thumbnail) }
        }
        return keys.mapNotNull { cached[it] } + got
    }

    private companion object {
        const val DOMAIN = "playback-state"
        const val LIMIT = 20
        const val STARTED_MIN_MS = 15_000L
        val PREFIXES = setOf("yt", "rss", "ctv")
        val TYPE_OF_PREFIX = mapOf("yt" to "youtube", "rss" to "rss", "ctv" to "ctv")
    }
}
