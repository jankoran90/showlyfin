package com.github.jankoran90.showlyfin.feature.listen.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel.TimelineItem
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.github.jankoran90.showlyfin.feature.listen.player.QueuedEpisode
import androidx.compose.material.icons.rounded.HeartBroken

/**
 * AMPHORA (SHW-124) F2 / DO1 — Domů jako rozcestník: řady pod sebou (Pokračovat · Nové díly ·
 * Další v sérii · Krátké do N min · Nově v knihovně). Prázdná řada se sama skryje. Ťuk na kartu =
 * přehrát, ⋮ / podržení = další akce (do fronty, otevřít), ťuk na název řady = celý seznam.
 * Které řady a v jakém pořadí + délka „krátkého“ → Nastavení › Zobrazení Domů ([HomeRowsPrefs]).
 */
enum class HomeRow(val label: String) {
    CONTINUE("Pokračovat"),
    NEW_EPISODES("Nové díly"),
    NEXT_IN_SERIES("Další v sérii"),
    SHORT("Krátké díly"),
    RECENT_BOOKS("Nově v knihovně"),
    /** Díly označené srdíčkem v přehrávači (user 2026-12-14 19:26 „sekci, kde uvidím, co jsou moje oblíbené“). */
    FAVORITES("Oblíbené díly"),
    /**
     * Katalog #20 KO1 / MA1: co Maty poslouchá — jeho knihy (ABS účet Dětí) i díly (Hry a četba, YouTube,
     * podcasty; pozice profilu Děti ze serveru) podle posledního poslechu, pak nově přidané ([matyRow]).
     */
    MATY("Pokračovat děti"),
    /** P209 / N62: co přibylo u autorů a čtenářů uložených v Knihovně ([HomePeopleNewsRow.kt]). */
    PEOPLE_NEWS("Novinky autorů a čtenářů"),
}

object HomeRowsPrefs {
    private const val PREFS = "slovo_home_rows"
    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val shortChoices = listOf(10, 20, 30, 45)

    fun order(ctx: Context): List<HomeRow> {
        val saved = p(ctx).getString("order", null)?.split(",")?.mapNotNull { n -> HomeRow.entries.firstOrNull { it.name == n } }?.distinct().orEmpty()
        return saved + HomeRow.entries.filter { it !in saved }
    }
    fun setOrder(ctx: Context, order: List<HomeRow>) = p(ctx).edit().putString("order", order.joinToString(",") { it.name }).apply()

    fun hidden(ctx: Context): Set<HomeRow> =
        p(ctx).getStringSet("hidden", emptySet()).orEmpty().mapNotNull { n -> HomeRow.entries.firstOrNull { it.name == n } }.toSet()
    fun setHidden(ctx: Context, row: HomeRow, hidden: Boolean) {
        val cur = hidden(ctx).toMutableSet().apply { if (hidden) add(row) else remove(row) }
        p(ctx).edit().putStringSet("hidden", cur.map { it.name }.toSet()).apply()
    }

