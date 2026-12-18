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

    fun rememberRecent(ctx: Context) = p(ctx).getBoolean("remember_recent", true)
    fun setRememberRecent(ctx: Context, v: Boolean) {
        p(ctx).edit().putBoolean("remember_recent", v).apply()
        if (!v) {
            clearRecent(ctx)
            SearchVisits.clear(ctx)
        }
    }

    fun recent(ctx: Context): List<String> =
        p(ctx).getString("recent", "").orEmpty().split(SEP).filter { it.isNotBlank() }

    /** Dotaz na začátek seznamu (bez duplicit bez ohledu na velikost písmen), nejvýš [RECENT_MAX]. */
    fun addRecent(ctx: Context, query: String): List<String> {
        val q = query.trim().replace(SEP, " ")
        if (q.length < 2 || !rememberRecent(ctx)) return recent(ctx)
        val list = (listOf(q) + recent(ctx).filterNot { it.equals(q, ignoreCase = true) }).take(RECENT_MAX)
        p(ctx).edit().putString("recent", list.joinToString(SEP)).apply()
        return list
    }

    fun removeRecent(ctx: Context, query: String): List<String> {
        val list = recent(ctx).filterNot { it == query }
        p(ctx).edit().putString("recent", list.joinToString(SEP)).apply()
        return list
    }

    fun clearRecent(ctx: Context) = p(ctx).edit().remove("recent").apply()
}
