package com.github.jankoran90.showlyfin.feature.listen

/**
 * PERCH (SHW-69): cíl skoku z poslechového přehrávače na seznam dílů RODIČOVSKÉHO pořadu/knihy.
 *
 * Klik na cover v přehrávači (hraje „TUNA VERSUS – ep. 1") → otevři obrazovku „TUNA VERSUS" se všemi
 * díly, ať si lze vybrat jiný. Funguje napříč CELÝM Poslechem — typ + identifikátor rodiče se odvodí
 * z hrané epizody ([AudiobookPlayerViewModel.currentSourceTarget]):
 *  - ABS audiokniha → [Audiobook] (ABS itemId)
 *  - ABS podcast    → [Podcast]   (ABS itemId)
 *  - RSS / NaVýbornou → [Rss]     (feedUrl, např. `premium:navybornou`)
 *  - YouTube        → [Youtube]   (channel handle/id)
 */
sealed interface ListenSourceTarget {
    /** [asKid] = kniha hraje pod Matyho účtem → karta se otevře v Matyho režimu (revize 2.0.4 P1). */
    data class Audiobook(val itemId: String, val asKid: Boolean = false) : ListenSourceTarget
    data class Podcast(val itemId: String) : ListenSourceTarget
    /** [episodeKey] = klíč právě hrané epizody (`rss:`/`yt:`) → zvýraznění + scroll v obsahu zdroje. */
    data class Rss(val feedUrl: String, val title: String, val episodeKey: String? = null) : ListenSourceTarget
    data class Youtube(val handle: String, val title: String, val episodeKey: String? = null) : ListenSourceTarget
    /** Slovo 2026-10-13 (user „ťuk na obrázek v přehrávači nehodí do knihy Po jedné stopě") — ČT pořad. */
    data class Ctv(val ctvId: String, val title: String, val episodeKey: String? = null) : ListenSourceTarget

    /**
     * RESONANCE (SHW-81): offline stažený pořad (proklik z přehrávače u epizody hrané z lokálního
     * souboru — `itemId="offline"`). [showTitle] = název pořadu, [episodeKey] = klíč hrané epizody
     * (dl.key) → otevři offline detail pořadu + zvýrazni/scroll na epizodu.
     */
    data class Offline(val showTitle: String, val episodeKey: String? = null) : ListenSourceTarget
}
