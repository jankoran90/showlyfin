package com.github.jankoran90.showlyfin.ui.slovophone

import com.github.jankoran90.showlyfin.feature.listen.books.parovani.KPotvrzeniRow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.BookmarkOpeners
import com.github.jankoran90.showlyfin.feature.listen.bookmarks.BookmarksScreen
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.model.PodcastSource
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel
import com.github.jankoran90.showlyfin.feature.listen.PodcastLinkLookupViewModel
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AUDIOTEKA_SHELF_URL
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaCatalogScreen
import com.github.jankoran90.showlyfin.feature.listen.audioteka.AudiotekaPrefs
import com.github.jankoran90.showlyfin.feature.listen.ui.BooksContent
import com.github.jankoran90.showlyfin.feature.listen.ui.DownloadsScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.FollowingContent
import com.github.jankoran90.showlyfin.feature.listen.ui.HomeRow
import com.github.jankoran90.showlyfin.feature.listen.ui.HomeScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.PodcastDiscoveryScreen
import com.github.jankoran90.showlyfin.feature.listen.search.UnifiedSearchScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.QueueScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.SourceManagerScreen
import com.github.jankoran90.showlyfin.feature.listen.ui.TimelinePage
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/**
 * AMPHORA (SHW-124) F1 — obsah jedné sekce (místa lišty nebo položky z Víc). Vyčleněno ze
 * [SlovoPhoneShell] (anti-monolit). Pořady = Nové (dřívější Timeline) | Sledované jako dvě přejížděcí
 * strany (dnes záložky Domů, user 2026-11-23); Hledat = jedno hledání pro všechno (F3).
 */
