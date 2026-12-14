package com.github.jankoran90.showlyfin.feature.playback.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import kotlin.math.roundToInt
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.github.jankoran90.showlyfin.data.uploader.YOUTUBE_DASH_URL_DELIMITER
import com.github.jankoran90.showlyfin.data.uploader.model.SubtitleQuery
import com.github.jankoran90.showlyfin.feature.playback.service.MoviePlayerService
import com.google.common.util.concurrent.MoreExecutors
import com.github.jankoran90.showlyfin.feature.playback.PlaybackViewModel
import com.github.jankoran90.showlyfin.feature.playback.SubtitleEdge
import com.github.jankoran90.showlyfin.feature.playback.SubtitleFont
import com.github.jankoran90.showlyfin.feature.playback.SubtitleStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** [PlayerPrefs] string → Media3 konstanta. Neznámá/stará hodnota spadne na FIT (bezpečný default). */
private fun resizeModeConst(mode: String): Int = when (mode) {
    com.github.jankoran90.showlyfin.core.domain.player.PlayerPrefs.VIDEO_RESIZE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    com.github.jankoran90.showlyfin.core.domain.player.PlayerPrefs.VIDEO_RESIZE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
}

private fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** Aktuální jas okna jako 0..1; pokud okno jas neřídí (−1), spadne na systémový jas. */
private fun currentBrightness(activity: Activity?, context: Context): Float {
    val cur = activity?.window?.attributes?.screenBrightness ?: -1f
    if (cur in 0f..1f) return cur
    return try {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
    } catch (e: Exception) {
        0.5f
    }
}

internal fun fmtTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

// Paleta barev titulků — preferované jantarové/žluté odstíny + bílá.
private val SUBTITLE_EDGES = listOf(
    SubtitleEdge.OUTLINE to "Obrys",
    SubtitleEdge.SHADOW to "Stín",
    SubtitleEdge.BOX to "Podklad",
    SubtitleEdge.NONE to "Bez",
)

private val SUBTITLE_FONTS = listOf(
    SubtitleFont.SERIF to "Patkové",
    SubtitleFont.SANS to "Bezpatkové",
    SubtitleFont.MONO to "Strojové",
)

private val SUBTITLE_WEIGHTS = listOf(
    300 to "Tenké",
    400 to "Normální",
    700 to "Tučné",
)

private val SUBTITLE_COLORS = listOf(
    0xFFFFBF00.toInt(), // amber
    0xFFFFC107.toInt(), // gold
    0xFFFFD54F.toInt(), // light amber
    0xFFFFEB3B.toInt(), // yellow
    0xFFFFF176.toInt(), // light yellow
    0xFFFFFFFF.toInt(), // white
)

// Titulky NErenderuje ExoPlayer — kreslíme je vlastním overlayem (viz SubtitleOverlay),
// aby šel posun/přepnutí stopy aplikovat okamžitě bez re-prepare videa (žádný rebuffer).
/**
 * VLTAVA (SHW-110): licenční server Widevine České televize. Nakoupené zahraniční filmy v iVysílání jsou
 * šifrované (manifest má `ContentProtection urn:uuid:edef8ba9…`), vlastní produkce ČT ne. Adresa i výchozí
 * „public" token jsou z jejich vlastního webového přehrávače (`widevineLicenseServerUrl`).
 * Poznávací znamení šifrovaného streamu je přímo v URL (`encryption=wv`) — tak si ho značí i ČT.
 */
private const val CTV_WIDEVINE_LICENSE = "https://ivys-wvproxy.o2tv.cz/license?access_token=public"
// 2026-12-14: bez `access_token` vrací licenční server 500 (jejich přehrávač posílá výchozí „public").

/** ČT manifest přes náš server (`/api/ctv/manifest/…?key=`) → licence taky přes server (`/api/ctv/license`). */
private fun ctvServerLicenseUrl(url: String): String? {
    val uri = Uri.parse(url)
    val path = uri.path ?: return null
    val at = path.indexOf("/api/ctv/manifest/")
    if (at < 0) return null
    val key = uri.getQueryParameter("key")?.takeIf { it.isNotBlank() } ?: return null
    return uri.buildUpon().path(path.substring(0, at) + "/api/ctv/license").clearQuery()
        .appendQueryParameter("key", key).fragment(null).build().toString()
}

/** VLNY (2026-09-18) — volba modelu LINGUA-YT (jen YouTube). 2026-10-13 (user „výchozí Haiku, prostě
 *  latest"): výchozí = server (`LINGUA_YT_MODEL`, alias `haiku` = vždy nejnovější Haiku); alternativa
 *  Sonnet aliasem `sonnet` (mozek vezme nejnovější Sonnet). Dřív natvrdo `claude-haiku-4-5-…`. */
private const val LINGUA_MODEL_SONNET = "sonnet"

/** TRELLIS (2026-09-03): klíč do [MediaMetadata.extras] pro doplňkový audio proud u YouTube 720p/„max"
 *  (viz [PodcastSourcesRepository.youtubeVideoUrl]) — [MoviePlayerService] ho čte a proudy spojí
 *  vlastní `MediaSource.Factory` (MergingMediaSource), stejný princip jako NewPipe/jiní YT klienti. */
const val EXTRA_DASH_AUDIO_URL = "dash_audio_url"

private fun buildMediaItem(url: String, title: String, posterUrl: String?): MediaItem {
    // TRELLIS: url = "videoUrl<delimiter>audioUrl" jen u YouTube 720p/„max" (starý kombinovaný HLS
    // 95/96 YouTube přestalo vydávat) — jinde (Jellyfin/RD/ČT/360p) delimiter nikdy není, beze změny.
    val dashAudioUrl = url.substringAfter(YOUTUBE_DASH_URL_DELIMITER, "").ifBlank { null }
    val videoUrl = if (dashAudioUrl != null) url.substringBefore(YOUTUBE_DASH_URL_DELIMITER) else url
    return MediaItem.Builder()
        .setUri(videoUrl)
        // MARQUEE: název + plakát do systémové notifikace / na zámek (MediaController je předá službě;
        // remote plakát natáhne média notifikace sama přes svůj bitmap loader).
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title.ifBlank { "Přehrávání" })
                .setArtworkUri(posterUrl?.let(Uri::parse))
                .apply {
                    if (dashAudioUrl != null) {
                        setExtras(Bundle().apply { putString(EXTRA_DASH_AUDIO_URL, dashAudioUrl) })
                    }
                }
                .build(),
        )
        // CLARITY (SHW-75): HLS podcast proxy (/api/yt/hls/…) nemá příponu .m3u8 → ExoPlayer by typ
        // neuhodl a hrál to jako progresivní. Vynutíme HLS MediaSource (itag 95/96 = 720p/1080p+audio).
        // KAVKA (SHW-76): ČT video proxy (/api/ctv/manifest/…mpd) = DASH (o2tv CDN, až 1080p) → vynutíme DASH.
        .apply {
            // VLTAVA (SHW-110): ČT resolvovaná PŘÍMO ZAŘÍZENÍM vrací token adresu o2tv CDN, která teprve
            // přesměruje na manifest — v URL tedy `.mpd` být nemusí. Poznáme ji podle CDN hostitele.
            when {
                videoUrl.contains("/api/yt/hls/") -> setMimeType(MimeTypes.APPLICATION_M3U8)
                videoUrl.contains("/api/ctv/manifest/") -> setMimeType(MimeTypes.APPLICATION_MPD)
                videoUrl.contains("o2tv.cz") || videoUrl.contains("o2-tv.cz") || videoUrl.endsWith(".mpd") ->
                    setMimeType(MimeTypes.APPLICATION_MPD)
            }
            // VLTAVA: šifrovaný ČT stream → Widevine session proti jejich licenčnímu serveru.
            // 2026-12-14: ČT díl jen s DRM jde i přes náš server (manifest nese ContentProtection) → licence
            // přes server; u volných dílů se DRM sezení neotevře (manifest bez ContentProtection).
            val serverLicense = ctvServerLicenseUrl(videoUrl)
            if (videoUrl.contains("encryption=wv") || serverLicense != null) {
                setDrmConfiguration(
                    MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                        .setLicenseUri(serverLicense ?: CTV_WIDEVINE_LICENSE)
                        // Licenční server ČT bez Origin/Referer jejich přehrávače odmítne (ověřeno 2026-12-14).
                        .setLicenseRequestHeaders(
                            mapOf(
                                "Origin" to "https://player.ceskatelevize.cz",
                                "Referer" to "https://player.ceskatelevize.cz/",
                            ),
                        )
                        .setMultiSession(false)
                        .build(),
                )
            }
        }
        .build()
}

