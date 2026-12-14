package com.github.jankoran90.showlyfin.feature.listen.player

import android.content.Context
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Oblíbené díly (user 2026-12-14 19:25: „ikonku srdíčka vpravo, ať si můžu oblíbit nějaký díl“; 19:26: „sekci, kde
 * uvidím, co jsou moje oblíbené“). Celý díl ([QueuedEpisode] i s přímou audio adresou) → pustí se odkudkoli bez
 * dohledávání. Ukládá se per profil v telefonu (nejnovější první).
 */
@Singleton
class FavoriteEpisodesStore @Inject constructor(
    @ApplicationContext context: Context,
    profileRepository: ProfileRepository,
) {
    private val prefs = context.getSharedPreferences("slovo_favorite_episodes", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val type = object : TypeToken<List<QueuedEpisode>>() {}.type
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var profileKey: String? = null

    private val _favorites = MutableStateFlow<List<QueuedEpisode>>(emptyList())
    val favorites: StateFlow<List<QueuedEpisode>> = _favorites.asStateFlow()

    init {
        scope.launch {
            profileRepository.activeProfile
                .map { it?.profileUuid?.takeIf { uuid -> uuid.isNotBlank() } }
                .distinctUntilChanged()
                .collect { key ->
                    // Revize P1: klíč profilu a jeho seznam měň naráz se zápisem (toggle je @Synchronized na tomtéž
                    // zámku) — jinak by toggle mezi nimi uložil seznam předchozího profilu pod nový.
                    val loaded = key?.let(::load).orEmpty()
                    synchronized(this@FavoriteEpisodesStore) {
                        profileKey = key
                        _favorites.value = loaded
                    }
                }
        }
    }

    private fun load(key: String): List<QueuedEpisode> = runCatching {
        prefs.getString("p:$key", null)?.let { gson.fromJson<List<QueuedEpisode>>(it, type) }.orEmpty()
    }.onFailure { Timber.w(it, "[OBLIBENE] čtení selhalo") }.getOrDefault(emptyList())

    fun isFavorite(episodeId: String?): Boolean = episodeId != null && _favorites.value.any { it.episodeId == episodeId }

    /** Přidá / odebere díl; vrací true = teď je oblíbený. */
    @Synchronized
    fun toggle(ep: QueuedEpisode): Boolean {
        val key = profileKey ?: return false
        val exists = _favorites.value.any { it.episodeId == ep.episodeId }
        val list = if (exists) _favorites.value.filterNot { it.episodeId == ep.episodeId } else listOf(ep) + _favorites.value
        _favorites.value = list
        prefs.edit().putString("p:$key", gson.toJson(list)).apply()
        return !exists
    }

    fun remove(episodeId: String) {
        _favorites.value.firstOrNull { it.episodeId == episodeId }?.let { toggle(it) }
    }
}
