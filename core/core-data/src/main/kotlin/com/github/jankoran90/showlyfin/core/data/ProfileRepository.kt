package com.github.jankoran90.showlyfin.core.data

import android.content.SharedPreferences
import com.github.jankoran90.showlyfin.core.data.dao.ProfileDao
import com.github.jankoran90.showlyfin.core.data.dao.TemplateDao
import com.github.jankoran90.showlyfin.core.data.entity.ProfileEntity
import com.github.jankoran90.showlyfin.core.data.entity.TemplateEntity
import com.github.jankoran90.showlyfin.core.domain.MirrorRefreshResult
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.core.domain.ProfileConfigGateway
import com.github.jankoran90.showlyfin.core.domain.profile.ProfileSwitchSignal
import com.github.jankoran90.showlyfin.core.domain.ProfileMeta
import com.github.jankoran90.showlyfin.core.domain.TraktCreds
import timber.log.Timber
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

private const val PREF_ACTIVE_PROFILE_ID = "active_profile_id"
/**
 * ≤ 1.0.115: backendKey profilů, jejichž CELÝ config se nepodařilo odeslat. Od 2026-11-22 nahrazeno záplatou
 * ([ConfigPendingPatch]); starý příznak se při syncu zahodí (celý config už nikdy neposíláme).
 */
private const val PREF_UNPUSHED_CONFIG_KEYS = "profile_config_unpushed_keys"

/** 🔒 2026-08-24 — čte [com.github.jankoran90.showlyfin.data.trakt.token.TraktTokenProvider.saveTokens]
 * (jiný modul, žádná přímá závislost na ProfileRepository) — sdílený "traktPreferences" soubor je
 * jediný společný kanál. Zapisuje se PRVNÍ v [ProfileRepository.setActive], ať je vždy aktuální. */
const val PREF_ACTIVE_PROFILE_IS_CHILD = "active_profile_is_child"

/** "Trakt jen dospělý" (2026-07-20) — `ProfileConfigApplier` musí vědět, jestli má dětský profil,
 * ať Trakt token nikdy nesedí ani lokálně (viz [ProfileConfigApplier.apply] CHILD-CLEAR). */
private fun ProfileEntity.isChildAgeRating(): Boolean =
    maxAgeRating == "FAMILY" || maxAgeRating == "CHILDREN"

