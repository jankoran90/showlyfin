package com.github.jankoran90.showlyfin.ui.slovophone

import android.content.Context
import android.widget.Toast
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.feature.listen.player.AudiobookPlayerConnection
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * SPOJKA (user 2026-12-06 11:11–11:26: „audio verze spouští Slovo a video verze vždy Filmy … přepínat a sledovat
 * průběh vzájemně“): video dílu ve Slovu se otevře ve Filmech přes `showlyfin://play?jf=…&key=…&title=…`
 * (balíček Filmů). Pozice se nepředává — obě appky ji mají pod stejným klíčem (`rss:`/`yt:`) ve sdílené doméně
 * `playback-state`. Filmy chybí / neumí odkaz / volba vypnutá → video hraje Slovo jako dřív.
 */
internal object FilmyHandoff {
    private const val FILMY_PACKAGE = "com.github.jankoran90.filmy"
    private const val PREFS = "slovo_shell"
    private const val KEY_ENABLED = "video_in_filmy"
    private val KEY_RE = Regex("^(rss|yt):\\S+$")

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** Klíč průběhu videa (`rss:<guid>` / `yt:<id>`), který Filmy přijmou; null = Filmy by odkaz zahodily. */
    fun keyFor(entry: SlovoDetailEntry.VideoPlayer): String? {
        val ytId = entry.externalUrl?.let(::youtubeIdFromProxyUrl)
        val key = entry.resumeKey?.takeIf { KEY_RE.matches(it) } ?: ytId?.let { "yt:$it" }
        // JF video bez platného klíče (syrové id bez předpony) Filmy tiše zahodí → zůstává ve Slovu (revize P2).
        return key?.takeIf { KEY_RE.matches(it) }
    }

    /** Intent do Filmů, nebo null (vypnuto, ČT / cizí adresa, Filmy bez podpory odkazu). */
    fun intentFor(context: Context, entry: SlovoDetailEntry.VideoPlayer): Intent? {
        if (!isEnabled(context)) return null
        val key = keyFor(entry) ?: return null
        val jf = entry.itemId?.takeIf { it.isNotBlank() }
        if (jf == null && !key.startsWith("yt:")) return null
        val uri = Uri.Builder().scheme("showlyfin").authority("play").apply {
            jf?.let { appendQueryParameter("jf", it) }
            appendQueryParameter("key", key)
            appendQueryParameter("title", entry.title)
        }.build()
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(FILMY_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return intent.takeIf { it.resolveActivity(context.packageManager) != null }
    }
}

/**
 * Předání videa do Filmů: hraje-li ve Slovu tentýž díl, pozastaví ho, pozici zapíše a POČKÁ na odeslání na server —
 * Filmy čtou pozici hned po otevření (revize P1: jinak video začne ze staré pozice a přepíše novější zvuk).
 */
@HiltViewModel
internal class FilmyHandoffViewModel @Inject constructor(
    private val connection: AudiobookPlayerConnection,
    private val resumeStore: DirectResumeStore,
) : ViewModel() {

    /** true = předání převzaté (Slovo video nepustí). Rozhodnutí synchronně, otevření Filmů až po syncu. */
    fun tryHandoff(context: Context, entry: SlovoDetailEntry.VideoPlayer, onFallback: () -> Unit): Boolean {
        val intent = FilmyHandoff.intentFor(context, entry) ?: return false
        val key = FilmyHandoff.keyFor(entry) ?: return false
        val app = context.applicationContext
        viewModelScope.launch {
            val st = connection.state.value
            if (st.currentEpisodeId == key) {
                if (st.isPlaying) connection.pause()
                resumeStore.saveNow(key, st.positionMs, resumeStore.get(key)?.durMs ?: st.durationMs)
            }
            val synced = resumeStore.syncAwait(4_000L)
            Timber.i("[SPOJKA] video ve Filmech: %s (sync=%s)", intent.data, synced)
            // Revize 14. 12.: bez odeslané pozice by Filmy začaly ze staré a uložením přepsaly novější
            // poslech → video pustí Slovo samo (pozici má lokálně). Stejně při selhání otevření Filmů.
            if (!synced) {
                Toast.makeText(app, "Server teď neodpovídá, video pouštím tady ve Slově", Toast.LENGTH_SHORT).show()
                onFallback()
                return@launch
            }
            runCatching { app.startActivity(intent) }
                .onFailure {
                    Timber.w(it, "[SPOJKA] Filmy se nepodařilo otevřít")
                    onFallback()
                }
        }
        return true
    }
}
