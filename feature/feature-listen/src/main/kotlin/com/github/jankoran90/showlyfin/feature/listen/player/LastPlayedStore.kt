package com.github.jankoran90.showlyfin.feature.listen.player

import android.content.Context
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Katalog #25 OP1 (tester P1: mini přehrávač jen na Domů, dokud nic nehraje): naposledy přehrávaná položka —
 * mini přehrávač ji ukáže i po studeném startu appky, na všech záložkách. Kniha ([itemId] bez [episode]) nebo
 * díl ([episode] s celou identitou, i přímou adresou RSS / YouTube). Per profil, jen v telefonu.
 */
data class LastPlayed(
    /** ABS id knihy (nebo pořadu u ABS dílu). */
    val itemId: String?,
    /** Díl (fronta, RSS, YouTube); null = audiokniha. */
    val episode: QueuedEpisode?,
    val title: String,
    val author: String?,
    val narrator: String?,
    val coverUrl: String?,
    /** Kniha hrála pod Matyho účtem (police Pokračovat děti). */
    val asKid: Boolean = false,
) {
    /** Druhý řádek mini přehrávače: „Autor · čte X“ u knihy (i audioknihy z YouTube, N96), název pořadu u dílu. */
    val subtitle: String?
        get() = episode?.book?.credits ?: if (episode != null) {
            episode.podcastTitle?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) } ?: author
        } else {
            listOfNotNull(author?.takeIf { it.isNotBlank() }, narrator?.takeIf { it.isNotBlank() }?.let { "čte $it" })
                .joinToString(" · ").ifBlank { null }
        }
}

@Singleton
class LastPlayedStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("slovo_last_played", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun load(profileUuid: String): LastPlayed? = runCatching {
        prefs.getString(key(profileUuid), null)?.let { gson.fromJson(it, LastPlayed::class.java) }
            // Gson obchází konstruktor → poškozený / starý zápis bez názvu nebo identity zahodit.
            ?.takeIf { it.title.isNotBlank() && (it.itemId != null || it.episode != null) }
    }.onFailure { Timber.w(it, "[Listen] poslední položku nejde načíst") }.getOrNull()

    fun save(profileUuid: String, value: LastPlayed) {
        runCatching { prefs.edit().putString(key(profileUuid), gson.toJson(value)).apply() }
    }

    fun clear(profileUuid: String) {
        prefs.edit().remove(key(profileUuid)).apply()
    }

    private fun key(uuid: String) = "last_$uuid"
}
