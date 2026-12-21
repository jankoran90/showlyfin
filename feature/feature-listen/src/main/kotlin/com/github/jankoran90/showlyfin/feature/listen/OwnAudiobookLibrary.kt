package com.github.jankoran90.showlyfin.feature.listen

import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.data.entity.ProfileEntity
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.data.abs.AbsRepository
import com.github.jankoran90.showlyfin.data.abs.model.AbsLibrary
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Kam a pod kým se ukládá nová kniha (user 21. 12. 06:25 „Patří do knihovny tomu, kdo je přihlášen“; Pláň Tortilla
 * bez majitele viděli Honza i Nela a Nelino smazání ji vzalo oběma).
 *
 * Nahrání souborů a dovoz z Audioteky nabízí volbu KOMU kniha patří (user 21. 12. 06:33 „Koupě je jako upload,
 * navrhne knihovnu (ale komu: uživateli Nel, Honza a pak dětské účty – sdílené)“): dospělé profily jménem
 * ([Recipient.Adult]) a jedna volba „Děti (společně)“ ([Recipient.Kids]).
 *
 * Dospělý → audioknihovna, která nepatří dětským profilům (dospělí ji sdílejí, od sebe je odděluje majitel =
 * profil, viz `AudiobookOwnershipRepository`). Děti → dětská knihovna (společná, vidí ji i dospělí; majitel =
 * přihlášený profil, vlastnictví se dětských knihoven netýká). Bez profilu nebo bez jistoty, které knihovny
 * jsou dětské, se neukládá vůbec: kniha bez majitele je vidět všem.
 */
