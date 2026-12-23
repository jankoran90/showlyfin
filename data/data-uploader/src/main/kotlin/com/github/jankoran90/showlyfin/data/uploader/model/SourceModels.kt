package com.github.jankoran90.showlyfin.data.uploader.model

import com.google.gson.annotations.SerializedName

/**
 * PRESET (SHW-65): dynamický správce ZDROJŮ Poslechu (YouTube kanály + RSS podcasty).
 * Seznam zdrojů je SDÍLENÝ na serveru → přidám na jednom telefonu, vidí celá rodina.
 * Streaming-first: nic se nestahuje na server (na rozdíl od ABS) → sedí do filozofie nezávislosti.
 */

/** Uložený zdroj ve sdíleném serverovém store (`/api/sources`). */
data class PodcastSource(
    val id: String,
    val type: String,                 // "youtube" | "rss"
    val ref: String,                  // youtube: channel_id/@handle ; rss: feed_url
    val title: String,
    val thumbnail: String? = null,
    @SerializedName("added_at") val addedAt: Long? = null,
    /** EXODUS (SHW-67): prémiový zdroj rodiny (NaVýbornou přes herolink) — pin nahoru, odznak, nemazat. */
    val premium: Boolean = false,
    /**
     * PROFIL (2026-08-16, „zdroje per profil + sdílení") — profileUuid profilu, který zdroj přidal.
     * null = zdroj vznikl PŘED touhle featurou (legacy) → viditelný VŠEM (zachování stávajícího
     * chování, žádná migrace dat). Nové zdroje jsou viditelné jen tomu, kdo je přidal, dokud je
     * explicitně nesdílí ([com.github.jankoran90.showlyfin.core.domain.ProfileConfig.sharedSourceKeys]).
     */
    @SerializedName("added_by") val addedBy: String? = null,
) {
    /** Klíč zdroje `type:ref` (whitelisty dětí, sdílení, skrytí). */
    val key: String get() = "$type:$ref"

    /**
     * Profilová viditelnost zdroje — JEDINÉ místo pravidla (dřív kopie jen v ListenScreen, globální
     * hledání a Android Auto ho obcházely; Codex sweep 2026-10-12). Dítě ([isKids]) vidí jen
     * schválené ([kidsVisibleKeys]); dospělý svoje + legacy (bez `addedBy`) + sdílené ([sharedKeys]).
     */
    fun isVisibleTo(
        myUuid: String?,
        isKids: Boolean,
        sharedKeys: Set<String>,
        kidsVisibleKeys: Set<String>,
    ): Boolean =
        if (isKids) key in kidsVisibleKeys
        else addedBy.isNullOrBlank() || addedBy == myUuid || key in sharedKeys
}

/** Odpověď store endpointů (`/api/sources` GET/POST/DELETE). */
data class SourcesResponse(
    val sources: List<PodcastSource> = emptyList(),
    val added: Boolean? = null,
    val source: PodcastSource? = null,
)

/** Tělo POST `/api/sources` — přidání zdroje (po vybrání z hledání). */
data class AddSourceRequest(
    val type: String,
    val ref: String,
    val title: String,
    val thumbnail: String? = null,
    /** PROFIL (2026-08-16) — profil, co zdroj přidává (viz [PodcastSource.addedBy]). */
    @SerializedName("added_by") val addedBy: String? = null,
)

/**
 * Výsledek hledání / objevovací karta zdroje (`/api/sources/search` i `/api/sources/browse`).
 * AGORA: backend obohacuje kartu o [summary] (popis), [episodeCount] (počet epizod) a [category]
 * (název kategorie) — reuse stejného tvaru pro hledání i objevování.
 */