@Composable
internal fun SlovoSectionContent(
    section: SlovoSection,
    isKidsProfile: Boolean,
    listenVm: ListenViewModel,
    podcastLinkLookup: PodcastLinkLookupViewModel,
    onMenu: () -> Unit,
    onPush: (SlovoDetailEntry) -> Unit,
    onSelectSection: (SlovoSection) -> Unit,
    expandMiniPlayer: () -> Unit,
) {
    val listenState by listenVm.uiState.collectAsStateWithLifecycle()
    val activeProfileKey = listenVm.activeProfile.collectAsStateWithLifecycle().value?.profileUuid.orEmpty()
    val podcastDownloads by listenVm.offlinePodcasts.collectAsStateWithLifecycle()
    // Katalog #20 KD1/JD1: každá kniha z knihovny (i dětská knihovna, Fronta, Stažené, Domů) → jedna karta knihy;
    // kniha mimo načtený seznam dostane název z ABS detailu. Dětský profil kartu nemá → jednoduchý detail.
    val onOpenBook: (String) -> Unit = { onPush(knihaEntry(it, listenState.books, isKidsProfile)) }
    // Dozor 21:21: kniha z Matyho police / čipu Maty → karta v Matyho režimu (Pustit pod jeho účtem).
    val onOpenKidBook: (String) -> Unit = { onPush(knihaEntry(it, listenState.books, isKidsProfile, asKid = true)) }
    val onOpenSourceEpisode: (String, String, String, String) -> Unit = { type, ref, srcTitle, epKey ->
        onPush(linkedOrPlain(podcastLinkLookup, type, ref, srcTitle, epKey))
    }
    // ADAPT (2026-09-04): sdílený video launcher (YouTube/ČT externí URL) — AI titulky + 360p záložka,
    // parita s [SlovoDetailHost.playYoutubeVideo].
    val playExternalVideo: (url: String, title: String, poster: String?) -> Unit = { url, title, poster ->
        onPush(
            SlovoDetailEntry.VideoPlayer(
                externalUrl = url, title = title, posterUrl = poster,
                subtitleQuery = youtubeSubtitleQuery(url, title),
                fallbackUrl = youtube360Fallback(url),
            ),
        )
    }
    val playJfVideo: (jfItemId: String, title: String, resumeKey: String) -> Unit = { jfItemId, title, resumeKey ->
        onPush(SlovoDetailEntry.VideoPlayer(itemId = jfItemId, title = title, resumeKey = resumeKey))
    }

    // N58: uložený autor → jeho karta, čtenář / herec → jeho stránka v Procházet (Knihovna i novinky na Domů)
    val openSavedPerson: (String, String) -> Unit = { cid, name ->
        val author = com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowseViewModel.AUTHOR_PREFIX
        if (cid.startsWith(author)) onPush(SlovoDetailEntry.Autor(cid.removePrefix(author)))
        else onPush(SlovoDetailEntry.Browse(cid, name))
    }

    when (section) {
        // Dítě: Domů beze změny. Dospělý (user 2026-11-23 „vše v jednom… přejmenuj knihovnu na domov“): Domů =
        // záložky Přehled · Knihy · Pořady · Nové díly · Stažené, pořadí a skrytí per profil (Nastavení › Knihovna).
        // FOLIANT F2 (KO1): Domů = jen Pokračovat a krátké řady (bez záložek); Knihy a Podcasty vlastní místa.
        SlovoSection.DOMU -> if (isKidsProfile) {
            SlovoSectionScaffold("Slovo", onMenu) {
                HomeScreen(onOpenBook = onOpenBook, onOpenSourceEpisode = onOpenSourceEpisode, modifier = Modifier.fillMaxSize())
            }
        } else SlovoSectionScaffold("Slovo", onMenu) {
            HomeScreen(
                onOpenBook = onOpenBook,
                onOpenKidBook = onOpenKidBook,
                onOpenSourceEpisode = onOpenSourceEpisode,
                onPlayVideo = playExternalVideo,
                onPlayJfVideo = playJfVideo,
                onOpenKniha = { onPush(SlovoDetailEntry.Kniha(it)) },
                modifier = Modifier.fillMaxSize(),
                showRows = true,
                // Celý seznam řady: díly → Podcasty, knihy → Knihy.
                // P209 / N62: novinky autorů a čtenářů → karta díla / knihy z fóra / člověka
                peopleNav = com.github.jankoran90.showlyfin.feature.listen.ui.PeopleNewsNav(
                    openWork = { onPush(workEntry(it, kids = false)) },
                    openKniha = { onPush(SlovoDetailEntry.Kniha(it)) },
                    openPerson = openSavedPerson,
                ),
                onShowAllRow = { row ->
                    if (row == HomeRow.MATY) com.github.jankoran90.showlyfin.feature.listen.books.KnihyOpenRequest.maty = true
                    onSelectSection(if (row == HomeRow.NEW_EPISODES || row == HomeRow.SHORT) SlovoSection.PORADY else SlovoSection.KNIHOVNA)
                },
            )
        }
        // FOLIANT F3 (KN1 + Z1): Knihy = audioknihy i uložené hry a humor v jedné mřížce s lištou filtrů.
        SlovoSection.KNIHOVNA -> SlovoSectionScaffold(section.label, onMenu) {
            com.github.jankoran90.showlyfin.feature.listen.books.KnihyScreen(
                state = listenState,
                viewModel = listenVm,
                // FOLIANT F4 / KD1: kniha z knihovny → detail knihy s verzemi (Matyho knihy, které tu nejsou, jako dřív).
                onOpenBook = onOpenBook,
                onOpenKidBook = onOpenKidBook,
                onEditBook = { id, title, author -> onPush(SlovoDetailEntry.AudiobookEdit(id, title, author)) },
                onOpenWork = { onPush(workEntry(it, kids = false)) },
                // Tester 2.0.34 (OP9): Pustit v dlouhém stisku = stejně jako ▶ v Hledat.
                onPlayWork = { r: com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult ->
                    onPush(
                        if (r.ref.startsWith("dk-kniha:")) SlovoDetailEntry.Kniha(
                            com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed(
                                r.title, r.author, cover = r.thumbnail, knihaId = r.ref, autoPlay = System.currentTimeMillis(),
                            ),
                        ) else workSourceEntry(r, kids = false, asBook = true, autoPlay = true),
                    )
                },
                onOpenAuthorPage = { onPush(SlovoDetailEntry.Autor(it)) },
                // N58: uložený autor → jeho karta, čtenář / herec → jeho stránka v Procházet (dětem ne)
                onOpenPerson = openSavedPerson.takeIf { !isKidsProfile },
                onOpenCollections = { onPush(SlovoDetailEntry.Kolekce) }.takeIf { !isKidsProfile },
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Dočasně (do F6 PODCASTY): Nové díly | Sledované.
        // FOLIANT F6 / PO1: jedna stránka — nahoře Nové za týden (pár řádků, › = celý přehled novinek),
        // pod tím sledované pořady A–Z. Celý přehled novinek se otevře na místě (zpět = šipka / systémové zpět).
        SlovoSection.PORADY -> {
            var allNew by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            if (allNew) {
                androidx.activity.compose.BackHandler { allNew = false }
                // Tester 2.0.2: podstránka má v hlavičce šipku Zpět (jako Nastavení › kategorie).
                SlovoSectionScaffold(onMenu = onMenu, titleContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.IconButton(onClick = { allNew = false }) {
                            androidx.compose.material3.Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Zpět na Podcasty",
                            )
                        }
                        // Tester 2.0.3: přehled ukazuje VŠECHNY novinky (Včera, Tento týden, Minulý týden…), ne jen
                        // „Nové za týden“ z hlavní stránky — nadpis stejný jako odkaz „Všechny nové díly ›“, který sem vede.
                        Text(
                            "Všechny nové díly",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }) {
                    TimelinePage(
                        state = listenState,
                        viewModel = listenVm,
                        podcastDownloads = podcastDownloads,
                        onOpenSourceEpisode = onOpenSourceEpisode,
                        onGoToObjevit = { onSelectSection(SlovoSection.OBJEVIT) },
                        modifier = Modifier.fillMaxSize(),
                        timelineKey = com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel.PODCASTY_KEY,
                    )
                }
            } else SlovoSectionScaffold(section.label, onMenu) {
                if (!listenState.isConfigured) NotConfigured()
                else FollowingContent(
                    state = listenState,
                    viewModel = listenVm,
                    onOpenPodcast = { onPush(SlovoDetailEntry.PodcastDetail(it)) },
                    onOpenSource = { src -> onPush(sourceDetail(src)) },
                    onOpenMerged = { gid, gTitle -> onPush(SlovoDetailEntry.MergedPodcast(gid, gTitle)) },
                    downloadCount = podcastDownloads.size,
                    sourceType = "all",
                    withToolbar = true,
                    topContent = { type ->
                        com.github.jankoran90.showlyfin.feature.listen.ui.PodcastyNewWeek(
                            onShowAll = { allNew = true },
                            onOpenSourceEpisode = onOpenSourceEpisode,
                            sourceType = type,
                        )
                    },
                )
            }
        }
        // Dětský sloučený poslech (schválené pořady a knihy) — beze změny, jen vlastní místo v liště.
        SlovoSection.POSLECH -> SlovoSectionScaffold("Poslech", onMenu) {
            ListenScreen(
                onOpenBook = onOpenBook,
                onEditBook = { id, title, author -> onPush(SlovoDetailEntry.AudiobookEdit(id, title, author)) },
                onOpenPodcast = { onPush(SlovoDetailEntry.PodcastDetail(it)) },
                onPlayEpisode = { itemId, episodeId ->
                    onPush(SlovoDetailEntry.AudiobookPlayer(itemId, fromStart = false, episodeId = episodeId))
                },
                onOpenSource = { src -> onPush(sourceDetail(src)) },
                onOpenMerged = { gid, gTitle -> onPush(SlovoDetailEntry.MergedPodcast(gid, gTitle)) },
                onOpenSourceEpisode = onOpenSourceEpisode,
                // SLOVO-KIDS-EPISODE / WATCHDOG — dítě otevře jen schválenou sérii, routing podle typu.
                onOpenSourceSeries = { src, slug, seriesTitle -> onPush(sourceSeriesDetail(src, slug, seriesTitle)) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        // AMPHORA F3 / HL1: jedno hledání (knihy, pořady, díly, Audioteka, nové pořady).
        SlovoSection.HLEDAT -> SlovoSectionScaffold(section.label, onMenu) {
            UnifiedSearchScreen(
                books = listenState.books,
                sources = listenState.customSources,
                onOpenBook = onOpenBook,
                onOpenSource = { src -> onPush(sourceDetail(src)) },
                onOpenNewShow = { r ->
                    // Dítě otevírá jen díla z Procházet › Pohádky (nové pořady nevidí) → projdou pojistkou.
                    // Tester F4: dílo (hra, četba, audiokniha z YouTube, kniha z Databáze) = detail knihy jako v Procházet.
                    val asWork = isKidsProfile || r.isBookWork() || r.ref.startsWith("dk-kniha:")
                    onPush(if (asWork) workEntry(r, kids = isKidsProfile) else sourceDetail(PodcastSource(id = "", type = r.type, ref = r.ref, title = r.title, thumbnail = r.thumbnail)))
                },
                onOpenAudioteka = { onPush(audiotekaEntry(it)) },
                onOpenForumBook = { rec: com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording -> onPush(SlovoDetailEntry.Kniha(com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed.of(rec))) }
                    .takeIf { !isKidsProfile },
                // Katalog #20 ID1: ▶ u nahrávky z fóra = celá jako kniha s kapitolami a rovnou hraje.
                onPlayForum = { rec: com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording ->
                    onPush(SlovoDetailEntry.RssPodcast(rec.id, rec.title, asBook = true, autoPlay = true))
                }.takeIf { !isKidsProfile },
                onPlayVideo = playExternalVideo,
                // Katalog #25 RB1: ▶ u díla a knihy z knihovny přímo v řádku (ťuk dál otevře kartu).
                onPlayWork = { r: com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult ->
                    onPush(
                        if (r.ref.startsWith("dk-kniha:")) SlovoDetailEntry.Kniha(
                            com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed(
                                r.title, r.author, cover = r.thumbnail, knihaId = r.ref, autoPlay = System.currentTimeMillis(),
                            ),
                        ) else workSourceEntry(r, kids = isKidsProfile, asBook = true, autoPlay = true),
                    )
                },
                onPlayBook = { id: String -> onPush(SlovoDetailEntry.AudiobookPlayer(id, fromStart = false)) },
                onOpenSerie = { id: String, nazev: String -> onPush(SlovoDetailEntry.Serie(id, nazev)) }.takeIf { !isKidsProfile },
                // F7 Hledat všude: autor z výsledků / nejlepší shody → karta autora (dětem ne, kidsGuard)
                onOpenAuthor = { name: String -> onPush(SlovoDetailEntry.Autor(name)) }.takeIf { !isKidsProfile },
                isKidsProfile = isKidsProfile,
                profileKey = activeProfileKey,
                modifier = Modifier.fillMaxSize(),
            )
        }
        SlovoSection.FRONTA -> SlovoSectionScaffold(section.label, onMenu) {
            QueueScreen(onOpenPlayer = expandMiniPlayer, modifier = Modifier.fillMaxSize(), onOpenBook = onOpenBook, onOpenSourceEpisode = onOpenSourceEpisode)
        }
        SlovoSection.OBJEVIT -> SlovoSectionScaffold(section.label, onMenu) {
            PodcastDiscoveryScreen(modifier = Modifier.fillMaxSize(), showTitle = false)
        }
        SlovoSection.ZDROJE -> SlovoSectionScaffold(section.label, onMenu) {
            Column(Modifier.fillMaxSize()) {
                // FOLIANT F5: nejisté párování nahrávek z fóra ke knihám (jen když něco čeká)
                if (!isKidsProfile) KPotvrzeniRow()
                SourceManagerScreen(
                    modifier = Modifier.weight(1f),
                    onUploadAudiobook = { onPush(SlovoDetailEntry.UploadAudiobook) },
                    showTitle = false,
                    onOpenSource = { src -> onPush(sourceDetail(src)) },
                )
            }
        }
        SlovoSection.STAHOVANI -> SlovoSectionScaffold(if (isKidsProfile) "Stažené" else section.label, onMenu) {
            DownloadsScreen(onOpenAudioPlayer = expandMiniPlayer, onOpenBook = onOpenBook, modifier = Modifier.fillMaxSize())
        }
        SlovoSection.KATALOG -> SlovoSectionScaffold(section.label, onMenu) {
            AudiotekaCatalogScreen(
                onOpen = { onPush(audiotekaEntry(it)) },
                modifier = Modifier.fillMaxSize(),
                onOpenShelf = { onPush(SlovoDetailEntry.AudiotekaWeb(AUDIOTEKA_SHELF_URL)) }
                    .takeIf { AudiotekaPrefs.buyInApp(LocalContext.current) },
            )
        }
        SlovoSection.ZALOZKY -> SlovoSectionScaffold(section.label, onMenu) {
            val openers = remember(onPush, expandMiniPlayer) {
                BookmarkOpeners(
                    onOpenAt = { itemId, episodeId, sec -> onPush(SlovoDetailEntry.AudiobookPlayer(itemId, false, sec, episodeId)) },
                    onOpenPlayer = expandMiniPlayer,
                )
            }
            BookmarksScreen(openers = openers, modifier = Modifier.fillMaxSize())
        }
        SlovoSection.STATISTIKY -> SlovoSectionScaffold(section.label, onMenu) {
            com.github.jankoran90.showlyfin.feature.listen.stats.StatsScreen(modifier = Modifier.fillMaxSize())
        }
        SlovoSection.NASTAVENI -> SlovoSettingsScreen(onMenu = onMenu, isKidsProfile = isKidsProfile)
        SlovoSection.PROFIL -> SlovoProfileScreen(onMenu = onMenu)
    }
}

@Composable
private fun NotConfigured() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            "Poslech zatím není nastaven.\nPřihlas se k Audiobookshelf serveru v Nastavení → Účet / Audioknihy.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(Spacing.xl),
        )
    }
}

/** Obal sekce: horní pruh (avatar + název) + obsah pod ním. */
@Composable
private fun SlovoSectionScaffold(
    title: String,
    onMenu: () -> Unit,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        SlovoSectionBar(title = title, onMenu = onMenu, trailing = trailing)
        Box(Modifier.fillMaxSize()) { content() }
    }
}

