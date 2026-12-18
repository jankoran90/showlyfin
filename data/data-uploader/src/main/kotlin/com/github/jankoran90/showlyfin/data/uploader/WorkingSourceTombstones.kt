package com.github.jankoran90.showlyfin.data.uploader

import android.content.SharedPreferences
import timber.log.Timber

/**
 * NÁHROBKY smazaných zdrojů a BLOKACE celých titulů pro [WorkingSourceStore] — vždy PER PROFIL.
 *
 * Proč náhrobky (FOYER SHW-107, user 2026-07-26): „odeber zdroj" nedržel — sync dělá SJEDNOCENÍ lokálu
 * se serverem, takže smazaná položka se ze serveru vrátila. Náhrobek = identita + čas smazání; merge
 * zahodí serverový záznam, který není NOVĚJŠÍ než smazání, a PUT pak pošle seznam bez něj. Nové uložení
 * téhož titulu náhrobek ruší. Platí [TTL_MS], pak se uklidí.
 *
 * Proč blokace titulu (user 2026-08-26, Vetřelec: Země): „Odebrat z Filmotéky" tombstonovalo jen
 * existující řádky; backend pak zapsal sezónní recept s NOVOU identitou a titul se vrátil. Blokace platí
 * na každou identitu titulu, i budoucí.
 *
 * Proč per profil (prohlídka 2026-12-19): náhrobky ležely v prefs zařízení společně pro všechny profily.
 * Když dospělý odebral titul z Filmotéky, sync dětského profilu vyřadil jeho shodný zdroj a PUT ho smazal
 * i na serveru v profilu dítěte. Nové záznamy nesou klíč profilu; staré bez profilu ([LEGACY_*]) platí
 * dál pro všechny, dokud nevyprší (žádná zpětná migrace odhadem, komu patřily).
 */
