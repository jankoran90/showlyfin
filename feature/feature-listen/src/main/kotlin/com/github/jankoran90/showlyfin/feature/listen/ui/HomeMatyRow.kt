package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Podcasts
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.feature.listen.books.KidEpisodeProgress

/**
 * Katalog #20 KO1 / MA1 (dozor 21:21) — police Pokračovat děti: co Maty právě poslouchá, od nejaktuálnějšího
 * poslechu. Rozposlouchané knihy (jeho ABS účet) i díly (Hry a četba, YouTube, podcasty — pozice profilu Děti
 * ze serveru) v jednom pořadí podle času posledního poslechu; za nimi nově přidané knihy jeho knihovny.
 */
internal fun matyRow(books: List<Audiobook>, episodes: List<KidEpisodeProgress.KidEpisode>): List<HomeRowItem> {
    val listening = books.filter { it.progress > 0.0 && !it.isFinished }
    val started = (listening.map { (it.lastUpdate ?: 0L) to HomeRowItem.Book(it) } +
        episodes.map { it.updatedAt to HomeRowItem.KidEpisode(it) })
        .sortedByDescending { it.first }
        .map { it.second }
    val rest = (books - listening.toSet()).sortedByDescending { it.addedAt ?: 0L }.map { HomeRowItem.Book(it) }
    return (started + rest).take(MATY_ROW_LIMIT)
}

/** Karta Matyho dílu: jeho průběh a kolik mu zbývá (ne pozice dospělého). */
internal fun kidEpisodeModel(ep: KidEpisodeProgress.KidEpisode): SlovoMediaModel {
    val left = (ep.durMs - ep.posMs).takeIf { ep.durMs > 0 && it > 0 }
    return SlovoMediaModel(
        title = ep.episode.title,
        subtitle = ep.sourceTitle,
        coverUrl = ep.episode.imageUrl,
        progress = ep.progress.takeIf { it > 0f },
        meta = left?.let { "zbývá " + durationLabel(it) },
        placeholder = Icons.Rounded.Podcasts,
    )
}

/**
 * Menu Matyho dílu: jen otevření karty pořadu. „Přehrát“ tu záměrně chybí — přehrávač dílů zapisuje průběh
 * vždy aktivnímu profilu (dospělému), Matymu by se nezapsal (otevřená otázka, dozor 21:21).
 */
internal fun kidEpisodeActions(onOpenShow: () -> Unit): List<ListenEpisodeAction> = listOf(
    ListenEpisodeAction(Icons.Rounded.Podcasts, "Otevřít pořad", onClick = onOpenShow),
)

private const val MATY_ROW_LIMIT = 20
