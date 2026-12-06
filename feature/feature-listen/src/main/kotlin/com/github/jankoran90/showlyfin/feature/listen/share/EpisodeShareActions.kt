package com.github.jankoran90.showlyfin.feature.listen.share

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeAction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Tenká vrstva nad [EpisodeSharer] pro nabídky dílu (scope přežije zavření nabídky). */
@HiltViewModel
class EpisodeShareViewModel @Inject constructor(
    private val sharer: EpisodeSharer,
) : ViewModel() {
    fun shareFile(target: EpisodeShareTarget, onMessage: (String) -> Unit) {
        onMessage("Připravuji soubor ke sdílení…")
        viewModelScope.launch { sharer.shareFile(target)?.let(onMessage) }
    }

    fun shareLink(target: EpisodeShareTarget, onMessage: (String) -> Unit) {
        viewModelScope.launch { sharer.shareLink(target)?.let(onMessage) }
    }
}

/**
 * Dvě položky do [com.github.jankoran90.showlyfin.feature.listen.ui.ListenEpisodeActionSheet]:
 * „Sdílet soubor“ a „Sdílet odkaz“. Volá se uvnitř composable (vytvoří VM obrazovky).
 */
@Composable
fun rememberEpisodeShareActions(): (EpisodeShareTarget) -> List<ListenEpisodeAction> {
    val vm: EpisodeShareViewModel = hiltViewModel()
    val context = LocalContext.current
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    return { target ->
        listOfNotNull(
            if (target.audioUrl != null || target.offlineKey != null) {
                ListenEpisodeAction(Icons.Rounded.AudioFile, "Sdílet soubor") { vm.shareFile(target, toast) }
            } else null,
            if (target.audioUrl != null || target.youtubeVideoId != null) {
                ListenEpisodeAction(Icons.Rounded.Link, "Sdílet odkaz") { vm.shareLink(target, toast) }
            } else null,
        )
    }
}
