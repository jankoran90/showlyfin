package com.github.jankoran90.showlyfin.feature.listen.player

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * Katalog #25 OP1 (tester P1): mini přehrávač i po studeném startu appky — pamatuje se naposledy přehrávaná
 * položka (per profil, [LastPlayedStore]). Vyčleněno ze spojení (anti-monolit).
 */

/** Sleduje stav přehrávače a při změně hrané položky ji zapíše jako poslední (jen položky spuštěné appkou). */
internal fun AudiobookPlayerConnection.trackLastPlayed() {
    scope.launch {
        state
            .map { s ->
                // Převzetí jinou cestou (Android Auto) identitu zahodí → nic se nezapíše (viz dropForeignItem).
                if (!s.isActive || s.title.isBlank() || (s.currentItemId == null && s.currentEpisodeId == null)) null
                else listOf(s.currentItemId, s.currentEpisodeId, s.title, s.author, s.narrator, s.coverUrl)
            }
            .distinctUntilChanged()
            .collect { key ->
                if (key == null) return@collect
                val uuid = queueProfileUuid ?: return@collect
                val s = state.value
                val ep = currentEpisode?.takeIf { it.episodeId == s.currentEpisodeId }
                // Díl bez známé identity fronty (nemá jak se znovu pustit) se nepamatuje.
                if (s.currentEpisodeId != null && ep == null) return@collect
                val last = LastPlayed(
                    itemId = s.currentItemId,
                    episode = ep,
                    title = s.title,
                    author = s.author,
                    narrator = s.narrator,
                    coverUrl = s.coverUrl ?: ep?.coverUrl,
                    asKid = ep == null && playingAsKid,
                )
                if (last != _lastPlayed.value) {
                    _lastPlayed.value = last
                    lastPlayedStore.save(uuid, last)
                }
            }
    }
}

/** Ukončený poslech / vymazaná fronta → mini přehrávač poslední položku už nenabízí. */
internal fun AudiobookPlayerConnection.forgetLastPlayed() {
    if (_lastPlayed.value == null) return
    _lastPlayed.value = null
    queueProfileUuid?.let { lastPlayedStore.clear(it) }
}

/** Zapomene poslední položku, je-li to kniha / díl [id] (ukončený poslech mimo načtený přehrávač). */
internal fun AudiobookPlayerConnection.forgetLastPlayedIf(id: String) {
    val last = _lastPlayed.value ?: return
    val matches = last.episode?.episodeId == id || (last.episode == null && last.itemId == id)
    if (matches) forgetLastPlayed()
}

/**
 * Katalog #25 OP2 („obal se ukáže hned“): před síťovým startem položky ukaž v přehrávači její název a obal,
 * dokud nic nehraje. Hrající položku nepřepisuje (tu přepíše až skutečný start).
 */
fun AudiobookPlayerConnection.preview(title: String, author: String?, narrator: String?, coverUrl: String?, book: EpisodeBook? = null) {
    if (state.value.isActive) return
    _state.update { it.copy(title = title, author = author, narrator = narrator, book = book, coverUrl = coverUrl) }
}

/** Náhled [preview] bez skutečného startu (selhal) → prázdný přehrávač; hrající / načtenou položku nechá. */
fun AudiobookPlayerConnection.clearPreviewIfIdle(title: String) {
    val s = state.value
    if (s.isActive || s.title != title) return
    _state.update { it.copy(title = "", author = null, narrator = null, book = null, coverUrl = null) }
}
