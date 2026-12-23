package com.github.jankoran90.showlyfin.feature.listen.search

import android.content.Context

/**
 * AMPHORA (SHW-124) F3 / HL1 — volby jednotného hledání: které skupiny výsledků ukázat, kolik dílů
 * hned (zbytek „Všechny díly“) a nedávná hledání. Lehké SharedPreferences bez VM (vzor LibraryPrefs);
 * nastavuje se v Nastavení › Hledání.
 */
object SearchPrefs {
    private const val PREFS = "slovo_search"
    private const val RECENT_MAX = 10
    private const val SEP = "\n"
    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Kolik karet ukáže police ve „Vše“ (zbytek pod chipem skupiny), user 2026-12-14 18:15. */
    val shelfChoices = listOf(10, 20, 50)

    fun showAudioteka(ctx: Context) = p(ctx).getBoolean("show_audioteka", true)
    fun setShowAudioteka(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_audioteka", v).apply()

    /** Hledat › police Z fóra: nahrávky z war-forum (Webshare), prototyp 2026-12-18. */
    fun showForum(ctx: Context) = p(ctx).getBoolean("show_forum", true)
    fun setShowForum(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_forum", v).apply()
    fun showSeries(ctx: Context) = p(ctx).getBoolean("show_series", true)
    fun setShowSeries(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_series", v).apply()

    fun showNewShows(ctx: Context) = p(ctx).getBoolean("show_new_shows", true)
    fun setShowNewShows(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_new_shows", v).apply()

    /** Hledat › Alba: oficiální alba z YouTube Music (2026-12-14). */
    fun showAlbums(ctx: Context) = p(ctx).getBoolean("show_albums", true)
    fun setShowAlbums(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_albums", v).apply()

    /** Prázdné Hledat = kategorie mluveného slova k procházení (rozhlasové hry, četba…), user 2026-12-14 18:43. */
    fun showBrowse(ctx: Context) = p(ctx).getBoolean("show_browse", true)
    fun setShowBrowse(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_browse", v).apply()

    /** FOLIANT JD1 — JEDNA velikost mřížky obalů pro celou appku (Knihy, Procházet): 2 (víc místa na název) až 4. */
    fun browseColumns(ctx: Context) = p(ctx).getInt("browse_columns", 2).coerceIn(2, 4)
    fun setBrowseColumns(ctx: Context, v: Int) = p(ctx).edit().putInt("browse_columns", v.coerceIn(2, 4)).apply()

    /** Řádků „o čem to je“ na kartě díla v Procházet: 0 = skrýt (user 2026-12-14 20:32). */
    fun browseAboutLines(ctx: Context) = p(ctx).getInt("browse_about_lines", 3).coerceIn(0, 5)
    fun setBrowseAboutLines(ctx: Context, v: Int) = p(ctx).edit().putInt("browse_about_lines", v.coerceIn(0, 5)).apply()

    /** Šipka nahoru v dlouhé mřížce děl Procházet (user 2026-12-15 05:16). */
    fun browseScrollTop(ctx: Context) = p(ctx).getBoolean("browse_scroll_top", true)
    fun setBrowseScrollTop(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("browse_scroll_top", v).apply()

    /** Police souvisejících děl v detailu titulu (user 2026-12-14 19:05). */
    fun showRelated(ctx: Context) = p(ctx).getBoolean("show_related", true)
    fun setShowRelated(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_related", v).apply()

    /** Fáze DK: hodnocení čtenářů Databáze knih (★ 92 %) v řádku pod autorem v detailu knihy. */
    fun showRating(ctx: Context) = p(ctx).getBoolean("show_dk_rating", true)
    fun setShowRating(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_dk_rating", v).apply()

    /** Původní název a světová série cizí knihy (Wikidata přes náš katalog) v detailu knihy. */
    fun showOriginal(ctx: Context) = p(ctx).getBoolean("show_original_title", true)
    fun setShowOriginal(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_original_title", v).apply()

    // ── FOLIANT F7 Hledat všude (user 2026-12-18 17:14) ──────────────────────────────────────────────
    /** Nejlepší shoda nahoře (autor / série / kniha / herec). */
    fun showTop(ctx: Context) = p(ctx).getBoolean("show_top", true)
    fun setShowTop(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_top", v).apply()
    fun showAuthors(ctx: Context) = p(ctx).getBoolean("show_authors", true)
    fun setShowAuthors(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_authors", v).apply()
    fun showPeople(ctx: Context) = p(ctx).getBoolean("show_people", true)
    fun setShowPeople(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_people", v).apply()
    /** Knihy k poslechu z katalogu (Databáze knih + spárované nahrávky). */
    fun showCatalogBooks(ctx: Context) = p(ctx).getBoolean("show_catalog_books", true)
    fun setShowCatalogBooks(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_catalog_books", v).apply()
    /** Prázdné Hledat: „Zkus“ — autoři a žánry z tvé knihovny. */
    fun showTry(ctx: Context) = p(ctx).getBoolean("show_try", false)
    fun setShowTry(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_try", v).apply()
    /** Prázdné Hledat: kategorie jako police s obaly (staré) místo kompaktních čipů. */
    fun browseShelves(ctx: Context) = p(ctx).getBoolean("browse_shelves", false)
    fun setBrowseShelves(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("browse_shelves", v).apply()
    /** Pauza po psaní, než se hledá (ms). */
    val pauseChoices = listOf(150, 300, 600)
    fun pauseMs(ctx: Context) = p(ctx).getInt("pause_ms", 300)
    fun setPauseMs(ctx: Context, v: Int) = p(ctx).edit().putInt("pause_ms", v).apply()

    fun shelfSize(ctx: Context) = p(ctx).getInt("shelf_size", 20)
    fun setShelfSize(ctx: Context, v: Int) = p(ctx).edit().putInt("shelf_size", v).apply()
    /** Katalog #25 RB1: řádků skupiny (Knihy, Díly, Podcasty, Ke koupi…) ve „Vše“; zbytek pod „Vše ›“. */
    fun rowsInAll(ctx: Context) = p(ctx).getInt("rows_in_all", 6).coerceIn(3, 20)
    fun setRowsInAll(ctx: Context, v: Int) = p(ctx).edit().putInt("rows_in_all", v.coerceIn(3, 20)).apply()

    fun rememberRecent(ctx: Context) = p(ctx).getBoolean("remember_recent", true)
    fun setRememberRecent(ctx: Context, v: Boolean) {
        p(ctx).edit().putBoolean("remember_recent", v).apply()
        if (!v) {
            clearRecentAll(ctx)
            SearchVisits.clearAll(ctx)
        }
    }

    // Tester 2.0.6 (P2): historie hledání byla společná všem profilům (i Test). Teď pod klíčem profilu
    // (`recent@<profil>`); dosavadní společnou převezme první profil, který ji smí převzít ([historyKey]).
    private const val RECENT = "recent"

    fun recent(ctx: Context, profile: String): List<String> =
        p(ctx).getString(historyKey(ctx, RECENT, profile), "").orEmpty().split(SEP).filter { it.isNotBlank() }

    /** Dotaz na začátek seznamu (bez duplicit bez ohledu na velikost písmen), nejvýš [RECENT_MAX]. */
    fun addRecent(ctx: Context, profile: String, query: String): List<String> {
        val q = query.trim().replace(SEP, " ")
        if (q.length < 2 || !rememberRecent(ctx)) return recent(ctx, profile)
        val list = (listOf(q) + recent(ctx, profile).filterNot { it.equals(q, ignoreCase = true) }).take(RECENT_MAX)
        p(ctx).edit().putString(historyKey(ctx, RECENT, profile), list.joinToString(SEP)).apply()
        return list
    }

    fun removeRecent(ctx: Context, profile: String, query: String): List<String> {
        val list = recent(ctx, profile).filterNot { it == query }
        p(ctx).edit().putString(historyKey(ctx, RECENT, profile), list.joinToString(SEP)).apply()
        return list
    }

    fun clearRecent(ctx: Context, profile: String) = p(ctx).edit().remove(historyKey(ctx, RECENT, profile)).apply()

    /** Nastavení › Hledat: počet a smazání za VŠECHNY profily zařízení. */
    fun recentCountAll(ctx: Context): Int = p(ctx).all.entries
        .filter { it.key == RECENT || it.key.startsWith("$RECENT@") }
        .sumOf { (it.value as? String).orEmpty().split(SEP).count { q -> q.isNotBlank() } }

    fun clearRecentAll(ctx: Context) {
        val e = p(ctx).edit()
        p(ctx).all.keys.filter { it == RECENT || it.startsWith("$RECENT@") }.forEach { e.remove(it) }
        e.apply()
    }

    /**
     * Klíč historie [base] pro profil. Společná historie z doby před 2.0.7 se jednou přesune pod první profil,
     * který ji smí převzít — ne pod testovací profil (emulátor) ani prázdný klíč.
     */
    @Synchronized
    internal fun historyKey(ctx: Context, base: String, profile: String): String {
        val key = "$base@${profile.ifBlank { "-" }}"
        val prefs = p(ctx)
        if (profile.isNotBlank() && profile != TEST_PROFILE && prefs.contains(base) && !prefs.contains(key)) {
            prefs.edit().putString(key, prefs.getString(base, null)).remove(base).apply()
        }
        return key
    }

    /** Testovací profil Slova (SlovoProfiles.UUID_TEST) — historii zařízení nepřebírá. */
    private const val TEST_PROFILE = "slovo-test"
}
