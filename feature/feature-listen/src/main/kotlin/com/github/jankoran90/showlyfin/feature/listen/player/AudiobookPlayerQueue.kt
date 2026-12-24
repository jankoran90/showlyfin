package com.github.jankoran90.showlyfin.feature.listen.player

import com.github.jankoran90.showlyfin.data.abs.AbsPreferences
import com.github.jankoran90.showlyfin.data.uploader.model.ytSafeThumbnail
import org.json.JSONArray
import org.json.JSONObject

// Fronta epizod (perzistence + čisté list-operace) — vyříznuto z AudiobookPlayerConnection (anti-monolit).
// Bez coroutine/controlleru: JSON (de)serializace fronty jako top-level `internal`, list-operace jako
// extension nad Connection (přístup k internal _queue/currentEpisode/prefs). Přehrávací jádro (playBook/
// playDirect/startEpisode/onPlaybackEnded) zůstává v Connection.

/**
 * PROFIL (2026-08-16) — fronta PER PROFIL ([AbsPreferences.queueJsonFor]). [isDefaultProfile] řeší
 * jednorázovou migraci: profil Honza (dřív jediný uživatel appky) měl frontu v LEGACY globálním
 * slotu ([AbsPreferences.queueJson]) — dokud nemá vlastní per-profil záznam, čte se odtud. Nel/Děti
 * legacy slot NEDĚDÍ (nikdy neměly frontu, začínají čisté).
 */
internal fun loadPersistedQueue(prefs: AbsPreferences, profileUuid: String, isDefaultProfile: Boolean): List<QueuedEpisode> {
    if (!prefs.persistQueue) return emptyList()
    val scoped = prefs.queueJsonFor(profileUuid)
    val json = (if (scoped.isNotBlank()) scoped else if (isDefaultProfile) prefs.queueJson else "")
        .ifBlank { return emptyList() }
    return runCatching {
        val arr = JSONArray(json)
        // Katalog #25 OP3: dvojité položky ze starší fronty se při načtení sloučí.
        dedupQueue((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val directObj = o.optJSONObject("direct")
            QueuedEpisode(
                itemId = o.getString("itemId"),
                episodeId = o.getString("episodeId"),
                title = o.optString("title"),
                // 2026-12-18: YouTube díl bez obalu / s mrtvým maxres náhledem (404) → hqdefault z `yt:<id>`.
                coverUrl = queuedCover(o.getString("episodeId"), if (o.isNull("coverUrl")) null else o.optString("coverUrl").takeIf { it.isNotBlank() }),
                guest = if (o.isNull("guest")) null else o.optString("guest").takeIf { it.isNotBlank() },
                description = if (o.isNull("description")) null else o.optString("description").takeIf { it.isNotBlank() },
                podcastTitle = if (o.isNull("podcastTitle")) null else o.optString("podcastTitle").takeIf { it.isNotBlank() },
                direct = directObj?.let {
                    DirectAudio(
                        url = it.optString("url"),
                        durationSec = it.optDouble("durationSec", 0.0),
                        author = if (it.isNull("author")) null else it.optString("author").takeIf { a -> a.isNotBlank() },
                    )
                }?.takeIf { it.url.isNotBlank() },
                bookPart = o.optBoolean("bookPart", false),
                bookId = if (o.isNull("bookId")) null else o.optString("bookId").takeIf { it.isNotBlank() },
                bookChapter = o.optInt("bookChapter", 0),
                bookChapters = o.optInt("bookChapters", 0),
                // N96 (revize): kniha dílu přežije restart appky (mini přehrávač ve frontě „Autor · čte X“).
                book = o.optJSONObject("book")?.let { b ->
                    fun str(k: String) = if (b.isNull(k)) null else b.optString(k)
                    EpisodeBook.of(str("title"), str("author"), str("narrator"), str("ref"), b.optBoolean("drama"), str("cover"))
                },
            )
        }, currentId = null)
    }.getOrElse { emptyList() }
}

/** Obal položky fronty: u YouTube dílu (`yt:<id>`) spolehlivý náhled odvozený z ID videa, jinak beze změny. */
internal fun queuedCover(episodeId: String, coverUrl: String?): String? =
    if (episodeId.startsWith("yt:")) ytSafeThumbnail(episodeId.removePrefix("yt:"), coverUrl) else coverUrl

