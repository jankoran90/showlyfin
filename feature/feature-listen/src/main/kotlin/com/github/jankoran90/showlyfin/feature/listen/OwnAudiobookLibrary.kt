package com.github.jankoran90.showlyfin.feature.listen

import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.model.AbsLibrary
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Kam a pod kým se ukládá nová kniha (user 21. 12. 06:25 „Nedávej vůbec na výběr! Patří do knihovny tomu,
 * kdo je přihlášen“; Pláň Tortilla bez majitele viděli Honza i Nela a Nelino smazání ji vzalo oběma).
 *
 * Dospělý → audioknihovna, která nepatří dětským profilům (dospělí ji sdílejí, od sebe je odděluje majitel =
 * profil, viz `AudiobookOwnershipRepository`). Dítě → jeho knihovna (společná, vidí ji i dospělí).
 * Bez profilu nebo bez jistoty, které knihovny jsou dětské, se neukládá vůbec: kniha bez majitele je vidět všem.
 */
@Singleton
class OwnAudiobookLibrary @Inject constructor(
    private val profiles: ProfileRepository,
    private val abs: AbsRepository,
) {
    data class Target(val library: AbsLibrary, val owner: String)

    /** null = nelze bezpečně určit (bez profilu, bez spojení, profil bez vlastní knihovny). */
    suspend fun resolve(): Target? {
        // Revize: profil a jeho nastavení z jedné hodnoty (dva samostatné toky se při přepnutí míjejí).
        val (active, config) = profiles.activeProfileWithConfig.value
        if (active == null) return null
        val owner = active.profileUuid.takeIf { it.isNotBlank() } ?: return null
        val kidsLibs = runCatching {
            profiles.getAll().filterNot { it.isAdmin }
                .flatMap { ProfileConfig.fromJson(it.configJson).absLibraryWhitelist.orEmpty() }
                .toSet()
        }.getOrElse { Timber.w(it, "[KNIHY] neznám dětské knihovny, neukládám"); return null }
        val libs = runCatching { abs.getAudiobookLibraries() }
            .getOrElse { Timber.w(it, "[KNIHY] knihovny se nenačetly, neukládám"); return null }
        val lib = if (active.isAdmin) {
            libs.firstOrNull { it.id !in kidsLibs }
        } else {
            val own = config.absLibraryWhitelist.orEmpty()
            libs.firstOrNull { it.id in own }
        }
        // Profil se mezitím přepnul → nic, ať kniha nedostane jiného majitele, než kdo ji přidal.
        if (profiles.activeProfile.value?.profileUuid != owner) return null
        return lib?.let { Target(it, owner) }
    }
}