@Singleton
class OwnAudiobookLibrary @Inject constructor(
    private val profiles: ProfileRepository,
    private val abs: AbsRepository,
) {
    data class Target(val library: AbsLibrary, val owner: String)

    /** Komu kniha patří. */
    sealed interface Recipient {
        data class Adult(val profileUuid: String) : Recipient
        data object Kids : Recipient
    }

    /** Volba v dialogu: [label] = jméno profilu / „Děti (společně)“. */
    data class Choice(val recipient: Recipient, val label: String)

    /** Návrh bez volby: přihlášený dospělý → on sám, přihlášené dítě → Děti. null = bez profilu. */
    fun defaultRecipient(): Recipient? {
        val active = profiles.activeProfile.value ?: return null
        val uuid = active.profileUuid.takeIf { it.isNotBlank() } ?: return null
        return if (active.isAdmin) Recipient.Adult(uuid) else Recipient.Kids
    }

    /**
     * Volby komu: dospělé profily (jen když je přihlášený dospělý a existuje nedětská knihovna) + „Děti (společně)“
     * (když existuje dětská knihovna). Prázdné = nelze načíst (bez profilu, bez spojení).
     */
    suspend fun choices(): List<Choice> {
        val (active, config) = profiles.activeProfileWithConfig.value
        if (active == null) return emptyList()
        val all = runCatching { profiles.getAll() }
            .getOrElse { Timber.w(it, "[KNIHY] profily se nenačetly"); return emptyList() }
        val kidsLibs = kidsLibraries(all) ?: return emptyList()
        val libs = runCatching { abs.getAudiobookLibraries() }
            .getOrElse { Timber.w(it, "[KNIHY] knihovny se nenačetly"); return emptyList() }
        val adults = if (active.isAdmin && libs.any { it.id !in kidsLibs }) {
            all.filter { it.isAdmin && it.profileUuid.isNotBlank() }.map { Choice(Recipient.Adult(it.profileUuid), it.name) }
        } else emptyList()
        val kidsOk = if (active.isAdmin) libs.any { it.id in kidsLibs } else libs.any { it.id in config.absLibraryWhitelist.orEmpty() }
        return adults + listOfNotNull(Choice(Recipient.Kids, KIDS_LABEL).takeIf { kidsOk })
    }

    /** Návrh mezi [choices]: dětská kniha (kategorie Audioteky) → Děti, jinak přihlášený profil. */
    fun suggest(choices: List<Choice>, kids: Boolean): Choice? {
        if (kids) choices.firstOrNull { it.recipient == Recipient.Kids }?.let { return it }
        val def = defaultRecipient() ?: return null
        return choices.firstOrNull { it.recipient == def }
    }

    /** Knihovna + majitel pro přihlášený profil (bez volby: fórum, automat). */
    suspend fun resolve(): Target? = defaultRecipient()?.let { resolve(it) }

    /**
     * Knihovna + majitel pro zvolený cíl, určené SPOLU (až při spuštění nahrávání).
     * null = nelze bezpečně určit (bez profilu, bez spojení, profil bez knihovny, dítě volí dospělého).
     */
    suspend fun resolve(recipient: Recipient): Target? {
        // Revize: profil a jeho nastavení z jedné hodnoty (dva samostatné toky se při přepnutí míjejí).
        val (active, config) = profiles.activeProfileWithConfig.value
        if (active == null) return null
        val me = active.profileUuid.takeIf { it.isNotBlank() } ?: return null
        val all = runCatching { profiles.getAll() }
            .getOrElse { Timber.w(it, "[KNIHY] profily se nenačetly, neukládám"); return null }
        val kidsLibs = kidsLibraries(all) ?: return null
        val libs = runCatching { abs.getAudiobookLibraries() }
            .getOrElse { Timber.w(it, "[KNIHY] knihovny se nenačetly, neukládám"); return null }
        val target = when (recipient) {
            is Recipient.Adult -> {
                // Dospělého majitele smí zvolit jen dospělý; profil musí pořád existovat a být dospělý.
                if (!active.isAdmin) return null
                val owner = all.firstOrNull { it.isAdmin && it.profileUuid == recipient.profileUuid }?.profileUuid ?: return null
                libs.firstOrNull { it.id !in kidsLibs }?.let { Target(it, owner) }
            }
            Recipient.Kids -> {
                // Přihlášené dítě → jeho vlastní knihovna (jako dosud); dospělý → první dětská knihovna.
                // Revize 2.0.19: přednost má knihovna, kterou mají VŠECHNY dětské profily (slib „společně“).
                val lib = if (active.isAdmin) {
                    val common = kidsCommonLibraries(all)
                    libs.firstOrNull { it.id in common }
                        ?: libs.firstOrNull { it.id in kidsLibs }
                            ?.also { Timber.w("[KNIHY] žádná dětská knihovna společná všem dětem, beru ${it.name}") }
                } else libs.firstOrNull { it.id in config.absLibraryWhitelist.orEmpty() }
                lib?.let { Target(it, me) }
            }
        }
        // Profil se mezitím přepnul → nic, ať o majiteli nerozhodne jiný profil, než kdo knihu přidal.
        if (profiles.activeProfile.value?.profileUuid != me) return null
        return target
    }

    /** Knihovny dětských profilů (sjednocení jejich whitelistů); null = nastavení profilů nejde přečíst. */
    private fun kidsLibraries(all: List<ProfileEntity>): Set<String>? = runCatching {
        all.filterNot { it.isAdmin }
            .flatMap { ProfileConfig.fromJson(it.configJson).absLibraryWhitelist.orEmpty() }
            .toSet()
    }.getOrElse { Timber.w(it, "[KNIHY] neznám dětské knihovny, neukládám"); null }

    /** Knihovny, které má ve whitelistu každý dětský profil s nastavenými knihovnami (průnik); chyba = prázdno. */
    private fun kidsCommonLibraries(all: List<ProfileEntity>): Set<String> = runCatching {
        all.filterNot { it.isAdmin }
            .map { ProfileConfig.fromJson(it.configJson).absLibraryWhitelist.orEmpty().toSet() }
            .filter { it.isNotEmpty() }
            .reduceOrNull { a, b -> a intersect b }
            .orEmpty()
    }.getOrElse { emptySet() }

    companion object {
        const val KIDS_LABEL = "Děti (společně)"
    }
}
