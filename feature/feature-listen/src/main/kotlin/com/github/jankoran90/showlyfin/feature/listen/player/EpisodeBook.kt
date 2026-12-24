package com.github.jankoran90.showlyfin.feature.listen.player

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import timber.log.Timber

/**
 * N96 (user 24. 12. Ano, tester 2.0.34 P1): audiokniha z YouTube hraje jako díl pořadu — přehrávač ukazoval název
 * videa nebo kanálu a žádné „Autor · čte X“. Kniha dílu: název, autor, čtenář a dílo (`ytkniha:…`).
 */
data class EpisodeBook(
    val title: String,
    val author: String?,
    val narrator: String?,
    /** Dílo (ref zdroje `ytkniha:…`), ke kterému díl patří — Pokračovat pak otevře knihu, ne video. */
    val ref: String?,
    /** Dramatizace: [narrator] jsou herci („Hrají: …“), ne čtenář (tester 2.0.35: Mejzlík). */
    val drama: Boolean = false,
    /** N99 (tester 2.0.35): obal, který ukazoval přehrávač — Pokračovat ho vezme místo obalu z pozdějšího dohledání. */
    val cover: String? = null,
) {
    /** „Božena Němcová · čte Jiřina Bohdalová“ / „Karel Čapek · Hrají: …“; null = autor ani čtenář neznámí. */
    val credits: String?
        get() = listOfNotNull(author?.takeIf { it.isNotBlank() }, narrator?.takeIf { it.isNotBlank() }?.let { if (drama) "Hrají: $it" else "čte $it" })
            .joinToString(" · ").ifBlank { null }

    companion object {
        /** Z alba audioknihy (`/api/yt/feed` u `ytkniha:`); bez autora i čtenáře nic (zůstane díl pořadu). */
        fun of(title: String?, author: String?, narrator: String?, ref: String?, drama: Boolean = false, cover: String? = null): EpisodeBook? {
            val t = title?.trim().orEmpty()
            val a = author?.trim()?.takeIf { it.isNotEmpty() }
            val n = narrator?.trim()?.takeIf { it.isNotEmpty() }
            if (t.isEmpty() || (a == null && n == null)) return null
            return EpisodeBook(t, a, n, ref, drama && n != null, cover?.trim()?.takeIf { it.isNotEmpty() })
        }
    }
}

/**
 * Kniha dílu podle klíče dílu (`yt:<id>`), zapsaná při přehrání. Díl spuštěný odjinud (Pokračovat, obnovená fronta
 * bez knihy) ji tak dostane zpátky. Jen zobrazení a navigace — chybný záznam = jiný titulek, nic víc.
 * Malá mapa (nejvýš [MAX] dílů, nejstarší pryč), v paměti po prvním čtení.
 */
object EpisodeBookStore {
    private const val PREFS = "slovo_episode_book"
    private const val KEY = "map"
    private const val MAX = 400
    private val gson = Gson()
    @Volatile private var cache: LinkedHashMap<String, EpisodeBook>? = null
    private val _version = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Mění se po každém zápisu — karta Pokračovat se podle něj přepočítá (revize: jinak zůstal odhad z názvu). */
    val version: kotlinx.coroutines.flow.StateFlow<Int> = _version

    private fun load(context: Context): LinkedHashMap<String, EpisodeBook> = cache ?: synchronized(this) {
        cache ?: runCatching {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            val type = object : TypeToken<LinkedHashMap<String, EpisodeBook>>() {}.type
            raw?.let { gson.fromJson<LinkedHashMap<String, EpisodeBook>>(it, type) }
                // Gson obchází konstruktor → záznam bez názvu zahodit.
                ?.filterValues { it != null && !it.title.isNullOrBlank() }?.let { LinkedHashMap(it) }
        }.onFailure { Timber.w(it, "[N96] knihy dílů nejde načíst") }.getOrNull().orEmpty().let { LinkedHashMap(it) }
            .also { cache = it }
    }

    @Volatile private var warming = false

    /**
     * N101 (revize 2.0.35): první čtení mapy (JSON ze SharedPreferences) mimo hlavní vlákno — po načtení se zvedne
     * [version] a karty Pokračovat se přepočítají. Volá Domů při startu; další volání nic nedělají.
     */
    fun warm(context: Context) {
        if (cache != null || warming) return
        warming = true
        val app = context.applicationContext
        Thread({ load(app); _version.value++ }, "episode-book-warm").start()
    }

    /** Pro UI: bez čtení z disku na hlavním vlákně — mapa ještě není v paměti → null a načte se na pozadí ([warm]). */
    fun peek(context: Context, episodeKey: String?): EpisodeBook? {
        if (cache == null) { warm(context); return null }
        return get(context, episodeKey)
    }

    fun get(context: Context, episodeKey: String?): EpisodeBook? =
        episodeKey?.takeIf { it.isNotBlank() }?.let { k -> synchronized(this) { load(context)[k] } }

    fun put(context: Context, episodeKey: String, book: EpisodeBook) {
        if (episodeKey.isBlank()) return
        val json = synchronized(this) {
            val map = load(context)
            if (map[episodeKey] == book) return
            map.remove(episodeKey)
            map[episodeKey] = book
            while (map.size > MAX) map.remove(map.keys.first())
            gson.toJson(map)
        }
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply() }
        _version.value++
    }
}

/**
 * Díl s knihou: vlastní (zapíše se pro příště), jinak dohledaná podle klíče dílu. [shownCover] = obal v přehrávači;
 * kniha si ho zapamatuje (N99), ať Pokračovat ukazuje obal hrané verze, ne co zrovna vrátí katalog.
 */
internal fun QueuedEpisode.withBook(context: Context, shownCover: String? = coverUrl): QueuedEpisode {
    if (direct == null) return this
    val cover = shownCover?.takeIf { it.isNotBlank() }
    val own = book ?: EpisodeBookStore.get(context, episodeId) ?: return this
    val b = if (cover != null && own.cover != cover) own.copy(cover = cover) else own
    if (book != null || b !== own) EpisodeBookStore.put(context, episodeId, b)
    return copy(book = b)
}
