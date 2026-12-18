package com.github.jankoran90.showlyfin.feature.listen.books.detail

import androidx.lifecycle.ViewModel
import com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.DownloadState
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.PlayerState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * Katalog #20 KD1 — knihovní část karty knihy (převzato ze starého detailu audioknihy): stažení celé knihy
 * do telefonu a právě hraná kapitola. Detail knihy (kapitoly) načítá [KnihaDetailViewModel].
 */
@HiltViewModel
class KnihaKnihovnaViewModel @Inject constructor(
    private val downloads: AudiobookDownloadManager,
    connection: AudiobookPlayerConnection,
) : ViewModel() {
    /** Stav přehrávače — zvýraznění právě hrané kapitoly. */
    val playerState: StateFlow<PlayerState> = connection.state

    /** Stav stažení všech knih (klíč = itemId). */
    val downloadStates: StateFlow<Map<String, DownloadState>> = downloads.states

    fun download(b: Audiobook) = downloads.download(b.id, b.title, b.author, b.coverUrl, b.libraryId, b.seriesName)

    fun cancel(itemId: String) = downloads.cancel(itemId)

    fun delete(itemId: String) = downloads.delete(itemId)
}
