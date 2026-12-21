package com.github.jankoran90.showlyfin.data.abs

import com.github.jankoran90.showlyfin.data.abs.model.AbsAudioTrack
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlaySession
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlayback
import com.github.jankoran90.showlyfin.data.abs.model.AbsTrack
import com.github.jankoran90.showlyfin.data.abs.model.Chapter

/**
 * ABS play session → přehratelná kniha. Stopy se streamují tokenem účtu, který session otevřel
 * ([token]); F8: u Matyho session jeho tokenem, ne dospělého.
 */
internal fun AbsPlaySession.toPlayback(baseUrl: String, token: String, coverUrl: String): AbsPlayback {
    // ABS audioknihy bývají rozdělené na víc souborů — bereme VŠECHNY a poskládáme za sebe.
    // currentTime, kapitoly i startOffset jsou v čase CELÉ knihy.
    val tracks = audioTracks
        .sortedBy { it.startOffset ?: it.index?.toDouble() ?: 0.0 }
        .mapIndexedNotNull { i, t ->
            val rel = t.contentUrl ?: return@mapIndexedNotNull null
            AbsTrack(
                index = t.index ?: i,
                url = "$baseUrl$rel?token=$token",
                startOffsetSec = t.startOffset ?: 0.0,
                durationSec = t.duration ?: 0.0,
            )
        }
    require(tracks.isNotEmpty()) { "Audiokniha nemá audio stopu." }
    val parsedChapters = chapters.map { Chapter(it.id, it.title?.opravKodovani() ?: "Kapitola ${it.id + 1}", it.start, it.end) }
    // Fallback jako v detailu: bez embedded kapitol → každý soubor = kapitola (název části + navigace).
    return AbsPlayback(
        sessionId = id,
        title = displayTitle ?: "",
        author = displayAuthor,
        coverUrl = coverUrl,
        tracks = tracks,
        startPositionSec = currentTime ?: 0.0,
        durationSec = duration ?: tracks.sumOf { it.durationSec },
        chapters = parsedChapters.ifEmpty { chaptersFromTracks(audioTracks) },
        narrator = mediaMetadata?.narratorName?.takeIf { it.isNotBlank() }
            ?: mediaMetadata?.narrators?.filter { it.isNotBlank() }?.joinToString(", ")?.takeIf { it.isNotBlank() },
        seriesName = mediaMetadata?.series?.firstOrNull()?.name?.takeIf { it.isNotBlank() }
            ?: mediaMetadata?.seriesName?.substringBefore(" #")?.takeIf { it.isNotBlank() },
        seriesSequence = mediaMetadata?.series?.firstOrNull()?.sequence?.takeIf { it.isNotBlank() },
    )
}

/**
 * Syntetizuje kapitoly ze seznamu audio souborů — pro knihy BEZ embedded kapitol rozdělené na víc
 * souborů. Každý soubor = kapitola (název = title souboru, jinak „Část N"). Jeden soubor → prázdné
 * (jedna „kapitola" = celá kniha nedává smysl).
 */
internal fun chaptersFromTracks(tracks: List<AbsAudioTrack>): List<Chapter> {
    if (tracks.size < 2) return emptyList()
    return tracks
        .sortedBy { it.startOffset ?: it.index?.toDouble() ?: 0.0 }
        .mapIndexed { i, t ->
            val start = t.startOffset ?: 0.0
            Chapter(
                index = t.index ?: i,
                title = t.title?.takeIf { it.isNotBlank() }?.opravKodovani() ?: "Část ${i + 1}",
                startSec = start,
                endSec = start + (t.duration ?: 0.0),
            )
        }
}
