package com.github.jankoran90.showlyfin.data.uploader

import android.content.SharedPreferences
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap

/**
 * Společná pojistka per-profil seznamů, které se na server posílají celé (PUT = náhrada všeho,
 * bez náhrobků): [FavoritesStore], [UserRatingStore], [RecommendationsStore].
 *
 * Prohlídka data-uploader (2026-12-19) našla ve všech třech týž vzor tří děr:
 *  1. **Únik mezi profily:** po přepnutí, když sync selhal, zůstal v paměti seznam předchozího
 *     profilu (Maty viděl oblíbené dospělého) a první úprava ho odeslala pod klíč nového profilu.
 *  2. **Ztráta dat:** push bez úspěšného syncu (nové zařízení offline) poslal jednu položku jako
 *     celý seznam → server smazal zbytek; pozdě doběhlý starší push přepsal novější.
 *  3. **Návrat smazaného:** sjednocení lokál ∪ server vrátilo položku, jejíž smazání ještě
 *     neodešlo na server.
 *
 * Pravidla: push po lokální změně jde stejnou cestou jako sync (GET → sjednocení → PUT) pod [mutex],
 * takže starší snímek nikdy nepřepíše novější a nic nejde nahoru bez úspěšného GET; po přepnutí
 * profilu se lokál hned vyprázdní ([onProfileSwitched]); odpověď pro profil, který už není aktivní,
 * se zahodí (volající); lokálně smazané klíče ([markRemoved]) sjednocení nevrací, dokud je server
 * nepotvrdí ([confirmPushed]). Smazání na JINÉM zařízení tím chráněné není (seznam nemá náhrobky).
 */
internal class ProfileListGuard(
    private val appPrefs: SharedPreferences,
    private val lastProfilePrefKey: String,
) {
    val mutex = Mutex()

    /** Profil, jehož data lokál drží a jehož server seznam jsme úspěšně načetli. Persistovaný. */
    var lastSyncedProfile: String?
        get() = appPrefs.getString(lastProfilePrefKey, null)
        set(v) { appPrefs.edit().putString(lastProfilePrefKey, v).apply() }

    private val pendingRemovals: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** true = lokál patří jinému profilu než [key] (přepnutí, které sync ještě nezpracoval). */
    fun isSwitched(key: String): Boolean = lastSyncedProfile.let { it != null && it != key }

    /**
     * Lokál patřil jinému profilu a volající ho právě vyprázdnil. `null` = „lokál je čistý, při
     * příštím úspěšném GET sjednoť" (drží jen položky přidané už pod novým profilem).
     */
    fun onProfileSwitched() {
        lastSyncedProfile = null
        pendingRemovals.clear()
    }

    fun markRemoved(itemKey: String) { pendingRemovals.add(itemKey) }
    fun markAdded(itemKey: String) { pendingRemovals.remove(itemKey) }
    fun removedSnapshot(): Set<String> = pendingRemovals.toSet()
    fun confirmPushed(sent: Set<String>) { pendingRemovals.removeAll(sent) }
}
