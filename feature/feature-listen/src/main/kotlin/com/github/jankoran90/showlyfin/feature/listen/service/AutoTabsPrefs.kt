package com.github.jankoran90.showlyfin.feature.listen.service

import android.content.SharedPreferences
import androidx.core.content.edit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * AMPHORA (SHW-124) F5 / IN2 — karty Slova v Android Auto (Nastavení › Android Auto). Auto ukáže
 * nahoře nejvýš [MAX_TABS] karet; další se schovají, proto je pořadí důležité.
 */
@Singleton
class AutoTabsPrefs @Inject constructor(
    @param:Named("traktPreferences") private val prefs: SharedPreferences,
) {
    enum class Tab(val label: String) {
        CONTINUE("Pokračovat"),
        NEW("Nové díly"),
        PODCASTS("Podcasty"),
        BOOKS("Knihy"),
        BOOKMARKS("Záložky"),
    }

    /**
     * Zapnuté karty v pořadí. Výchozí (katalog #20 DE2): Pokračovat · Knihy · Podcasty; Nové díly jsou
     * první položkou v Podcastech, záložky uvnitř Pokračovat. Uložené staré výchozí pořadí = nevybrané
     * userem, proto se čte jako nové výchozí (vlastní volba v Nastavení zůstává).
     */
    var tabs: List<Tab>
        get() {
            val saved = prefs.getString(KEY_TABS, null) ?: return DEFAULT
            // Jednorázová migrace: staré výchozí pořadí (nevybrané userem) → nové; pozdější vlastní volba platí.
            if (saved == OLD_DEFAULT && !prefs.getBoolean(KEY_DE2_MIGRATED, false)) {
                prefs.edit { putString(KEY_TABS, DEFAULT.joinToString(",") { it.name }); putBoolean(KEY_DE2_MIGRATED, true) }
                return DEFAULT
            }
            return saved.split(",").mapNotNull { n -> Tab.entries.firstOrNull { it.name == n } }.distinct()
        }
        set(v) = prefs.edit {
            putString(KEY_TABS, v.distinct().joinToString(",") { it.name })
            putBoolean(KEY_DE2_MIGRATED, true)
        }

    /** Každá knihovna (Dětské, Dospělý) jako vlastní karta místo jedné karty Knihy. */
    var librariesAsTabs: Boolean
        get() = prefs.getBoolean(KEY_LIB_TABS, false)
        set(v) = prefs.edit { putBoolean(KEY_LIB_TABS, v) }

    companion object {
        const val MAX_TABS = 4
        private const val KEY_TABS = "slovo_auto_tabs"
        private const val KEY_LIB_TABS = "slovo_auto_libraries_as_tabs"
        val DEFAULT = listOf(Tab.CONTINUE, Tab.BOOKS, Tab.PODCASTS)
        private const val KEY_DE2_MIGRATED = "slovo_auto_tabs_de2"
        private const val OLD_DEFAULT = "CONTINUE,NEW,PODCASTS,BOOKS"
    }
}
