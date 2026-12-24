package com.github.jankoran90.showlyfin.feature.listen

import com.github.jankoran90.showlyfin.feature.listen.player.enqueue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.data.entity.ProfileEntity
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.data.abs.AbsPreferences
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.toAudiobook
import com.github.jankoran90.showlyfin.data.uploader.AudiobookOwnershipRepository
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.UploaderRemoteDataSource
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.data.uploader.model.SourceEpisode
import com.github.jankoran90.showlyfin.data.uploader.youtubeVideoUrl
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.DirectAudio
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.github.jankoran90.showlyfin.feature.listen.player.ejectIfLoaded
import com.github.jankoran90.showlyfin.core.domain.resume.LastPlaybackMode
import com.github.jankoran90.showlyfin.feature.listen.player.PlaybackMode
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode
import com.github.jankoran90.showlyfin.feature.listen.player.choosePlaybackResume
import com.github.jankoran90.showlyfin.feature.listen.player.isNearEnd
import com.github.jankoran90.showlyfin.feature.listen.ui.PodcastEpisodeSeriesGrouping
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Named
import com.github.jankoran90.showlyfin.feature.listen.HomeViewModel.ContinueItem

/**
 * Rozposlouchané direct díly (RSS / YouTube / ČT) pro Domů — z [HomeViewModel] (úklid 2026-12-19, soubor
 * přes tvrdý strop). Chování beze změny: audio a video značky, dětský whitelist, díla z Matyho police.
 */
