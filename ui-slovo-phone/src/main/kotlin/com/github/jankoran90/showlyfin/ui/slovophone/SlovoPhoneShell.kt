package com.github.jankoran90.showlyfin.ui.slovophone

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.theme.FontPrefsViewModel
import com.github.jankoran90.showlyfin.core.theme.ShowlyfinPhoneTheme
import com.github.jankoran90.showlyfin.core.theme.ThemePrefsViewModel
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.ListenViewModel
import com.github.jankoran90.showlyfin.feature.listen.PodcastLinkLookupViewModel
import com.github.jankoran90.showlyfin.feature.listen.ui.LocalSourceHeroPrefs
import com.github.jankoran90.showlyfin.feature.listen.ui.MiniPlayer
import com.github.jankoran90.showlyfin.feature.listen.ui.SourceHeroPrefs

/**
 * Slovo (EXCISE/SHW-103 Krok 2) — kořen telefonní poslechové appky. Obaluje sdílený motiv
 * ([ShowlyfinPhoneTheme] z :core:core-theme — activity-scoped VM, sekce Vzhled ho mění živě).
 *
 * AMPHORA (SHW-124) F1 / KO1 (user 2026-11-21): místo postranního menu a přejíždění stran Domů je
 * spodní lišta ([SlovoBottomBar]: Domů · Knihovna · Pořady · Hledat · Fronta, u dítěte Domů · Poslech ·
 * Stažené) a avatar vlevo nahoře s nabídkou Víc ([SlovoMoreSheet]). Lišta je vidět i nad detaily, schová
 * se jen v plném přehrávači (audio i video); mini přehrávač sedí nad ní. Zpět: detail → o krok, kořen
 * jiné sekce → Domů, Domů → ukončit appku. Obsah sekcí kreslí [SlovoSectionContent].
 */
@Composable
fun SlovoPhoneShell() {
    val fontPrefs: FontPrefsViewModel = hiltViewModel()
    val font by fontPrefs.state.collectAsStateWithLifecycle()
    val themePrefs: ThemePrefsViewModel = hiltViewModel()
    val theme by themePrefs.state.collectAsStateWithLifecycle()
    ShowlyfinPhoneTheme(
        themeState = theme,
        serifFont = font.serif,
        headingOnly = font.headingOnly,
        fontScale = font.scale,
    ) {
        SlovoShellContent()
    }
}