data class SourceSearchResult(
    val type: String,                 // "youtube" | "rss"
    val ref: String,
    val title: String,
    val subtitle: String? = null,     // "YouTube kanál" / autor podcastu (KDO PROVÁZÍ)
    val thumbnail: String? = null,
    val summary: String? = null,                                    // krátký popis pořadu
    @SerializedName("episode_count") val episodeCount: Int? = null, // počet epizod
    val category: String? = null,                                   // název kategorie
    /** K poslechu zdarma (`/api/prochazet/souvisejici`): proč je to táž kniha / hra („stejný název · autor …"). */
    @SerializedName("duvod") val matchReason: String? = null,
    /** Dílo z Procházet: id kategorie (hry, humor, cetba…); „Do knihovny“ jen u her a humoru. */
    val kat: String? = null,
    /** Dílo z Procházet: o čem to je, 2–3 věty (Radiotéka / shrnutí AI; user 2026-12-14 20:32). */
    val about: String? = null,
    /** Dílo je puštěné dětem (Procházet › Vybráno pro děti); jen u `dilo` v souvisejících. */
    @SerializedName("deti") val kidsVisible: Boolean? = null,
    /** FOLIANT F4: autor / hrají / čte / rok díla zvlášť (dřív se hádalo z podtitulku → herci jako autoři). */
    @SerializedName("autor") val author: String? = null,
    @SerializedName("hraji") val cast: String? = null,
    @SerializedName("cte") val reader: String? = null,
    @SerializedName("rok") val year: String? = null,
    /** Hledat › knihy (`ytkniha:`): jiné nahrávky téže knihy — karta knihy je ukáže mezi verzemi (dozor 22. 12.). */
    val alternatives: List<SourceSearchResult>? = null,
    /** Délka celé nahrávky v sekundách (dozor 22. 12.: ne z textu podtitulku); null = server ji nezná. */
    @SerializedName("delka") val durationSec: Double? = null,
    /** Kdo nahrávku nahrál na YouTube (kanál) — rozliší stejnojmenné verze na kartě knihy. */
    @SerializedName("nahral") val uploader: String? = null,
)

data class SourceSearchResponse(
    val results: List<SourceSearchResult> = emptyList(),
)

/**
 * AGORA (objevovací modul): kategorie podcastů pro danou zemi (`/api/sources/categories`).
 * CZ kategorie ≠ Apple žánr — kategorie patří vždy ke konkrétní zemi.
 */
data class SourceCategory(
    val id: Int,
    val name: String,
    val slug: String? = null,
    val color: String? = null,
)

data class CategoriesResponse(
    val categories: List<SourceCategory> = emptyList(),
    val country: String = "cz",
)

/** Odpověď objevovacího procházení (`/api/sources/browse`) — karta = [SourceSearchResult]. */
data class SourceBrowseResponse(
    val results: List<SourceSearchResult> = emptyList(),
    val country: String = "cz",
    val mode: String = "active",
)

/**
 * Hledat › Procházet (Slovo 2026-12-14): kategorie mluveného slova (`/api/prochazet`) — rozhlasové hry, četba,
 * pohádky… z Českého rozhlasu; [preview] = nejnovější díla jako karty (otevírají se jako RSS pořad `cro:…`).
 */
data class BrowseCategory(
    val id: String,
    val title: String,
    val count: Int = 0,
    @SerializedName("ukazka") val preview: List<SourceSearchResult> = emptyList(),
)

data class BrowseCategoriesResponse(
    @SerializedName("kategorie") val categories: List<BrowseCategory> = emptyList(),
    /** Nejčastější herci a čtenáři (počet děl) — „vyklikat přední herce", user 2026-12-14 18:51. */
    @SerializedName("herci") val actors: List<BrowseFacet> = emptyList(),
    /** Server ještě dotahuje díla z YouTube / katalog Mluveného Panáčka. */
    @SerializedName("nacitani") val loadingMore: Boolean = false,
)

data class BrowseActorsResponse(@SerializedName("herci") val actors: List<BrowseFacet> = emptyList())

/** Podsekce kategorie (žánr nebo pořad) s počtem děl. */
data class BrowseFacet(val title: String, val count: Int = 0)

/** Díla jedné kategorie (`/api/prochazet/{id}`) s podsekcemi k filtrování. */
/** Dílo uložené v knihovně → dotaz na aktuální kartu (`/api/prochazet/karty`). */
data class SavedWorkRef(val ref: String, val title: String)

data class SavedWorksCardsBody(@SerializedName("dila") val works: List<SavedWorkRef>)

/** Aktuální karty uložených děl ve stejném pořadí; null = dílo už v katalogu není. */
data class SavedWorksCardsResponse(@SerializedName("karty") val cards: List<SourceSearchResult?> = emptyList())