/**
 * 2026-12-18: díl spuštěný znovu (Domů › Pokračovat) už ve frontě je → dřív zůstala stará položka
 * (název kanálu místo ref, bez obalu). Teď se obnoví čerstvými daty; prázdné hodnoty nového zápisu
 * nepřepíšou známé staré. Nová položka jde na začátek jako dřív.
 */
internal fun AudiobookPlayerConnection.queueOrRefresh(episode: QueuedEpisode) {
    val q = _queue.value
    val idx = q.indexOfFirst { it.episodeId == episode.episodeId }
    if (idx < 0) { setQueue(listOf(episode) + q); return }
    val old = q[idx]
    val merged = episode.copy(
        // Slabší identita (prázdná / „offline" / název s mezerou) nepřepíše starý skutečný ref zdroje.
        itemId = if (weakItemId(episode.itemId) && !weakItemId(old.itemId)) old.itemId else episode.itemId,
        title = episode.title.ifBlank { old.title },
        coverUrl = episode.coverUrl ?: old.coverUrl,
        guest = episode.guest ?: old.guest,
        description = episode.description ?: old.description,
        podcastTitle = episode.podcastTitle ?: old.podcastTitle,
        // Síťová adresa má přednost před lokálním souborem (stažený díl) — origin pro záložky, start bez souboru.
        direct = if (old.direct?.url?.startsWith("http") == true && episode.direct?.url?.startsWith("http") != true) old.direct
        else episode.direct ?: old.direct,
        bookPart = episode.bookPart || old.bookPart,
        bookId = episode.bookId ?: old.bookId,
        bookChapter = if (episode.bookChapter > 0) episode.bookChapter else old.bookChapter,
        bookChapters = if (episode.bookChapter > 0) episode.bookChapters else old.bookChapters,
        book = episode.book ?: old.book,
    )
    if (merged != old) setQueue(q.toMutableList().also { it[idx] = merged })
}

private fun weakItemId(id: String) = id.isBlank() || id == "offline" || id.any(Char::isWhitespace)

internal fun persistQueue(prefs: AbsPreferences, profileUuid: String, queue: List<QueuedEpisode>) {
    if (!prefs.persistQueue) { prefs.setQueueJsonFor(profileUuid, ""); return }
    val arr = JSONArray()
    queue.forEach { q ->
        arr.put(
            JSONObject()
                .put("itemId", q.itemId)
                .put("episodeId", q.episodeId)
                .put("title", q.title)
                .put("coverUrl", q.coverUrl ?: JSONObject.NULL)
                .put("guest", q.guest ?: JSONObject.NULL)
                .put("description", q.description ?: JSONObject.NULL)
                .put("podcastTitle", q.podcastTitle ?: JSONObject.NULL)
                .put("bookPart", q.bookPart)
                .put("bookId", q.bookId ?: JSONObject.NULL)
                .put("bookChapter", q.bookChapter)
                .put("bookChapters", q.bookChapters)
                .put("book", q.book?.let {
                    JSONObject().put("title", it.title).put("author", it.author ?: JSONObject.NULL)
                        .put("narrator", it.narrator ?: JSONObject.NULL).put("ref", it.ref ?: JSONObject.NULL).put("drama", it.drama)
                        .put("cover", it.cover ?: JSONObject.NULL)
                } ?: JSONObject.NULL)
                .put(
                    "direct",
                    q.direct?.let {
                        JSONObject()
                            .put("url", it.url)
                            .put("durationSec", it.durationSec)
                            .put("author", it.author ?: JSONObject.NULL)
                    } ?: JSONObject.NULL,
                ),
        )
    }
    prefs.setQueueJsonFor(profileUuid, arr.toString())
}

internal fun AudiobookPlayerConnection.setQueue(list: List<QueuedEpisode>) {
    _queue.value = dedupQueue(list, currentEpisode?.episodeId)
    queueProfileUuid?.let { persistQueue(prefs, it, _queue.value) }
}

internal fun AudiobookPlayerConnection.currentIndex(): Int =
    _queue.value.indexOfFirst { it.episodeId == currentEpisode?.episodeId }

