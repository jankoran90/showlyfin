package com.github.jankoran90.showlyfin.ui.slovophone

import com.github.jankoran90.showlyfin.feature.listen.KidsSourceAccess
import com.github.jankoran90.showlyfin.feature.listen.player.PodcastLinkStore

/**
 * Pojistka navigace dětského profilu (user 2026-10-12: z přehrávače Ďábelských kár se dítě
 * proklikalo na CELÉ Na výbornou). Každý push detailu jde přes tohle — ať se na zdroj klikne
 * odkudkoli (přehrávač, mini-přehrávač, Domů, Poslech): celý schválený zdroj projde, zdroj se
 * schválenou jen SÉRIÍ se přepíše na tu sérii, neschválené se neotevře (null).
 */
internal fun kidsGuard(
    entry: SlovoDetailEntry,
    kidsKeys: Set<String>,
    links: List<PodcastLinkStore.LinkGroup>,
): SlovoDetailEntry? = when (entry) {
    // Dítě Procházet nemá (user 2026-12-15 17:12); dílo z Hry a četba projde, jen když ho přidal rodič v Matyho polici
    // (klíč `rss:cro:…` / `youtube:ytkniha:…` v kidsKeys) — žádná výjimka pro katalog.
    is SlovoDetailEntry.RssPodcast -> guardSource("rss:${entry.feedUrl}", entry.seriesFilter, kidsKeys, entry) { s ->
        entry.copy(seriesFilter = s.slug, title = s.title)
    }
    is SlovoDetailEntry.YoutubeChannel -> guardSource("youtube:${entry.handle}", entry.seriesFilter, kidsKeys, entry) { s ->
        entry.copy(seriesFilter = s.slug, title = s.title)
    }
    is SlovoDetailEntry.CtvProgram -> guardSource("ctv:${entry.ctvId}", entry.seriesFilter, kidsKeys, entry) { s ->
        entry.copy(seriesFilter = s.slug, title = s.title)
    }
    is SlovoDetailEntry.MergedPodcast -> {
        val members = links.firstOrNull { it.id == entry.groupId }?.members.orEmpty()
        when {
            // Sloučená obrazovka načítá díly VŠECH členů → celá jen se všemi schválenými (prohlídka 19. 12., P1:
            // schválení jednoho zdroje dřív otevřelo i neschválený druhý zdroj pořadu).
            members.isNotEmpty() && members.all { KidsSourceAccess.isWholeSourceApproved(kidsKeys, it) } -> entry
            // Jinak jen schválený člen samostatně, pak schválená série člena.
            else -> members.firstOrNull { KidsSourceAccess.isWholeSourceApproved(kidsKeys, it) }
                ?.let { memberEntry(it, entry.title, entry.highlightEpisodeKey, slug = null) }
                ?: members.firstNotNullOfOrNull { key ->
                    KidsSourceAccess.approvedSeries(kidsKeys, key).firstOrNull()?.let { s ->
                        memberEntry(key, s.title, entry.highlightEpisodeKey, s.slug)
                    }
                }
        }
    }
    is SlovoDetailEntry.PodcastDetail -> entry.takeIf { "abs:${it.itemId}" in kidsKeys }
    // Katalog Audioteky (ceny, nákup) dětem ne.
    is SlovoDetailEntry.AudiotekaBook, is SlovoDetailEntry.AudiotekaSeries, is SlovoDetailEntry.AudiotekaWeb -> null
    // Série a kolekce (úpravy, celý rodinný seznam) dětem ne.
    is SlovoDetailEntry.Serie, SlovoDetailEntry.Kolekce -> null
    // Revize P2: detail knihy (verze z fóra, YouTube) a stránka autora jsou jen pro dospělé.
    // Katalog #20 KD1: kniha z knihovny (karta s ID) se dítěti otevře jako jeho jednoduchý detail, jako dřív.
    is SlovoDetailEntry.Kniha -> entry.seed.bookId?.let { SlovoDetailEntry.AudiobookDetail(it) }
    is SlovoDetailEntry.Autor -> null
    else -> entry
}

private fun guardSource(
    sourceKey: String,
    seriesFilter: String?,
    kidsKeys: Set<String>,
    entry: SlovoDetailEntry,
    toSeries: (KidsSourceAccess.Series) -> SlovoDetailEntry,
): SlovoDetailEntry? = when {
    seriesFilter != null ->
        entry.takeIf { KidsSourceAccess.isSeriesApproved(kidsKeys, sourceKey, seriesFilter) || sourceKey in kidsKeys }
    KidsSourceAccess.isWholeSourceApproved(kidsKeys, sourceKey) -> entry
    else -> KidsSourceAccess.approvedSeries(kidsKeys, sourceKey).firstOrNull()?.let(toSeries)
}

/** Člen sloučeného pořadu jako samostatný zdroj ([slug] = jen schválená série). */
private fun memberEntry(sourceKey: String, title: String, highlight: String?, slug: String?): SlovoDetailEntry {
    val type = sourceKey.substringBefore(':')
    val ref = sourceKey.substringAfter(':')
    return when (type) {
        "youtube" -> SlovoDetailEntry.YoutubeChannel(ref, title, highlight, seriesFilter = slug)
        "ctv" -> SlovoDetailEntry.CtvProgram(ref, title, highlight, seriesFilter = slug)
        else -> SlovoDetailEntry.RssPodcast(ref, title, highlight, seriesFilter = slug)
    }
}
