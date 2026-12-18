package com.github.jankoran90.showlyfin.feature.listen

import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * User (2026-09-29 13:12/13:14, „volbu zobrazení ne ve dvou sloupcích ale v jednom, s popisem epizody
 * a časovým údajem do konce; cover samozřejmě velký, ať se vejde vždy název") — rozložení Domů.
 * Nastavení → „Zobrazení Domů" ([com.github.jankoran90.showlyfin.feature.listen.ui.HomeLayoutSettingsSection]).
 */
data class HomeLayout(
    val list: Boolean = false,
    val bigCover: Boolean = true,
    /** Kolik řádků popisu epizody v seznamu (0 = bez popisu). */
    val descLines: Int = 3,
    /** true = „zbývá 1:23:45", false = „0:12:00 / 1:35:45". */
    val remaining: Boolean = true,
    /**
     * User (2026-10-12, „u audioknih mě to hodí na kartu, u podcastu se udělá play") — ťuk na díl
     * otevře pořad s tímhle dílem mezi ostatními (true), nebo ho rovnou přehraje (false, chování z 2026-09-04).
     * Přehrání je vždy i na tlačítku ▶ na kartě.
     */
    val episodeTapOpensShow: Boolean = true,
    /**
     * User (2026-10-13, „Po jedné stopě, Trabantem, Ďábelské káry jako audioknihy — kapitoly") — série
     * uvnitř pořadu = karta knihy s kapitolami (true), nebo rozbalovací řádek se díly (false, dřívější).
     */
    val seriesAsBook: Boolean = true,
    /** Pořad, který je celý jedna série (Trabantem Jižní Amerikou), se otevře rovnou jako kniha. */
    val singleSeriesOpensBook: Boolean = true,
    /** Rozposlouchaný díl ze série se na Domů ukáže jako kniha (název knihy + kapitola), ne jako díl. */
    val episodeAsBook: Boolean = true,
    /**
     * User 2026-11-19 („Harry Potter, Správná pětka, Trabantem … sbalené pod jednu hlavní kartu") — rozposlouchané
     * díly jednoho pořadu a knihy jedné série pod jednou kartou, rozbalí se ťuknutím.
     */
    val groupContinue: Boolean = true,
    /**
     * Katalog #20 KO1 (user 2026-12-18 17:54 „ukrajuj z katalogu … nové sekce viz Domů“): Pokračovat jako jedna
     * vodorovná řada nahoře (pod ní další police), místo mřížky přes celou obrazovku. [list] platí jen bez řady.
     */
    val continueRow: Boolean = true,
)

object HomeLayoutPrefs {
    private const val KEY_LIST = "slovo_home_layout_list"
    private const val KEY_BIG_COVER = "slovo_home_layout_big_cover"
    private const val KEY_DESC_LINES = "slovo_home_layout_desc_lines"
    private const val KEY_REMAINING = "slovo_home_layout_remaining"
    private const val KEY_TAP_OPENS = "slovo_home_layout_episode_tap_opens_show"
    private const val KEY_SERIES_BOOK = "slovo_series_as_book"
    private const val KEY_SINGLE_BOOK = "slovo_single_series_opens_book"
    private const val KEY_EPISODE_BOOK = "slovo_home_episode_as_book"
    private const val KEY_GROUP = "slovo_home_group_continue"
    private const val KEY_ROW = "slovo_home_continue_row"
    private val KEYS = setOf(KEY_LIST, KEY_BIG_COVER, KEY_DESC_LINES, KEY_REMAINING, KEY_TAP_OPENS, KEY_SERIES_BOOK, KEY_SINGLE_BOOK, KEY_EPISODE_BOOK, KEY_GROUP, KEY_ROW)

    val DESC_LINE_OPTIONS = listOf(0, 2, 3, 5)

    fun read(prefs: SharedPreferences): HomeLayout = HomeLayout(
        list = prefs.getBoolean(KEY_LIST, false),
        bigCover = prefs.getBoolean(KEY_BIG_COVER, true),
        descLines = prefs.getInt(KEY_DESC_LINES, 3),
        remaining = prefs.getBoolean(KEY_REMAINING, true),
        episodeTapOpensShow = prefs.getBoolean(KEY_TAP_OPENS, true),
        seriesAsBook = prefs.getBoolean(KEY_SERIES_BOOK, true),
        singleSeriesOpensBook = prefs.getBoolean(KEY_SINGLE_BOOK, true),
        episodeAsBook = prefs.getBoolean(KEY_EPISODE_BOOK, true),
        groupContinue = prefs.getBoolean(KEY_GROUP, true),
        continueRow = prefs.getBoolean(KEY_ROW, true),
    )

    fun write(prefs: SharedPreferences, layout: HomeLayout) {
        prefs.edit()
            .putBoolean(KEY_LIST, layout.list)
            .putBoolean(KEY_BIG_COVER, layout.bigCover)
            .putInt(KEY_DESC_LINES, layout.descLines)
            .putBoolean(KEY_REMAINING, layout.remaining)
            .putBoolean(KEY_TAP_OPENS, layout.episodeTapOpensShow)
            .putBoolean(KEY_SERIES_BOOK, layout.seriesAsBook)
            .putBoolean(KEY_SINGLE_BOOK, layout.singleSeriesOpensBook)
            .putBoolean(KEY_EPISODE_BOOK, layout.episodeAsBook)
            .putBoolean(KEY_GROUP, layout.groupContinue)
            .putBoolean(KEY_ROW, layout.continueRow)
            .apply()
    }

    /** Živě — změna v Nastavení se na Domů projeví hned, bez restartu (jiný VM, stejné prefs). */
    fun observe(prefs: SharedPreferences): Flow<HomeLayout> = callbackFlow {
        trySend(read(prefs))
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key in KEYS) trySend(read(p))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()
}