data class BrowseCategoryResponse(
    val title: String = "",
    @SerializedName("zanry") val genres: List<BrowseFacet> = emptyList(),
    /** Témata (rodina, válka, Vánoce…) — nahradila „Pořad“ (user 2026-12-16 09:25). */
    @SerializedName("temata") val topics: List<BrowseFacet> = emptyList(),
    /** Desetiletí nahrávky „1980–89“ (user 2026-12-16 09:29). */
    @SerializedName("dekady") val decades: List<BrowseFacet> = emptyList(),
    /** U herce: díla po kategoriích (Rozhlasové hry 12, Četba 3…). */
    @SerializedName("kategorie") val categories: List<BrowseFacet> = emptyList(),
    @SerializedName("herci") val actors: List<BrowseFacet> = emptyList(),
    /** Počet děl „Pro děti“ při ostatních filtrech (user 2026-12-17). */
    @SerializedName("pro_deti") val forKidsCount: Int = 0,
    val results: List<SourceSearchResult> = emptyList(),
    /** Stránka herce / autora: jeho knihy v Audiotéce (napojení Audioteky na katalog, user 2026-12-14 18:58). */
    @SerializedName("audioteka") val audioteka: List<BrowseAtBook> = emptyList(),
)

/** Kniha Audioteky v odpovědi Procházet (tvar `/api/audioteka/search`). */
data class BrowseAtBook(
    val id: String = "",
    val type: String = "book",
    val title: String = "",
    val authors: List<String> = emptyList(),
    val lectors: List<String> = emptyList(),
    val publisher: String? = null,
    val image: String? = null,
    val price: String? = null,
    @SerializedName("price_regular") val priceRegular: String? = null,
    @SerializedName("price_club") val priceClub: String? = null,
    @SerializedName("in_club") val inClub: Boolean = false,
    val free: Boolean = false,
    val minutes: Int? = null,
    val url: String? = null,
    @SerializedName("in_library") val inLibrary: String? = null,
    @SerializedName("in_library_lib") val inLibraryLib: String? = null,
) {
    fun toAtBook() = com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook(
        id = id, isSeries = type == "series", title = title, authors = authors, lectors = lectors, publisher = publisher,
        imageUrl = image, price = price?.replace(' ', ' '), priceRegular = priceRegular?.replace(' ', ' '),
        priceClub = priceClub?.replace(' ', ' '), inClub = inClub, free = free, minutes = minutes?.takeIf { it > 0 },
        rating = null, url = url, inLibrary = inLibrary, inLibraryLib = inLibraryLib,
    )
}

/**
 * Police souvisejících děl u titulu (`/api/prochazet/souvisejici`, user 2026-12-14 19:05: „Od autora / Čte X /
 * kategorie … chci všude, proklikávací, zobrazit vše"). [cid] = stránka v Procházet pro „Vše ›"
 * (`herec:<jméno>`, `autor:<jméno>`, id kategorie).
 */
data class RelatedShelf(
    val title: String = "",
    val cid: String = "",
    val count: Int = 0,
    val items: List<SourceSearchResult> = emptyList(),
)

data class RelatedResponse(
    /** Táž kniha / hra zdarma (YouTube ověřené Panáčkem, Český rozhlas) s důvodem shody. */
    @SerializedName("zdarma") val free: List<SourceSearchResult> = emptyList(),
    /** Hlavní herci / čtenáři titulu, kteří mají v katalogu díla (chip → stránka herce). */
    @SerializedName("herci") val actors: List<BrowseFacet> = emptyList(),
    @SerializedName("police") val shelves: List<RelatedShelf> = emptyList(),
    /** Právě otevřené dílo (s [SourceSearchResult.kat]) — detail podle něj nabídne „Do knihovny“. */
    @SerializedName("dilo") val work: SourceSearchResult? = null,
)

/** RSS podcast feed → epizody (`/api/rss/feed`). audio_url = přímá enclosure URL (ExoPlayer hraje rovnou). */
data class RssFeed(
    val title: String? = null,
    val image: String? = null,
    /** Autor / stanice pořadu (itunes:author), hlavička detailu (DP1, 2026-12-23); starý server = null. */
    val author: String? = null,
    val episodes: List<RssEpisode> = emptyList(),
)