/** Varianta s vlastním obsahem titulku místo prostého textu (viz [PagerTabs]). */
@Composable
private fun SlovoSectionScaffold(
    onMenu: () -> Unit,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    titleContent: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        SlovoSectionBar(onMenu = onMenu, trailing = trailing, content = titleContent)
        Box(Modifier.fillMaxSize()) { content() }
    }
}

/** Místo lišty se záložkami nahoře (Knihy, Podcasty) — přejetím i ťukem. */
@Composable
private fun SectionPager(
    title: String,
    onMenu: () -> Unit,
    labels: List<String>,
    jump: androidx.compose.runtime.MutableIntState? = null,
    page: @Composable (Int) -> Unit,
) {
    val pager = rememberPagerState(initialPage = jump?.intValue?.takeIf { it in labels.indices } ?: 0) { labels.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(jump?.intValue) {
        val target = jump?.intValue ?: return@LaunchedEffect
        if (target in labels.indices) pager.scrollToPage(target)
        jump.intValue = -1
    }
    SlovoSectionScaffold(
        onMenu = onMenu,
        titleContent = { PagerTabs(pager, labels) { p -> scope.launch { pager.animateScrollToPage(p) } } },
    ) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 0) { p -> page(p) }
    }
}

/**
 * Strany pageru viditelné v liště zároveň — aktivní svítí, neaktivní ztlumené, přechod sleduje prst
 * (user 2026-08-16 17:38). Ťuk na název = přeskok na stranu.
 */
