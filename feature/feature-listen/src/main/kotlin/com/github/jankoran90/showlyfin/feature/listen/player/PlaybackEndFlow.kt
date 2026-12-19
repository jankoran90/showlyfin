package com.github.jankoran90.showlyfin.feature.listen.player

import com.github.jankoran90.showlyfin.feature.listen.service.AudiobookPlayerService
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/*
 * Úklid 2026-12-19 (prohlídka Slova): dohrání položky (označení, fronta, pokračování), vyčleněno ze spojení.
 * Chování beze změny.
 */

/**
 * Konec přehrávání podcast epizody. Dle nastavení: označ dokončenou, smaž stažení, přehraj
 * další z fronty / pokračuj dalšími epizodami podcastu. U audioknihy ([currentEpisode] == null)
 * frontu/auto-advance neřešíme (knihy nemají), jen OFFLINE dohrání zapíšeme lokálně (viz níže).
 */
internal fun AudiobookPlayerConnection.onPlaybackEnded() {
    if (advancing) return
    // Prohlídka (P2): user už mezitím zvolil jiný díl a jeho síťový start běží → dohrání starého ho nepřebije.
    if (episodeStartJob?.isActive == true) return
    // Revize 2.0.5: profil se už přepnul a zastavení ještě nedoběhlo → dohrání patří starému posluchači
    // (stejná pojistka jako [pushState]); nezapisovat ho novému účtu ani nesahat na jeho frontu.
    val activeUuid = profileRepository.activeProfile.value?.profileUuid?.takeIf { it.isNotBlank() }
    if (queueProfileUuid != null && activeUuid != null && activeUuid != queueProfileUuid) return
    listenItemNow()?.let(listenStats::markFinished)
    val ended = currentEpisode
    if (ended == null) {
        // Audiokniha (ne epizoda) dohrána offline — server o tom neví (offline session nemá
        // periodický sync), zapiš lokálně, ať appka nezůstane myslet, že je rozposlouchaná od
        // začátku (viz [pushState] výše, stejný vzor).
        val itemId = _state.value.currentItemId
        val extras = controller?.currentMediaItem?.mediaMetadata?.extras
        // I při serverové session (viz [pushState]) — výpadek sítě by jinak dohrání ztratil.
        // Matyho účet (asKid) ne — lokální index patří dospělému (prohlídka P0).
        if (localBookProgress && !itemId.isNullOrBlank()) {
            val durSec = extras?.getDouble(AudiobookPlayerService.KEY_DURATION_SEC) ?: 0.0
            audiobookDownloads.updateLocalProgress(itemId, durSec, isFinished = true)
        }
        return
    }
    advancing = true
    currentEpisode = null

    // ABS-specifické operace jen u ABS epizod (RSS/YT `direct` nemá ABS server stav ani stažení).
    if (ended.direct == null) {
        if (prefs.autoMarkFinished) {
            scope.launch { repo.setEpisodeFinished(ended.itemId, ended.episodeId, true) }
        }
        if (prefs.deleteDownloadAfterFinish && downloads.localFile(ended.episodeId) != null) {
            downloads.delete(ended.episodeId)
        }
    } else {
        // L2b: direct epizoda dohraná → označ poslechnuto (Domů dohrané filtruje přes isFinished).
        // Dřív `clear()` = značka „poslechnuto" zmizela (Codex sweep 2026-10-12).
        resumeStore.markFinished(ended.episodeId)
    }

    // Sleep „do konce epizody" → zastav, nepokračuj.
    if (sleepEndOfEpisode) {
        sleepEndOfEpisode = false
        _state.update { it.copy(sleepAtEnd = false) }
        advancing = false
        return
    }
    // Dohraná epizoda přirozeně odejde z fronty; další = ta, co byla hned za ní.
    val q = _queue.value
    val endedIdx = q.indexOfFirst { it.episodeId == ended.episodeId }
    val next = if (endedIdx >= 0) q.getOrNull(endedIdx + 1) else q.firstOrNull()
    setQueue(q.filterNot { it.episodeId == ended.episodeId })

    if (!prefs.autoAdvanceQueue) { advancing = false; return }

    if (next != null) {
        // Sjednocené spuštění (ABS i RSS/YT). currentEpisode je teď null → případný další
        // STATE_ENDED během přepnutí se v onPlaybackEnded zahodí; startEpisode nastaví nový.
        startEpisode(next)
        advancing = false
        return
    }

    // Fronta prázdná → volitelně pokračuj další nepřehranou epizodou téhož podcastu (jen ABS;
    // RSS/YT nemá serverový seznam navazujících epizod).
    if (ended.direct == null && prefs.continuePodcastAfterQueue) {
        val gen = ++startGen
        scope.launch {
            val detail = runCatching { repo.getPodcastDetail(ended.itemId) }.getOrNull()
            val nextEp = detail?.episodes?.firstOrNull { !it.isFinished && it.id != ended.episodeId }
            if (nextEp != null) {
                val q = QueuedEpisode(nextEp.itemId, nextEp.id, nextEp.title, ended.coverUrl, nextEp.guest, nextEp.description, detail.podcast.title)
                runCatching { repo.startEpisodePlayback(nextEp.itemId, nextEp.id) }
                    // Prohlídka (P1): mezitím jiný start / profil / vymazání → nepřebíjet.
                    .onSuccess { pb -> if (gen == startGen) playBook(pb, fromStart = false, episode = q, itemId = nextEp.itemId) }
                    .onFailure { Timber.w(it, "[Listen] pokračování podcastu selhalo") }
            }
            advancing = false
        }
        return
    }
    advancing = false
}