data class RssEpisode(
    val id: String,
    val title: String = "",
    @SerializedName("audio_url") val audioUrl: String,
    val date: String? = null,
    val description: String? = null,
    val duration: String? = null,     // itunes:duration ("HH:MM:SS" / "MM:SS" / sekundy)
    val image: String? = null,
    /** EXODUS (SHW-67) E2: video epizody v JF knihovně (NaVýbornou) — tlačítko Video / cast na TV. */
    @SerializedName("jf_item_id") val jfItemId: String? = null,
    /** Stránka dílu u autora (RSS `<link>`) — sdílení neprémiového dílu přímým odkazem (2026-12-06). */
    val link: String? = null,
)

/**
 * AGORA (SHW, F5): kandidát VIDEO verze audio epizody nalezený na YouTube (`/api/sources/episode-video`).
 * U epizod BEZ vlastního video v JF knihovně (tj. ne NaVýbornou) lze dohledat video verzi na YouTube
 * a přehrát ji / poslat na TV stejnou cestou jako YouTube kanál (proxy `/api/yt/stream/{id}?kind=video`).
 */
data class EpisodeVideo(
    val id: String,                   // yt_video_id
    val title: String = "",
    val uploader: String = "",
    val duration: Int = 0,            // sekundy
)

data class EpisodeVideoResponse(
    val results: List<EpisodeVideo> = emptyList(),
)

/**
 * CRUISE (SHW-70): sjednocená přehratelná epizoda libovolného zdroje (YouTube/RSS/NaVýbornou) s PŘÍMOU
 * stream URL. Vrací [PodcastSourcesRepository.loadEpisodes] — datová vrstva vlastní stavbu URL (YT proxy
 * vs RSS enclosure), spotřebitel (Android Auto browse strom) jen postaví MediaItem.
 */
data class SourceEpisode(
    val id: String,
    val title: String,
    val subtitle: String? = null,     // název zdroje (autor/kanál)
    val streamUrl: String,
    val imageUrl: String? = null,
    val date: String? = null,
    /** Klíč resume SJEDNOCENÝ s in-app přehrávačem (`yt:<id>` / `rss:<id>`) → pozice se sdílí
     *  mezi appkou a Android Auto + položka jde do AA „Pokračovat" (CRUISE). */
    val resumeKey: String? = null,
    /**
     * AGORA (Timeline): popis epizody „o čem to je" (RSS `description` / YouTube `description`).
     * Přenáší se až do feedu, aby Timeline řádek ukázal pár řádků popisu (ExpandableText) bez
     * druhého fetche feedu. Může chybět (null) u zdrojů bez popisu.
     */
    val description: String? = null,
    /** AGORA (Timeline): délka epizody v sekundách (0 = neznámá) — pro download request i případný štítek. */
    val durationSec: Double = 0.0,
    /** TRAWL (Slovo, 2026-09-02): počet zhlédnutí — jen YouTube fulltext hledání ho posílá, jinak null. */
    val viewCount: Long? = null,
    /** TRAWL: `"$type:$ref"` zdroje (parita s [PodcastTimelineViewModel] `sourceKey`) — jen z
     *  [PodcastSourcesRepository.searchEpisodes], pro filtr skrytých pořadů při stažení z výsledků. */
    val sourceKey: String? = null,
    /** EXODUS (SHW-67) E2 / ADAPT (2026-09-04): RSS video epizody v JF knihovně (NaVýbornou) — jen z
     *  [PodcastSourcesRepository.loadEpisodes] (RSS větev, z [RssEpisode.jfItemId]); umožňuje spustit
     *  VIDEO verzi epizody i mimo zdrojovou obrazovku (Domů „Pokračovat"). Null = RSS bez videa / jiný zdroj. */
    val jfItemId: String? = null,
    /** Slovo 2026-10-13 — ČT řada dílu („Po jedné stopě do Afriky I") → Domů ukáže díl jako kapitolu knihy. */
    val seriesTitle: String? = null,
    /** Stránka dílu u autora (RSS `<link>`) — sdílení přímým odkazem; jen RSS zdroje. */
    val link: String? = null,
)