@OptIn(UnstableApi::class)
@Composable
fun PlaybackScreen(
    itemId: String = "",
    positionMs: Long = 0L,
    externalUrl: String? = null,
    externalTitle: String = "",
    subtitleQuery: SubtitleQuery? = null,
    // MARQUEE: plakát do notifikace u externích streamů (Stremio/RD); Jellyfin si ho odvodí ViewModel.
    externalPosterUrl: String? = null,
    // CROSS-DEVICE RESUME (cast telefon→TV): start-pozice z telefonu (ms); >0 přebije lokální resume TV.
    externalStartMs: Long = 0L,
    // NOMAD (SHW-60): offline přehrání staženého souboru z telefonu (file://) + lokální .srt + resume klíč.
    localVideoPath: String? = null,
    localSubtitlePath: String? = null,
    localPosterPath: String? = null,
    offlineKey: String = "",
    // REWIND (SHW-68): klíč lokálního resume pro JF-item VIDEO (NaVýbornou video → sdílený s RSS epizodou).
    resumeKey: String? = null,
    onBack: () -> Unit,
    // CASCADE Fáze 4: externí stream (Stremio/RD) selhal v ExoPlayeru → zkus dalšího kandidáta
    // místo zobrazení chyby. Volá se jen u externalUrl (Jellyfin přehrávání kandidáty nemá).
    onPlaybackFailed: ((String) -> Unit)? = null,
    viewModel: PlaybackViewModel = hiltViewModel(),
) {
    LaunchedEffect(itemId, externalUrl, localVideoPath) {
        if (localVideoPath != null) viewModel.loadLocal(localVideoPath, localSubtitlePath, externalTitle, offlineKey, localPosterPath)
        // `resumeKey` platí i pro EXTERNÍ stream (ČT díl `ctv:<idec>`) — bez něj by se pozice klíčovala
        // z titulků (název pořadu) a všechny díly by si přepisovaly jednu pozici.
        else if (externalUrl != null) viewModel.loadExternal(externalUrl, externalTitle, subtitleQuery, externalPosterUrl, externalStartMs, resumeKey)
        else viewModel.load(itemId, positionMs, resumeKey, externalTitle)
    }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current

    // MARQUEE (SHW-57): přehrávač drží MoviePlayerService (MediaSessionService) → ovládání z
    // notifikace/zámku/sluchátek (stejně jako audioknihy). Napojíme se přes MediaController, který
    // se připojuje asynchronně — než je hotový, je `controller == null` a efekty čekají.
    // Stavbu ExoPlayeru (NextLib FFmpeg dekodér, dataSource s UA, loadControl, vypnutý text renderer)
    // dělá služba v onCreate; tady jen řídíme přes Player rozhraní controlleru.
    var controller by remember { mutableStateOf<MediaController?>(null) }

    var isPlaying by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var controlsVisible by remember { mutableStateOf(true) }
    // Ukazatel načítání (user 2026-08-03): odkdy se buferuje (0 = neběží) a kolik vteřin už to trvá.
    var bufferingSinceMs by remember { mutableLongStateOf(0L) }
    var bufferingSec by remember { mutableIntStateOf(0) }
    // Revize 2026-10-12 (Codex A3): TV přechod Player → Player (cast dalšího titulu) zůstává na STEJNÉM místě
    // kompozice → bez klíče by nový titul převzal rozhodnutí i startovní pozici předchozího. Klíč = identita
    // titulu (ne URL: výměna zdroje téhož titulu v CASCADE si rozhodnutí ponechat má).
    var resumeDecided by remember(itemId, externalTitle, localVideoPath) { mutableStateOf(false) }
    // B fix: pozice, ke které se má přehrávání spustit (0 = od začátku). Nastaví ji dialog „Pokračovat/Od
    // začátku"; prepare efekt ji předá ATOMICKY do setMediaItem(startPositionMs), místo aby po prepare
    // volal seekTo na async MediaController (ten se ztrácel než session propagovala timeline → jelo od 0).
    var resumeStartMs by remember(itemId, externalTitle, localVideoPath) { mutableLongStateOf(0L) }
    var playerError by remember { mutableStateOf<String?>(null) }
    // CASCADE Fáze 4: hlásíme selhání externího streamu jen jednou (onPlayerError může přijít víckrát).
    var failureReported by remember { mutableStateOf(false) }
    // FISSION: decode chyba (HW dekodér padl na HEVC) → zkusíme JEDNOU tentýž zdroj SW dekodérem.
    var triedSwDecoder by remember { mutableStateOf(false) }
    // OBZOR mirror-FISSION (2026-09-09, Venue/Waydroid): FFmpeg video renderer padl na Surface zápisu
    // (ne decode chyba) → opačný směr, zkusíme JEDNOU tentýž zdroj čistě platformním dekodérem.
    var triedPlatformOnlyVideo by remember { mutableStateOf(false) }
    // OBZOR audio mirror-FISSION (2026-09-09, Venue/Waydroid): platformní audio dekodér (typicky AAC)
    // padl → zkusíme JEDNOU tentýž zdroj s FFmpeg audio preferovaným.
    var triedFfmpegAudio by remember { mutableStateOf(false) }
    // Po SW přepnutí (MediaSession.setPlayer) je nutné ZNOVU připnout video plochu k novému přehrávači —
    // PlayerView nepozná swap (controller je táž instance) → surface zůstane u zahozeného přehrávače = černý
    // obraz (zvuk/titulky jedou). Přepneme, až nový přehrávač doběhne prepare (STATE_READY).
    var pendingSwReattach by remember { mutableStateOf(false) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var showSubtitleMenu by remember { mutableStateOf(false) }
    var currentSubtitle by remember { mutableStateOf<String?>(null) }
    // Krátký popis zdroje do lišty: rozlišení · video kodek · audio kodek · kanály.
    var sourceMeta by remember { mutableStateOf("") }
    // user 2026-08-20: skutečný fps videa (ne fps titulkového kandidáta) k ruční volbě "Rychlost titulků".
    var videoFps by remember { mutableStateOf(0f) }
    // TEMPO (SHW-49): výběr zvukové stopy v lokálním přehrávači. Telefon (ExoPlayer bez FFmpeg dekodéru)
    // neumí DTS/DTS-HD/TrueHD → `isTrackSupported` říká autoritativně, co reálně hraje. Když je vybraná
    // stopa nepodporovaná a existuje podporovaná (např. AC3 vedle DTS-HD), přepneme; když žádná, hlásíme.
    var showAudioMenu by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<List<AudioTrackOption>>(emptyList()) }
    var audioNotice by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    // TV: panel titulků je touch-only, na TV ho zpřístupníme D-padem (otevření Up/Menu + fokus do panelu).
    val isTv = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val menuFocusRequester = remember { FocusRequester() }
    // TENFOOT F2c: fokus přistane na ⏯ v TV transport liště; interactionTick resetuje auto-hide při navigaci.
    val barFocusRequester = remember { FocusRequester() }
    var interactionTick by remember { mutableStateOf(0) }
    // CURTAIN (SHW-109): přehrávání doběhlo do konce. Listener žije v DisposableEffect (dřív než
    // `exitPlayback`), takže odchod řešíme přes tenhle příznak v efektu níž.
    var playbackFinished by remember { mutableStateOf(false) }

    // Seekbar (ruční přesouvání) + gesta jas/hlasitost
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    var gestureIndicator by remember { mutableStateOf<String?>(null) }
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    // Čteme aktuální hodnoty uvnitř gesture detektoru bez restartu pointerInput.
    val controlsVisibleNow = rememberUpdatedState(controlsVisible)
    val menuOpenNow = rememberUpdatedState(showSubtitleMenu)

    val stallScope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        val token = SessionToken(context, ComponentName(context, MoviePlayerService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        // RELAY (2026-07-19): stall watchdog — mrtvý/odpadlý odkaz UPROSTŘED přehrávání se NEprojeví jako chyba,
        // jen nekonečné BUFFERING (buffered pozice stojí, error=null → onPlayerError se nezavolá). Když stream
        // bufferuje > 30 s bez posunu buffered pozice, ber to jako mrtvý zdroj a spusť stejné zotavení jako u IO
        // chyby (re-resolve čerstvého odkazu + pokračování z uložené pozice) přes `onPlaybackFailed`.
        var stallJob: Job? = null
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(playbackState: Int) {
                // FISSION: nový SW přehrávač je připraven → znovu připni video plochu (jinak černý obraz).
                if (playbackState == Player.STATE_READY && pendingSwReattach) {
                    pendingSwReattach = false
                    playerViewRef?.let { pv -> pv.player = null; pv.player = controller }
                }
                stallJob?.cancel()
                // CURTAIN: dokoukáno do konce → označ zhlédnuté (Jellyfin) a (dle nastavení) zavři přehrávač.
                if (playbackState == Player.STATE_ENDED) {
                    viewModel.notePlaybackEnded()
                    playbackFinished = true
                }
                if (playbackState == Player.STATE_BUFFERING && externalUrl != null && onPlaybackFailed != null && !failureReported) {
                    val startBuffered = controller?.bufferedPosition ?: 0L
                    stallJob = stallScope.launch {
                        // RELAY-CORE: watchdog je BACKSTOP až za trpělivým OkHttp load-retry (6 pokusů,
                        // backoff do 8 s ≈ přejede přes RD cold spell reconnectem téhož bajtu). Práh 45 s
                        // proto nechá reconnect vyhrát u dočasného kolísání; sepne jen když je odkaz reálně
                        // mrtvý → re-resolve čerstvého + pokračování z uložené pozice.
                        delay(45_000)
                        val c = controller ?: return@launch
                        // pořád bufferuje a buffered pozice se za 45 s nehnula → zdroj přestal dodávat data.
                        if (c.playbackState == Player.STATE_BUFFERING && c.bufferedPosition <= startBuffered + 250 && !failureReported) {
                            failureReported = true
                            timber.log.Timber.w("[RELAY] stall watchdog: buffering >45s bez posunu (buffered=${c.bufferedPosition}) → re-resolve zdroje")
                            onPlaybackFailed("ERROR_CODE_IO_STALLED")
                        }
                    }
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                timber.log.Timber.e(error, "[Playback] ExoPlayer error code=${error.errorCodeName} cause=${error.cause?.javaClass?.simpleName}: ${error.cause?.message}")
                // Rozliš AUDIO vs VIDEO renderer podle formátu, co selhal — errorCode/cause typ se mezi
                // nimi můž(e) přesahovat (obojí ho typicky reportuje stejně), rendererFormat.sampleMimeType ne.
                val failedMime = (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.sampleMimeType
                val isVideoRendererError = failedMime?.startsWith("video/") == true
                val isAudioRendererError = failedMime?.startsWith("audio/") == true
                // FISSION: HW video dekodér padl (typicky HEVC na Exynos/Tensor, ERROR_CODE_DECODING_FAILED)
                // → přestav službu na SW (FFmpeg) dekodér a nasaď tentýž zdroj. Jen JEDNOU (necyklit).
                if (isVideoRendererError &&
                    error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED &&
                    !triedSwDecoder && (externalUrl != null || localVideoPath != null)
                ) {
                    triedSwDecoder = true
                    pendingSwReattach = true
                    context.startService(
                        android.content.Intent(context, MoviePlayerService::class.java)
                            .setAction(MoviePlayerService.ACTION_FORCE_SW),
                    )
                    return
                }
                // OBZOR mirror-FISSION: FFmpeg (nextlib) video renderer padl při ZÁPISU do Surface (ne při
                // dekódování — typicky Waydroid/minigbm gbm buffery, "Buffer render error") → zkus JEDNOU
                // tentýž zdroj čistě platformním dekodérem. Zrcadlí FISSION výš (opačný směr).
                if (isVideoRendererError &&
                    error.cause is io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegDecoderException &&
                    !triedPlatformOnlyVideo && (externalUrl != null || localVideoPath != null)
                ) {
                    triedPlatformOnlyVideo = true
                    // OKAPI (2026-09-10, Venue/Waydroid Broadwell, logcat-ověřeno): platformní dekodér
                    // (`OMX.google.hevc.decoder`, čistě SW na tomhle zařízení) neumí 10bit HEVC Main10
                    // Level 4.0/5.0 — MediaCodecInfo to sám umí říct PŘEDEM (`NoSupport` v logu), appka
                    // to ale nekontrolovala a rovnou přepnula → druhé selhání (`NO_EXCEEDS_CAPABILITIES`)
                    // padne jako ExoPlaybackException, ale k `onPlayerError` se prokazatelně NIKDY nedostane
                    // (0 výskytů `[Playback] ExoPlayer error` v logcatu přes celý repro) → appka tiše zamrzne
                    // na 0:00 navždy (i po vlastním ~68s auto-reinitu session, co narazí do téže zdi). Ověř
                    // podporu PŘEDEM stejným API, které Media3 interně používá k tomu závěru samo — ať
                    // beznadějný pokus vůbec neproběhne a rovnou padneme na CASCADE/dialog níž.
                    val fmt = (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat
                    val platformCanDecode = fmt?.sampleMimeType?.let { mime ->
                        runCatching {
                            androidx.media3.exoplayer.mediacodec.MediaCodecUtil
                                .getDecoderInfos(mime, false, false)
                                .any { it.isFormatSupported(context, fmt) }
                        }.getOrDefault(true) // dotaz na capabilities selhal → nebraň pokusu jako dřív
                    } ?: true
                    if (platformCanDecode) {
                        pendingSwReattach = true
                        context.startService(
                            android.content.Intent(context, MoviePlayerService::class.java)
                                .setAction(MoviePlayerService.ACTION_FORCE_PLATFORM_VIDEO),
                        )
                        return
                    }
                    timber.log.Timber.w("[OKAPI] platformní dekodér %s nepodporuje formát (profil/level) → přeskakuji beznadějný pokus, jdu na CASCADE/dialog", fmt?.sampleMimeType)
                }
                // OBZOR audio mirror-FISSION (2026-09-09, Venue/Waydroid): platformní audio dekodér padl
                // (ověřeno spolehlivě na AAC — `OMX.google.aac.decoder` error 0x80001001, ne race) → zkus
                // JEDNOU tentýž zdroj s FFmpeg audio preferovaným (video se nemění).
                if (isAudioRendererError && !triedFfmpegAudio && (externalUrl != null || localVideoPath != null)) {
                    triedFfmpegAudio = true
                    pendingSwReattach = true
                    context.startService(
                        android.content.Intent(context, MoviePlayerService::class.java)
                            .setAction(MoviePlayerService.ACTION_FORCE_FFMPEG_AUDIO),
                    )
                    return
                }
                // CASCADE Fáze 4: u externího streamu zkus dalšího kandidáta (auto-advance) místo chyby.
                if (externalUrl != null && onPlaybackFailed != null && !failureReported) {
                    failureReported = true
                    onPlaybackFailed(error.errorCodeName)
                } else {
                    playerError = error.errorCodeName
                }
            }
        }
        future.addListener({
            runCatching { future.get() }.getOrNull()?.let { c ->
                c.addListener(listener)
                isPlaying = c.isPlaying
                controller = c
            }
        }, MoreExecutors.directExecutor())
        onDispose {
            stallJob?.cancel()
            // PICKUP: ulož finální pozici externího streamu. Přehrávač NEuvolňujeme — drží ho služba,
            // takže navigace jinam v appce hraje dál na pozadí (controller jen odpojíme). Skutečné
            // ukončení (Zpět) řeší exitPlayback() → ACTION_STOP službě.
            controller?.let { c ->
                if (externalUrl != null || localVideoPath != null) viewModel.saveExternalPosition(c.currentPosition, c.duration)
                else viewModel.saveVideoPosition(c.currentPosition, c.duration) // REWIND: JF-item video lokálně
                c.removeListener(listener)
            }
            // PROVOZ (SHW-114): ať v přehledu „co se hraje" nezůstane viset duch po zavřeném přehrávači.
            viewModel.reportPlaybackStopped("zavřeno")
            view.keepScreenOn = false
            MediaController.releaseFuture(future)
            controller = null
        }
    }

    // Immersive fullscreen: skryj status bar (nahoře) i navigační/gesture lištu (dole) po celou dobu
    // přehrávání, swipem od kraje se dočasně ukážou. Při odchodu obnov.
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, view)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        onDispose {
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, true)
                WindowInsetsControllerCompat(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // FISSION: nový film (jiná URL) = znovu povol jednorázový SW-dekodér pokus.
    // RELAY (2026-07-19): a taky zas povol hlášení chyby — jiná URL (re-resolve / další zdroj z CASCADE) je
    // NOVÝ pokus, ať se případný pád zas propíše do auto-advance (jinak `failureReported` zůstane true po 1. chybě
    // a víc zdrojů / re-resolve by se už nikdy neohlásilo). Ukončení hlídá VM (gate `ioRetriedKeys` + advance vpřed).
    LaunchedEffect(state.streamUrl) {
        triedSwDecoder = false; triedPlatformOnlyVideo = false; triedFfmpegAudio = false; failureReported = false
    }

    // Media prepare — jen video. Titulky kreslíme sami (overlay), takže se MediaItem
    // už nikdy nepřestavuje kvůli titulkům (žádný rebuffer při posunu / přepnutí stopy).
    LaunchedEffect(state.streamUrl, controller) {
        val url = state.streamUrl ?: return@LaunchedEffect
        val c = controller ?: return@LaunchedEffect
        // Resume > 0 → počkej, až uživatel v dialogu rozhodne (nastaví resumeStartMs + resumeDecided).
        // Prepare až s finální start pozicí, aby se seekTo neztratil na async MediaController (bug B).
        if (state.resumePositionMs > 0L) {
            snapshotFlow { resumeDecided }.first { it }
        }
        // `silentResumeMs` = totéž doručení téhož titulu během chvíle (přebal / jiný zdroj) → navaž tam,
        // kde divák byl, a NEPTEJ se; viz [PlaybackUiState.silentResumeMs].
        val startMs = if (state.silentResumeMs > 0L) state.silentResumeMs else resumeStartMs
        timber.log.Timber.i("[Playback] setMediaItem external=${externalUrl != null} startMs=$startMs url=${url.take(90)}")
        // Start pozice ATOMICKY s media item (Media3 pending seek se aplikuje při prepare, nezávisí na
        // propagaci timeline z session zpět do controlleru).
        c.setMediaItem(buildMediaItem(url, state.title, state.posterUrl), startMs)
        c.prepare()
        c.playWhenReady = true
        resumeDecided = true // odemkne poll/ovládání i pro cestu bez dialogu (resume<=0)
    }

    // position/duration poll
    LaunchedEffect(resumeDecided, controller) {
        if (!resumeDecided) return@LaunchedEffect
        val c = controller ?: return@LaunchedEffect
        while (true) {
            position = c.currentPosition
            duration = c.duration.coerceAtLeast(0L)
            // Ukazatel načítání: kolik vteřin už se buferuje (0 = neběží). Počítá se tady, ať to
            // nevyžaduje vlastní smyčku — půlvteřinová přesnost divákovi bohatě stačí.
            if (c.playbackState == Player.STATE_BUFFERING) {
                if (bufferingSinceMs == 0L) bufferingSinceMs = System.currentTimeMillis()
                bufferingSec = ((System.currentTimeMillis() - bufferingSinceMs) / 1000L).toInt()
            } else {
                bufferingSinceMs = 0L
                bufferingSec = 0
            }
            delay(500)
        }
    }
    // Aktivní titulek — vlastní render. Offset se aplikuje live (t = pozice − offset).
    LaunchedEffect(resumeDecided, controller) {
        if (!resumeDecided) return@LaunchedEffect
        val c = controller ?: return@LaunchedEffect
        while (true) {
            val s = viewModel.state.value
            currentSubtitle = if (s.selectedSubtitleIndex >= 0 && s.subtitleCues.isNotEmpty()) {
                // fpsScale NEJDŘÍV (kompenzuje narůstající drift úměrně uplynulému času), Posun
                // AŽ POTOM (zbylá konstantní odchylka na začátku po vyrovnání fps).
                val t = (c.currentPosition * s.subtitleStyle.fpsScale).toLong() - s.subtitleStyle.offsetMs
                s.subtitleCues.firstOrNull { t in it.startMs..it.endMs }?.text
            } else {
                null
            }
            delay(100)
        }
    }
    // TEMPO: vyber audio stopu (override) — telefon ji pak hraje, pokud ji umí dekódovat.
    // (Deklarováno PŘED heartbeat LaunchedEffectem níž — ten na `applyAudio` odkazuje kvůli
    // PILOT-NATIVE audio dálkovému příkazu, Kotlin `val` musí být viditelný už při použití.)
    val applyAudio: (AudioTrackOption) -> Unit = { opt ->
        controller?.let { c ->
            c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(opt.group, opt.trackIndex))
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .build()
        }
    }
    // PICKUP/REWIND: průběžně ukládej pozici pro pozdější „Pokračovat" — externí/offline streamy lokálně
    // přes saveExternalPosition; JF-item VIDEO přes saveVideoPosition (showlyfin nereportuje JF progress
    // na server → resume videa děláme lokálně; no-op u filmu bez resumeKey). Save i v onDispose.
    LaunchedEffect(resumeDecided, externalUrl, localVideoPath, controller) {
        if (!resumeDecided) return@LaunchedEffect
        val c = controller ?: return@LaunchedEffect
        while (true) {
            delay(5000)
            if (externalUrl != null || localVideoPath != null) viewModel.saveExternalPosition(c.currentPosition, c.duration)
            else viewModel.saveVideoPosition(c.currentPosition, c.duration)
            // CURTAIN: za prahem (default 85 % délky) je titul dokoukaný, i když se závěrečné titulky
            // nedokoukají. Hlášení je idempotentní (guard ve WatchedReporteru), takže tik nevadí.
            viewModel.notePlaybackProgress(c.currentPosition, c.duration)
            // PROVOZ (SHW-114): tep do přehledu „co se právě hraje" (reportér si škrtí frekvenci sám).
            // PILOT-NATIVE: tep může vrátit čekající dálkový příkaz z telefonního Ovladače — proveď
            // ho rovnou na tomhle MediaControlleru (jediná cesta, appka na boxu nemá vlastní server).
            val cmd = viewModel.reportPlaybackHeartbeat(
                positionMs = c.currentPosition,
                durationMs = c.duration,
                bufferedMs = (c.bufferedPosition - c.currentPosition).coerceAtLeast(0L),
                paused = !c.isPlaying,
                audioTracks = audioTracks.mapIndexed { i, t ->
                    com.github.jankoran90.showlyfin.data.uploader.model.OpsTrackInfo(i, t.label)
                },
                currentAudioIndex = audioTracks.indexOfFirst { it.selected },
            )
            when (cmd?.action) {
                "playPause" -> if (c.isPlaying) c.pause() else c.play()
                "seek" -> c.seekTo(cmd.value)
                "stop" -> c.stop()
                "subtitleTrack" -> viewModel.selectSubtitle(cmd.value.toInt())
                // PILOT-NATIVE audio (2026-09-10): Ovladač na telefonu vybral zvukovou stopu u
                // nativního (ne appkou-castovaného) přehrávání — proveď stejný override jako lokální menu.
                "audioTrack" -> audioTracks.getOrNull(cmd.value.toInt())?.let(applyAudio)
            }
        }
    }
    // auto-hide controls (ne když je otevřený panel titulků/zvuku). TENFOOT F2c: timeout konfigurovatelný
    // (state.controlsHideSec, 0 = nikdy neskrývat); interactionTick resetuje odpočet při navigaci v liště.
    LaunchedEffect(controlsVisible, isPlaying, showSubtitleMenu, showAudioMenu, interactionTick) {
        val hideMs = state.controlsHideSec * 1000L
        if (controlsVisible && isPlaying && !showSubtitleMenu && !showAudioMenu && hideMs > 0L) {
            delay(hideMs)
            controlsVisible = false
        }
    }
    // skryj gesture indikátor (jas/hlasitost) krátce po poslední změně
    LaunchedEffect(gestureIndicator) {
        if (gestureIndicator != null) { delay(800); gestureIndicator = null }
    }
    LaunchedEffect(resumeDecided) {
        if (resumeDecided && !isTv) runCatching { focusRequester.requestFocus() }
    }
    // TV: směruj D-pad fokus dle stavu — panel (titulky/zvuk) > transport lišta (⏯) > capture layer.
    // TENFOOT F2c: když je lišta viditelná, fokus patří jí (ne capture vrstvě); po skrytí se vrátí zpět.
    LaunchedEffect(showSubtitleMenu, showAudioMenu, controlsVisible, resumeDecided) {
        if (!isTv || !resumeDecided) return@LaunchedEffect
        delay(50)
        runCatching {
            when {
                showSubtitleMenu || showAudioMenu -> menuFocusRequester.requestFocus()
                controlsVisible -> barFocusRequester.requestFocus()
                else -> focusRequester.requestFocus()
            }
        }
    }

    // SEZONA (SHW-113) f2 — řekni přehrávači, JAKÝ JAZYK má hrát. Bez toho bere Media3 první stopu
    // v pořadí (u Breaking Bad německou — česká tam není a locale zařízení se netrefí). Detail spočítal
    // pořadí podle jazykového chipu profilu a původního jazyka titulu. Nechává se to jako PREFERENCE,
    // ne override: když žádný z jazyků ve zdroji není, přehrávač si vybere sám a nic se nerozbije.
    LaunchedEffect(controller, state.preferredAudioLanguages) {
        val c = controller ?: return@LaunchedEffect
        val langs = state.preferredAudioLanguages
        if (langs.isEmpty()) return@LaunchedEffect
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages(*langs.toTypedArray())
            .build()
    }
    // TEMPO: sleduj stopy přehrávače → seznam audio stop (+ co telefon umí) + auto-fallback na podporovanou.
    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val opts = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_AUDIO }
                    .flatMap { g ->
                        (0 until g.length).map { i ->
                            AudioTrackOption(
                                group = g.mediaTrackGroup,
                                trackIndex = i,
                                label = audioTrackLabel(g.getTrackFormat(i), i),
                                supported = g.isTrackSupported(i),
                                selected = g.isTrackSelected(i),
                                language = g.getTrackFormat(i).language.orEmpty(),
                                channelCount = g.getTrackFormat(i).channelCount.coerceAtLeast(0),
                            )
                        }
                    }
                audioTracks = opts
                val selected = opts.firstOrNull { it.selected }
                // SEZONA f3l — mezi stopami TÉHOŽ jazyka vezmi tu s NEJVÍC KANÁLY (5.1 před stereo).
                // 🔴 `setPreferredAudioLanguages` řeší jen JAZYK, takže mezi dvěma českými stopami
                // rozhodlo pořadí v souboru — a stereo bývá první (user 19:18: *„jako první je v pořadí
                // stopa česká stereo"*). Jen na TV: tam visí AVR/5.1 sestava, kdežto na telefonu je
                // stereo správně (5.1 smíchané do dvou reproduktorů zhoršuje srozumitelnost dialogů).
                // Jazyk vybraný přehrávačem se NEMĚNÍ — vylepšuje se jen kvalita v rámci téhož jazyka.
                // 🔒 Jen když vybraná stopa jazyk SKUTEČNĚ hlásí: u netagovaných stop (`language` prázdný)
                // by se „stejný jazyk" srovnal i s cizí stopou a divák by dostal jiný dabing.
                if (isTv && state.preferMostChannels && selected != null && selected.supported &&
                    selected.language.isNotBlank()
                ) {
                    val better = opts.filter {
                        it.supported && it.language.equals(selected.language, ignoreCase = true)
                    }.maxByOrNull { it.channelCount }
                    if (better != null && !better.selected && better.channelCount > selected.channelCount) {
                        applyAudio(better)
                        audioNotice = "Zvuk: ${better.label}"
                    }
                }
                if (opts.isNotEmpty() && (selected == null || !selected.supported)) {
                    val better = opts.firstOrNull { it.supported }
                    if (better != null && !better.selected) {
                        applyAudio(better)
                        audioNotice = "Přepnuto na zvuk: ${better.label} (telefon neumí původní stopu)"
                    } else if (better == null) {
                        audioNotice = "Telefon neumí přehrát zvuk tohoto zdroje (DTS-HD/TrueHD) — zkus přehrát na TV."
                    }
                }
                // Krátké info o zdroji do lišty (vybrané video + audio).
                val vf = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                    .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
                    ?: tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                        .firstOrNull()?.let { if (it.length > 0) it.getTrackFormat(0) else null }
                val af = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                    .firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
                sourceMeta = buildSourceMeta(vf, af)
                vf?.frameRate?.takeIf { it > 0f }?.let { videoFps = it }
            }
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }
    // TEMPO: hlášku o zvuku po chvíli skryj.
    LaunchedEffect(audioNotice) {
        if (audioNotice != null) { delay(6000); audioNotice = null }
    }

    // MARQUEE: skutečné opuštění přehrávače → ukonči přehrávání a zastav službu (notifikace zmizí).
    // (Navigace jinam BEZ Zpět = controller se uvolní v onDispose, ale služba hraje dál na pozadí.)
    val exitPlayback: () -> Unit = {
        runCatching {
            context.startService(
                Intent(context, MoviePlayerService::class.java).setAction(MoviePlayerService.ACTION_STOP),
            )
        }
        onBack()
    }

    // CURTAIN: po dokoukání ven z přehrávače (user 2026-07-27: „ať se prostě vrátí o krok zpět"). Krátká
    // prodleva nechá doběhnout uložení stavu a nevypadá to jako pád. Vypnutelné v Nastavení → Přehrávač.
    LaunchedEffect(playbackFinished) {
        if (!playbackFinished) return@LaunchedEffect
        if (!viewModel.exitOnFinishEnabled()) return@LaunchedEffect
        delay(700)
        exitPlayback()
    }

    BackHandler {
        when {
            showAudioMenu -> showAudioMenu = false
            showSubtitleMenu -> showSubtitleMenu = false
            else -> exitPlayback()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Telefon gesta:
            //  • skryté ovládání → první dotek JEN zobrazí prvky (akce/gesta až když jsou viditelné)
            //  • tap: levá ⅓ = −5 s, pravá ⅓ = +5 s, střed = play/pause
            //  • vertikální swipe: levá ½ = jas (přebíjí systémový), pravá ½ = hlasitost
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val startX = down.position.x
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val slop = viewConfiguration.touchSlop
                    val visibleAtStart = controlsVisibleNow.value
                    val menuAtStart = menuOpenNow.value
                    var moved = false
                    var vertical = false
                    var startBrightness = 0f
                    var startVolume = 0
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!moved) {
                                when {
                                    menuAtStart -> showSubtitleMenu = false
                                    !visibleAtStart -> controlsVisible = true   // první dotek jen odhalí
                                    startX < w / 3f -> { controller?.seekBack(); controlsVisible = true }
                                    startX > w / 3f * 2f -> { controller?.seekForward(); controlsVisible = true }
                                    else -> { controller?.let { if (it.isPlaying) it.pause() else it.play() }; controlsVisible = true }
                                }
                            }
                            break
                        }
                        // při skrytém ovládání / otevřeném panelu žádná gesta (jen tap na release výše)
                        if (menuAtStart || !visibleAtStart) continue
                        val dx = change.position.x - startX
                        val dy = change.position.y - down.position.y
                        if (!moved && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
                            moved = true
                            vertical = kotlin.math.abs(dy) > kotlin.math.abs(dx)
                            if (vertical) {
                                if (startX < w / 2f) startBrightness = currentBrightness(activity, context)
                                else startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            }
                        }
                        if (moved && vertical) {
                            change.consume()
                            val frac = (down.position.y - change.position.y) / h   // nahoru = +
                            if (startX < w / 2f) {
                                val nb = (startBrightness + frac).coerceIn(0.01f, 1f)
                                activity?.let {
                                    val lp = it.window.attributes
                                    lp.screenBrightness = nb
                                    it.window.attributes = lp
                                }
                                gestureIndicator = "☀ ${(nb * 100).toInt()} %"
                            } else {
                                val nv = (startVolume + frac * maxVolume).toInt().coerceIn(0, maxVolume)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0)
                                gestureIndicator = "🔊 ${nv * 100 / maxVolume} %"
                            }
                        }
                    }
                }
            },
    ) {
        when {
            state.isLoading -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White,
            )
            state.error != null -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.error!!, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                Button(onClick = exitPlayback) { Text("Zpět") }
            }
            else -> {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            // Vlastní ukazatel (kolečko + vteřiny) kreslíme sami — vestavěný by se s ním
                            // překrýval a mlčel by, což je přesně to, na co si user stěžoval.
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            resizeMode = resizeModeConst(state.resizeMode)
                        }.also { playerViewRef = it }
                    },
                    // controller se připojí asynchronně → přiřaď ho do PlayerView, až je hotový.
                    // resizeMode se řeší i tady (ne jen ve factory) — cyklování za běhu (⛶ ikona
                    // v liště) musí projevit hned, bez znovuvytvoření PlayerView/prepare.
                    update = { it.player = controller; it.resizeMode = resizeModeConst(state.resizeMode) },
                    modifier = Modifier.fillMaxSize(),
                )

                // Vlastní titulkový overlay (nad videem, pod ovládáním) — render řízen poll smyčkou výše.
                currentSubtitle?.let { sub ->
                    SubtitleOverlay(text = sub, style = state.subtitleStyle)
                }

                // 🔴 UKAZATEL NAČÍTÁNÍ (user 2026-08-03 08:29: *„během čekání to chce nějaký jasný progress
                // bar nebo circle, ať i dítě ví, že se načítá a má čekat"*). Start ze sdilej trvá i 10 s
                // a přetočení doprostřed ~25 s — bez zpětné vazby to vypadá jako zaseknutá černá obrazovka.
                // Ukazuje se až po krátké prodlevě, aby drobné dobufferování během hraní neproblikávalo.
                if (bufferingSec >= 1 && playerError == null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 28.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Načítám… $bufferingSec s",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        // Po delší době řekni NAHLAS, že se pořád něco děje — jinak divák (a hlavně dítě)
                        // usoudí, že appka umřela, a zkusí to znovu, čímž si start ještě prodlouží.
                        if (bufferingSec >= 12) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Zdroj se rozjíždí pomaleji, vydrž chvilku.",
                                color = Color.White.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                playerError?.let { err ->
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Tento stream nejde přehrát v aplikaci", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(err, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(16.dp))
                        if (externalUrl != null) {
                            Button(onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                }
                            }) { Text("Otevřít v jiné aplikaci") }
                            Spacer(Modifier.height(8.dp))
                        }
                        Button(onClick = exitPlayback) { Text("Zpět") }
                    }
                }

                if (!resumeDecided && state.resumePositionMs > 0L) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (state.title.isNotBlank()) {
                            Text(state.title, color = Color.White, style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(16.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Button(onClick = {
                                // Start pozici předej prepare efektu (setMediaItem se startMs) — atomicky,
                                // ne post-prepare seekTo (ten se na async controlleru ztrácel → bug B).
                                resumeStartMs = state.resumePositionMs
                                resumeDecided = true
                            }) { Text("Pokračovat (${fmtTime(state.resumePositionMs)})") }
                            Button(onClick = {
                                resumeStartMs = 0L
                                resumeDecided = true
                            }) { Text("Od začátku") }
                        }
                    }
                } else {
                    // D-pad capture layer (TV i telefon s D-padem). Když je otevřený panel titulků,
                    // klávesy NEpožíráme → fokus i navigaci přebírá panel (menuFocusRequester).
                    // Capture layer = rychlé přímé ovládání, když lišta NENÍ vidět (a není otevřený panel).
                    // TENFOOT F2c: na TV se fokus při viditelné liště přesouvá do ní → tady capture vypneme,
                    // ať tlačítka/osu ovládá D-pad. Seek respektuje konfigurovatelný krok (state.seekStepSec).
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (!showSubtitleMenu && !showAudioMenu && !(isTv && controlsVisible)) Modifier
                                    .focusRequester(focusRequester)
                                    .focusable()
                                    .onKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                                        val stepMs = state.seekStepSec * 1000L
                                        when (ev.key) {
                                            Key.DirectionLeft -> {
                                                controller?.let { it.seekTo((it.currentPosition - stepMs).coerceAtLeast(0L)) }
                                                controlsVisible = true; true
                                            }
                                            Key.DirectionRight -> {
                                                controller?.let {
                                                    val d = it.duration
                                                    val t = it.currentPosition + stepMs
                                                    it.seekTo(if (d > 0) t.coerceAtMost(d) else t)
                                                }
                                                controlsVisible = true; true
                                            }
                                            Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                                controller?.let { if (it.isPlaying) it.pause() else it.play() }
                                                controlsVisible = true; true
                                            }
                                            // Up / Menu = otevři panel titulků (na TV jediná cesta k němu)
                                            Key.DirectionUp, Key.Menu -> { showSubtitleMenu = true; controlsVisible = true; true }
                                            Key.DirectionDown -> { controlsVisible = true; true }
                                            else -> false
                                        }
                                    }
                                else Modifier,
                            ),
                    )

                    if (controlsVisible) {
                        if (state.title.isNotBlank()) {
                            Text(
                                text = state.title,
                                color = Color.White,
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(24.dp)
                                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        if (isTv) {
                            // TENFOOT F2c: 10-foot transport lišta (fokusovatelná, D-pad scrubbing).
                            TvTransportBar(
                                isPlaying = isPlaying,
                                title = state.title,
                                sourceMeta = sourceMeta,
                                positionMs = position,
                                durationMs = duration,
                                seekStepMs = state.seekStepSec * 1000L,
                                hasAudioChoice = audioTracks.size > 1 || audioTracks.any { !it.supported },
                                audioProblem = audioTracks.none { it.selected && it.supported },
                                subtitleActive = state.selectedSubtitleIndex >= 0,
                                subtitleColor = Color(state.subtitleStyle.colorArgb),
                                playPauseFocusRequester = barFocusRequester,
                                onPlayPause = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                                onSeekTo = { ms -> controller?.seekTo(ms); position = ms },
                                onAudio = { showAudioMenu = true; controlsVisible = true },
                                onSubtitles = { showSubtitleMenu = true; controlsVisible = true },
                                onInteraction = { interactionTick++; controlsVisible = true },
                                onDismiss = { controlsVisible = false },
                                modifier = Modifier.align(Alignment.BottomStart),
                            )
                        } else {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = 0.5f))
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                        ) {
                            // Popis zdroje (rozlišení · video kodek · audio kodek · kanály) — parita s TV lištou
                            // (user 07-19: „v telefonu to nevidím vůbec"). Prázdné, dokud se stopy nenačtou.
                            if (sourceMeta.isNotBlank()) {
                                Text(
                                    text = sourceMeta,
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                            }
                            Slider(
                                value = if (scrubbing) scrubValue
                                else position.toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(0f)),
                                onValueChange = { scrubbing = true; scrubValue = it; controlsVisible = true },
                                onValueChangeFinished = {
                                    controller?.seekTo(scrubValue.toLong())
                                    position = scrubValue.toLong()
                                    scrubbing = false
                                },
                                valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${if (isPlaying) "▶" else "⏸"}  ${fmtTime(if (scrubbing) scrubValue.toLong() else position)} / ${fmtTime(duration)}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                // Zvuková stopa + CC ikona titulků
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // TEMPO: výběr audio stopy — ukaž, jen když je z čeho vybírat / něco telefon neumí.
                                    if (audioTracks.size > 1 || audioTracks.any { !it.supported }) {
                                        val audioProblem = audioTracks.none { it.selected && it.supported }
                                        Text(
                                            text = "🔊",
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier
                                                .border(
                                                    1.dp,
                                                    if (audioProblem) Color(0xFFFFB300) else Color.White.copy(alpha = 0.5f),
                                                    RoundedCornerShape(4.dp),
                                                )
                                                .clickable { showAudioMenu = true; controlsVisible = true }
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                    }
                                    if (state.subtitlesLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                    }
                                    Text(
                                        text = "CC",
                                        color = if (state.selectedSubtitleIndex >= 0) Color(state.subtitleStyle.colorArgb) else Color.White.copy(alpha = 0.7f),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier
                                            .border(
                                                1.dp,
                                                if (state.selectedSubtitleIndex >= 0) Color(state.subtitleStyle.colorArgb) else Color.White.copy(alpha = 0.5f),
                                                RoundedCornerShape(4.dp),
                                            )
                                            .clickable { showSubtitleMenu = true; controlsVisible = true }
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    // user 2026-08-20 (černé pruhy na všech stranách): rychlé cyklování
                                    // poměru stran přímo v přehrávači, beze změny přes Nastavení.
                                    val resizeLabel = when (state.resizeMode) {
                                        com.github.jankoran90.showlyfin.core.domain.player.PlayerPrefs.VIDEO_RESIZE_ZOOM -> "Ořez"
                                        com.github.jankoran90.showlyfin.core.domain.player.PlayerPrefs.VIDEO_RESIZE_FILL -> "Plné"
                                        else -> "Fit"
                                    }
                                    Text(
                                        text = "⛶ $resizeLabel",
                                        color = Color.White.copy(alpha = 0.7f),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier
                                            .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                            .clickable { viewModel.cycleResizeMode(); controlsVisible = true }
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        }
                    }

                    if (showSubtitleMenu) {
                        SubtitleSettingsPanel(
                            state = state,
                            onSelect = { viewModel.selectSubtitle(it) },
                            onFontScale = { viewModel.setFontScale(it) },
                            onColor = { viewModel.setColor(it) },
                            onPosition = { viewModel.setBottomPadding(it) },
                            onNudge = { viewModel.nudgeOffset(it) },
                            onFpsScale = { viewModel.setFpsScale(it) },
                            videoFps = videoFps,
                            onEdge = { viewModel.setEdge(it) },
                            onEdgeStrength = { viewModel.setEdgeStrength(it) },
                            onFont = { viewModel.setFont(it) },
                            onWeight = { viewModel.setWeight(it) },
                            onTranslateAi = { model -> viewModel.translateSubtitlesAi(model) },
                            onContinueAiTranslate = { viewModel.continueAiTranslation() },
                            onPauseAiTranslate = { viewModel.pauseAiTranslation() },
                            onClose = { showSubtitleMenu = false },
                            firstItemFocusRequester = if (isTv) menuFocusRequester else null,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }

                    // TEMPO: panel výběru zvukové stopy.
                    if (showAudioMenu) {
                        AudioTrackPanel(
                            tracks = audioTracks,
                            onSelect = { applyAudio(it); showAudioMenu = false },
                            onClose = { showAudioMenu = false },
                            firstItemFocusRequester = if (isTv) menuFocusRequester else null,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }

                    // TEMPO: krátká hláška o automatickém přepnutí / nepřehratelném zvuku.
                    audioNotice?.let { txt ->
                        Text(
                            text = txt,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 24.dp)
                                .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }

                    // Overlay indikátor jasu / hlasitosti během vertikálního swipe
                    gestureIndicator?.let { txt ->
                        Text(
                            text = txt,
                            color = Color.White,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Vlastní render aktuálního titulku — dole na střed. Font (typ + tučnost) je EXPLICITNÍ a stejný na všech
 *  vrstvách (obrys/výplň) — jinak obrys renderovaný jiným fontem nesedí na písmo. Okraj + síla konfigurovatelné. */
@Composable
private fun SubtitleOverlay(text: String, style: SubtitleStyle, modifier: Modifier = Modifier) {
    val screenH = LocalConfiguration.current.screenHeightDp
    val fontSize = (22 * style.fontScale).sp
    val lineH = fontSize * 1.25f
    val fill = Color(style.colorArgb)
    val k = style.edgeStrength
    val ff = when (style.font) {
        SubtitleFont.SANS -> FontFamily.SansSerif
        SubtitleFont.SERIF -> FontFamily.Serif
        SubtitleFont.MONO -> FontFamily.Monospace
    }
    val fw = FontWeight(style.weight)
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = (style.bottomPaddingFraction * screenH).dp),
    ) {
        val bottom = Modifier.align(Alignment.BottomCenter)
        when (style.edge) {
            // Podklad: text v polopropustném černém rámečku, který ho obepíná (Netflix „box" styl). Síla = krytí.
            SubtitleEdge.BOX -> Box(
                modifier = bottom.fillMaxWidth().padding(horizontal = 16.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    text = text,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = (0.55f * k).coerceIn(0.2f, 0.95f)), RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    color = fill, fontSize = fontSize, lineHeight = lineH,
                    fontFamily = ff, fontWeight = fw, textAlign = TextAlign.Center,
                )
            }
            // Stín: měkký vržený stín pod textem. Síla = rozostření + posun.
            SubtitleEdge.SHADOW -> Text(
                text = text,
                modifier = bottom.fillMaxWidth().padding(horizontal = 16.dp),
                color = fill, fontSize = fontSize, lineHeight = lineH,
                fontFamily = ff, fontWeight = fw, textAlign = TextAlign.Center,
                style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset(2f * k, 2f * k), blurRadius = 5f * k)),
            )
            // Bez: čistá výplň bez okraje.
            SubtitleEdge.NONE -> Text(
                text = text,
                modifier = bottom.fillMaxWidth().padding(horizontal = 16.dp),
                color = fill, fontSize = fontSize, lineHeight = lineH,
                fontFamily = ff, fontWeight = fw, textAlign = TextAlign.Center,
            )
            // Obrys (default): černý obrys pod barevnou výplní. STEJNÝ font+tučnost obou vrstev → obrys sedí na hranu. Síla = tloušťka.
            SubtitleEdge.OUTLINE -> {
                val textMod = bottom.fillMaxWidth().padding(horizontal = 16.dp)
                Text(
                    text = text, modifier = textMod, color = Color.Black,
                    fontSize = fontSize, lineHeight = lineH,
                    fontFamily = ff, fontWeight = fw, textAlign = TextAlign.Center,
                    style = TextStyle(drawStyle = Stroke(width = 5f * k, join = StrokeJoin.Round)),
                )
                Text(
                    text = text, modifier = textMod, color = fill,
                    fontSize = fontSize, lineHeight = lineH,
                    fontFamily = ff, fontWeight = fw, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun SubtitleSettingsPanel(
    state: com.github.jankoran90.showlyfin.feature.playback.PlaybackUiState,
    onSelect: (Int) -> Unit,
    onFontScale: (Float) -> Unit,
    onColor: (Int) -> Unit,
    onPosition: (Float) -> Unit,
    onNudge: (Long) -> Unit,
    onFpsScale: (Float) -> Unit,
    videoFps: Float = 0f,
    onEdge: (SubtitleEdge) -> Unit,
    onEdgeStrength: (Float) -> Unit,
    onFont: (SubtitleFont) -> Unit,
    onWeight: (Int) -> Unit,
    onTranslateAi: (String?) -> Unit,
    onContinueAiTranslate: () -> Unit,
    onPauseAiTranslate: () -> Unit,
    onClose: () -> Unit,
    firstItemFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    // VLNY (2026-09-18, jen LINGUA-YT): model picker PŘED spuštěním překladu — appka nabídne
    // Sonnet (výchozí, kvalitnější) / Haiku (rychlejší, hodně dialogu a delší videa).
    var showModelPicker by remember { mutableStateOf(false) }
    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text("Model AI překladu") },
            text = {
                Column {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            showModelPicker = false; onTranslateAi(null)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = true, onClick = { showModelPicker = false; onTranslateAi(null) })
                        Column {
                            Text("Haiku (výchozí)", style = MaterialTheme.typography.bodyMedium)
                            Text("Nejnovější Haiku — rychlý a levný, na titulky stačí", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            showModelPicker = false; onTranslateAi(LINGUA_MODEL_SONNET)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = false, onClick = { showModelPicker = false; onTranslateAi(LINGUA_MODEL_SONNET) })
                        Column {
                            Text("Sonnet", style = MaterialTheme.typography.bodyMedium)
                            Text("Pomalejší a dražší, zkus když Haiku nesedí", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showModelPicker = false }) { Text("Zrušit") } },
        )
    }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(360.dp)
            .padding(vertical = 12.dp, horizontal = 16.dp)
            .background(Color.Black.copy(alpha = 0.92f), RoundedCornerShape(12.dp))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Titulky", color = Color.White, style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onClose, modifier = Modifier.tvFocusBorder(RoundedCornerShape(8.dp))) { Text("Hotovo") }
        }

        // Stopa
        Text("Stopa (CZ)", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
        SubtitleRow(
            label = "Vypnuto",
            selected = state.selectedSubtitleIndex < 0,
            onClick = { onSelect(-1) },
            focusRequester = firstItemFocusRequester,
        )
        state.subtitleCandidates.forEachIndexed { i, c ->
            // 🔴 SEZONA (user 2026-08-02: *„názvy epizod a sezóny nejsou vidět, tak ani nelze mít jistotu,
            // že jsou správné"*): u seriálu nese číslo dílu NÁZEV titulku („Bleach - 06"), zatímco `release`
            // je jen holé jméno seriálu („Bleach") — dřív se zobrazoval release, takže se všechny řádky
            // jmenovaly stejně a lišily se pouze počtem stažení. Název má proto přednost; release se
            // neztrácí, jen se přesouvá do popisku pod ním (u filmů nese verzi jako `…1080p.BluRay`).
            val rel = c.title.ifBlank { c.release }
            // Zdroj titulku z prefixu id (CAPTION/LINGUA): titulky.com → počet stažení; OS/AI → název zdroje.
            val src = when {
                // SUBWEAVE B: oficiální OS API má prefix `osf_` (addon = `os_`) — obojí je OpenSubtitles.
                c.id.startsWith("os_") || c.id.startsWith("osf_") -> "OpenSubtitles"
                c.id.startsWith("ai_") -> "AI překlad"
                else -> ""
            }
            val meta = buildString {
                if (c.imdbMatch) append("✓ ")
                val relDetail = c.release.trim().takeIf { it.isNotBlank() && !rel.equals(it, ignoreCase = true) }
                if (relDetail != null) append("${relDetail.take(40)} · ")
                if (c.fps > 0) append("${c.fps} fps · ")
                if (src.isNotBlank()) append(src) else append("${c.downloads}×")
            }
            SubtitleRow(
                label = rel,
                sub = meta,
                selected = state.selectedSubtitleIndex == i,
                onClick = { onSelect(i) },
            )
        }
        if (state.subtitleRuntimeOk == "0" && state.selectedSubtitleIndex >= 0) {
            Text(
                "⚠ Délka titulků nesedí na film — zkus jinou stopu nebo posun.",
                color = Color(0xFFFFB74D), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        // User 2026-08-15: „klikání na titulky je nezvolí" — když stažení selhalo, appka to
        // dosud hlásila jen do `subtitleError` stavu, nikde v UI se to ale nezobrazovalo.
        // Klik pak vypadal, že "nic neudělal", bez jakéhokoli vysvětlení proč.
        state.subtitleError?.let { err ->
            Text(
                "⚠ $err",
                color = Color(0xFFEF5350), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // LINGUA/SUBWEAVE — AI překlad EN→CS. Nabízí se VŽDY (i když jsou titulky nalezené), aby si
        // uživatel mohl vynutit vlastní kvalitní překlad, když jsou stažené špatné (např. strojový OpenSubtitles).
        if (state.canTranslateAi || state.aiTranslating || state.aiTranslateError != null) {
            if (state.aiTranslating) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFFFFBF00))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        // VLNY: reálný progress, když ho server hlásí (jen LINGUA-YT). "Stav:" prefix
                        // explicitně (user 2026-09-17: chtěl vidět jasný stav spuštěno/pozastaveno,
                        // ne to jen odvozovat z toho, který řádek se zrovna vykresluje).
                        val progressText = if (state.aiProgressTotal > 0)
                            "Stav: Spuštěno (${state.aiProgressOk}/${state.aiProgressTotal} dávek)"
                        else "Stav: Spuštěno (chvíli to potrvá)"
                        Text(progressText, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        // user 2026-09-18 ("kolik minut je přeloženo"): čas videa, ne jen počet dávek.
                        state.aiTranslatedUntilS?.let {
                            Text(
                                "Přeloženo do ${formatMinSec(it)} videa",
                                color = Color.White.copy(alpha = 0.5f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (state.aiQuotaPct != null || state.aiAvgWavePct != null) {
                            val quotaTxt = state.aiQuotaPct?.let { "kvóta (5h) ${it.roundToInt()} %" }
                            val avgTxt = state.aiAvgWavePct?.let { "odhad ~${it.roundToInt()} %/vlna" }
                            Text(
                                listOfNotNull(quotaTxt, avgTxt).joinToString(" · "),
                                color = Color.White.copy(alpha = 0.5f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    // Ruční pauza (user 2026-09-17) — jen LINGUA-YT, u filmů (jedna dávka = celý běh)
                    // by pauza neměla co zachytit. Efekt do ~pár dávek, ne okamžitě.
                    if (state.aiIsYoutube) {
                        Text(
                            "⏸ Pauzni",
                            color = Color(0xFFFFBF00), style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .tvFocusBorder(RoundedCornerShape(6.dp))
                                .clickable(onClick = onPauseAiTranslate)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusBorder(RoundedCornerShape(6.dp))
                        .clickable { if (state.aiIsYoutube) showModelPicker = true else onTranslateAi(null) }
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("🌐", color = Color.White)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Přeložit do češtiny (AI)", color = Color(0xFFFFBF00), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            state.aiTranslateError ?: if (state.subtitleCandidates.any { !it.id.startsWith("ai_") })
                                "Nejsou dobré? Přeložím anglické naší AI"
                            else "Žádné české titulky — přeložím anglické přes AI",
                            color = if (state.aiTranslateError != null) Color(0xFFEF5350) else Color.White.copy(alpha = 0.5f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // VLNY (2026-09-18, jen LINGUA-YT): server sám přeložil, kolik šlo pod limitem kvóty
        // (auto-chain vln), teď čeká na potvrzení pokračování i přes riziko vyčerpání.
        // [aiPausedManual] (user 2026-09-17): stejný "Pokračovat" flow, jen jiný popisek — user
        // pauzu vyvolal sám tlačítkem "Pauzni", ne automatická kvótová brzda.
        if ((state.aiPausedForQuota || state.aiPausedManual) && !state.aiTranslating) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusBorder(RoundedCornerShape(6.dp))
                    .clickable(onClick = onContinueAiTranslate)
                    .padding(vertical = 8.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🌐", color = Color.White)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (state.aiPausedManual) "Pokračovat v překladu (AI)" else "Pokračovat i přes riziko (AI)",
                        color = Color(0xFFFFBF00), style = MaterialTheme.typography.bodyMedium,
                    )
                    val quotaTxt = state.aiQuotaPct?.let { "kvóta ${it.roundToInt()} %" } ?: "kvóta plná"
                    val avgTxt = state.aiAvgWavePct?.let { " · odhad ~${it.roundToInt()} %/vlna" } ?: ""
                    val label = if (state.aiPausedManual) "Stav: Pozastaveno (ručně)" else "Stav: Pozastaveno (limit z Nastavení)"
                    Text(
                        "$label — $quotaTxt$avgTxt",
                        color = Color.White.copy(alpha = 0.5f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    // user 2026-09-18: "proč nevidím, kolik je hotovo" — dřív se v pozastaveném stavu
                    // postup dávek ztratil (jen [Running] ho ukazoval). Stejná data ([ok]/[total] z
                    // téhož pollu, co poslal [quotaPct]) teď přežije i do pauzy.
                    if (state.aiProgressTotal > 0) {
                        val pct = (state.aiProgressOk * 100 / state.aiProgressTotal)
                        val untilTxt = state.aiTranslatedUntilS?.let { " — do ${formatMinSec(it)} videa" } ?: ""
                        Text(
                            "Přeloženo ${state.aiProgressOk}/${state.aiProgressTotal} dávek (~$pct %)$untilTxt",
                            color = Color.White.copy(alpha = 0.5f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        // Velikost (jemný krok 5 %)
        StepperRow("Velikost", "${(state.subtitleStyle.fontScale * 100).roundToInt()} %",
            onMinus = { onFontScale(state.subtitleStyle.fontScale - 0.05f) },
            onPlus = { onFontScale(state.subtitleStyle.fontScale + 0.05f) })

        // Pozice (výška odspodu, jemný krok 2 %)
        StepperRow("Pozice", "${(state.subtitleStyle.bottomPaddingFraction * 100).roundToInt()} %",
            onMinus = { onPosition(state.subtitleStyle.bottomPaddingFraction - 0.02f) },
            onPlus = { onPosition(state.subtitleStyle.bottomPaddingFraction + 0.02f) })

        // SUBSYNC (user 2026-08-20): server zkusil titulky sám srovnat podle anglické reference —
        // ukaž výsledek, ať je jasné, že "Posun"/"Rychlost" už nemusí být vůbec potřeba.
        state.subtitleSyncInfo?.let { info ->
            Text(
                "🤖 Auto-sync: $info",
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        // Posun (synchronizace, krok 0,25 s) — per film; nový film startuje na 0.
        StepperRow("Posun", "%+.2f s".format(state.subtitleStyle.offsetMs / 1000.0),
            onMinus = { onNudge(-250L) },
            onPlus = { onNudge(250L) })

        // user 2026-08-20 ("to hraní si s fps nechci omylem spustit… chci auto search auto match"):
        // ruční škálování je záložní nástroj pro případ, že auto-sync výš nesedne — schované za
        // rozbalení, ať se nedá zmáčknout omylem. NARŮSTAJÍCÍ drift ≠ konstantní posun výš — video
        // a soubor titulků mají jiný frame rate (typicky 23,976 vs 25 fps), odchylka roste s časem.
        var fpsAdvancedOpen by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().clickable { fpsAdvancedOpen = !fpsAdvancedOpen }.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Ruční rychlost titulků (pokročilé)", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
            Text(if (fpsAdvancedOpen) "Skrýt" else "Rozbalit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        if (fpsAdvancedOpen) {
            if (videoFps > 0f) {
                Text(
                    "Video hraje na %.3f fps — podle toho zvol fps titulkového souboru.".format(videoFps),
                    color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            StepperRow("Rychlost titulků", "%.1f %%".format(state.subtitleStyle.fpsScale * 100.0),
                onMinus = { onFpsScale(state.subtitleStyle.fpsScale - 0.001f) },
                onPlus = { onFpsScale(state.subtitleStyle.fpsScale + 0.001f) })
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Nejčastější reálná záměna PAL/film fps u releasů — rychlý start místo ladění po 0,1 %.
                TextButton(onClick = { onFpsScale(23.976f / 25f) }) { Text("25→23,976", style = MaterialTheme.typography.labelSmall) }
                TextButton(onClick = { onFpsScale(25f / 23.976f) }) { Text("23,976→25", style = MaterialTheme.typography.labelSmall) }
                TextButton(onClick = { onFpsScale(1.0f) }) { Text("Reset", style = MaterialTheme.typography.labelSmall) }
            }
        }

        // Okraj (vzhled pozadí titulku)
        Spacer(Modifier.height(8.dp))
        Text("Okraj", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SUBTITLE_EDGES.forEach { (edge, label) ->
                val sel = state.subtitleStyle.edge == edge
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .tvFocusBorder(RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                        .border(if (sel) 2.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                        .clickable { onEdge(edge) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        // Síla okraje (obrys tloušťka / stín rozostření / podklad krytí) — nedává smysl u „Bez".
        if (state.subtitleStyle.edge != SubtitleEdge.NONE) {
            StepperRow("Síla", "${(state.subtitleStyle.edgeStrength * 100).roundToInt()} %",
                onMinus = { onEdgeStrength(state.subtitleStyle.edgeStrength - 0.2f) },
                onPlus = { onEdgeStrength(state.subtitleStyle.edgeStrength + 0.2f) })
        }

        // Typ písma + tučnost
        SubtitleChoiceRow("Písmo", SUBTITLE_FONTS, state.subtitleStyle.font, onFont)
        SubtitleChoiceRow("Tučnost", SUBTITLE_WEIGHTS, state.subtitleStyle.weight, onWeight)

        Spacer(Modifier.height(12.dp))
        // Barva
        Text("Barva", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SUBTITLE_COLORS.forEach { argb ->
                val sel = state.subtitleStyle.colorArgb == argb
                Box(
                    modifier = Modifier
                        .tvFocusBorder(CircleShape)
                        .size(32.dp)
                        .background(Color(argb), CircleShape)
                        .border(if (sel) 3.dp else 1.dp, if (sel) Color.White else Color.White.copy(alpha = 0.3f), CircleShape)
                        .clickable { onColor(argb) },
                )
            }
        }
    }
}

@Composable
private fun SubtitleRow(
    label: String,
    sub: String = "",
    selected: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .tvFocusBorder(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (selected) "●" else "○", color = if (selected) Color(0xFFFFBF00) else Color.White.copy(alpha = 0.5f))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
            if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun StepperRow(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onMinus, modifier = Modifier.tvFocusBorder(CircleShape)) { Text("−", color = Color.White, style = MaterialTheme.typography.titleLarge) }
            Text(value, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            TextButton(onClick = onPlus, modifier = Modifier.tvFocusBorder(CircleShape)) { Text("+", color = Color.White, style = MaterialTheme.typography.titleLarge) }
        }
    }
}

/** Řádek voleb (label + segmentované chipy) — pro typ písma / tučnost / okraj. */
@Composable
private fun <T> SubtitleChoiceRow(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Spacer(Modifier.height(8.dp))
    Text(label, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, text) ->
            val sel = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .tvFocusBorder(RoundedCornerShape(8.dp))
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                    .border(if (sel) 2.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                    .clickable { onSelect(value) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * TV fokus-highlight: bílý prstenec kolem prvku, když je zafokusovaný D-padem.
 * Musí být v řetězci modifierů PŘED `clickable`/button, aby `onFocusChanged` viděl jejich fokus.
 * Na telefonu (dotyk) se nikdy neukáže — focus stav nastává jen při D-pad/klávesnicové navigaci.
 */
@Composable
private fun Modifier.tvFocusBorder(shape: Shape): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .border(
            width = if (focused) 2.dp else 0.dp,
            color = if (focused) Color.White else Color.Transparent,
            shape = shape,
        )
}

/** TEMPO (SHW-49): jedna zvuková stopa pro výběr v lokálním přehrávači (supported = telefon ji umí dekódovat). */
private data class AudioTrackOption(
    val group: TrackGroup,
    val trackIndex: Int,
    val label: String,
    val supported: Boolean,
    val selected: Boolean,
    // SEZONA f3l (user 2026-08-02 19:18: *„doufám, že se automaticky vybere 5.1 čeština při přehrávání
    // na TV; v mobilu to není třeba, ale jako první je v pořadí stopa česká stereo"*). Výběr stopy
    // dosud řešil JEN jazyk — mezi dvěma českými stopami tedy rozhodlo POŘADÍ v souboru, ne kvalita.
    val language: String = "",
    val channelCount: Int = 0,
)

/** TEMPO: panel výběru zvukové stopy. Nepodporované stopy (DTS-HD/TrueHD na telefonu) jsou označené. */
@Composable
private fun AudioTrackPanel(
    tracks: List<AudioTrackOption>,
    onSelect: (AudioTrackOption) -> Unit,
    onClose: () -> Unit,
    firstItemFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(360.dp)
            .padding(vertical = 12.dp, horizontal = 16.dp)
            .background(Color.Black.copy(alpha = 0.92f), RoundedCornerShape(12.dp))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Zvuk", color = Color.White, style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onClose, modifier = Modifier.tvFocusBorder(RoundedCornerShape(8.dp))) { Text("Hotovo") }
        }
        if (tracks.isNotEmpty() && tracks.none { it.supported }) {
            Text(
                "⚠ Telefon neumí žádnou zvukovou stopu tohoto zdroje (DTS-HD/TrueHD). Přehraj ho na TV.",
                color = Color(0xFFFFB74D), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        tracks.forEachIndexed { i, t ->
            SubtitleRow(
                label = t.label,
                sub = if (!t.supported) "telefon neumí přehrát" else "",
                selected = t.selected,
                onClick = { onSelect(t) },
                focusRequester = if (i == 0) firstItemFocusRequester else null,
            )
        }
    }
}

/** TEMPO: čitelný popis zvukové stopy (jazyk · kodek · kanály). */
private fun audioTrackLabel(f: Format, i: Int): String {
    val lang = f.language?.takeIf { it.isNotBlank() && !it.equals("und", true) }?.uppercase()
    val parts = listOfNotNull(lang, audioCodecName(f), f.channelCount.takeIf { it > 0 }?.let { channelLabel(it) })
    return parts.joinToString(" · ").ifBlank { f.label ?: "Stopa ${i + 1}" }
}

/** TEMPO: lidský název audio kodeku z MIME (pro odlišení DTS-HD/TrueHD od AC3/AAC). */
private fun audioCodecName(f: Format): String? = when (f.sampleMimeType) {
    MimeTypes.AUDIO_AC3 -> "Dolby Digital"
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital+"
    MimeTypes.AUDIO_TRUEHD -> "TrueHD"
    MimeTypes.AUDIO_DTS -> "DTS"
    MimeTypes.AUDIO_DTS_HD -> "DTS-HD"
    MimeTypes.AUDIO_DTS_EXPRESS -> "DTS Express"
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_OPUS -> "Opus"
    MimeTypes.AUDIO_FLAC -> "FLAC"
    MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> "MP3"
    else -> f.sampleMimeType?.substringAfter('/')?.uppercase()
}

private fun channelLabel(c: Int): String = when (c) {
    1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 7 -> "6.1"; 8 -> "7.1"; else -> "${c}ch"
}

/** user 2026-09-18 ("kolik minut je přeloženo"): čas (s) → "MM:SS" nebo "H:MM:SS" u delších podcastů. */
private fun formatMinSec(totalSeconds: Float): String {
    val s = totalSeconds.roundToInt().coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Krátký popis zdroje do lišty: rozlišení · video kodek · audio kodek · kanály. */
private fun buildSourceMeta(video: Format?, audio: Format?): String {
    val parts = listOfNotNull(
        video?.let { resolutionLabel(it.width, it.height) },
        video?.let { videoCodecName(it) },
        audio?.let { audioCodecName(it) },
        audio?.channelCount?.takeIf { it > 0 }?.let { channelLabel(it) },
    )
    return parts.joinToString(" · ")
}

private fun resolutionLabel(w: Int, h: Int): String? {
    val p = maxOf(w, h).takeIf { it > 0 } ?: return null // vertikální/horizontální jistota
    val lines = minOf(w, h)
    return when {
        p >= 3000 || lines >= 1600 -> "4K"
        lines >= 1000 -> "1080p"
        lines >= 700 -> "720p"
        lines >= 500 -> "576p"
        lines > 0 -> "${lines}p"
        else -> null
    }
}

private fun videoCodecName(f: Format): String? = when (f.sampleMimeType) {
    MimeTypes.VIDEO_H264 -> "H.264"
    MimeTypes.VIDEO_H265 -> "HEVC"
    MimeTypes.VIDEO_AV1 -> "AV1"
    MimeTypes.VIDEO_VP9 -> "VP9"
    MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
    else -> f.sampleMimeType?.substringAfter('/')?.uppercase()
}
