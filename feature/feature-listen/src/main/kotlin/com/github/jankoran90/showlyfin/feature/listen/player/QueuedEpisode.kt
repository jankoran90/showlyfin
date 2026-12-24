package com.github.jankoran90.showlyfin.feature.listen.player

/** Položka fronty podcastových epizod (čeká na přehrání po dokončení aktuální). */
data class QueuedEpisode(
    val itemId: String,
    val episodeId: String,
    val title: String,
    val coverUrl: String?,
    val guest: String? = null,        // vyparsovaný host (zvýraznit, jako v detailu)
    val description: String? = null,  // popis epizody (zobrazit pod názvem)
    val podcastTitle: String? = null, // název podcastu (z kterého epizoda je)
    /**
     * LEVER (SHW-61): RSS / YouTube epizoda — přímá audio URL bez ABS session.
     * Null = klasická ABS epizoda (přehrává se přes [AbsRepository.startEpisodePlayback]).
     * Pro `direct` epizody je [episodeId] zároveň `mediaId` přehrávače ("rss:…" / "yt:…").
     */
    val direct: DirectAudio? = null,
    /** Díl knihy z dílů (série přehraná jako kniha) — pořadí je dané, ve frontě nejde přeřadit (user 19. 12. 08:36). */
    val bookPart: Boolean = false,
    /** N54: identita knihy (klíč první kapitoly) — dvě knihy téhož pořadu za sebou se nespojí v jednu. */
    val bookId: String? = null,
    /** N54: pořadí kapitoly v knize (1…) a počet kapitol; 0 = neznámé (stará fronta). */
    val bookChapter: Int = 0,
    val bookChapters: Int = 0,
    /**
     * N96 (user 24. 12. Ano): díl audioknihy z YouTube — název knihy, autor a čtenář pro přehrávač, mini přehrávač
     * a Pokračovat („Autor · čte X“ místo názvu videa / kanálu). Null = obyčejný díl pořadu (i stará fronta).
     */
    val book: EpisodeBook? = null,
) {
    /** Název ve frontě: díl knihy s číslem kapitoly (díly NaVýbornou mají stejný název, user 19. 12.). */
    val queueTitle: String
        // N80: kniha v jednom dílu (dlouhé video z YouTube) nemá „Kap. 1/1“ — kapitoly má vlastní, uvnitř dílu.
        get() = if (bookChapter > 0 && bookChapters > 1) "Kap. $bookChapter/$bookChapters · $title" else title
}

/** Přímý audio zdroj (RSS enclosure nebo náš YouTube proxy) pro frontu/přehrávač bez ABS. */
data class DirectAudio(
    /** Přehratelná audio URL (RSS enclosure nebo `/api/yt/stream/{id}?kind=audio` — stabilní). */
    val url: String,
    val durationSec: Double,
    /** Autor pro metadata přehrávače (název kanálu / podcastu). */
    val author: String?,
)