internal class WorkingSourceTombstones(
    private val prefs: SharedPreferences,
    private val profileKey: () -> String,
) {
    private fun rowKey(identity: String) = "$ROW_PREFIX${profileKey()}|$identity"
    private fun titleKey(identity: String) = "$TITLE_PREFIX${profileKey()}|$identity"

    /** Náhrobky (řádky, tituly) aktivního profilu + staré společné; prošlé uklidí ze všech profilů. */
    private fun read(): Pair<Map<String, Long>, Map<String, Long>> {
        val now = System.currentTimeMillis()
        val mineRow = "$ROW_PREFIX${profileKey()}|"
        val mineTitle = "$TITLE_PREFIX${profileKey()}|"
        val rows = HashMap<String, Long>()
        val titles = HashMap<String, Long>()
        val stale = ArrayList<String>()
        for ((k, v) in prefs.all) {
            val target = when {
                k.startsWith(mineRow) -> rows to k.removePrefix(mineRow)
                k.startsWith(LEGACY_ROW_PREFIX) -> rows to k.removePrefix(LEGACY_ROW_PREFIX)
                k.startsWith(mineTitle) -> titles to k.removePrefix(mineTitle)
                k.startsWith(LEGACY_TITLE_PREFIX) -> titles to k.removePrefix(LEGACY_TITLE_PREFIX)
                k.startsWith(ROW_PREFIX) || k.startsWith(TITLE_PREFIX) -> null  // jiný profil: jen úklid
                else -> continue
            }
            val at = (v as? Long) ?: continue
            if (now - at > TTL_MS) { stale += k; continue }
            target?.let { (map, id) -> map[id] = maxOf(map[id] ?: 0L, at) }
        }
        if (stale.isNotEmpty()) prefs.edit().apply { stale.forEach { remove(it) } }.apply()
        return rows to titles
    }

    fun add(imdb: String?, tmdb: Long?, epKey: String? = null) {
        val now = System.currentTimeMillis()
        val suffix = epKey?.let { ":$it" }.orEmpty()
        prefs.edit().apply {
            if (tmdb != null && tmdb > 0L) putLong(rowKey("tmdb:$tmdb$suffix"), now)
            if (!imdb.isNullOrBlank()) putLong(rowKey("imdb:$imdb$suffix"), now)
        }.apply()
    }

    /** Vědomé uložení/vrácení zdroje ruší náhrobek řádku i blokaci CELÉHO titulu („chci ho zpátky"). */
    fun clear(imdb: String?, tmdb: Long?, epKey: String? = null) {
        val suffix = epKey?.let { ":$it" }.orEmpty()
        prefs.edit().apply {
            if (tmdb != null && tmdb > 0L) {
                remove(rowKey("tmdb:$tmdb$suffix")); remove("${LEGACY_ROW_PREFIX}tmdb:$tmdb$suffix")
                remove(titleKey("tmdb:$tmdb")); remove("${LEGACY_TITLE_PREFIX}tmdb:$tmdb")
            }
            if (!imdb.isNullOrBlank()) {
                remove(rowKey("imdb:$imdb$suffix")); remove("${LEGACY_ROW_PREFIX}imdb:$imdb$suffix")
                remove(titleKey("imdb:$imdb")); remove("${LEGACY_TITLE_PREFIX}imdb:$imdb")
            }
        }.apply()
    }

    fun blockTitle(imdb: String?, tmdb: Long?) {
        val now = System.currentTimeMillis()
        prefs.edit().apply {
            if (tmdb != null && tmdb > 0L) putLong(titleKey("tmdb:$tmdb"), now)
            if (!imdb.isNullOrBlank()) putLong(titleKey("imdb:$imdb"), now)
        }.apply()
        Timber.i("[SIEVE] blokace titulu tmdb=%s imdb=%s (odebráno z Filmotéky)", tmdb, imdb)
    }

    /** Vyhoď záznamy, které uživatel (tohoto profilu) smazal a od té doby je nikdo nepřepsal novějším uložením. */
    fun apply(list: List<WorkingSource>): List<WorkingSource> {
        val (tombs, titleTombs) = read()
        if (tombs.isEmpty() && titleTombs.isEmpty()) return list
        return list.filterNot { r ->
            val suffix = r.epKey?.let { ":$it" }.orEmpty()
            val byTmdb = if (r.tmdb > 0L) tombs["tmdb:${r.tmdb}$suffix"] else null
            val byImdb = if (r.imdb.isNotBlank()) tombs["imdb:${r.imdb}$suffix"] else null
            // Blokace celého titulu platí na KAŽDOU jeho identitu (film, sezóna, díl).
            val byTitleTmdb = if (r.tmdb > 0L) titleTombs["tmdb:${r.tmdb}"] else null
            val byTitleImdb = if (r.imdb.isNotBlank()) titleTombs["imdb:${r.imdb}"] else null
            val deletedAt = maxOf(maxOf(byTmdb ?: 0L, byImdb ?: 0L), maxOf(byTitleTmdb ?: 0L, byTitleImdb ?: 0L))
            if (deletedAt <= 0L) return@filterNot false
            // AUTO záznam (backend ho klidně vyrobí znovu) zůstane odklizený po celou platnost náhrobku;
            // ručně uložený zdroj novější než smazání = vědomé vrácení na jiném zařízení → nech ho být.
            r.auto || r.savedAtMs <= deletedAt
        }
    }

    private companion object {
        /** 90 dní — pak se náhrobek uklidí, ať prefs nerostou donekonečna. */
        const val TTL_MS = 90L * 24 * 60 * 60 * 1000
        const val ROW_PREFIX = "sieve_tombp_"
        const val TITLE_PREFIX = "sieve_tombtitlep_"
        /** Staré společné náhrobky (před 2026-12-19) — čtou se pro všechny profily, nové se nepíšou. */
        const val LEGACY_ROW_PREFIX = "sieve_tomb_"
        const val LEGACY_TITLE_PREFIX = "sieve_tombtitle_"
    }
}
