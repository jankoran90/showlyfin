package com.github.jankoran90.showlyfin.data.uploader

import android.content.SharedPreferences
import kotlinx.coroutines.sync.Mutex

/**
 * Společná pojistka per-profil seznamů, které se na server posílají celé (PUT = náhrada všeho,
 * bez náhrobků): [FavoritesStore], [UserRatingStore], [RecommendationsStore].
 *
 * Prohlídka data-uploader (2026-12-19) našla ve všech třech týž vzor děr:
 *  1. **Únik mezi profily:** po přepnutí, když sync selhal, zůstal v paměti seznam předchozího
 *     profilu (Maty viděl oblíbené dospělého) a první úprava ho odeslala pod klíč nového profilu.
 *  2. **Ztráta dat:** slepý PUT (nové zařízení offline) poslal jednu položku jako celý seznam →
 *     server smazal zbytek; pozdě doběhlý starší PUT přepsal novější.
 *  3. **Návrat smazaného:** sjednocení lokál ∪ server vrátilo položku, jejíž smazání ještě
 *     neodešlo na server.
 *
 * Pravidla:
 *  - [owner] = profil, jehož data lokál drží. Mění se HNED při přepnutí ([ensureOwner]: lokál pryč,
 *    vlastník = nový profil), i offline — ne až po úspěšném GET. Volá se při emisi profilu i před
 *    každou lokální změnou, takže změna nového profilu se už nesmaže a cizí data se neukážou.
 *  - Sync i push jdou pod [mutex] cestou GET → sjednocení → PUT; push nese profil z chvíle změny
 *    a když lokál mezitím připadl jinému profilu, zahodí se (radši ztráta jedné změny než únik).
 *  - Výsledek GET se zapíše jen pod [lock] a jen když [owner] i aktivní profil pořád odpovídají.
 *  - Lokálně smazané klíče ([markRemoved]) se ukládají trvale (per profil, přežijí restart i přepnutí) a
 *    sjednocení je nevrací, dokud je PUT nepotvrdí ([confirmPushed]). Smazání na JINÉM zařízení tím
 *    chráněné není (seznam nemá náhrobky; náprava = delta store jako u Chci vidět).
 */
internal class ProfileListGuard(
    private val appPrefs: SharedPreferences,
    private val ownerPrefKey: String,
) {
    val mutex = Mutex()
    /** Zámek pro atomické „kontrola vlastníka + zápis lokálu" (sync vs. přepnutí z UI vlákna). */
    val lock = Any()

    /** Čekající smazání jsou per profil: přepnutí je nesmaže a PUT jednoho profilu je nepotvrdí druhému. */
    private fun removedPrefKey(profile: String) = "$ownerPrefKey.removed.$profile"

    /** Profil, jehož data lokál drží. `null` jen před úplně prvním během (stará verze / čistá instalace). */
    val owner: String? get() = appPrefs.getString(ownerPrefKey, null)

    /**
     * Zajistí, že lokál patří profilu [key]. Patřil-li jinému, zavolá [clearLocal] a přepíše vlastníka.
     * `null` vlastník (první běh) lokál převezme bez mazání — dosavadní lokální data jsou toho profilu.
     * @return true = lokál se právě vyprázdnil.
     */
    fun ensureOwner(key: String, clearLocal: () -> Unit): Boolean = synchronized(lock) {
        if (key.isBlank()) return false
        val current = owner
        if (current == key) return false
        val switched = current != null
        if (switched) clearLocal()
        appPrefs.edit().putString(ownerPrefKey, key).apply()
        switched
    }

    fun owns(key: String): Boolean = owner == key

    fun markRemoved(profile: String, itemKey: String) = synchronized(lock) { editRemoved(profile) { it.add(itemKey) } }
    fun markAdded(profile: String, itemKey: String) = synchronized(lock) { editRemoved(profile) { it.remove(itemKey) } }
    fun removedSnapshot(profile: String): Set<String> = synchronized(lock) { readRemoved(profile) }
    fun confirmPushed(profile: String, sent: Set<String>) =
        synchronized(lock) { editRemoved(profile) { it.removeAll(sent) } }

    private fun readRemoved(profile: String): Set<String> =
        appPrefs.getStringSet(removedPrefKey(profile), null)?.toSet().orEmpty()

    private inline fun editRemoved(profile: String, change: (MutableSet<String>) -> Unit) {
        if (profile.isBlank()) return
        val set = readRemoved(profile).toMutableSet()  // kopie — set z getStringSet se nesmí měnit
        change(set)
        appPrefs.edit().putStringSet(removedPrefKey(profile), set).apply()
    }
}
