package com.github.jankoran90.showlyfin.feature.listen.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.feature.listen.AudiobookPlayerViewModel
import com.github.jankoran90.showlyfin.feature.listen.PodcastTimelineViewModel

/**
 * FOLIANT F6 / PO1 — nahoře v Podcastech „Nové za týden“: pár řádků nespuštěných dílů za poslední
 * dny (ťuk = pustit, dlouhý stisk = fronta / pořad), „›“ = celý přehled novinek. Pod tím mřížka
 * sledovaných pořadů A–Z (FollowingContent). Počet řádků a okno ve dnech: Nastavení › Podcasty.
 */
@Composable
fun PodcastyNewWeek(
    onShowAll: () -> Unit,
    onOpenSourceEpisode: (String, String, String, String) -> Unit,
    /** Typ zdroje z filtru Podcastů („all“ = vše) — blok se filtruje stejně jako mřížka sledovaných. */
    sourceType: String = "all",
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val timelineVm: PodcastTimelineViewModel = hiltViewModel(key = PodcastTimelineViewModel.PODCASTY_KEY)
    val playerVm: AudiobookPlayerViewModel = hiltViewModel()
    androidx.compose.runtime.LaunchedEffect(sourceType) { timelineVm.setTypeOverride(sourceType) }
    val tl by timelineVm.state.collectAsStateWithLifecycle()
    val marks by playerVm.directMarks.collectAsStateWithLifecycle()
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val rows = remember { PodcastyPrefs.rows(ctx) }
    val days = remember { PodcastyPrefs.days(ctx) }
    val items = remember(tl.buckets, marks, days, sourceType) {
        val from = System.currentTimeMillis() - days * DAY_MS
        newEpisodesRow(
            tl.buckets.flatMap { it.items }.filter { it.timestampMs >= from && (sourceType == "all" || it.sourceType == sourceType) },
            marks,
        )
    }
    // Revize 2.0.2 P2: bez nových dílů za období zůstane aspoň odkaz na celý přehled novinek.
    if (items.isEmpty()) {
        androidx.compose.material3.TextButton(onClick = onShowAll) { androidx.compose.material3.Text("Všechny nové díly ›") }
        return
    }
    HomeRowStrip(
        title = if (days == 7) "Nové za týden" else "Nové za $days dny",
        items = items,
        playingKey = when {
            !playerState.isActive -> null
            playerState.currentEpisodeId != null -> "ep:" + playerState.currentEpisodeId
            else -> null
        },
        onShowAll = onShowAll,
        // User 18. 12. 20:02: ťuk otevře pořad s tím dílem, přehrát jde z menu.
        onPlay = { (it as? HomeRowItem.Episode)?.item?.let { t -> onOpenSourceEpisode(t.sourceType, t.sourceRef, t.sourceTitle, t.key) } },
        actionsFor = { item ->
            val t = (item as HomeRowItem.Episode).item
            episodeRowActions(
                onPlay = { timelineVm.play(t) },
                onPlayNext = { timelineVm.enqueue(t, atFront = true) },
                onQueueEnd = { timelineVm.enqueue(t, atFront = false) },
                onOpenShow = { onOpenSourceEpisode(t.sourceType, t.sourceRef, t.sourceTitle, t.key) },
            )
        },
        asList = true,
        listCount = rows,
    )
}

private const val DAY_MS = 24L * 60 * 60 * 1000

/** F6 / PO1 nastavení bloku novinek v Podcastech. */
object PodcastyPrefs {
    private const val PREFS = "slovo_podcasty"
    val ROW_CHOICES = listOf(3, 5, 8)
    val DAY_CHOICES = listOf(3, 7)
    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun rows(ctx: Context): Int = p(ctx).getInt("rows", 5)
    fun setRows(ctx: Context, v: Int) = p(ctx).edit().putInt("rows", v).apply()
    fun days(ctx: Context): Int = p(ctx).getInt("days", 7)
    fun setDays(ctx: Context, v: Int) = p(ctx).edit().putInt("days", v).apply()
}
