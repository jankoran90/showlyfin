package com.github.jankoran90.showlyfin.feature.listen.kids

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.SavedWorkRef

/**
 * Karty děl z Hry a četba, která Matymu přidal rodič v Matyho polici (user 2026-12-15 17:09): klíč `typ:ref` →
 * zdroj s názvem a obalem z `/api/prochazet/karty`. Kopie v preferencích (řádek `klíč\tnázev\tobal`), ať karta
 * v Poslechu zůstane i offline — plní ji obrazovka Poslechu i synchronizace na pozadí ([KidsOfflineSync]).
 */
object KidsWorkCache {
    private const val PREF = "kids_work_sources"

    fun load(prefs: SharedPreferences): Map<String, PodcastSource> =
        prefs.getString(PREF, null).orEmpty().lines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 3 || ':' !in p[0]) return@mapNotNull null
            p[0] to PodcastSource(id = "", type = p[0].substringBefore(':'), ref = p[0].substringAfter(':'), title = p[1], thumbnail = p[2].ifBlank { null })
        }.toMap()

    /** Dotáhne karty [keys] ze serveru a přidá je ke kopii; vrací celou kopii. Chyba sítě → výjimka. */
    suspend fun fetch(prefs: SharedPreferences, repo: PodcastSourcesRepository, keys: Collection<String>): Map<String, PodcastSource> {
        val list = keys.toList()
        if (list.isEmpty()) return load(prefs)
        val cards = repo.browseCards(list.map { SavedWorkRef(it.substringAfter(':'), "") })
        val got = list.zip(cards).mapNotNull { (k, c) ->
            c?.let { k to PodcastSource(id = "", type = k.substringBefore(':'), ref = k.substringAfter(':'), title = it.title, thumbnail = it.thumbnail) }
        }.toMap()
        val all = load(prefs) + got
        prefs.edit().putString(PREF, all.values.joinToString("\n") {
            listOf(it.key, it.title, it.thumbnail.orEmpty()).joinToString("\t") { s -> s.replace('\t', ' ').replace('\n', ' ') }
        }).apply()
        return all
    }
}
