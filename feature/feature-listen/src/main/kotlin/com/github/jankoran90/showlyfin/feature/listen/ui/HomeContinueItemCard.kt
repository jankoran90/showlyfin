package com.github.jankoran90.showlyfin.feature.listen.ui

import com.github.jankoran90.showlyfin.feature.listen.player.EpisodeBookStore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.github.jankoran90.showlyfin.core.data.entity.ProfileEntity
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.HomeLayout
import com.github.jankoran90.showlyfin.feature.listen.HomeViewModel
import com.github.jankoran90.showlyfin.feature.listen.SeriesBookViewModel
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState

/** Jedna rozposlouchaná položka na Domů (samostatně i uvnitř rozbalené skupiny, viz [HomeEntry]). */
@Composable
internal fun HomeContinueItemCard(
    item: HomeViewModel.ContinueItem,
    vm: HomeViewModel,
    playerVm: AudiobookPlayerViewModel,
    bookVm: SeriesBookViewModel,
    playerState: PlayerState,
    layout: HomeLayout,
    seriesRules: Any?,
    otherAdultProfiles: List<ProfileEntity>,
    kidsLibraryIds: Set<String>,
    onOpenBook: (String) -> Unit,
    onOpenSourceEpisode: (sourceType: String, ref: String, title: String, episodeKey: String) -> Unit,
    onPlayVideo: (url: String, title: String, posterUrl: String?) -> Unit,
    onPlayJfVideo: (jfItemId: String, title: String, resumeKey: String) -> Unit,
    onShareBook: (HomeViewModel.ContinueItem.Book) -> Unit,
    onShareEpisode: (HomeViewModel.ContinueItem.Episode) -> Unit,
    /** Sledované zdroje „typ:ref“ — video z nesledovaného YouTube kanálu otevře kartu videa, ne kanál. */
    followedSources: Set<String> = emptySet(),
    /** C2: audiokniha z YouTube → detail knihy (null = dětský profil, chová se jako dřív). */
    onOpenKniha: ((com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed) -> Unit)? = null,
) {
        when (item) {
            is HomeViewModel.ContinueItem.Book -> {
                val isPlaying = playerState.isActive && playerState.currentItemId == item.book.id
                // User (2026-08-16 14:42, „Sdílet s Nel u dětské knihy nedává smysl") —
                // vlastnictví/sdílení se knih z dětské knihovny netýká, dlouhý stisk pro ně nic nenabídne.
                val onLong: (() -> Unit)? =
                    if (otherAdultProfiles.isNotEmpty() && item.book.libraryId !in kidsLibraryIds) {
                        { onShareBook(item) }
                    } else null
                if (layout.list) {
                    val b = item.book
                    HomeListCard(
                        title = b.title,
                        subtitle = authorReaderLine(b.author, b.narrator).orEmpty(),
                        description = b.seriesName?.let { s -> b.seriesSequence?.let { "$s #$it" } ?: s },
                        imageUrl = b.coverUrl,
                        wideImage = false,
                        // Hrající položka = živá pozice z přehrávače (uložená se obnoví až refreshem).
                        progress = if (isPlaying && playerState.isPlaying && playerState.durationMs > 0) playerState.positionMs.toFloat() / playerState.durationMs else b.progress.toFloat(),
                        posMs = if (isPlaying && playerState.isPlaying && playerState.durationMs > 0) playerState.positionMs else (b.currentTimeSec * 1000).toLong(),
                        durMs = if (isPlaying && playerState.isPlaying && playerState.durationMs > 0) playerState.durationMs else (b.durationSec * 1000).toLong(),
                        layout = layout,
                        placeholder = Icons.Rounded.Headphones,
                        onClick = { onOpenBook(b.id) },
                        isPlaying = isPlaying,
                        onLongClick = onLong,
                        onEndListening = { vm.resetBookProgress(b) },
                        // User (2026-09-29): Play/Pauza přímo na kartě — Domů zůstává, nic se neotevírá.
                        playing = isPlaying && playerState.isPlaying,
                        onPlayPause = { if (isPlaying) playerVm.playPause() else playerVm.open(b.id, fromStart = false) },
                    )
                } else {
                    // AMPHORA F8: mřížka = jednotná karta Slova (obal, průběh, „zbývá“, dohráno).
                    val b = item.book
                    val live = isPlaying && playerState.isPlaying && playerState.durationMs > 0
                    val posMs = if (live) playerState.positionMs else (b.currentTimeSec * 1000).toLong()
                    val durMs = if (live) playerState.durationMs else (b.durationSec * 1000).toLong()
                    val started = b.progress > 0.001 && !b.isFinished
                    val bookPlayPause = { if (isPlaying) playerVm.playPause() else playerVm.open(b.id, fromStart = false) }
                    var menu by remember { mutableStateOf(false) }
                    if (menu) HomeContinueMenu(
                        title = b.title, playing = isPlaying && playerState.isPlaying, started = started,
                        openLabel = "Otevřít knihu", onPlayPause = bookPlayPause, onOpen = { onOpenBook(b.id) },
                        onEndListening = { vm.resetBookProgress(b) }, onShare = onLong, onDismiss = { menu = false },
                    )
                    SlovoMediaCard(
                        model = SlovoMediaModel(
                            title = b.title,
                            // OP9 / JD1: podtitul knihy všude „Autor · čte X“.
                            subtitle = authorReaderLine(b.author, b.narrator),
                            coverUrl = b.coverUrl,
                            progress = if (live) posMs.toFloat() / durMs else b.progress.toFloat(),
                            meta = if (started) remainingLabel(posMs, durMs) else null,
                            finished = b.isFinished,
                            playing = isPlaying,
                            placeholder = Icons.Rounded.Headphones,
                        ),
                        onClick = { onOpenBook(b.id) },
                        width = null,
                        onLongClick = { menu = true },
                        onMore = { menu = true },
                        overlay = {
                            ContinueCoverControls(
                                loaded = isPlaying,
                                playing = isPlaying && playerState.isPlaying,
                                finished = b.isFinished,
                                onEndListening = null,
                                onPlayPause = bookPlayPause,
                            )
                        },
                    )
                }
            }
            is HomeViewModel.ContinueItem.Episode -> {
                val loadedInQueue = playerState.isActive &&
                    playerState.currentEpisodeId == (item.episode.resumeKey ?: item.episode.id)
                // BUG (2026-09-04, user „dej možnost zobrazit je a rovnou naskočit"): ťuk
                // rovnou přehraje, dřív otvíral jen zdrojovou obrazovku (parita s knihami
                // zůstává jinde — epizoda na rozdíl od knihy nepotřebuje kapitolní kontext).
                // ADAPT (2026-09-04): spustí SPRÁVNÝ režim (video, pokud vede) — dřív vždy jen audio.
                // BUG (2026-09-29, user „Cukrfree na Domů nutí video, mám rozposlouchané audio"):
                // režim = jak se epizoda naposled hrála ([HomeViewModel.videoLaunch] → LastPlaybackMode),
                // neznámo = audio. (Dřívější „načtená ve frontě → audio" zrušeno: po „Přepnout na
                // video" zůstává audio načtené v pauze a přebilo by naposled sledované video.)
                val play = {
                    when (val launch = vm.videoLaunch(item)) {
                        is HomeViewModel.VideoLaunch.External -> onPlayVideo(launch.url, launch.title, launch.posterUrl)
                        is HomeViewModel.VideoLaunch.Jellyfin -> onPlayJfVideo(launch.jfItemId, launch.title, launch.resumeKey)
                        null -> vm.playEpisode(item)
                    }
                }
                // User (2026-10-12): ťuk = otevřít pořad s dílem mezi ostatními (parita s knihou),
                // přehrání na ▶; staré „ťuk = přehrát" volitelně v Nastavení → Zobrazení Domů.
                // Starší YouTube díl mimo načtené okno nemá zdroj (sourceRef "") → nelze otevřít pořad,
                // ťuk ho přehraje jako dřív (Codex review).
                val opensShow = layout.episodeTapOpensShow && item.sourceRef.isNotBlank()
                // Dozor za usera 18. 12. 22:45 (volba 1): video z NESLEDOVANÉHO YouTube kanálu → jen karta videa.
                val unfollowedVideo = item.sourceType == "youtube" && !item.sourceRef.startsWith("ytkniha:") &&
                    "${item.sourceType}:${item.sourceRef}" !in followedSources
                var videoCard by remember { mutableStateOf(false) }
                if (videoCard) {
                    HomeVideoCardSheet(
                        title = item.episode.title,
                        channel = item.sourceTitle,
                        imageUrl = item.episode.imageUrl,
                        description = homeDescription(item.episode.description),
                        progress = item.progress,
                        remaining = remainingLabel(item.posMs, item.durMs),
                        onPlay = play,
                        onOpenChannel = {
                            onOpenSourceEpisode(item.sourceType, item.sourceRef, item.sourceTitle, item.episode.resumeKey ?: item.episode.id)
                        },
                        onEndListening = { vm.resetEpisodeProgress(item) },
                        onDismiss = { videoCard = false },
                    )
                }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val bookVersion by EpisodeBookStore.version.collectAsState()
                val ytBook = remember(item, bookVersion) {
                    if (onOpenKniha == null) null
                    else homeYtBookOf(item, EpisodeBookStore.peek(ctx, item.episode.resumeKey ?: "yt:${item.episode.id}"))
                }
                // N99 (revize): obal z posledního přehrání se projeví hned (karta sleduje EpisodeBookStore.version).
                val cover = ytBook?.cover ?: item.episode.imageUrl
                // Revize 23. 12. (P3): „ťuk = přehrát“ z Nastavení platí i pro audioknihu z YouTube.
                val onClick = if (ytBook != null && onOpenKniha != null && layout.episodeTapOpensShow) {
                    { onOpenKniha(ytBook.seed(cover)) }
                } else if (opensShow && unfollowedVideo) {
                    { videoCard = true }
                } else if (opensShow) {
                    {
                        onOpenSourceEpisode(
                            item.sourceType, item.sourceRef, item.sourceTitle,
                            item.episode.resumeKey ?: item.episode.id,
                        )
                    }
                } else play
                val onPlayPause = { if (loadedInQueue) playerVm.playPause() else vm.playEpisode(item) }
                val onLong: (() -> Unit)? = if (otherAdultProfiles.isNotEmpty()) ({ onShareEpisode(item) }) else null
                val bookLabel = remember(item, seriesRules, layout.seriesAsBook, layout.episodeAsBook) {
                    if (!layout.seriesAsBook || !layout.episodeAsBook) null
                    else homeBookLabel(
                        episodeTitle = item.episode.title,
                        sourceTitle = item.sourceTitle,
                        seriesTitle = item.episode.seriesTitle,
                        ruleTitle = bookVm.ruleTitle("${item.sourceType}:${item.sourceRef}", item.episode.title),
                    )
                }
                if (layout.list) {
                    HomeListCard(
                        title = bookLabel?.bookTitle ?: ytBook?.title ?: item.episode.title,
                        subtitle = bookLabel?.chapterLine ?: ytBook?.credits ?: item.sourceTitle,
                        description = homeDescription(item.episode.description),
                        imageUrl = cover,
                        wideImage = item.sourceType == "youtube" || item.sourceType == "ctv",
                        progress = if (loadedInQueue && playerState.isPlaying && playerState.durationMs > 0) playerState.positionMs.toFloat() / playerState.durationMs else item.progress,
                        posMs = if (loadedInQueue && playerState.isPlaying && playerState.durationMs > 0) playerState.positionMs else item.posMs,
                        durMs = if (loadedInQueue && playerState.isPlaying && playerState.durationMs > 0) playerState.durationMs else item.durMs,
                        layout = layout,
                        placeholder = Icons.Rounded.Podcasts,
                        onClick = onClick,
                        isPlaying = loadedInQueue,
                        onLongClick = onLong,
                        onEndListening = { vm.resetEpisodeProgress(item) },
                        // Play na kartě = vždy POSLECH (user: „hlavně se spustí audio, na video
                        // si přepnu ve frontě"); načtená epizoda jen přepne pauzu.
                        playing = loadedInQueue && playerState.isPlaying,
                        onPlayPause = onPlayPause,
                    )
                } else {
                    val live = loadedInQueue && playerState.isPlaying && playerState.durationMs > 0
                    var menu by remember { mutableStateOf(false) }
                    if (menu) HomeContinueMenu(
                        title = bookLabel?.bookTitle ?: ytBook?.title ?: item.episode.title,
                        playing = loadedInQueue && playerState.isPlaying, started = true,
                        openLabel = if (ytBook != null) "Otevřít knihu" else "Otevřít pořad",
                        onPlayPause = onPlayPause,
                        // Revize 23. 12. (P2): „Otevřít“ vždy otevře, nikdy nepouští (ťuk může být nastavený na přehrát).
                        onOpen = when {
                            ytBook != null && onOpenKniha != null -> ({ onOpenKniha(ytBook.seed(cover)) })
                            item.sourceRef.isNotBlank() -> ({
                                onOpenSourceEpisode(item.sourceType, item.sourceRef, item.sourceTitle, item.episode.resumeKey ?: item.episode.id)
                            })
                            else -> null
                        },
                        onEndListening = { vm.resetEpisodeProgress(item) }, onShare = onLong, onDismiss = { menu = false },
                    )
                    val posMs = if (live) playerState.positionMs else item.posMs
                    val durMs = if (live) playerState.durationMs else item.durMs
                    SlovoMediaCard(
                        model = SlovoMediaModel(
                            title = bookLabel?.bookTitle ?: ytBook?.title ?: item.episode.title,
                            subtitle = bookLabel?.chapterLine ?: ytBook?.credits ?: item.sourceTitle,
                            coverUrl = cover,
                            progress = if (live) posMs.toFloat() / durMs else item.progress,
                            meta = remainingLabel(posMs, durMs),
                            playing = loadedInQueue,
                            placeholder = Icons.Rounded.Podcasts,
                        ),
                        onClick = onClick,
                        width = null,
                        onLongClick = { menu = true },
                        onMore = { menu = true },
                        overlay = {
                            ContinueCoverControls(
                                loaded = loadedInQueue,
                                playing = loadedInQueue && playerState.isPlaying,
                                finished = false,
                                onEndListening = null,
                                // ▶ jen když ťuk otevírá pořad nebo knihu (jinak ťuk sám přehrává).
                                onPlayPause = if (opensShow || ytBook != null) onPlayPause else null,
                            )
                        },
                    )
                }
            }
        }
}
