package com.github.jankoran90.showlyfin.data.uploader

import com.github.jankoran90.showlyfin.data.uploader.model.UploaderStream

// Datové typy a klíče zapamatovaných zdrojů — vyňaty z [WorkingSourceStore] (úklid 2026-12-19, strop souboru).

/**
 * Plan SIEVE (SHW-38, S2): paměť zdroje, který pro daný film reálně fungoval.
 *
 * Když uživatel po pár minutách potvrdí „tohle sedí 👍", uložíme přesně ten Stremio/RD zdroj.
 * Příště ho Detail připne nahoru pickeru jako „⭐ Naposledy fungovalo" a nabídne 1-tap přehrání /
 * poslání na TV (FERRY).
 *
 * KLÍČOVÁNÍ (root cause 2026-06-13, device log): primárně podle **tmdbId**, protože to je k dispozici
 * VŽDY — při ukládání i při studeném načtení detailu. `imdbId` se u položek z doporučení/TMDB dohledá
 * až o chvíli později (`load()` četl `get("")` → nic), kdežto uložení proběhlo později s imdb už
 * dohledaným → klíče se rozešly a paměť „mizela" po restartu. tmdb klíč to spojí; imdb je sekundární.
 *
 * ÚLOŽIŠTĚ: **vlastní** SharedPreferences soubor (`sieve_working_sources`), NE sdílené `trakt_prefs` —
 * `TraktTokenProvider.revokeToken()` dělá `edit().clear()`, který by jinak při odhlášení Traktu smetl
 * i naši paměť.
 */
data class WorkingSource(
    val imdb: String = "",
    val tmdb: Long = 0L,
    val title: String = "",
    val stream: UploaderStream = UploaderStream(),
    val savedAtMs: Long = 0L,
    // NEMĚNNÉ datum prvního uložení zdroje (user 2026-07-22). `savedAtMs` se bumpuje při každém přepisu
    // zdroje (reverify/auto→auto) kvůli sync-mergi (novější vyhrává) → NESMÍ sloužit k řazení „Nedávno
    // přidané" ve Filmotéce, jinak re-cache/re-ranking vynese film nahoru. `firstSavedAtMs` se set jednou
    // (backend `upsert_profile_working_source` ho zachová) → stabilní datum working-only filmu. 0 = starý
    // záznam bez pole → fallback na savedAtMs.
    val firstSavedAtMs: Long = 0L,
    // LAPIDARY (SHW-96): true = auto-nacachováno naším enginem (cache-one); false = user-confirmed „👍".
    // Backend auto-zápis NEPŘEPÍŠE user-confirmed. Flag musí přežít round-trip app→server (proto v modelu).
    val auto: Boolean = false,
    // VLTAVA (SHW-110) F6b: hotová URL plakátu pro tituly BEZ TMDB identity (ČT iVysílání) — jinak by
    // karta ve Filmotéce zůstala prázdná (enricher nemá co dohledat). U běžných filmů zůstává null.
    val poster: String? = null,
    // VLTAVA F6b (user 2026-07-28 „ve filmotéce i na kartě filmu chybí popisky"): popis pro tituly BEZ
    // TMDB identity. Běžné filmy si popis dotáhne enricher/ČSFD podle tmdb/imdb — ČT titul nemá podle
    // čeho, takže si ho nese s sebou. U ostatních zůstává null.
    val overview: String? = null,
    // Rok a žánry — opět jen pro tituly bez TMDB (ČT). Bez nich vypadá řádek Filmotéky poloprázdný proti
    // ostatním filmům (user 2026-07-28 „nesourodnost"); žánry navíc krmí žánrovou pojistku věkového gate.
    val year: Int? = null,
    val genres: List<String>? = null,
    // SEZONA (SHW-113): zdroj patří konkrétnímu DÍLU seriálu, ne celému titulu. Bez těchhle polí se
    // zapamatovaný zdroj z S1E1 nabízel i u S3E7 (klíč byl jen tmdb/imdb seriálu). `epKey` je odvozený
    // řetězec („s1e1") — nese identitu na SERVER, kde `derive_row_id` bere 0 jako CHYBĚJÍCÍ id, takže
    // dvojice season/episode by u speciálů (season 0) spadla zpět na tmdb a všechny díly by se slily
    // do jednoho řádku. Film má všechna tři pole null → identita i řádek na serveru beze změny.
    val season: Int? = null,
    val episode: Int? = null,
    val epKey: String? = null,
)

/** SEZONA: identita dílu pro klíče, náhrobky i serverový `row_id`. Film (bez S/E) → null. */
fun epKeyOf(season: Int?, episode: Int?): String? =
    if (season != null && episode != null) "s${season}e$episode" else null

/**
 * SEZONA fáze 2: identita CELÉ SEZÓNY („s1"). Nese „zdroj sezóny" = receptura, podle které se pro
 * každý další díl vybere odpovídající zdroj (season pack přes stejný infoHash, jinak stejná release
 * grupa + rozlišení). Nekoliduje s dílem — ten má vždy tvar „s1e4".
 */
fun seasonKeyOf(season: Int?): String? = season?.let { "s$it" }

/**
 * SEZONA fáze 3b — je tenhle záznam RECEPTURA CELÉ SEZÓNY („s1"), ne díl („s1e4") ani film (epKey null)?
 * Rozhoduje o tom, co patří do knihovny jako KARTA SERIÁLU: sezóna ano (má z čeho hrát celý seriál),
 * jednotlivý díl ne (ten o seriálu nic nevypovídá a jako „film" by do Filmotéky naskákal N×).
 */
fun WorkingSource.isSeasonRecipe(): Boolean = season != null && episode == null && epKey != null

/**
 * SENTINEL (bod 3 část B) — počítá se tenhle uložený zdroj jako „hraje hned / uložený" (odznak na kartě +
 * členství ve Filmotéce + řada „Uloženo k přehrání")? JEN když je reálně přehratelný CACHED — mirror
 * `streamHealth`: `sdilej://` hraje přes proxy; RD torrent musí být `rdReady`/`rdSaved`. Auto zdroj, který
 * backend cron nebo on-detail-open re-verify sesadil na pouhé `rdDownloadable` (RD ho po čase evikoval),
 * do Filmotéky ani na ikonku NEPatří — jinak by lhal „uloženo" a klik by skončil zásekem/stahováním.
 * 🔒 user-confirmed (`auto=false`) = VŽDY započítán (userova vědomá volba, backend ho taky nikdy nesahá).
 */
fun WorkingSource.isSavedPlayable(): Boolean =
    !auto ||
        stream.url?.startsWith("sdilej://") == true ||
        stream.quality.rdReady ||
        stream.quality.rdSaved

/**
 * CATALOGUE (SHW-98) — položka dávkového backfillu zdrojů (jeden titul do serverové fronty).
 * SEZONA f3b: [kind] = "show" → server si titul rozloží na JEDNOTLIVÉ SEZÓNY a každou zařadí zvlášť
 * (dřív se u seriálů hledala jen první sezóna, a to mimo frontu, tedy bez retry).
 */
data class BackfillItem(
    val imdb: String,
    val tmdb: Long,
    val title: String,
    val year: Int?,
    val kind: String = "movie",
)