    /** Katalog KO1: Nové díly jako pár řádků pod sebou (true) místo řady karet. */
    fun newAsList(ctx: Context): Boolean = p(ctx).getBoolean("new_as_list", true)
    fun setNewAsList(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("new_as_list", v).apply()
    val listCountChoices = listOf(3, 4, 6)
    fun listCount(ctx: Context): Int = p(ctx).getInt("list_count", 4)
    fun setListCount(ctx: Context, v: Int) = p(ctx).edit().putInt("list_count", v).apply()

    fun shortMinutes(ctx: Context): Int = p(ctx).getInt("short_min", 20)
    /** Katalog #25 KO1: Krátké bez reklamních dílů a upoutávek (výchozí zapnuto). */
    fun shortHidePromos(ctx: Context): Boolean = p(ctx).getBoolean("short_hide_promos", true)
    fun setShortHidePromos(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("short_hide_promos", v).apply()
    fun setShortMinutes(ctx: Context, v: Int) = p(ctx).edit().putInt("short_min", v).apply()

    /** Viditelné řady v pořadí (Pokračovat se nikdy neskrývá úplně — jeho karty jsou jádro Domů). */
    fun visible(ctx: Context): List<HomeRow> {
        val h = hidden(ctx) - HomeRow.CONTINUE
        return order(ctx).filter { it !in h }
    }
}

/** Jedna položka řady: díl z odběrů, nebo kniha. */
sealed interface HomeRowItem {
    val key: String
    data class Episode(val item: TimelineItem) : HomeRowItem { override val key get() = "ep:" + item.key }
    data class Book(val book: Audiobook) : HomeRowItem { override val key get() = "book:" + book.id }
    data class Favorite(val episode: QueuedEpisode) : HomeRowItem { override val key get() = "ep:" + episode.episodeId }
    /** Katalog #20 KO1 (dozor 21:21): Matyho rozposlouchaný díl (jen police Pokračovat děti, jeho průběh). */
    data class KidEpisode(val ep: com.github.jankoran90.showlyfin.feature.listen.books.KidEpisodeProgress.KidEpisode) : HomeRowItem {
        override val key get() = "kep:" + ep.key
    }
    /** P209 / N62: nové dílo / nahrávka uloženého autora či čtenáře. */
    data class PersonNew(val news: com.github.jankoran90.showlyfin.data.uploader.warforum.PersonNews) : HomeRowItem {
        override val key get() = "pn:" + news.key
    }
}

private fun TimelineItem.notStarted(marks: Map<String, DirectResumeStore.Mark>): Boolean {
    val m = marks[key] ?: return true
    return !m.isFinished && m.posMs <= 0L
}

/** Nové nespuštěné díly z odběrů, nejnovější první. */
fun newEpisodesRow(timeline: List<TimelineItem>, marks: Map<String, DirectResumeStore.Mark>): List<HomeRowItem> =
    timeline.filter { it.notStarted(marks) }.take(ROW_LIMIT).map { HomeRowItem.Episode(it) }

/** Nespuštěné díly do [maxMinutes] (známá délka), nejnovější první. */
fun shortEpisodesRow(
    timeline: List<TimelineItem>,
    marks: Map<String, DirectResumeStore.Mark>,
    maxMinutes: Int,
    hidePromos: Boolean = true,
): List<HomeRowItem> =
    timeline.filter { it.episode.durationSec > 0 && it.episode.durationSec <= maxMinutes * 60 && it.notStarted(marks) }
        .filter { !hidePromos || !isPromoEpisode(it.episode.title, it.episode.durationSec) }
        .take(ROW_LIMIT).map { HomeRowItem.Episode(it) }

/**
 * Katalog #25 KO1 (2026-12-23): v Krátkých se objevovaly reklamní díly pořadů („Tip na dárek? Roční
 * předplatné…“, „Cukrfree Shop je s vámi…“, 1–2 min). Upoutávka = kratší než [PROMO_MAX_SEC], nebo
 * název s reklamním slovem. Vypínač Nastavení › Domů › „Krátké bez reklam“.
 */
internal fun isPromoEpisode(title: String, durationSec: Double): Boolean =
    durationSec in 0.1..PROMO_MAX_SEC || PROMO_WORDS.containsMatchIn(title)

private const val PROMO_MAX_SEC = 150.0
private val PROMO_WORDS = Regex(
    "předplatn|slev(a|y|u|ov)|promo ?kód|slevový kód|tip na dárek|e-?shop|\\bshop\\b|reklam|partner(em|ský|ská)|sponzor|inzerc|black friday|soutěž o",
    RegexOption.IGNORE_CASE,
)

/**
 * Další díl série: v sérii je aspoň jeden díl dohraný a za posledním dohraným čeká nezačatý díl
 * (rozposlouchané jsou v Pokračovat). Číslo dílu z ABS „Série #N“.
 */
fun nextInSeriesRow(books: List<Audiobook>): List<HomeRowItem> =
    books.filter { !it.seriesName.isNullOrBlank() }
        .groupBy { seriesBaseName(it.seriesName!!) }
        .values.mapNotNull { group ->
            val seq = group.mapNotNull { b -> (b.seriesSequence?.toDoubleOrNull() ?: seriesSequenceOf(b.seriesName!!))?.let { it to b } }
                .sortedBy { it.first }
            val lastDone = seq.lastOrNull { it.second.isFinished }?.first ?: return@mapNotNull null
            val next = seq.firstOrNull { (n, b) -> n > lastDone && !b.isFinished } ?: return@mapNotNull null
            next.second.takeIf { it.progress <= 0.0 && it.currentTimeSec <= 0.0 }
        }
        .sortedByDescending { it.lastUpdate ?: it.addedAt ?: 0L }
        .take(ROW_LIMIT).map { HomeRowItem.Book(it) }

/** Knihy přidané za posledních [RECENT_DAYS] dní, ještě nezačaté (typicky dovoz z Audioteky). */
fun recentBooksRow(books: List<Audiobook>, now: Long = System.currentTimeMillis()): List<HomeRowItem> =
    books.filter { b ->
        val added = b.addedAt ?: return@filter false
        now - added <= RECENT_DAYS * 86_400_000L && !b.isFinished && b.currentTimeSec < STARTED_MIN_SEC
    }.sortedByDescending { it.addedAt }.take(ROW_LIMIT).map { HomeRowItem.Book(it) }

private const val ROW_LIMIT = 20
private const val RECENT_DAYS = 60L

/** Vodorovná řada jednotných karet s nadpisem (ťuk na nadpis = celý seznam, když [onShowAll] není null). */
@Composable
fun HomeRowStrip(
    title: String,
    items: List<HomeRowItem>,
    playingKey: String?,
    /** Hraje jinde (Maty na svém telefonu) — stejný symbol jako [playingKey]; user 18. 12. 19:58. */
    liveKeys: Set<String> = emptySet(),
    onShowAll: (() -> Unit)?,
    onPlay: (HomeRowItem) -> Unit,
    actionsFor: (HomeRowItem) -> List<ListenEpisodeAction>,
    /** Katalog KO1: prvních [listCount] položek jako řádky pod sebou (Nové díly), zbytek přes „›“. */
    asList: Boolean = false,
    listCount: Int = 4,
) {
    var actionItem by remember { mutableStateOf<HomeRowItem?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (onShowAll != null) Modifier.clickable(onClick = onShowAll) else Modifier)
                .padding(horizontal = Spacing.xs, vertical = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            if (onShowAll != null) Icon(Icons.Rounded.ChevronRight, contentDescription = "Celý seznam", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (asList) items.take(listCount).forEach { item ->
            HomeRowLine(rowModel(item, playing = item.key == playingKey || item.key in liveKeys), (item as? HomeRowItem.Episode)?.item?.timestampMs,
                onClick = { onPlay(item) }, onLongClick = { actionItem = item })
        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.m), contentPadding = PaddingValues(horizontal = Spacing.xs)) {
            items(items, key = { it.key }) { item ->
                val model = rowModel(item, playing = item.key == playingKey || item.key in liveKeys)
                SlovoMediaCard(
                    model = model,
                    onClick = { onPlay(item) },
                    onLongClick = { actionItem = item },
                    onMore = { actionItem = item },
                    // Odznak „hraje“ na obalu jako u karet Pokračovat (tady i u Matyho telefonu).
                    overlay = {
                        if (model.playing) ContinueCoverControls(loaded = true, playing = true, finished = model.finished, onEndListening = null, onPlayPause = null)
                    },
                )
            }
        }
    }
    actionItem?.let { item ->
        ListenEpisodeActionSheet(
            title = when (item) {
                is HomeRowItem.Episode -> item.item.episode.title
                is HomeRowItem.Book -> item.book.title
                is HomeRowItem.Favorite -> item.episode.title
                is HomeRowItem.KidEpisode -> item.ep.episode.title
                is HomeRowItem.PersonNew -> peopleNewsModel(item.news).title
            },
            actions = actionsFor(item),
            onDismiss = { actionItem = null },
        )
    }
}

private fun rowModel(item: HomeRowItem, playing: Boolean): SlovoMediaModel = when (item) {
    is HomeRowItem.Book -> bookModel(item.book, playing = playing)
    is HomeRowItem.KidEpisode -> kidEpisodeModel(item.ep)
    is HomeRowItem.PersonNew -> peopleNewsModel(item.news)
    is HomeRowItem.Favorite -> {
        val ep = item.episode
        val durMs = ((ep.direct?.durationSec ?: 0.0) * 1000).toLong()
        SlovoMediaModel(
            title = ep.title,
            subtitle = ep.podcastTitle ?: ep.direct?.author,
            coverUrl = ep.coverUrl,
            meta = durMs.takeIf { it > 0 }?.let { durationLabel(it) },
            playing = playing,
            placeholder = Icons.Rounded.Podcasts,
        )
    }
    is HomeRowItem.Episode -> {
        val ep = item.item.episode
        val durMs = (ep.durationSec * 1000).toLong()
        SlovoMediaModel(
            title = ep.title,
            subtitle = item.item.sourceTitle,
            coverUrl = ep.imageUrl,
            meta = durMs.takeIf { it > 0 }?.let { durationLabel(it) },
            // V řadě jednotná výška karet → i video náhled jako čtverec (výřez).
            playing = playing,
            placeholder = Icons.Rounded.Podcasts,
        )
    }
}

/** Akce pro díl z řady (stejné jako v Timeline): přehrát, do fronty, otevřít pořad. */
fun episodeRowActions(
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onQueueEnd: () -> Unit,
    onOpenShow: () -> Unit,
): List<ListenEpisodeAction> = listOf(
    ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát", onClick = onPlay),
    ListenEpisodeAction(Icons.Rounded.QueuePlayNext, "Přehrát další", onClick = onPlayNext),
    ListenEpisodeAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Na konec fronty", onClick = onQueueEnd),
    ListenEpisodeAction(Icons.Rounded.Podcasts, "Otevřít pořad", onClick = onOpenShow),
)

/** Akce pro knihu z řady: přehrát, otevřít detail. */
fun bookRowActions(onPlay: () -> Unit, onOpen: () -> Unit): List<ListenEpisodeAction> = listOf(
    ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát", onClick = onPlay),
    ListenEpisodeAction(Icons.AutoMirrored.Rounded.MenuBook, "Otevřít knihu", onClick = onOpen),
)

/** Stav řad Domů: pořadí, data a akce (data z Activity-scoped VM Timeline + Knihovny, pozice z přehrávače). */
class HomeRowsState(
    val order: List<HomeRow>,
    val data: Map<HomeRow, List<HomeRowItem>>,
    private val shortMinutes: Int,
    private val timelineVm: com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel?,
    private val playerVm: com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel,
    val newAsList: Boolean = true,
    val listCount: Int = 4,
    /** Klíče knih, které Maty právě poslouchá na svém telefonu (jen pro polici MATY). */
    val liveKeys: Set<String> = emptySet(),
    /** P209: kam vedou novinky autorů a čtenářů (karta díla / knihy / člověka). */
    private val peopleNav: PeopleNewsNav? = null,
) {
    /** Neprázdné řady kromě Pokračovat. */
    val extra: List<HomeRow> get() = order.filter { it != HomeRow.CONTINUE && data[it].orEmpty().isNotEmpty() }

    fun title(row: HomeRow): String = if (row == HomeRow.SHORT) "Krátké do $shortMinutes min" else row.label

    fun playingKey(s: com.github.jankoran90.showlyfin.feature.listen.player.PlayerState): String? = when {
        !s.isActive -> null
        s.currentEpisodeId != null -> "ep:" + s.currentEpisodeId
        else -> s.currentItemId?.let { "book:$it" }
    }

    fun play(item: HomeRowItem, row: HomeRow? = null) {
        when (item) {
            is HomeRowItem.Episode -> timelineVm?.play(item.item)
            // F8: z police Pokračovat děti pod Matyho účtem (od jeho místa, průběh jemu).
            is HomeRowItem.Book -> if (row == HomeRow.MATY) {
                playerVm.open(item.book.id, fromStart = false, asKid = true)
            } else playerVm.open(item.book.id, fromStart = false)
            is HomeRowItem.Favorite -> playerVm.playQueued(item.episode)
            // Dozor 21:21: Matyho díl se odsud NEPOUŠTÍ — přehrávač dílů by průběh zapsal dospělému, ne Matymu.
            is HomeRowItem.KidEpisode -> Unit
            // Novinka se nepouští naslepo (verzí bývá víc) → karta díla / knihy.
            is HomeRowItem.PersonNew -> openPersonNews(item.news, peopleNav)
        }
    }

    /** User 18. 12. 20:02: ťuk kdekoli otevře kartu (kniha / pořad s dílem), pouští se jen ▶ a menu. */
    fun open(item: HomeRowItem, onOpenBook: (String) -> Unit, onOpenSourceEpisode: (String, String, String, String) -> Unit) {
        when (item) {
            // Bez zdroje (kanál se nepodařilo zjistit) by karta skončila chybou → záloha přehrání (revize 2.0.3).
            is HomeRowItem.Episode -> item.item.let { t ->
                if (t.sourceRef.isBlank()) play(item) else onOpenSourceEpisode(t.sourceType, t.sourceRef, t.sourceTitle, t.key)
            }
            is HomeRowItem.Book -> onOpenBook(item.book.id)
            // Tester 2.0.3 / user 18. 12. 20:02: oblíbený díl → karta pořadu se zvýrazněným dílem (zdroj z klíče
            // a itemId dílu); když zdroj odvodit nejde, záloha přehrání (menu nabízí i odebrání).
            is HomeRowItem.Favorite -> playerVm.favoriteSource(item.episode)
                ?.let { src -> onOpenSourceEpisode(src.type, src.ref, src.title, item.episode.episodeId) }
                ?: play(item)
            // Katalog #20 KO1: Matyho díl → karta pořadu / díla se zvýrazněným dílem (bez zdroje se do police nedostane).
            is HomeRowItem.KidEpisode -> item.ep.let { e -> onOpenSourceEpisode(e.sourceType, e.sourceRef, e.sourceTitle, e.key) }
            is HomeRowItem.PersonNew -> openPersonNews(item.news, peopleNav)
        }
    }

    fun actionsFor(
        item: HomeRowItem,
        onOpenBook: (String) -> Unit,
        onOpenSourceEpisode: (String, String, String, String) -> Unit,
        row: HomeRow? = null,
    ): List<ListenEpisodeAction> = when (item) {
        is HomeRowItem.Episode -> {
            val t = item.item
            episodeRowActions(
                onPlay = { play(item) },
                onPlayNext = { timelineVm?.enqueue(t, atFront = true) },
                onQueueEnd = { timelineVm?.enqueue(t, atFront = false) },
                onOpenShow = { onOpenSourceEpisode(t.sourceType, t.sourceRef, t.sourceTitle, t.key) },
            )
        }
        // Matyho police: menu „Otevřít“ volá stejnou kartu jako ťuk (onOpenBook už je v Matyho režimu z HomeScreen).
        is HomeRowItem.Book -> bookRowActions(onPlay = { play(item, row) }, onOpen = { onOpenBook(item.book.id) })
        is HomeRowItem.Favorite -> listOf(
            ListenEpisodeAction(Icons.Rounded.PlayArrow, "Přehrát", onClick = { play(item) }),
            ListenEpisodeAction(Icons.Rounded.HeartBroken, "Odebrat z oblíbených", onClick = { playerVm.removeFavorite(item.episode.episodeId) }),
        )
        is HomeRowItem.KidEpisode -> kidEpisodeActions(onOpenShow = { open(item, onOpenBook, onOpenSourceEpisode) })
        is HomeRowItem.PersonNew -> peopleNewsActions(item.news, peopleNav)
    }
}

@Composable
fun rememberHomeRowsState(
    enabled: Boolean,
    playerVm: com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel,
    peopleNav: PeopleNewsNav? = null,
): HomeRowsState {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Pořadí a délka se čtou při vstupu na Domů (po návratu z Nastavení se projeví).
    val order = remember(enabled) { if (enabled) HomeRowsPrefs.visible(ctx) else listOf(HomeRow.CONTINUE) }
    val shortMin = remember(enabled) { HomeRowsPrefs.shortMinutes(ctx) }
    val shortHidePromos = remember(enabled) { HomeRowsPrefs.shortHidePromos(ctx) }
    val needsTimeline = HomeRow.NEW_EPISODES in order || HomeRow.SHORT in order
    val needsBooks = HomeRow.NEXT_IN_SERIES in order || HomeRow.RECENT_BOOKS in order
    val knihyVm: com.github.jankoran90.showlyfin.feature.listen.books.KnihyViewModel? =
        if (HomeRow.MATY in order) androidx.hilt.navigation.compose.hiltViewModel() else null
    val matyBooks = knihyVm?.matyBooks?.let { it.collectAsStateWithLifecycle().value }.orEmpty()
    val matyLiveIds = knihyVm?.matyLiveIds?.let { it.collectAsStateWithLifecycle().value }.orEmpty()
    val matyEpisodes = knihyVm?.matyEpisodes?.let { it.collectAsStateWithLifecycle().value }.orEmpty()
    val liveKeys = remember(matyLiveIds) { matyLiveIds.mapTo(HashSet()) { "book:$it" } }
    // F8: knihy jednou za vstup, Matyho živá pozice při návratu na Domů a pak každých 30 s, dokud je Domů vidět.
    androidx.compose.runtime.LaunchedEffect(knihyVm) { knihyVm?.loadMaty() }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(playerVm) {
        playerVm.kidNotice.collect { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show() }
    }
    androidx.compose.runtime.LaunchedEffect(knihyVm, lifecycle) {
        val vm = knihyVm ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                vm.refreshMatyProgress()
                vm.refreshMatyEpisodes()  // katalog #20 KO1: i Matyho díly (pozice profilu Děti ze serveru)
                kotlinx.coroutines.delay(MATY_REFRESH_MS)
            }
        }
    }
    val timelineVm: com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel? =
        if (needsTimeline) androidx.hilt.navigation.compose.hiltViewModel() else null
    val listenVm: com.github.jankoran90.showlyfin.feature.listen.ListenViewModel? =
        if (needsBooks) androidx.hilt.navigation.compose.hiltViewModel() else null
    val tl = timelineVm?.state?.let { it.collectAsStateWithLifecycle().value }
    val books = listenVm?.uiState?.let { it.collectAsStateWithLifecycle().value.books }.orEmpty()
    // Čerstvé knihy při návratu na Domů (ukončený poslech / nový nákup se ukáže v „Nově v knihovně“).
    androidx.lifecycle.compose.LifecycleResumeEffect(listenVm) {
        listenVm?.reloadBooksQuietly()
        onPauseOrDispose { }
    }
    val newsVm: com.github.jankoran90.showlyfin.feature.listen.search.PeopleNewsViewModel? =
        if (HomeRow.PEOPLE_NEWS in order) androidx.hilt.navigation.compose.hiltViewModel() else null
    val peopleNews = newsVm?.news?.let { it.collectAsStateWithLifecycle().value }.orEmpty()
    // Novinky při návratu na Domů (server se ptá nejvýš jednou za 5 min, otevřená karta je schová hned).
    androidx.lifecycle.compose.LifecycleResumeEffect(newsVm) {
        newsVm?.refresh()
        onPauseOrDispose { }
    }
    val marks by playerVm.directMarks.collectAsStateWithLifecycle()
    val favorites by playerVm.favorites.collectAsStateWithLifecycle()
    val timeline = remember(tl?.buckets) { tl?.buckets?.flatMap { it.items }.orEmpty() }
    val data = remember(order, timeline, books, marks, shortMin, shortHidePromos, favorites, matyBooks, matyEpisodes, peopleNews) {
        order.associateWith { row ->
            when (row) {
                HomeRow.CONTINUE -> emptyList()
                HomeRow.NEW_EPISODES -> newEpisodesRow(timeline, marks)
                HomeRow.SHORT -> shortEpisodesRow(timeline, marks, shortMin, shortHidePromos)
                HomeRow.NEXT_IN_SERIES -> nextInSeriesRow(books)
                HomeRow.RECENT_BOOKS -> recentBooksRow(books)
                HomeRow.FAVORITES -> favorites.take(ROW_LIMIT).map { HomeRowItem.Favorite(it) }
                HomeRow.MATY -> matyRow(matyBooks, matyEpisodes)
                HomeRow.PEOPLE_NEWS -> peopleNews.take(ROW_LIMIT).map { HomeRowItem.PersonNew(it) }
            }
        }
    }
    val newAsList = remember(enabled) { HomeRowsPrefs.newAsList(ctx) }
    val listCount = remember(enabled) { HomeRowsPrefs.listCount(ctx) }
    return HomeRowsState(order, data, shortMin, timelineVm, playerVm, newAsList, listCount, liveKeys, peopleNav)
}

private const val MATY_REFRESH_MS = 30_000L