@Composable
internal fun PagerTabs(pagerState: PagerState, labels: List<String>, onSelect: (Int) -> Unit) {
    val maxIndex = (labels.size - 1).coerceAtLeast(0)
    val position = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, maxIndex.toFloat())
    // Aktivní záložka se lištou sama posune do středu (user 2026-12-15 13:59: „sekce se neposouvají, když se
    // nevejdou na screen“ — Hry a humor zůstávaly uříznuté vpravo).
    val scroll = rememberScrollState()
    val spans = remember { androidx.compose.runtime.mutableStateMapOf<Int, Pair<Int, Int>>() }
    var viewport by remember { mutableStateOf(0) }
    LaunchedEffect(pagerState.currentPage, viewport, spans[pagerState.currentPage]) {
        val (left, width) = spans[pagerState.currentPage] ?: return@LaunchedEffect
        if (viewport <= 0) return@LaunchedEffect
        scroll.animateScrollTo((left - (viewport - width) / 2).coerceIn(0, scroll.maxValue))
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
        modifier = Modifier
            .onSizeChanged { viewport = it.width }
            .horizontalScroll(scroll),
    ) {
        labels.forEachIndexed { index, label ->
            val distance = (position - index).absoluteValue.coerceIn(0f, 1f)
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (index == pagerState.currentPage) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = lerp(0.4f, 1f, 1f - distance)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .onPlaced { spans[index] = it.positionInParent().x.toInt() to it.size.width }
                    .clickable { onSelect(index) },
            )
        }
    }
}

/** Sdíleno mezi kartou zdroje ve Sledovaných a Timeline řádkem (viz [SlovoDetailHost.linkedOrPlain]). */
private fun sourceDetail(src: PodcastSource): SlovoDetailEntry = when (src.type) {
    "youtube" -> SlovoDetailEntry.YoutubeChannel(src.ref, src.title)
    "ctv" -> SlovoDetailEntry.CtvProgram(src.ref, src.title)
    else -> SlovoDetailEntry.RssPodcast(src.ref, src.title)
}

/** SLOVO-KIDS-EPISODE / WATCHDOG — dítě otevře jen schválenou sérii, routing podle typu zdroje. */
private fun sourceSeriesDetail(src: PodcastSource, slug: String, seriesTitle: String): SlovoDetailEntry =
    when (src.type) {
        "youtube" -> SlovoDetailEntry.YoutubeChannel(src.ref, seriesTitle, seriesFilter = slug)
        "ctv" -> SlovoDetailEntry.CtvProgram(src.ref, seriesTitle, seriesFilter = slug)
        else -> SlovoDetailEntry.RssPodcast(src.ref, seriesTitle, seriesFilter = slug)
    }