/** Přidá epizodu do fronty. [atFront] = hned ZA aktuálně hranou, jinak na konec. Bez duplicit. */
fun AudiobookPlayerConnection.enqueue(episode: QueuedEpisode, atFront: Boolean) {
    val without = _queue.value.filterNot { it.episodeId == episode.episodeId }
    if (!atFront) { setQueue(without + episode); return }
    val curIdx = without.indexOfFirst { it.episodeId == currentEpisode?.episodeId }
    setQueue(
        if (curIdx >= 0) without.toMutableList().apply { add(curIdx + 1, episode) }
        else listOf(episode) + without,
    )
}

/** BUG (2026-10-02, user „smazáním z fronty, když jsem právě přehrával, pořád visí v mini liště"):
 * odebraná PRÁVĚ NAČTENÁ epizoda dřív zmizela jen ze seznamu, přehrávač ji držel dál. Teď: hraje-li
 * a ve frontě je další → přeskoč na ni (jako ▶▶); jinak ji vysuň z přehrávače. */
fun AudiobookPlayerConnection.removeFromQueue(episodeId: String) {
    val q = _queue.value
    setQueue(q.filterNot { it.episodeId == episodeId })
    if (currentEpisode?.episodeId != episodeId) return
    val idx = q.indexOfFirst { it.episodeId == episodeId }
    val next = if (idx >= 0) q.getOrNull(idx + 1) else null
    if (state.value.isPlaying && next != null) playQueued(next) else ejectCurrent()
}

/** Domů „Ukončit poslech" (user 2026-10-02, „vykřížkováním nezmizí díl z now playing"): je-li
 * položka (epizoda dle klíče, nebo kniha dle id) načtená v přehrávači, vysuň ji i z fronty — bez
 * přechodu na další. Volat PŘED smazáním uložené pozice. */
fun AudiobookPlayerConnection.ejectIfLoaded(id: String) {
    val st = state.value
    val loaded = st.isActive &&
        (st.currentEpisodeId == id || (currentEpisode == null && st.currentItemId == id))
    if (!loaded) {
        // Revize 23. 12. (P1): po studeném startu nic načteno není, ale mini přehrávač nabízí poslední položku —
        // ukončený poslech ji musí zapomenout i tak (jinak ji ▶ pustí znovu a vrátí do Pokračovat).
        forgetLastPlayedIf(id)
        return
    }
    setQueue(_queue.value.filterNot { it.episodeId == id })
    ejectCurrent()
}

fun AudiobookPlayerConnection.clearQueue() = setQueue(emptyList())

/** Přesun položky ve frontě (drag reorder). */
fun AudiobookPlayerConnection.moveQueueItem(fromIndex: Int, toIndex: Int) {
    val q = _queue.value.toMutableList()
    if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
    q.add(toIndex, q.removeAt(fromIndex))
    setQueue(q)
}

/** Přesun epizody na začátek fronty (swipe akce). */
fun AudiobookPlayerConnection.moveToFront(episodeId: String) {
    val q = _queue.value
    val idx = q.indexOfFirst { it.episodeId == episodeId }
    if (idx > 0) moveQueueItem(idx, 0)
}

/** „Přehrát další“ (Fronta, swipe/nabídka; revize 2026-11-23): díl hned ZA právě hraný, bez něj na začátek. */
fun AudiobookPlayerConnection.moveAfterCurrent(episodeId: String) {
    if (episodeId == currentEpisode?.episodeId) return
    val q = _queue.value
    val ep = q.firstOrNull { it.episodeId == episodeId } ?: return
    val without = q.filterNot { it.episodeId == episodeId }
    val curIdx = without.indexOfFirst { it.episodeId == currentEpisode?.episodeId }
    setQueue(without.toMutableList().apply { add(if (curIdx >= 0) curIdx + 1 else 0, ep) })
}

/**
 * AMPHORA F1 (Fronta, „vyčistit přehrané“) — odebere z fronty dohrané díly. Právě načtený díl nechá
 * (o ten se stará přehrávač po dohrání). Vrací počet odebraných.
 */
fun AudiobookPlayerConnection.removeFinishedFromQueue(isFinished: (QueuedEpisode) -> Boolean): Int {
    val q = _queue.value
    val curId = currentEpisode?.episodeId
    val keep = q.filter { it.episodeId == curId || !isFinished(it) }
    if (keep.size != q.size) setQueue(keep)
    return q.size - keep.size
}
