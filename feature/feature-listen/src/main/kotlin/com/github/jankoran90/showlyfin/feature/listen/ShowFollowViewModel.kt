package com.github.jankoran90.showlyfin.feature.listen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.data.uploader.PodcastSourcesRepository
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * DP1 (katalog #20, 2026-12-18): „Sledovat" v hlavičce detailu pořadu (RSS, YouTube, ČT).
 * Sledovaný pořad = zdroj v PodcastSourcesRepository (`type:ref`). Sledovat smí jen dospělý profil
 * (dětem zdroje schvaluje rodič, stejně jako PodcastsViewModel.canFollow). Prémiový zdroj rodiny
 * (NaVýbornou) se odebrat nedá.
 */
@HiltViewModel
class ShowFollowViewModel @Inject constructor(
    private val sourcesRepo: PodcastSourcesRepository,
    private val profiles: ProfileRepository,
) : ViewModel() {

    /**
     * Prohlídka 2026-12-19: jen zdroje tohoto profilu (vlastní, rodinné, sdílené) — stejný filtr jako Správce
     * zdrojů. Serverový seznam je globální; bez filtru by cizí soukromý pořad vypadal „sledovaný“ a
     * Přestat sledovat by ho smazal celé rodině.
     */
    val sources: StateFlow<List<PodcastSource>> =
        combine(sourcesRepo.sources, profiles.activeProfile, profiles.activeConfig, ::mine)
            .stateIn(viewModelScope, SharingStarted.Eagerly, mine(sourcesRepo.sources.value, profiles.activeProfile.value, profiles.activeConfig.value))

    private fun mine(
        srcs: List<PodcastSource>,
        active: com.github.jankoran90.showlyfin.core.data.entity.ProfileEntity?,
        cfg: com.github.jankoran90.showlyfin.core.domain.ProfileConfig,
    ): List<PodcastSource> =
        srcs.filter { it.addedBy.isNullOrBlank() || it.addedBy == active?.profileUuid || it.key in cfg.sharedSourceKeys }

    /** Sledovat smí jen ověřeně dospělý profil; živě (profil se po studeném startu načítá). */
    val canFollowState: StateFlow<Boolean> = profiles.activeProfile
        .map { sourcesRepo.isConfigured && it?.isAdmin == true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, canFollow())

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    fun myProfileUuid(): String? = profiles.activeProfile.value?.profileUuid

    fun canFollow(): Boolean = sourcesRepo.isConfigured && profiles.activeProfile.value?.isAdmin == true

    fun sourceOf(list: List<PodcastSource>, type: String, ref: String): PodcastSource? =
        list.firstOrNull { it.type == type && it.ref == ref }

    fun follow(type: String, ref: String, title: String, thumbnail: String?, onDone: (Boolean) -> Unit = {}) {
        if (!canFollow() || _busy.value) return
        viewModelScope.launch {
            _busy.value = true
            // Revize prohlídky P2: pořad, který na serveru už je pod jiným dospělým (dřív sdílený, pak odebraný),
            // server znovu nepřidá — vrátí se sdílením MNĚ, jinak by „Sledovat“ hlásilo úspěch a nic se nestalo.
            val me = profiles.activeProfile.value
            val existing = sourcesRepo.sources.value.firstOrNull { it.type == type && it.ref == ref }
            val ok = if (existing != null && me != null && !existing.addedBy.isNullOrBlank() && existing.addedBy != me.profileUuid) {
                runCatching {
                    profiles.updateConfig(me.id) { cfg -> cfg.copy(sharedSourceKeys = cfg.sharedSourceKeys + existing.key) }
                    true
                }.getOrDefault(false)
            } else sourcesRepo.add(type, ref, title, thumbnail, me?.profileUuid)
            _busy.value = false
            onDone(ok)
        }
    }

    fun unfollow(source: PodcastSource, onDone: (Boolean) -> Unit = {}) {
        if (!canFollow() || source.premium || _busy.value) return
        viewModelScope.launch {
            _busy.value = true
            // Prohlídka P2: pořad, který mi sdílel jiný dospělý, se jen přestane sdílet MNĚ — dřív se smazal celé
            // rodině i majiteli. Vlastní a starý společný (bez majitele) se maže jako dřív (dialog to říká).
            val me = profiles.activeProfile.value
            val sharedToMe = !source.addedBy.isNullOrBlank() && source.addedBy != me?.profileUuid
            val ok = if (sharedToMe && me != null) runCatching {
                profiles.updateConfig(me.id) { cfg -> cfg.copy(sharedSourceKeys = cfg.sharedSourceKeys - source.key) }
                true
            }.getOrDefault(false) else sourcesRepo.remove(source.id)
            _busy.value = false
            onDone(ok)
        }
    }
}