@Singleton
class ProfileRepository @Inject constructor(
    private val dao: ProfileDao,
    private val templateDao: TemplateDao,
    @Named("traktPreferences") private val prefs: SharedPreferences,
    private val configApplier: ProfileConfigApplier,
    private val configGateway: ProfileConfigGateway,
) {
    /** Serializuje úpravy configu (čti-uprav-zapiš-odešli), viz [updateConfig]. */
    private val configEditMutex = Mutex()

    /**
     * Revize 2.0.14: místní přiřazení šablony vs. sync. [templateAssignGen] = kolikáté přiřazení profilu (roste),
     * [templateAssigning] = kolik jich právě běží (zápis + odeslání). Sync přiřazení ze serveru zapíše jen tehdy,
     * když od začátku jeho stahování žádné místní přiřazení nezačalo ani neběží.
     */
    private val templateAssignGen = java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.atomic.AtomicLong>()
    private val templateAssigning = java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.atomic.AtomicInteger>()
    private fun assignGen(id: Long) = templateAssignGen[id]?.get() ?: 0L
    private fun assignRunning(id: Long) = (templateAssigning[id]?.get() ?: 0) > 0

    /**
     * N60 (20. 12.): přiřazení šablony, které server nepřijal (bez sítě, výpadek) — uuid, "" = zrušit. Přežije restart
     * appky; sync ho nejdřív zkusí poslat znovu a dokud neprojde, přiřazení ze serveru nepřebírá.
     */
    private fun pendingTemplateKey(profileId: Long) = "pending_template_assign_$profileId"
    private fun pendingTemplate(profileId: Long): String? = synchronized(pendingTemplateLock) {
        prefs.getString(pendingTemplateKey(profileId), null)
    }
    /** Zápis i „smaž, je-li pořád tahle hodnota“ pod jedním zámkem (revize N60 P1: novou hodnotu nesmaže stará). */
    private val pendingTemplateLock = Any()
    private fun setPendingTemplate(profileId: Long, uuid: String) = synchronized(pendingTemplateLock) {
        prefs.edit().putString(pendingTemplateKey(profileId), uuid).apply()
    }
    private fun clearPendingTemplateIf(profileId: Long, uuid: String) = synchronized(pendingTemplateLock) {
        if (prefs.getString(pendingTemplateKey(profileId), null) == uuid) prefs.edit().remove(pendingTemplateKey(profileId)).apply()
    }

    private val templatePushMutex = Mutex()

    /**
     * Pošle na server POSLEDNÍ neodeslané přiřazení profilu (pod vlastním zámkem → při rychlém přepnutí A → B nedorazí
     * A po B). true = nic nečeká nebo server přijal. Zámek úprav [configEditMutex] nebere.
     */
    private suspend fun flushPendingTemplate(profileId: Long): Boolean = templatePushMutex.withLock {
        val pending = pendingTemplate(profileId) ?: return@withLock true
        val profile = dao.getById(profileId) ?: return@withLock false
        val ok = configGateway.pushAssignedTemplate(
            profile.backendKey(), profile.name, profile.isAdmin, profile.jellyfinUserId, pending,
        )
        // Smazat jen odeslanou hodnotu (mezitím mohlo přijít novější přiřazení, to pošle jeho vlastní flush).
        if (ok) clearPendingTemplateIf(profileId, pending)
        ok
    }

    /**
     * 🔒 2026-12-20 (Slovo, revize 18:47 P2 dotažena) — změna JINÝCH polí entity (jméno, PIN, fotka, šablona,
     * přihlášení JF…) nad ČERSTVOU kopií z DB pod [configEditMutex]. Dřív se zapisovala celá entita z kopie
     * přečtené předtím (třeba `profile` předaný do syncu) → souběžně uložený config se vrátil na starší verzi.
     * Nevolat zevnitř [configEditMutex] (Mutex není reentrantní). Vrací nový stav, null = profil neexistuje.
     */
    private suspend fun editProfileEntity(profileId: Long, transform: (ProfileEntity) -> ProfileEntity): ProfileEntity? =
        configEditMutex.withLock {
            val current = dao.getById(profileId) ?: return@withLock null
            val next = transform(current)
            if (next != current) dao.update(next)
            next
        }
    private val pendingEdits = PendingConfigEdits(prefs)
    /** Záplata změněných klíčů, která čeká na odeslání (2026-11-22, viz [ConfigPendingPatch]). */
    private val pendingPatch = ConfigPendingPatch(prefs)

    /**
     * Klíč profilu pro backend (Plan PROFILES Fáze 4E) = **`jellyfinUserId`** (prefer) → stabilní
     * NAPŘÍČ ZAŘÍZENÍMI: stejný Jellyfin uživatel = stejný klíč na všech telefonech → config se stáhne
     * z backendu kdekoliv (cross-device sync). Každý profil má vlastní JF účet (rozhodnutí usera #33),
     * takže klíče nekolidují. Fallback = stabilní per-profil [ProfileEntity.profileUuid] (profily bez
     * JF loginu — device-local), pak `p<localId>`.
     */
    private fun ProfileEntity.backendKey(): String =
        jellyfinUserId.ifBlank { profileUuid.ifBlank { "p$id" } }

    /**
     * Plan WARDEN W0 — efektivní config profilu = **šablona ⊕ override**. Override = uživatelův
     * [ProfileEntity.configJson]; šablona dle [ProfileEntity.templateUuid] (null / neexistuje =
     * legacy bez šablony → vrací jen override = plná volnost). Zamčená pole vždy diktuje šablona.
     */
    private suspend fun effectiveConfigFor(profile: ProfileEntity): ProfileConfig {
        val override = ProfileConfig.fromJson(profile.configJson)
        val template = profile.templateUuid
            ?.let { templateDao.getByUuid(it) }
            ?.let { ProfileConfig.fromJson(it.configJson) }
        var merged = ProfileConfig.mergeEffective(template, override)
        // 🔒🔒🔒 2026-08-24 (4. vrstva Trakt bugu — banner PŘEŽIL i saveTokens() guard) — SKUTEČNÝ
        // choke point: `activeConfig.value`/`traktAllowed()` čte credentials.trakt PŘÍMO z tohohle
        // configu, který se skládá z ROOM DB `configJson`. Ten může furt nést STARÝ token zapsaný
        // PŘED jakýmkoli z předchozích fixů (SharedPreferences CHILD-CLEAR na něj nikdy nesahal —
        // je to úplně jiné úložiště) — a jakákoli běžná změna configu ho znovu pushne na server, kde
        // ho sice serverová pojistka odmítne, ale appka si LOKÁLNĚ svůj starý config furt myslí, že
        // ho má. Jediné definitivní řešení: efektivní config dětského profilu Trakt credentials
        // VŽDY ODSTRANÍ, bez ohledu na to, co je uloženo pod tím.
        if (profile.isChildAgeRating() && merged.credentials.trakt != null) {
            merged = merged.copy(credentials = merged.credentials.copy(trakt = null))
        }
        // VAULT V7: applier per-profil creds MAŽE (null = odhlásit) — ale legacy/lokální profily
        // drží JF přihlášení jen v entitě (serverUrl+token), ne v balíku. Syntetizuj ho do configu,
        // ať applier funkční entity login nesmaže.
        if (merged.credentials.jellyfin == null && profile.serverUrl.isNotBlank() && profile.jellyfinToken.isNotBlank()) {
            return merged.copy(
                credentials = merged.credentials.copy(
                    jellyfin = com.github.jankoran90.showlyfin.core.domain.JellyfinCreds(
                        url = profile.serverUrl,
                        userId = profile.jellyfinUserId,
                        token = profile.jellyfinToken,
                        username = profile.name,
                    ),
                ),
            )
        }
        return merged
    }

    private val _activeProfile = MutableStateFlow<ProfileEntity?>(null)
    val activeProfile: StateFlow<ProfileEntity?> = _activeProfile.asStateFlow()

    /** Config balík aktivního profilu (Plan PROFILES). DEFAULT = bez restrikcí (legacy/odhlášeno). */
    private val _activeConfig = MutableStateFlow(ProfileConfig.DEFAULT)
    val activeConfig: StateFlow<ProfileConfig> = _activeConfig.asStateFlow()

    /**
     * 🔴🔴 2026-08-26 (user: *„nastavím to rozdílně pro dva profily a jak přepínám, tak se to přepíše
     * u obou na stejné"*, pak po první opravě *„keeps coming off"*) — **PROFIL A JEHO CONFIG JAKO
     * JEDEN NEDĚLITELNÝ CELEK.**
     *
     * [activeProfile] a [activeConfig] jsou dva SAMOSTATNÉ StateFlow a při přepnutí profilu se
     * nezveřejňují zároveň — [setActive] zapisuje NEJDŘÍV `_activeConfig` a až potom `_activeProfile`
     * (záměrně: konzumenti musí číst hotový config, viz komentář tam). Tím ale vzniká krátký
     * MEZISTAV „STARÝ profil ⊕ NOVÝ config", který kdokoli, kdo si ta dvě čte dohromady, vidí jako
     * platnou dvojici. Konkrétní škoda: [FilmotekaPrefsSync]/[HomeLayoutSync] podle profilu určují
     * PREFIX klíče lokálních prefs (`p<id>_…`) a pod ten prefix zapisují config → v mezistavu zapsaly
     * nastavení NOVÉHO profilu pod klíč STARÉHO a nenávratně mu přepsaly jeho vlastní.
     *
     * Sjednotit to na straně konzumenta nejde — `combine()` ten mezistav uvidí taky (je to reálná
     * emise, ne artefakt). Musí se to zveřejňovat atomicky ZDE, u zdroje. Konzumenti, kterým na
     * konzistenci dvojice záleží, čtou tenhle tok; [activeProfile] a [activeConfig] zůstávají pro ty,
     * co potřebují jen jednu polovinu.
     */
    private val _activeProfileWithConfig =
        MutableStateFlow<Pair<ProfileEntity?, ProfileConfig>>(null to ProfileConfig.DEFAULT)
    val activeProfileWithConfig: StateFlow<Pair<ProfileEntity?, ProfileConfig>> =
        _activeProfileWithConfig.asStateFlow()

    /**
     * Zveřejni profil + config ATOMICKY (viz [activeProfileWithConfig]). Vždy volej místo ručního
     * zápisu do `_activeProfile`/`_activeConfig`, ať dvojice nikdy nerozejde.
     */
    private fun publishActive(profile: ProfileEntity?, config: ProfileConfig) {
        _activeProfileWithConfig.value = profile to config
        _activeConfig.value = config
        _activeProfile.value = profile
    }

    /** Zveřejni JEN config aktivního profilu (profil se nemění) — drží [activeProfileWithConfig] v páru. */
    private fun publishConfig(config: ProfileConfig) {
        _activeProfileWithConfig.value = _activeProfileWithConfig.value.first to config
        _activeConfig.value = config
    }

    /** Zveřejni JEN profil (config se nemění) — drží [activeProfileWithConfig] v páru. */
    private fun publishProfile(profile: ProfileEntity?) {
        _activeProfileWithConfig.value = profile to _activeProfileWithConfig.value.second
        _activeProfile.value = profile
    }

    fun observeAll(): Flow<List<ProfileEntity>> = dao.observeAll()

    suspend fun getAll(): List<ProfileEntity> = dao.getAll()

    /**
     * Plan GATEKEY G-A3 — nasadí lokální `ProfileEntity` **stuby** z backend rosteru (`/api/profiles`),
     * aby profil picker po čisté instalaci ukázal profily bez ručního zadávání. Stub nese jen meta
     * (jméno/admin/jellyfinUserId/šablona/PIN/avatarTag) — creds (serverUrl/token/config) jsou **prázdné**
     * a dotáhnou se až při tapu profilu ([setActive] → [syncConfigFromBackend] + auto JF login = G-A4).
     *
     * Idempotentní: profil se páruje na `backendKey` (= jellyfinUserId/key). Existující se aktualizuje
     * o meta (jméno/admin/šablona/PIN/avatar), creds zůstávají netknuté. Vrací počet **nově přidaných**.
     */
    suspend fun seedFromRoster(metas: List<ProfileMeta>): Int {
        var added = 0
        val existing = dao.getAll()
        for (meta in metas) {
            val key = meta.key.ifBlank { meta.jellyfinUserId }.ifBlank { continue }
            val match = existing.firstOrNull { it.backendKey() == key }
            if (match != null) {
                // Roster je zdroj pravdy pro meta; creds (serverUrl/token/configJson) neměníme.
                editProfileEntity(match.id) { cur ->
                    cur.copy(
                        name = meta.name.ifBlank { cur.name },
                        isAdmin = meta.isAdmin,
                        avatarTag = meta.avatarTag ?: cur.avatarTag,
                        // Revize 2.0.16 (Codex P1): neodeslané / právě odesílané místní přiřazení šablony má přednost
                        // před rosterem (stejná ochrana jako v syncConfigFromBackend).
                        templateUuid = if (pendingTemplate(cur.id) != null || assignRunning(cur.id)) cur.templateUuid
                            else meta.templateUuid ?: cur.templateUuid,
                        loginPinHash = meta.loginPinHash ?: cur.loginPinHash,
                    )
                }
            } else {
                dao.insert(
                    ProfileEntity(
                        name = meta.name.ifBlank { "Profil" },
                        serverUrl = "",
                        jellyfinUserId = meta.jellyfinUserId.ifBlank { meta.key },
                        jellyfinToken = "",
                        avatarTag = meta.avatarTag,
                        isAdmin = meta.isAdmin,
                        templateUuid = meta.templateUuid,
                        loginPinHash = meta.loginPinHash,
                    )
                )
                added++
            }
        }
        return added
    }

    /**
     * Plan GATEKEY G-A3 — stáhne backend roster a nasadí stuby. Best-effort; vrací počet přidaných.
     * COUCH: [requireJellyfinUser] = seeduj JEN profily s Jellyfin identitou (sledování = JF uživatel).
     * Na TV tím odfiltrujeme čistě poslechové/device-local profily; profily se stejným `jellyfinUserId`
     * (honza + neli = JF „dospělý") navíc [seedFromRoster] deduplikuje na jeden (párování na backendKey).
     */
    /**
     * Slovo 2026-10-13 (user „ať dítě nemůže přepnout na Nel, nastav jí PIN") — převezme PIN existujících
     * profilů ze serveru (PIN se tam posílá při nastavení na kterémkoli zařízení). Jen doplní / změní PIN,
     * nové profily nezakládá; prázdný PIN na serveru lokální PIN nemaže. Best-effort.
     * Vrací true = seznam ze serveru přišel (Pro rodiče bez místního PINu se jinak neotevře, prohlídka 19. 12.).
     */
    suspend fun pullLoginPins(): Boolean {
        val metas = runCatching { configGateway.fetchAllProfiles() }.getOrNull() ?: return false
        for (local in dao.getAll()) {
            val remote = metas.firstOrNull { it.key.ifBlank { it.jellyfinUserId } == local.backendKey() } ?: continue
            val pin = remote.loginPinHash?.takeIf { it.isNotBlank() } ?: continue
            if (pin != local.loginPinHash) {
                editProfileEntity(local.id) { it.copy(loginPinHash = pin) }
                if (_activeProfile.value?.id == local.id) publishProfile(dao.getById(local.id))
            }
        }
        return true
    }

    suspend fun seedFromBackendRoster(requireJellyfinUser: Boolean = false): Int {
        val metas = configGateway.fetchAllProfiles() ?: return 0
        val filtered = if (requireJellyfinUser) metas.filter { it.jellyfinUserId.isNotBlank() } else metas
        return seedFromRoster(filtered)
    }

    /**
     * COUCH — TV bootstrap: sjednoť profily se serverem jako telefon. Zajisti dostupnost backendu
     * (auto-login z build env, kdyby chyběla cookie po čisté instalaci) a naseeduj JF-user profily.
     * Best-effort — TV bez sítě/backendu prostě ponechá stávající lokální profily.
     */
    suspend fun seedTvRosterBestEffort() {
        runCatching {
            if (!configGateway.isAvailable() && ProfileConfigGateway.autoLoginPassword.isNotBlank()) {
                configGateway.login(ProfileConfigGateway.autoLoginPassword)
            }
            seedFromBackendRoster(requireJellyfinUser = true)
        }
    }

    /**
     * CATALOGUE (SHW-98) — JEN uploader auto-login z build env (BEZ roster seedu). Filmy TV klon záměrně
     * nevolá [seedTvRosterBestEffort] (natáhl by showlyfin roster honza/neli/deti), tím ale přišel i o login →
     * `uploader_base_url` na TV zůstal prázdný → „Uploader není nastaven", žádné zdroje/odznaky/Přehrát. Tohle
     * zapíše base_url+cookie do prefs jako telefon (idempotentní: `isAvailable()` guard = na už přihlášeném no-op).
     */
    suspend fun ensureUploaderLogin() {
        runCatching {
            if (!configGateway.isAvailable() && ProfileConfigGateway.autoLoginPassword.isNotBlank()) {
                configGateway.login(ProfileConfigGateway.autoLoginPassword)
            }
        }
    }

    suspend fun count(): Int = dao.count()

    /**
     * Úprava polí profilu nad čerstvou kopií z DB (revize 2.0.14 P1): místo `upsert(staraKopie.copy(…))`,
     * který vrátí config uložený mezitím (sync, updateConfig). Jen místní zápis, na server nic neposílá.
     */
    suspend fun editProfile(profileId: Long, transform: (ProfileEntity) -> ProfileEntity): ProfileEntity? =
        editProfileEntity(profileId, transform)

    /** Nový profil, nebo zápis CELÉ entity — u existujícího profilu radši [editProfile] (stará kopie vrací config). */
    suspend fun upsert(profile: ProfileEntity): Long {
        return if (profile.id == 0L) dao.insert(profile)
        else { configEditMutex.withLock { dao.update(profile) }; profile.id }
    }

    suspend fun delete(profile: ProfileEntity) {
        dao.delete(profile)
        if (_activeProfile.value?.id == profile.id) {
            publishActive(null, ProfileConfig.DEFAULT)
            prefs.edit().remove(PREF_ACTIVE_PROFILE_ID).apply()
        }
    }

    /**
     * Odhlášení / přepnutí profilu (Plan PROFILES 1C). Zruší aktivní profil → startovní brána ukáže
     * ProfilePicker. Profil ZŮSTÁVÁ uložený v DB vč. přihlášení (kanonické creds se přepíšou až při
     * příští aktivaci profilu).
     */
    fun clearActive() {
        publishActive(null, ProfileConfig.DEFAULT)
        prefs.edit().remove(PREF_ACTIVE_PROFILE_ID).apply()
    }

    /** Přejmenování profilu (Plan PROFILES 1D). */
    suspend fun rename(profileId: Long, newName: String) {
        editProfileEntity(profileId) { it.copy(name = newName) } ?: return
        if (_activeProfile.value?.id == profileId) publishProfile(dao.getById(profileId))
    }

    /** Plan HELM — nastaví/zruší app-login PIN profilu (hash; null = zrušit) + write-through na backend. */
    suspend fun setLoginPinHash(profileId: Long, hash: String?) {
        val profile = editProfileEntity(profileId) { it.copy(loginPinHash = hash) } ?: return
        if (_activeProfile.value?.id == profileId) publishProfile(dao.getById(profileId))
        Timber.i("[PUSH] setLoginPinHash → push key='${profile.backendKey()}' pin=${if (hash==null) "clear" else "set"}")
        configGateway.pushLoginPin(profile.backendKey(), profile.name, profile.isAdmin, profile.jellyfinUserId, hash ?: "")
    }

    /** Nastaví/zruší cestu k vlastní fotce profilu (Plan PROFILES 1D). */
    suspend fun setAvatarPath(profileId: Long, path: String?) {
        editProfileEntity(profileId) { it.copy(avatarPath = path) } ?: return
        if (_activeProfile.value?.id == profileId) publishProfile(dao.getById(profileId))
    }

    /**
     * Write-through editace **uživatelského override** profilu (configJson). Re-aplikuje *efektivní*
     * config (šablona ⊕ override), je-li profil aktivní — zamčená pole tak zůstanou dle šablony i
     * kdyby override jejich hodnotu nesl (Plan WARDEN W0; tvrdé gating UI přijde ve W2/W4).
     */
    suspend fun updateConfig(profileId: Long, transform: (ProfileConfig) -> ProfileConfig) =
        updateConfigImpl(profileId, pushIfUnchanged = true, transform)

    /** Jako [updateConfig], ale když transformace nic nezmění, nic se nezapíše ani neodešle a profil se vždy
     * nejdřív ověří se serverem (podmíněné opravy, 2026-11-19). Od 2026-11-22 ani [updateConfig] beze změny nic
     * nového neposílá (odchází jen záplata změněných klíčů); jen dožene dřív neodeslanou záplatu. */
    suspend fun updateConfigIfChanged(profileId: Long, transform: (ProfileConfig) -> ProfileConfig) =
        updateConfigImpl(profileId, pushIfUnchanged = false, transform)

    private suspend fun updateConfigImpl(
        profileId: Long,
        pushIfUnchanged: Boolean,
        transform: (ProfileConfig) -> ProfileConfig,
    ) = configEditMutex.withLock {
        // 🔒 2026-11-19 (Slovo, g32: profil Děti po první instalaci prázdný) — úprava NEAKTIVNÍHO profilu
        // (dospělý schvaluje dětem pořad, login zrcadlí účet Dětem…) dřív stavěla na místní kopii, která se
        // stahuje jen při aktivaci toho profilu → mohla být týdny stará nebo jen pahýl z čerstvé instalace
        // a celým odesláním přepsala serverový config (smazala dětem knihovnu i schválené pořady).
        // Teď čti-uprav-zapiš: nejdřív převezmi serverovou verzi, transformaci aplikuj na ni. Bez ověřeného
        // serverového základu se úprava neaktivního profilu uloží jen místně (žádné odeslání ani příznak
        // „neodesláno" — ten by pahýl poslal přednostně při příští synchronizaci). Celé pod zámkem: dvě
        // souběžné úpravy by jinak stáhly stejný základ a druhá by tu první smazala (revize Codex+Claude).
        // Podmíněná úprava (IfChanged) ověřuje serverovou verzi VŽDY — i u aktivního profilu (kiosek g32 má
        // trvale aktivní Děti; oprava jejich whitelistu se jinak na server nikdy nedostane).
        val baseline = refreshBeforeEdit(profileId, force = !pushIfUnchanged)
        val profile = dao.getById(profileId) ?: return@withLock
        val key = profile.backendKey()
        val newOverride = transform(ProfileConfig.fromJson(profile.configJson))
        val newJson = ProfileConfig.toJson(newOverride)
        val unchanged = newJson == ProfileConfig.toJson(ProfileConfig.fromJson(profile.configJson))
        if (!pushIfUnchanged && unchanged) {
            // Vynucené stažení mohlo změnit DB aktivního profilu → promítni i bez vlastní změny (revize).
            if (baseline == EditBaseline.REFRESHED) republishIfActive(profileId)
            return@withLock
        }
        dao.update(profile.copy(configJson = newJson))
        republishIfActive(profileId)
        if (baseline == EditBaseline.UNVERIFIED) {
            // Bez ověřené serverové verze: celou kopii NEODESÍLAT, ale úpravu nezahodit — zapamatuj si rozdíl,
            // při příštím úspěšném stažení se přenese na serverovou verzi ([PendingConfigEdits]).
            Timber.w("[PUSH] updateConfig '$key': neaktivní profil bez ověřené serverové verze — rozdíl čeká na sloučení")
            // Base kanonicky (výchozí hodnoty doplněné) — jinak by chybějící pole vypadala jako „moje změna" (revize).
            pendingEdits.record(key, ProfileConfig.toJson(ProfileConfig.fromJson(profile.configJson)), newJson)
            return@withLock
        }
        // Plan PROFILES Fáze 2: write-through na backend (best-effort, gateway chyby polyká). Jen záplata klíčů,
        // které tahle úprava změnila (2026-11-22); při timeoutu záplata čeká v prefs a odešle se při příštím syncu.
        Timber.i("[PUSH] updateConfig → push profile='${profile.name}' key='$key'")
        withTimeoutOrNull(15_000) { pushConfigTracked(profile, newJson) }
    }

    private enum class EditBaseline { LOCAL_OK, REFRESHED, UNVERIFIED }

    /** Re-aplikuje efektivní config, je-li profil aktivní (applier PŘED publikací — viz [publishActive]). */
    private suspend fun republishIfActive(profileId: Long) {
        val updated = dao.getById(profileId) ?: return
        if (_activeProfile.value?.id != profileId) return
        val effective = effectiveConfigFor(updated)
        // Applier PŘED publikací configu — observeři (ListenViewModel…) čtou kanonické prefs.
        configApplier.apply(effective, updated.id, updated.isChildAgeRating())
        publishActive(updated, effective)   // profil i config JEDNÍM zápisem
    }

    /** Aktivní profil — i při studeném startu, kdy [_activeProfile] je do `restoreActive` ještě null. */
    private fun isActiveProfileId(profileId: Long): Boolean =
        _activeProfile.value?.id == profileId ||
            (_activeProfile.value == null && prefs.getLong(PREF_ACTIVE_PROFILE_ID, 0L) == profileId)

    /**
     * Viz [updateConfig] — převezme serverový config neaktivního profilu (s [force] i aktivního) před úpravou
     * (5 s), včetně dřív zapamatovaného nepotvrzeného rozdílu. LOCAL_OK = místní kopie platí (aktivní profil,
     * neodeslaná místní změna — jako dřív); REFRESHED = postaveno na serverové verzi; UNVERIFIED = server
     * nedostupný / chyba / profil nezná (null z fetchConfig nerozliší 404 od výpadku → nic se neodešle).
     */
    private suspend fun refreshBeforeEdit(profileId: Long, force: Boolean): EditBaseline {
        val profile = dao.getById(profileId) ?: return EditBaseline.LOCAL_OK
        val key = profile.backendKey()
        // Místní kopie platí jen u profilu, který se na tomhle zařízení aspoň jednou ověřil se serverem
        // (pahýl čerstvé instalace po neúspěšném stažení při aktivaci NE) a nemá čekající rozdíl (revize).
        val verified = pendingEdits.isVerified(key) && !pendingEdits.has(key)
        if (!force && verified && isActiveProfileId(profileId)) return EditBaseline.LOCAL_OK
        if (pendingEdits.isVerified(key) && pendingPatch.get(key) != null) {
            // Neodeslaná místní změna (čekající záplata): u aktivního profilu bez čekajícího rozdílu má přednost
            // místní kopie (stažení by ji přebilo serverem). Jinak (neaktivní profil — kopie možná týdny stará — nebo
            // visí i rozdíl z úpravy bez spojení) nejdřív záplatu odešli a pak stáhni čerstvou verzi; neprojde-li,
            // úprava jen místně jako rozdíl (revize 2026-11-22: jinak by stažení záplatu v místní kopii přebilo a nová
            // úprava celého klíče ji pak trvale ztratila, nebo vrátila starý seznam a smazala, co přibylo z webu).
            if (verified && isActiveProfileId(profileId)) return EditBaseline.LOCAL_OK
            if (withTimeoutOrNull(5000) { pushPendingPatch(profile) } != true) return EditBaseline.UNVERIFIED
        }
        if (!configGateway.isAvailable()) return EditBaseline.UNVERIFIED
        val remote = withTimeoutOrNull(5000) { configGateway.fetchConfig(key) }?.takeIf { it.isNotBlank() }
        if (remote == null) {
            // Server profil prokazatelně nezná (seznam profilů stažen úspěšně, klíč v něm není) → nový profil,
            // není co přepsat; při chybě serveru vrací gateway null → UNVERIFIED (revize: chyba ≠ prázdný seznam).
            return if (withTimeoutOrNull(5000) { configGateway.profileExistsOnServer(key) } == false) {
                seedWholeLocalAsPatch(key, profileId)   // nový profil: odeslání se při neúspěchu zopakuje syncem
                EditBaseline.REFRESHED
            } else EditBaseline.UNVERIFIED
        }
        when (serverConfigIsEmpty(remote)) {
            null -> return EditBaseline.UNVERIFIED   // neplatná odpověď: nic nepřepisovat ani neověřovat
            true -> { seedWholeLocalAsPatch(key, profileId); return EditBaseline.REFRESHED }   // `{}` = profil bez configu
            false -> Unit
        }
        pendingEdits.markVerified(key)
        val current = dao.getById(profileId) ?: return EditBaseline.LOCAL_OK
        val canonical = mergeRemoteConfig(current.configJson, pendingEdits.applyOnto(key, remote))
        if (canonical != current.configJson) {
            Timber.i("[PUSH] před úpravou profilu '$key' převzat config ze serveru")
            dao.update(current.copy(configJson = canonical))
        }
        pendingEditsToPatch(key, canonical)
        return EditBaseline.REFRESHED
    }

    /**
     * Jen MÍSTNÍ úprava configu — bez odeslání na backend (2026-11-19). Pro seed a opravy místních invariantů
     * při startu: běží dřív, než je uploader přihlášený, takže odeslání by selhalo, profil by dostal příznak
     * „neodesláno" a při první synchronizaci by místní pahýl přepsal serverový config. Server zůstává zdrojem
     * pravdy; místní kopie se při aktivaci profilu stejně převezme ze serveru.
     */
    suspend fun updateConfigLocal(profileId: Long, transform: (ProfileConfig) -> ProfileConfig) = configEditMutex.withLock {
        val profile = dao.getById(profileId) ?: return@withLock
        val newJson = ProfileConfig.toJson(transform(ProfileConfig.fromJson(profile.configJson)))
        if (newJson == ProfileConfig.toJson(ProfileConfig.fromJson(profile.configJson))) return@withLock
        dao.update(profile.copy(configJson = newJson))
        val updated = dao.getById(profileId)
        if (_activeProfile.value?.id == profileId && updated != null) {
            val effective = effectiveConfigFor(updated)
            configApplier.apply(effective, updated.id, updated.isChildAgeRating())
            publishActive(updated, effective)
        }
    }

    /**
     * Write-through configu s pamětí neúspěchu (2026-10-12, Slovo: schválení obsahu dětem mizelo).
     * Dřív se selhání tiše spolklo a příští [syncConfigFromBackend] přepsal lokální změnu STARŠÍM
     * configem ze serveru — např. admin schválí dětem pořad, push neprojde, přepnutí na Děti stáhne
     * server bez schválení a pořad zmizí. Neodeslaný profil se teď pošle znovu DŘÍV, než se stahuje.
     */
    /**
     * 🔒🔒 2026-11-22 (user „vyřešte to společně pořádně, vše musí být pevné") — na server jde jen ZÁPLATA klíčů,
     * které se mezi [ProfileEntity.configJson] profilu (stav PŘED úpravou) a [newJson] změnily ([ConfigPendingPatch],
     * převzato z Filmů). Dřív odcházel CELÝ místní config: profil Honza sdílí serverový záznam s Filmy (Dospělý)
     * a zastaralá místní kopie jejich polí (titulky, zvuk, kurátor) přepsala novější hodnoty.
     * Zařízení, které config profilu nikdy neověřilo se serverem (pahýl čerstvé instalace), nepíše vůbec —
     * jeho „změna" by byla jen odhad z výchozích hodnot (Filmy `configPulled`, Slovo incident g32 2026-11-19).
     * Vrací true, když na serveru nic nečeká.
     */
    private suspend fun pushConfigTracked(profile: ProfileEntity, newJson: String): Boolean {
        val key = profile.backendKey()
        // Starý config v KANONICKÉ podobě (výchozí hodnoty doplněné) — proti pahýlu „{}" by jinak vypadalo
        // jako změněné každé pole (Filmy, incident 2026-10-14 večer).
        val oldNormalized = ProfileConfig.toJson(ProfileConfig.fromJson(profile.configJson))
        if (!pendingEdits.isVerified(key)) {
            // Úpravu nezahodit (šablona, Trakt token mimo updateConfig — revize 2026-11-22): zapamatuj rozdíl,
            // po prvním úspěšném stažení se přenese na serverovou verzi a odešle jen se svými klíči.
            Timber.w("[PUSH] config '$key' na zařízení ještě neověřen se serverem → rozdíl čeká na sloučení")
            pendingEdits.record(key, oldNormalized, newJson)
            return false
        }
        pendingPatch.add(key, oldNormalized, newJson)
        return pushPendingPatch(profile)
    }

    /** Pošli čekající záplatu configu profilu; true = nic nečeká (odesláno, nebo nebylo co). */
    private suspend fun pushPendingPatch(profile: ProfileEntity): Boolean {
        val key = profile.backendKey()
        val patch = pendingPatch.get(key) ?: return true
        val ok = configGateway.pushConfig(key, patch, profile.name, profile.isAdmin, profile.jellyfinUserId, profile.maxAgeRating)
        if (ok) pendingPatch.clearIfSame(key, patch)
        else Timber.w("[PUSH] záplata configu '$key' neodeslána — drží se, odešle se při příštím syncu")
        return ok && pendingPatch.get(key) == null
    }

    /**
     * Úprava uložená dřív jen místně ([PendingConfigEdits], profil bez ověřené serverové verze) je po stažení
     * serveru přenesená v místní kopii [canonical] → její klíče přejdou do záplaty (ta je trvalá v prefs) a záznam
     * se zahodí. Dřív se rozdíl smazal až po odeslání CELÉHO configu; záplata nese jen klíče té úpravy.
     */
    /**
     * Server profil nezná nebo má prázdný config → do záplaty patří CELÝ místní config (vše, co se liší od výchozích
     * hodnot, např. seed Dětí s whitelistem knihoven), ne jen rozdíl první úpravy (revize 2026-11-22). Případný
     * rozdíl z úpravy bez spojení je v místní kopii obsažený → zahodit (jinak by ho příští sync znovu přenesl
     * a starým „mine" přebil novější úpravu).
     */
    private suspend fun seedWholeLocalAsPatch(key: String, profileId: Long) {
        pendingEdits.markVerified(key)
        pendingEdits.take(key)
        val p = dao.getById(profileId) ?: return
        pendingPatch.add(key, ProfileConfig.toJson(ProfileConfig.DEFAULT), ProfileConfig.toJson(ProfileConfig.fromJson(p.configJson)))
    }

    private fun pendingEditsToPatch(key: String, canonical: String) {
        // Vyzvednutí + smazání atomicky (souběžný record z cest mimo configEditMutex zůstane na příští kolo).
        val (base, mine) = pendingEdits.take(key) ?: return
        pendingPatch.addEdit(key, canonical, base, mine)
    }

    private fun unpushedConfigKeys(): Set<String> =
        prefs.getStringSet(PREF_UNPUSHED_CONFIG_KEYS, emptySet()).orEmpty()

    /**
     * SUBSTRATE F2c KROK 2 — po Trakt (re)loginu appka pushne čerstvý token (přes [updateConfig]) a hned
     * kopne server mirror, aby server natáhl aktuální Trakt vkus do serverového mirroru (kurátor „Pro
     * tebe" z něj staví cold-start). Volej AŽ PO [updateConfig] (server musí mít čerstvý token). Best-effort.
     */
    suspend fun refreshTraktMirror(profileId: Long): MirrorRefreshResult? {
        val profile = dao.getById(profileId) ?: return null
        return runCatching { configGateway.refreshTraktMirror(profile.backendKey()) }
            .onFailure { Timber.w(it, "[SUBSTRATE] refreshTraktMirror selhal key='${profile.backendKey()}'") }
            .getOrNull()
    }

    // --- Šablony (Plan WARDEN W0) ---

    fun observeTemplates(): Flow<List<TemplateEntity>> = templateDao.observeAll()

    suspend fun getTemplates(): List<TemplateEntity> = templateDao.getAll()

    suspend fun getTemplate(uuid: String): TemplateEntity? = templateDao.getByUuid(uuid)

    suspend fun templateCount(): Int = templateDao.count()

    suspend fun upsertTemplate(template: TemplateEntity): Long =
        if (template.id == 0L) templateDao.insert(template)
        else { templateDao.update(template); template.id }

    suspend fun deleteTemplate(template: TemplateEntity) = templateDao.delete(template)

    /**
     * In-app authoring šablony (Plan WARDEN W3c část 2) — lokální upsert + write-through na backend
     * (zdroj pravdy, jako [updateConfig]). Re-aplikuje efektivní config, pokud aktivní profil tuhle
     * šablonu používá (zamčená pole se mohla změnit).
     */
    suspend fun saveTemplateAuthored(template: TemplateEntity): Long {
        val id = upsertTemplate(template)
        Timber.i("[PUSH] saveTemplate → push uuid='${template.templateUuid.ifBlank { "<BLANK!>" }}' name='${template.name}'")
        configGateway.pushTemplate(template.templateUuid, template.name, template.maxAgeRating, template.configJson ?: "{}")
        reapplyIfActiveUsesTemplate(template.templateUuid)
        return id
    }

    /** In-app smazání šablony (Plan WARDEN W3c) — lokál + backend (auto-odpojí profily server-side). */
    suspend fun deleteTemplateAuthored(template: TemplateEntity) {
        templateDao.delete(template)
        configGateway.deleteTemplate(template.templateUuid)
        reapplyIfActiveUsesTemplate(template.templateUuid)
    }

    private suspend fun reapplyIfActiveUsesTemplate(uuid: String) {
        val active = _activeProfile.value ?: return
        if (active.templateUuid != uuid) return
        val effective = effectiveConfigFor(active)
        configApplier.apply(effective, active.id, active.isChildAgeRating())
        publishConfig(effective)
    }

    /**
     * Přiřadí (uuid != null) nebo zruší (uuid = null) šablonu profilu (Plan WARDEN W0). Re-aplikuje
     * efektivní config, je-li profil aktivní. VAULT V9: při přiřazení se hodnoty šablony jednorázově
     * **snapshotnou do override** ([ProfileConfig.snapshotFromTemplate]) — merge už hodnoty šablony
     * nevynucuje (zámky jen gateují editaci), takže default profilu vzniká tady.
     */
    suspend fun assignTemplate(profileId: Long, templateUuid: String?) {
        val running = templateAssigning.computeIfAbsent(profileId) { java.util.concurrent.atomic.AtomicInteger() }
        running.incrementAndGet()
        templateAssignGen.computeIfAbsent(profileId) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
        try { assignTemplateImpl(profileId, templateUuid) } finally { running.decrementAndGet() }
    }

    private suspend fun assignTemplateImpl(profileId: Long, templateUuid: String?) {
        val templateCfg = templateUuid
            ?.let { templateDao.getByUuid(it) }
            ?.let { ProfileConfig.fromJson(it.configJson) }
        // Čti-uprav-zapiš pod zámkem úprav (2026-12-20): `profile` = stav PŘED úpravou (pro záplatu níž).
        val (profile, newJson) = configEditMutex.withLock {
            val profile = dao.getById(profileId) ?: return
            val newJson = if (templateCfg != null) {
                val snapped = ProfileConfig.snapshotFromTemplate(templateCfg, ProfileConfig.fromJson(profile.configJson))
                ProfileConfig.toJson(snapped)
            } else {
                profile.configJson
            }
            dao.update(profile.copy(templateUuid = templateUuid, configJson = newJson))
            // Čekající hodnota ve stejném pořadí jako zápis entity (revize N60 P1: při A → B nesmí zůstat A).
            setPendingTemplate(profileId, templateUuid ?: "")
            profile to newJson
        }
        val updated = dao.getById(profileId)
        if (_activeProfile.value?.id == profileId && updated != null) {
            val effective = effectiveConfigFor(updated)
            configApplier.apply(effective, updated.id, updated.isChildAgeRating())
            publishActive(updated, effective)   // profil i config JEDNÍM zápisem
        }
        // Plan WARDEN W3c: write-through přiřazení na backend ("" = zrušit → backend uloží ""). Neúspěch si
        // pamatuje (N60), jinak by ho příští sync vrátil na šablonu ze serveru.
        flushPendingTemplate(profileId)
        // VAULT V9: snapshot změnil override → propsat i config (jinak by ho příští sync vrátil).
        if (newJson != profile.configJson) {
            pushConfigTracked(profile, newJson ?: "{}")
        }
    }

    suspend fun setDefault(profileId: Long) {
        dao.clearDefault()
        dao.setDefault(profileId)
    }

    suspend fun setTvDefault(profileId: Long) {
        dao.clearTvDefault()
        dao.setTvDefault(profileId)
    }

    suspend fun getTvDefault(): ProfileEntity? = dao.getTvDefault()

    suspend fun updateMaxAgeRating(profileId: Long, rating: String?) {
        editProfileEntity(profileId) { it.copy(maxAgeRating = rating) } ?: return
        if (_activeProfile.value?.id == profileId) {
            publishProfile(dao.getById(profileId))
        }
    }

    suspend fun getDefault(): ProfileEntity? = dao.getDefault()

    /** Plan GATEKEY G-A4 — stáhne config balík profilu z backendu (raw JSON; dešifrované creds). */
    suspend fun fetchBackendConfig(profile: ProfileEntity): String? =
        configGateway.fetchConfig(profile.backendKey())

    // Plan HELM — passthrough na gateway pro in-app admin editor (knihovny/žánry/záloha).
    suspend fun fetchJellyfinLibraries(jellyfinUserId: String?) =
        configGateway.fetchJellyfinLibraries(jellyfinUserId)
    suspend fun fetchTmdbGenres(): List<String>? = configGateway.fetchTmdbGenres()
    suspend fun exportProfiles(): String? = configGateway.exportProfiles()
    suspend fun importProfiles(json: String): Boolean = configGateway.importProfiles(json)

    /**
     * Plan GATEKEY G-A4 — zapíše **hydratované** Jellyfin creds (po fetchi balíku / AuthenticateByName)
     * do entity PŘED aktivací, aby [setActive] zapsal kanonické prefs už se správným serverUrl/tokenem
     * (jinak JF/ABS obrazovky naběhnou s prázdným tokenem dřív, než async sync dotáhne creds).
     */
    suspend fun applyHydratedJellyfin(profileId: Long, serverUrl: String, token: String, configJson: String?) {
        editProfileEntity(profileId) { p -> p.copy(serverUrl = serverUrl, jellyfinToken = token, configJson = configJson ?: p.configJson) }
    }

    /**
     * COUCH per-profil — zrcadli AKTUÁLNÍ Trakt token z kanonických `trakt_prefs` do balíku daného
     * profilu (typicky POSLEDNÍHO aktivního, PŘED přepnutím). Trakt refresh **rotuje refresh_token**
     * a ukládá ho jen do prefs, ne do profilu; bez tohoto write-backu by [ProfileConfigApplier] při
     * návratu na profil přepsal prefs STARÝM (rotací zneplatněným) tokenem z balíku → 401 → odhlášení.
     * Zároveň zrcadlí legacy token (jen v prefs, bez per-profil balíku) do balíku, aby ho gate uviděl.
     * Idempotentní: shodný token = no-op. Best-effort push na backend (cross-device).
     * Vrací `true`, když se balík reálně změnil (volající pak smí kopnout server mirror).
     */
    private suspend fun captureCurrentTraktIntoProfile(profileId: Long): Boolean {
        val access = prefs.getString("TRAKT_ACCESS_TOKEN", null)?.takeIf { it.isNotBlank() } ?: return false
        // Čti-uprav-zapiš pod zámkem úprav (2026-12-20), odeslání až po něm (síť zámek nedrží).
        val (profile, newJson) = configEditMutex.withLock {
        val profile = dao.getById(profileId) ?: return false
        // 🔒 2026-08-24 (user: Trakt banner u dětí se vracel i po ProfileConfigApplier CHILD-CLEAR fixu,
        // konkrétní stará dead hodnota — dokázáno přímo v serverovém configu) — DRUHÁ vrstva stejného
        // bugu. Tahle funkce běží PŘED apply() (viz setActive níže) a zrcadlí, co je PRÁVĚ teď
        // v kanonickém slotu (třeba ještě nevyčištěném z předchozí profilové session), rovnou DO
        // balíku profilu a HNED ho pushne na server — takže i když apply() vzápětí lokální prefs
        // vyčistí, server (a `activeConfig.value.credentials.trakt`, který `traktAllowed()` taky
        // čte) zůstane špinavý. Dětský profil nesmí Trakt token dostat žádnou cestou.
        if (profile.isChildAgeRating()) return false
        val override = ProfileConfig.fromJson(profile.configJson)
        if (override.credentials.trakt?.accessToken == access) return false // shoda → nic
        timber.log.Timber.i("[TRAKT-GUARD] capture prefs token→config profil=%d accessLen=%d", profileId, access.length)
        val newTrakt = TraktCreds(
            accessToken = access,
            refreshToken = prefs.getString("TRAKT_REFRESH_TOKEN", null).orEmpty(),
            createdAtMillis = prefs.getLong("TRAKT_ACCESS_TOKEN_TIMESTAMP", 0L),
            expiresAtMillis = prefs.getLong("TRAKT_ACCESS_TOKEN_EXPIRES_TIMESTAMP", 0L),
            username = override.credentials.trakt?.username,
        )
        val newOverride = override.copy(credentials = override.credentials.copy(trakt = newTrakt))
        val newJson = ProfileConfig.toJson(newOverride)
        dao.update(profile.copy(configJson = newJson))
        profile to newJson
        }
        // Best-effort write-through (neúspěch si pamatuje); NEaplikujeme — prefs už ten token drží.
        pushConfigTracked(profile, newJson)
        return true
    }

    /**
     * EMBER (SHW-108, user 2026-07-27) — pošli AKTUÁLNÍ Trakt token aktivního profilu na server.
     * Dřív se token na backend dostal JEN po ručním (re)loginu ([SettingsViewModel]); TICHÉ prodloužení
     * ([TraktTokenProvider.saveTokens]) o serveru nevědělo, takže serverová kopie postupně zestárla a
     * server-side věci nad vkusem (zrcadlo Traktu → kurátor „Pro tebe", scrobble) tiše dojely na starém
     * tokenu. Zařízení = zdroj pravdy; tohle je jeho hlásná trouba na server.
     * Idempotentní (shodný token = no-op, žádný síťový provoz). Mirror kopneme jen při reálné změně.
     */
    suspend fun syncTraktTokenToServer(kickMirror: Boolean = true): Boolean {
        val activeId = prefs.getLong(PREF_ACTIVE_PROFILE_ID, 0L).takeIf { it > 0L } ?: return false
        val changed = runCatching { captureCurrentTraktIntoProfile(activeId) }
            .onFailure { Timber.w(it, "[EMBER] push Trakt tokenu na server selhal") }
            .getOrDefault(false)
        if (changed && kickMirror) refreshTraktMirror(activeId)
        return changed
    }

    suspend fun setActive(profileId: Long) {
        val profile = dao.getById(profileId) ?: return
        // 🔴 Kdo byl aktivní PŘED tímhle voláním — `setActive` totiž běží i při KAŽDÉM startu appky
        // (`restoreActive`) se stejným profilem. Signál „profil se přepnul" smí odejít jen při REÁLNÉ
        // změně; jinak vznikne smyčka start → re-create → start (user 2026-07-28: „bliká co půl vteřiny
        // endlessly"). Čte se před zápisem prefs níž.
        val previousActiveId = prefs.getLong(PREF_ACTIVE_PROFILE_ID, 0L)
        // 🔒🔒🔒 2026-08-24 (user: Trakt banner u dětí přežil DVĚ vrstvy klientských fixů + TV mělo
        // stejný bug) — SKUTEČNÝ zdroj: `TraktTokenProvider.saveTokens()` (data-trakt modul, mimo
        // ProfileRepository/ProfileConfigApplier úplně) zapisuje TICHÉ obnovení tokenu (OkHttp
        // Authenticator na 401) VŽDY do aktivního profilu, bez ohledu na to, jestli je dětský — typicky
        // race: dospělého Trakt požadavek doběhne PRÁVĚ, když je mezitím aktivní profil Děti. Zapiš
        // sem PRVNÍ (dřív než cokoli dalšího), ať `saveTokens()` může tenhle příznak zkontrolovat.
        prefs.edit().putBoolean(PREF_ACTIVE_PROFILE_IS_CHILD, profile.isChildAgeRating()).apply()
        // COUCH per-profil: rotovaný/legacy Trakt token patří POSLEDNÍMU aktivnímu profilu — zrcadli ho
        // do jeho balíku DŘÍV, než applier níže přepíše prefs tokenem z balíku aktivovaného profilu.
        prefs.getLong(PREF_ACTIVE_PROFILE_ID, 0L).takeIf { it > 0L }?.let { captureCurrentTraktIntoProfile(it) }
        // COUCH R2 fix: kanonické Jellyfin prefs zapiš PŘED emisí _activeProfile. Konzumenti (TvHomeViewModel
        // reloadAllRows na activeProfile) čtou tyto prefs při reloadu — kdyby se emise stala dřív, reload by
        // sáhl na STARÉ creds a obsah by se nezměnil (device 306: „přepnutí profilu nic nedělá").
        // userId VŽDY s pomlčkami — konzumenti parsují UUID.fromString (VAULT V7, viz dashUuid).
        prefs.edit()
            .putLong(PREF_ACTIVE_PROFILE_ID, profileId)
            .putString("jellyfin_server_url", profile.serverUrl)
            .putString("jellyfin_token", profile.jellyfinToken)
            .putString("jellyfin_user_id", dashUuid(profile.jellyfinUserId))
            .apply()
        // Plan PROFILES: aplikuj config balík do kanonických prefs (ABS/Uploader/vzhled…).
        // Plan WARDEN W0: efektivní config = šablona ⊕ override. Applier PŘED publikací (viz updateConfig).
        // ORBIT — captureCurrentTraktIntoProfile výše mohl JUST-NOW zapsat čerstvý Trakt token do balíku
        // tohoto profilu; načti ho znovu z DAO, ať effectiveConfigFor nestaví config ze STALE snapshotu.
        val profileForConfig = dao.getById(profileId) ?: profile
        val config = effectiveConfigFor(profileForConfig)
        configApplier.apply(config, profile.id, profileForConfig.isChildAgeRating())
        // 🔴🔴 2026-08-26 — TADY VZNIKALA ZÁMĚNA NASTAVENÍ MEZI PROFILY. Dřív se zapisovalo
        // `_activeConfig` a AŽ POTOM `_activeProfile` (dva samostatné StateFlow, dvě emise). Mezi nimi
        // platil MEZISTAV „STARÝ profil ⊕ NOVÝ config" — a konzument, co ty dva čte dohromady, ho vidí
        // jako platnou dvojici. [FilmotekaPrefsSync]/[HomeLayoutSync] z profilu odvozují PREFIX klíče
        // lokálních prefs (`p<id>_…`) a pod ten prefix zapisují config → v mezistavu uložily nastavení
        // NOVÉHO profilu pod klíč STARÉHO a přepsaly mu jeho vlastní (user reprodukoval pouhým
        // přepínáním sem a tam). Sjednocení na straně konzumenta nestačilo — mezistav je reálná emise,
        // takže ho `combine()` vidí taky. Publikace obojího JEDNÍM zápisem tu možnost odstraňuje.
        // Pořadí uvnitř [publishActive] zachovává původní záruku: config je venku dřív než profil,
        // takže observeři profilu pořád reloadují s korektními creds.
        publishActive(profile, config)
        // Plan PROFILES Fáze 2: zkus stáhnout aktuální balík z backendu (cache = lokální configJson).
        // Best-effort + timeout, ať přepnutí profilu nevisí offline. Uploader creds aplikované výše
        // → gateway má URL+cookie. Re-aplikuje jen pokud je profil pořád aktivní a balík přišel.
        syncConfigFromBackend(profile)
        // user 2026-07-28: skořápka si na tenhle signál vynutí re-create Activity → veškerý obsah
        // (i ten držený v `remember`/už načtených ViewModelech) se postaví znovu nad NOVÝM profilem.
        // Až ÚPLNĚ NAKONEC: prefs, config i backendový balík už sedí, takže reload čte správná data.
        // JEN při reálné změně profilu (viz `previousActiveId`) — obnova téhož profilu při startu
        // appky NENÍ přepnutí a re-create by se zacyklil.
        if (previousActiveId != profileId) ProfileSwitchSignal.notifySwitched(profileId)
    }

    /**
     * Plan RIPPLE (SHW-34) — aktivní re-pull configu AKTIVNÍHO profilu z backendu, aby se admin změny
     * provedené z JINÉHO zařízení propsaly i bez přepnutí profilu / cold-startu. Volá se při návratu
     * appky do popředí (ON_RESUME). Lehké: žádný re-login, jen [syncConfigFromBackend] (best-effort +
     * timeouty), re-aplikuje efektivní config jen když se reálně něco změnilo.
     */
    suspend fun refreshActiveConfig() {
        val profile = _activeProfile.value ?: return
        syncConfigFromBackend(profile)
    }

    /** Kdy naposled přišel config balík profilu ze serveru (ms, 0 = v tomhle běhu appky ještě ne). */
    private val serverConfigFetchedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Rodičovská správa (2026-11-19): samostahování Dětí smí MAZAT jen podle configu čerstvě staženého ze
     * serveru (ne podle místní kopie / pahýlu, viz incident g32 2026-11-19) → volající porovná s časem startu.
     */
    fun lastServerConfigFetchAt(profile: ProfileEntity): Long = serverConfigFetchedAt[profile.backendKey()] ?: 0L

    /**
     * Stáhne z backendu šablony + přiřazení + config balík profilu a uloží jako lokální cache
     * (Plan PROFILES Fáze 2 + WARDEN W3c). Best-effort s timeouty; po všech změnách re-aplikuje
     * efektivní config (šablona ⊕ override) jednou, je-li profil aktivní.
     */
    private suspend fun syncConfigFromBackend(profile: ProfileEntity) {
        var changed = false

        // 1. Šablony (globální, web authoring → lokální cache pro mergeEffective i offline).
        withTimeoutOrNull(5000) { configGateway.fetchTemplates() }?.let { payloads ->
            for (p in payloads) {
                val existing = templateDao.getByUuid(p.uuid)
                val entity = (existing ?: TemplateEntity(templateUuid = p.uuid, name = p.name))
                    .copy(name = p.name, maxAgeRating = p.ageRating, configJson = p.configJson)
                templateDao.insert(entity) // REPLACE dle PK (existující nese své id)
            }
        }

        // 2. Přiřazení šablony profilu (cross-device). null = neměnit; "" = zrušit; jinak = uuid.
        // Revize 2.0.14 (Codex P1): místní přiřazení změněné během stahování má přednost (assignTemplate
        // ho sám posílá na server) — jinak by ho stará odpověď serveru přepsala.
        // N60: neodeslané místní přiřazení nejdřív poslat; dokud neprojde, server ho nepřepíše.
        withTimeoutOrNull(5000) { flushPendingTemplate(profile.id) }   // revize N60 P2: sync nečeká déle
        val pendingBefore = pendingTemplate(profile.id) != null
        val genBefore = assignGen(profile.id)
        val assignedRunningBefore = assignRunning(profile.id)   // odeslání mohlo doběhnout až po stažení
        val templateBefore = dao.getById(profile.id)?.templateUuid
        val assigned = withTimeoutOrNull(5000) { configGateway.fetchAssignedTemplateUuid(profile.backendKey()) }
        if (assigned != null) {
            val newUuid = assigned.ifBlank { null }
            // Čerstvá kopie pod zámkem (2026-12-20): `profile` je snímek z doby před stahováním — jeho zápis by
            // vrátil config uložený mezitím (úprava v Nastavení, záplata z webu).
            var templateChanged = false
            editProfileEntity(profile.id) { cur ->
                if (cur.templateUuid == newUuid || cur.templateUuid != templateBefore || assignedRunningBefore || pendingBefore
                    || pendingTemplate(cur.id) != null
                    || assignRunning(cur.id) || assignGen(cur.id) != genBefore) cur
                else { templateChanged = true; cur.copy(templateUuid = newUuid) }
            }
            if (templateChanged) changed = true
        }

        // 3. Config balík (uživatelský override). Neodeslaná lokální změna má přednost: nejdřív ji
        // pošli; dokud neprojde, server NEstahuj (přepsal by ji starším stavem). Po úspěšném odeslání
        // stáhni výsledek: server slučuje a některá pole chrání (2026-11-03: vlastní ABS účet Dětí
        // nepřepíše stará místní kopie s účtem dospělého) → místní kopie musí převzít jeho verzi.
        // Pod zámkem úprav: čti-sluč-zapiš nesmí proběhnout uprostřed souběžného updateConfig (revize 2026-11-19).
        if (configEditMutex.withLock { syncConfigBundleLocked(profile) }) changed = true

        // 4. Re-aplikuj efektivní config, je-li profil aktivní a něco se změnilo.
        if (changed && _activeProfile.value?.id == profile.id) {
            val updated = dao.getById(profile.id)
            if (updated != null) {
                val effective = effectiveConfigFor(updated)
                configApplier.apply(effective, updated.id, updated.isChildAgeRating())
                publishActive(updated, effective)   // profil i config JEDNÍM zápisem
            }
        }
    }

    /** Krok 3 [syncConfigFromBackend] (volat pod [configEditMutex]); true = místní config se změnil. */
    private suspend fun syncConfigBundleLocked(profile: ProfileEntity): Boolean {
        val key = profile.backendKey()
        // ≤ 1.0.115 držel jen příznak „neodesláno" a posílal CELÝ config — přesně tudy by stará kopie přepsala
        // novější hodnoty (i druhé appky). Příznak se zahodí: ztratit jednu neodeslanou změnu je menší škoda
        // než přepsat celý profil (stejně Filmy 2026-10-14).
        if (key in unpushedConfigKeys()) {
            Timber.w("[PUSH] starý příznak neodeslaného configu '$key' zahozen (celý config se už neposílá)")
            prefs.edit().putStringSet(PREF_UNPUSHED_CONFIG_KEYS, unpushedConfigKeys() - key).apply()
        }
        if (!pendingEdits.isVerified(key) && pendingPatch.get(key) != null) {
            Timber.w("[PUSH] záplata '$key' z doby před ověřením se serverem zahozena")
            pendingPatch.clear(key)
        }
        val remoteJson = if (pendingPatch.get(key) != null) {
            val local = dao.getById(profile.id) ?: profile
            // Timeout jako u stahování — přepnutí profilu nesmí viset minuty; při timeoutu záplata zůstává.
            val sent = withTimeoutOrNull(5000) { pushPendingPatch(local) } == true
            // Záplata prošla → stáhni server (má i změny jiných zařízení); neprošla → nestahuj, přepsal by ji.
            if (!sent) null
            else withTimeoutOrNull(5000) { configGateway.fetchConfig(profile.backendKey()) }
        } else withTimeoutOrNull(5000) {
            configGateway.fetchConfig(profile.backendKey())
        }?.takeIf { it.isNotBlank() }
        if (remoteJson == null) return false
        when (serverConfigIsEmpty(remoteJson)) {
            null -> {   // neplatná odpověď: místní kopii nepřepisovat ani neoznačit za ověřenou
                Timber.w("[PUSH] sync '$key': neplatná odpověď serveru na config — ignorováno")
                return false
            }
            true -> {   // `{}` = profil na serveru bez configu → místní config tam patří celý (dřív ho přepsal výchozí)
                Timber.w("[PUSH] sync '$key': server má prázdný config → odesílám celý místní")
                seedWholeLocalAsPatch(key, profile.id)
                withTimeoutOrNull(15_000) { pushPendingPatch(dao.getById(profile.id) ?: profile) }
                return false
            }
            false -> Unit
        }
        pendingEdits.markVerified(key)
        serverConfigFetchedAt[key] = System.currentTimeMillis()
        // Nepotvrzený rozdíl z úpravy bez spojení (viz [PendingConfigEdits]) přenes na serverovou verzi a odešli.
        val hadPending = pendingEdits.has(key)
        val current = dao.getById(profile.id) ?: profile
        val canonical = mergeRemoteConfig(current.configJson, pendingEdits.applyOnto(key, remoteJson))
        val changedLocal = canonical != current.configJson
        if (changedLocal) dao.update(current.copy(configJson = canonical))
        if (hadPending) {
            Timber.i("[PUSH] sync '$key': čekající rozdíl sloučen se serverovou verzí → odesílám jeho klíče")
            pendingEditsToPatch(key, canonical)
            val fresh = dao.getById(profile.id) ?: current.copy(configJson = canonical)
            // Při timeoutu záplata čeká v prefs a odešle se při příštím syncu.
            withTimeoutOrNull(15_000) { pushPendingPatch(fresh) }
        }
        return changedLocal
    }

    /**
     * Slovo 2026-12-20 (user „Domů do 3 s“, měření: ~2,5 s černá obrazovka): zveřejni naposledy aktivní profil
     * HNED z místní DB — bez seedu, applieru a sítě. Prefs (adresa serveru, přihlášení) jsou z minulého běhu už
     * aplikované pro tentýž profil. Plná [restoreActive] → [setActive] doběhne hned potom se stejným profilem
     * (bez signálu přepnutí). Nic nedělá, je-li už profil aktivní nebo žádný uložený není (čistá instalace).
     */
    suspend fun publishLastActiveFast() {
        if (_activeProfile.value != null) return
        val id = prefs.getLong(PREF_ACTIVE_PROFILE_ID, 0L).takeIf { it > 0L } ?: return
        val profile = dao.getById(id) ?: return
        val config = effectiveConfigFor(profile)
        synchronized(this) { if (_activeProfile.value == null) publishActive(profile, config) }
    }

    suspend fun restoreActive(preferTv: Boolean = false) {
        val id = prefs.getLong(PREF_ACTIVE_PROFILE_ID, 0L).takeIf { it > 0L }
        val profile = id?.let { dao.getById(it) }
            ?: if (preferTv) dao.getTvDefault() ?: dao.getDefault() else dao.getDefault()
        if (profile != null) setActive(profile.id)
    }

    suspend fun migrateLegacyPrefsIfNeeded(): ProfileEntity? {
        if (dao.count() > 0) return null
        val serverUrl = prefs.getString("jellyfin_server_url", null)?.takeIf { it.isNotBlank() } ?: return null
        val token = prefs.getString("jellyfin_token", null)?.takeIf { it.isNotBlank() } ?: return null
        val userId = prefs.getString("jellyfin_user_id", null)?.takeIf { it.isNotBlank() } ?: return null
        val username = prefs.getString("jellyfin_user_name", null)?.takeIf { it.isNotBlank() } ?: "Hlavní profil"
        val profile = ProfileEntity(
            name = username,
            serverUrl = serverUrl,
            jellyfinUserId = userId,
            jellyfinToken = token,
            isAdmin = true, // Legacy single-profile = admin
            isDefault = true,
        )
        val id = dao.insert(profile)
        setActive(id)
        return dao.getById(id)
    }
}