internal class HomeContinueEpisodes(
    private val directResume: DirectResumeStore,
    private val videoResume: com.github.jankoran90.showlyfin.core.domain.resume.VideoResumeStore,
    private val sourcesRepo: PodcastSourcesRepository,
    private val profileRepository: ProfileRepository,
    private val seriesRules: com.github.jankoran90.showlyfin.feature.listen.player.SeriesRuleStore,
    private val prefs: android.content.SharedPreferences,
    /** N99: obal, který ukazoval přehrávač u dílu YouTube knihy (podle klíče dílu), jinak null. */
    private val playedCover: (String) -> String? = { null },
) {
    /**
     * Rozposlouchané direct epizody → dohledané přes feedy zdrojů (stejný join jako CRUISE Android Auto).
     * User (2026-08-16 13:36, „nacita se pokazde 6-10s, chci to hned") — dřív se feedy VŠECH zdrojů
     * natahovaly jedna po druhé ([forEach]) jen kvůli pár markům; teď (1) přeskočí zdroje typu, co v
     * markách vůbec není (`rss:`/`yt:`/`ctv:` prefix klíče), (2) zbylé natáhne SOUBĚŽNĚ ([async]) —
     * čas se zkrátí z „součet všech zdrojů" na „nejpomalejší jeden zdroj".
     */
    suspend fun load(): List<ContinueItem.Episode> {
        // User (2026-08-16, „doposlouchané zmizí z Domů") — od té doby, co [DirectResumeStore] mark
        // při dohrání NEMAŽE (jen ho nechá na isFinished), musí Domů dohrané výslovně vyfiltrovat.
        val audioMarks = directResume.marks.value.filterValues { !it.isFinished }
        // BUG (2026-09-05, user „Hotové taky zmizí z Domů" — Cukrfree #99/#93 zůstávaly viset i
        // doposlechnuté): video store SE MÁ sám smazat těsně před koncem, ale spoléhat na to
        // výhradně je křehké (viz [choosePlaybackResume] `isNearEnd` dokumentace) — defenzivně
        // vyfiltruj i video marky těsně u konce, stejná parita jako audio `!it.isFinished`.
        val videoMarks = videoResume.marks.value.filterValues { !it.isNearEnd() }
        val keys = audioMarks.keys + videoMarks.keys
        if (keys.isEmpty()) return emptyList()
        sourcesRepo.refresh()
        // Klíč markay má prefix "yt:"/"rss:"/"ctv:" ([DirectResumeStore]), ale PodcastSource.type je
        // "youtube"/"rss"/"ctv" (viz [SourceCard]) — NEJSOU stejné stringy, nutná explicitní mapa.
        val neededTypes = keys.mapNotNullTo(mutableSetOf()) {
            when (it.substringBefore(':', missingDelimiterValue = "")) {
                "yt" -> "youtube"
                "rss" -> "rss"
                "ctv" -> "ctv"
                else -> null
            }
        }
        // User (2026-08-16 13:49, „nech zobrazit Domů i dětem") — dětský profil smí dohledávat jen
        // zdroje, co mu admin schválil (stejná whitelist jako [KidsListenContent]), jinak by Domů
        // ukázalo epizody z dospěláckých zdrojů, co dítě jinde v appce vůbec nevidí.
        val active = profileRepository.activeProfile.value
        // Dítě: celé schválené zdroje + zdroje se schválenou SÉRIÍ (user 2026-10-12: rozposlouchané
        // Ďábelské káry z Na výbornou se na Domů neobjevily — dřív se bral jen celý zdroj `type:ref`).
        val kidsKeys = if (active?.isAdmin == false) profileRepository.activeConfig.value.visibleForKidsSourceKeys else null
        val kidsSeriesSlugs = kidsKeys.orEmpty()
            .mapNotNull { PodcastEpisodeSeriesGrouping.parseSeriesKey(it) }
            .groupBy({ it.sourceKey }, { it.slug })
        // Rodičovská správa (2026-11-19): i jednotlivě schválené díly (`type:ref#ep:id|Název`).
        val kidsEpisodeIds = kidsKeys.orEmpty().mapNotNull { KidsSourceAccess.parseEpisodeKey(it) }
            .groupBy({ it.sourceKey }, { it.episodeId })
        fun kidsAllowed(src: PodcastSource, ep: SourceEpisode): Boolean {
            if (kidsKeys == null || src.key in kidsKeys) return true
            if (ep.id in kidsEpisodeIds[src.key].orEmpty()) return true
            // 2026-10-13: i ČT řada / číslovaný díl / ruční kniha (dřív jen prefix → Po jedné stopě dětem na Domů chyběla).
            val slug = SeriesResolver.seriesSlug(seriesRules, src.key, src.title, ep.title, ep.seriesTitle)
            return slug != null && slug in kidsSeriesSlugs[src.key].orEmpty()
        }
        val subscribed = sourcesRepo.sources.value
            .filter { it.type in neededTypes }
            .filter { kidsKeys == null || it.key in kidsKeys || it.key in kidsSeriesSlugs || it.key in kidsEpisodeIds }
        // User 2026-12-16 („kluk nevidí na Domů rozposlouchané ty nové"): díla z Matyho police (Hry a četba,
        // `youtube:ytkniha:…`) nejsou mezi odebíranými zdroji → Domů je nehledalo. Zdroj z kopie karet (KidsWorkCache).
        val workSources = if (kidsKeys == null) emptyList() else {
            val have = subscribed.mapTo(HashSet()) { it.key }
            com.github.jankoran90.showlyfin.feature.listen.kids.KidsWorkCache.load(prefs)
                .filter { (k, src) -> k in kidsKeys && KidsSourceAccess.isWorkKey(k) && k !in have && src.type in neededTypes }
                .values.toList()
        }
        val relevant = subscribed + workSources
        val byKey = coroutineScope {
            relevant
                // Dílo (Hry a četba) celé — rozposlouchaný díl může být za oknem 50 (revize 2026-12-16).
                .map { src -> async { src to runCatching { sourcesRepo.loadEpisodes(src, limit = if (src in workSources) 500 else 50) }.getOrDefault(emptyList()) } }
                .awaitAll()
        }.fold(HashMap<String, Pair<SourceEpisode, PodcastSource>>()) { acc, (src, episodes) ->
            episodes.filter { kidsAllowed(src, it) }.forEach { ep -> ep.resumeKey?.let { acc[it] = ep to src } }
            acc
        }
        // BUG (2026-09-04, user „starší díl se nezobrazí na kartě/Domů, chci plnou podporu"): epizoda
        // starší než normálně načtené okno (`loadEpisodes` limit) chybí v `byKey` úplně a tiše zmizí
        // z Domů. Fallback: dohledej metadata JEN pro takové marky (drahé, ale málo jich najednou —
        // pár rozposlouchaných věcí, ne procházení). SLOVO-KIDS-EPISODE: dětský profil NE — fallback
        // nezná/neobchází schválené zdroje, video by mohlo být z nepovoleného kanálu.
        val isKids = active?.isAdmin == false
        val missingYt = keys.filter { it !in byKey && !isKids && it.startsWith("yt:") }
        val resolvedExtra = if (missingYt.isEmpty()) emptyMap() else coroutineScope {
            missingYt.map { key ->
                async { key to sourcesRepo.resolveYoutubeEpisode(key.removePrefix("yt:")) }
            }.awaitAll()
        }.mapNotNull { (key, ep) -> ep?.let { key to it } }.toMap()
        // ADAPT (2026-09-04, user „ať nezáleží, jestli audio nebo video, vždy pokračování tam, kde se
        // přestalo dál"): vyhrává POKROČILEJŠÍ pozice mezi audio/video markem, ne poslední zápis.
        return keys.mapNotNull { key ->
            val found = byKey[key]?.first ?: resolvedExtra[key] ?: return@mapNotNull null
            // N99 (tester 2.0.35): katalog vrací u knihy pokaždé jiný obal (jiná verze, socha, portrét) →
            // karta, fronta i spuštění z Pokračovat berou obal, který ukazoval přehrávač při hraní.
            val ep = playedCover(key)?.let { found.copy(imageUrl = it) } ?: found
            val sourceType = byKey[key]?.second?.type ?: "youtube"
            // 2026-12-18: díl z nesledovaného kanálu (Pod cylindrem) — ref = ID kanálu z `/yt_video_info`.
            val sourceRef = byKey[key]?.second?.ref ?: ep.sourceKey?.substringAfter(':') ?: ""
            val sourceTitle = byKey[key]?.second?.title ?: ep.subtitle ?: "YouTube"
            val vm = videoMarks[key]
            val am = audioMarks[key]
            val choice = choosePlaybackResume(am?.posMs, am?.durMs, false, vm?.posMs, vm?.durMs, am?.updatedAt ?: 0L, vm?.updatedAt ?: 0L) ?: return@mapNotNull null
            val updatedAt = if (choice.mode == PlaybackMode.VIDEO) vm?.updatedAt ?: 0L else am?.updatedAt ?: 0L
            val durMs = choice.durMs.takeIf { it > 0 } ?: (ep.durationSec * 1000).toLong()
            val progress = if (durMs > 0) (choice.posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
            // BUG (2026-09-29): audio i video mark jsou JEDNA sdílená pozice (viz [LastPlaybackMode]) —
            // `choice.mode` byl vždy VIDEO (remíza). Režim = kdo naposled zapsal; neznámo = poslech.
            val mode = if (LastPlaybackMode.get(prefs, key) == LastPlaybackMode.VIDEO) PlaybackMode.VIDEO else PlaybackMode.AUDIO
            ContinueItem.Episode(sourceType, sourceRef, sourceTitle, ep, progress, updatedAt, mode, choice.posMs, durMs)
        }
    }
}