@Composable
private fun SlovoShellContent() {
    val ctx = LocalContext.current
    var current by rememberSaveable { mutableStateOf(SlovoShellPrefs.startSection(ctx)) }
    // Drží scroll/pager stav každé sekce, i když ji detail nebo jiná sekce dočasně vystřídá.
    val sectionStateHolder = rememberSaveableStateHolder()
    // „Ťuk na otevřené místo = na začátek“: nové číslo = nový klíč stavu sekce (starý se zahodí).
    val resetTicks = remember { mutableStateMapOf<SlovoSection, Int>() }
    // Lehký back-stack detailů (push na klik, pop na back). Prázdný = sekce.
    var detailStack by remember { mutableStateOf<List<SlovoDetailEntry>>(emptyList()) }
    // Tester F4 + user 2026-12-18 14:00 („krok zpět hodí, kde jsem byl a kde scrollován“): každý krok
    // historie drží svůj stav (posun, jednorázové „rovnou pustit“). Bez toho se po Zpět stav ztratil
    // a kniha z fóra pustila znovu a znovu otevřela přehrávač. Odebraný krok svůj stav zahodí.
    val detailStateHolder = rememberSaveableStateHolder()
    // Revize P2: zásobník (remember) po recreate/obnově procesu začíná prázdný, uložený stav kroků ale přežije →
    // nový běh dostane vlastní předponu klíčů, ať nový krok nezdědí stav starého se stejnou hloubkou a cílem.
    val stackNonce = remember { java.util.UUID.randomUUID().toString().take(8) }
    val clearStack: () -> Unit = {
        detailStack.forEachIndexed { i, e -> detailStateHolder.removeState(detailKey(stackNonce, i + 1, e)) }
        detailStack = emptyList()
    }
    var showMore by remember { mutableStateOf(false) }
    // Katalog #25 OP3 (FS1): Fronta jako panel z mini přehrávače.
    var showQueue by remember { mutableStateOf(false) }
    // AMPHORA F7 (DE1): dětský skrytý vchod (podržení rohu 3 s) → PIN → Pro rodiče (dřív rovnou Víc).
    var showParent by remember { mutableStateOf(false) }
    // Activity-scoped → tytéž instance jako uvnitř ListenScreen/přehrávače (jednotný stav poslechu).
    val listenVm: ListenViewModel = hiltViewModel()
    val filmyHandoffVm: FilmyHandoffViewModel = hiltViewModel()
    val podcastLinkLookup: PodcastLinkLookupViewModel = hiltViewModel()
    val playerVm: AudiobookPlayerViewModel = hiltViewModel()
    val queue by playerVm.queue.collectAsStateWithLifecycle()
    val activeProfile by listenVm.activeProfile.collectAsStateWithLifecycle()
    // Prohlídka 19. 12. (P1): dokud profil není známý (studený start, pomalé přihlášení k serveru), platí režim
    // naposledy aktivního profilu — dětský telefon nesmí po pojistce 4 s dostat dospělé rozhraní.
    val lastKids = remember { SlovoShellPrefs.lastKids(ctx) }
    val isKidsProfile = activeProfile?.let { !it.isAdmin } ?: lastKids
    LaunchedEffect(activeProfile?.id, activeProfile?.isAdmin) {
        activeProfile?.let { SlovoShellPrefs.setLastKids(ctx, !it.isAdmin) }
    }
    // Profil, nad kterým tahle instance aktivity běží (první známý). Jiný = přepnutí probíhá (viz níž).
    val shownProfile = remember { arrayOfNulls<Long>(1) }
    if (shownProfile[0] == null) activeProfile?.let { shownProfile[0] = it.id }
    // Dětský telefon (test 2026-11-19): při studeném startu je profil ~0,8 s neznámý (null) a dřív
    // se na tu chvíli ukázalo DOSPĚLÉ rozhraní. Dokud profil nenaskočí, jen pozadí; pojistka 4 s.
    var profileWaitOver by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(PROFILE_WAIT_MS)
        profileWaitOver = true
    }
    if (activeProfile == null && !profileWaitOver) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    // AMPHORA F7 (Z1): kam se Děti otevřou, nastavuje rodič (Pro rodiče / Rodičovská appka). Jen jednou
    // po startu — pozdější přepnutí sekce dítětem nepřebíjí.
    var kidsStartApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isKidsProfile, activeProfile != null) {
        // Revize F8: příznak přežívá recreate při přepnutí profilu → u dospělého ho shoď, ať se po
        // návratu na Děti volba rodiče znovu použije.
        if (activeProfile != null && !isKidsProfile) kidsStartApplied = false
        if (isKidsProfile && !kidsStartApplied) {
            kidsStartApplied = true
            val start = listenVm.profileConfig.value.kidsDisplay?.start
            // Explicitně i Domů (revize F7 P2: jinak by zůstala sekce dospělého / předchozího profilu).
            current = if (start == com.github.jankoran90.showlyfin.core.domain.KidsDisplayPrefs.START_POLICKA) {
                SlovoSection.POSLECH
            } else SlovoSection.DOMU
        }
    }
    // Po návratu z Nastavení (pořadí knihoven/podcastů) ať se změna projeví.
    LaunchedEffect(Unit) { listenVm.reloadOrderPrefs() }
    // Místa lišty: dítě pevně, dospělý podle Nastavení (čte se znovu po návratu z Nastavení).
    val barItems = remember(isKidsProfile, current) {
        if (isKidsProfile) KidsBarSections else SlovoShellPrefs.barOrder(ctx)
    }
    // Pojistky sekcí: dítě jen svoje místa + Nastavení/Profil (rodič přes skrytý roh); dospělý nemá
    // dětský Poslech (starší uložený stav) → Domů.
    LaunchedEffect(isKidsProfile, current) {
        val allowed = if (isKidsProfile) {
            current in KidsBarSections || current == SlovoSection.NASTAVENI || current == SlovoSection.PROFIL ||
                current == SlovoSection.STATISTIKY // F8: z Pro rodiče › Poslech dítěte
        } else current != SlovoSection.POSLECH
        if (!allowed) current = SlovoSection.DOMU
    }
    // PROFIL (2026-08-16): přepnutí profilu = re-create Activity (ViewModely jinak visí na předchozím profilu).
    val profileSwitch by com.github.jankoran90.showlyfin.core.domain.profile.ProfileSwitchSignal.switches
        .collectAsStateWithLifecycle()
    var lastProfileSwitch by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(profileSwitch) {
        if (profileSwitch > 0 && profileSwitch != lastProfileSwitch) {
            lastProfileSwitch = profileSwitch
            (ctx as? android.app.Activity)?.recreate()
        }
    }
    // Prohlídka 19. 12. (P2): setActive zveřejní nový profil hned, ale signál k re-create pošle až po stažení configu
    // (až ~15 s). ViewModely zatím drží data předchozího profilu → dítě by v Domů vidělo rozposlouchané dospělého.
    // Do re-create jen pozadí s průběhem.
    if (activeProfile != null && shownProfile[0] != null && activeProfile?.id != shownProfile[0]) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator()
                androidx.compose.material3.Text(
                    "Přepínám profil…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        return
    }
    // Detail otevřený před poznáním dětského profilu (dospělý režim) v zásobníku nezůstane.
    val prevKids = remember { booleanArrayOf(isKidsProfile) }
    LaunchedEffect(isKidsProfile) {
        if (isKidsProfile && !prevKids[0]) clearStack()
        prevKids[0] = isKidsProfile
    }

    // Dětský profil: každý push detailu přes [kidsGuard] (jen schválené zdroje / série, odkudkoli).
    val onPush: (SlovoDetailEntry) -> Unit = { requested ->
        val kids = listenVm.activeProfile.value?.let { !it.isAdmin } ?: lastKids
        val entry = if (kids) {
            kidsGuard(requested, listenVm.profileConfig.value.visibleForKidsSourceKeys, listenVm.sourceLinks.value)
        } else requested
        val stackAtTap = detailStack
        when {
            entry == null -> Unit
            // SPOJKA: video dílu (JF / YouTube) hraje Filmy, Slovo = zvuk; bez Filmů / vypnuto → dál Slovo.
            entry is SlovoDetailEntry.VideoPlayer &&
                filmyHandoffVm.tryHandoff(ctx, entry, onFallback = {
                    // Revize P2: náhradní přehrávač jen tam, odkud se video pouštělo (uživatel mezitím mohl odejít).
                    if (detailStack == stackAtTap) detailStack = detailStack + entry
                }) -> Unit
            else -> detailStack = detailStack + entry
        }
    }
    val onPop: () -> Unit = {
        detailStack.lastOrNull()?.let { detailStateHolder.removeState(detailKey(stackNonce, detailStack.size, it)) }
        detailStack = detailStack.dropLast(1)
    }
    val selectSection: (SlovoSection) -> Unit = { section ->
        showMore = false
        if (section == current && detailStack.isEmpty() && SlovoShellPrefs.reselectToTop(ctx)) {
            val old = resetTicks[section] ?: 0
            sectionStateHolder.removeState(sectionKey(section, old))
            resetTicks[section] = old + 1
        }
        clearStack()
        // FOLIANT F2: Knihy a Podcasty jsou zase samostatná místa (Domů bez záložek).
        current = section
    }
    val expandMiniPlayer: () -> Unit = { onPush(SlovoDetailEntry.AudiobookPlayer(itemId = null, fromStart = false)) }

    val detailEntry = detailStack.lastOrNull()
    val fullscreen = detailEntry?.isFullscreenPlayer() == true
    BackHandler(enabled = detailEntry != null, onBack = onPop)
    BackHandler(enabled = detailEntry == null && current != SlovoSection.DOMU) { current = SlovoSection.DOMU }

    CompositionLocalProvider(
        // Rodičovská správa (user 2026-11-19 15:57): dětský profil bez avataru (viz [LocalSlovoMenuLocked]).
        LocalSlovoMenuLocked provides isKidsProfile,
        LocalSlovoProfileName provides activeProfile?.name,
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            // Vlastní insety: nahoře je řeší sekce (statusBarsPadding) i detaily samy, dole lišta.
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                if (!fullscreen) {
                    SlovoBottomBar(
                        items = barItems,
                        selected = current.takeIf { it in barItems },
                        queueCount = queue.size,
                        onSelect = selectSection,
                    )
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding),
            ) {
                if (fullscreen && detailEntry != null) {
                    // Přehrávače (audio i video) bez animace: dvě souběžné instance by sdílely jeden
                    // přehrávač a jeho onDispose (uvolnění controlleru) by doběhl až po startu nového.
                    detailStateHolder.SaveableStateProvider(detailKey(stackNonce, detailStack.size, detailEntry)) {
                        SlovoDetail(
                            entry = detailEntry,
                            onPush = onPush,
                            onPop = onPop,
                            listenVm = listenVm,
                            podcastLinkLookup = podcastLinkLookup,
                        )
                    }
                } else {
                    // AMPHORA F8 (DS2): přechody detail ↔ sekce (Nastavení › Domů a vzhled › Detaily a přechody).
                    val screen = ShellScreen(detailStack, current, resetTicks[current] ?: 0)
                    val heroPrefs = remember(detailStack, current) {
                        SourceHeroPrefs(backdrop = SlovoShellPrefs.heroBackdrop(ctx), tint = SlovoShellPrefs.heroTint(ctx))
                    }
                    CompositionLocalProvider(LocalSourceHeroPrefs provides heroPrefs) {
                        AnimatedContent(
                            targetState = screen,
                            contentKey = { it.contentKey() },
                            transitionSpec = { shellTransition(SlovoShellPrefs.transitions(ctx)) },
                            label = "slovoShell",
                        ) { st ->
                            val entry = st.stack.lastOrNull()
                            if (entry != null) {
                                detailStateHolder.SaveableStateProvider(detailKey(stackNonce, st.stack.size, entry)) {
                                    SlovoDetail(
                                        entry = entry,
                                        onPush = onPush,
                                        onPop = onPop,
                                        listenVm = listenVm,
                                        podcastLinkLookup = podcastLinkLookup,
                                    )
                                }
                            } else {
                                Box(Modifier.fillMaxSize().statusBarsPadding()) {
                                    sectionStateHolder.SaveableStateProvider(sectionKey(st.section, st.tick)) {
                                        SlovoSectionContent(
                                            section = st.section,
                                            isKidsProfile = isKidsProfile,
                                            listenVm = listenVm,
                                            podcastLinkLookup = podcastLinkLookup,
                                            onMenu = { if (isKidsProfile) showParent = true else showMore = true },
                                            onPush = onPush,
                                            onSelectSection = selectSection,
                                            expandMiniPlayer = expandMiniPlayer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                // MiniPlayer nad obsahem i detaily, v přehrávači ne. Katalog #25 OP1: dospělý ho vidí všude i po
                // studeném startu (poslední položka); dítě jako dřív jen frontu na Domů (kiosek beze změny).
                if (!fullscreen) {
                    MiniPlayer(
                        onExpand = expandMiniPlayer,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        isListenSection = !isKidsProfile || (detailEntry == null && current == SlovoSection.DOMU),
                        // FOLIANT F2 / katalog #25 OP3 (FS1): fronta jako panel z mini přehrávače; dítě frontu nemá.
                        onOpenQueue = if (isKidsProfile) null else ({ showQueue = true }),
                        useLastPlayed = !isKidsProfile,
                    )
                }
            }
        }
        if (showParent && isKidsProfile) {
            val listenState by listenVm.uiState.collectAsStateWithLifecycle()
            SlovoParentHost(
                booksCount = listenState.books.size,
                onClose = { showParent = false },
                onSelect = { section ->
                    showParent = false
                    selectSection(section)
                },
            )
        }
        if (showQueue && !isKidsProfile) {
            val listenState by listenVm.uiState.collectAsStateWithLifecycle()
            SlovoQueueSheet(
                onDismiss = { showQueue = false },
                onOpenPlayer = expandMiniPlayer,
                onOpenBook = { onPush(knihaEntry(it, listenState.books, isKidsProfile)) },
                onOpenSourceEpisode = { type, ref, srcTitle, epKey ->
                    onPush(linkedOrPlain(podcastLinkLookup, type, ref, srcTitle, epKey))
                },
            )
        }
        if (showMore) {
            SlovoMoreSheet(
                profileName = activeProfile?.name,
                isKids = isKidsProfile,
                onSelect = selectSection,
                onDismiss = { showMore = false },
            )
        }
    }
}

private fun sectionKey(section: SlovoSection, tick: Int): String = "${section.name}#$tick"

/** Klíč stavu kroku historie: hloubka + cíl (stejný cíl dvakrát v řadě = dva kroky s vlastním stavem). */
private fun detailKey(nonce: String, depth: Int, entry: SlovoDetailEntry): String = "d$nonce:$depth:${entry.hashCode()}"

/** Co shell právě ukazuje (cíl animace): stack detailů, sekce a „ťuk na začátek“ počítadlo. */
private data class ShellScreen(val stack: List<SlovoDetailEntry>, val section: SlovoSection, val tick: Int) {
    /** Sekce podle klíče stavu, detail podle hloubky a cíle (stejný cíl dvakrát v řadě = dva detaily). */
    fun contentKey(): Any = if (stack.isEmpty()) sectionKey(section, tick) else stack.size to stack.last()
}

/** Vpřed = nový zprava, zpět = starý odjede doprava, mezi sekcemi jen prolnutí. */
private fun AnimatedContentTransitionScope<ShellScreen>.shellTransition(mode: SlovoShellPrefs.Transitions): ContentTransform {
    val from = initialState.stack.size
    val to = targetState.stack.size
    return when (mode) {
        SlovoShellPrefs.Transitions.OFF -> EnterTransition.None togetherWith ExitTransition.None
        SlovoShellPrefs.Transitions.REDUCED -> fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS))
        SlovoShellPrefs.Transitions.FULL -> when {
            to > from -> (slideInHorizontally(tween(SLIDE_MS)) { it / 5 } + fadeIn(tween(SLIDE_MS))) togetherWith
                (slideOutHorizontally(tween(SLIDE_MS)) { -it / 10 } + fadeOut(tween(FADE_MS)))
            to < from -> (slideInHorizontally(tween(SLIDE_MS)) { -it / 10 } + fadeIn(tween(SLIDE_MS))) togetherWith
                (slideOutHorizontally(tween(SLIDE_MS)) { it / 5 } + fadeOut(tween(FADE_MS)))
            else -> fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS))
        }
    }
}

private const val SLIDE_MS = 260
private const val FADE_MS = 160

/** Jak dlouho nejvýš čekat na obnovení aktivního profilu, než se ukáže rozhraní (viz SlovoShellContent). */
private const val PROFILE_WAIT_MS = 4_000L
