package com.github.jankoran90.showlyfin.ui.slovophone

import android.content.Context
import android.content.Intent
import android.net.Uri
import timber.log.Timber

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

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** true = video se otevřelo ve Filmech (Slovo ho nepustí). */
    fun tryOpen(context: Context, entry: SlovoDetailEntry.VideoPlayer): Boolean {
        if (!isEnabled(context)) return false
        val ytId = entry.externalUrl?.let(::youtubeIdFromProxyUrl)
        val key = entry.resumeKey?.takeIf { it.isNotBlank() } ?: ytId?.let { "yt:$it" }
        val jf = entry.itemId?.takeIf { it.isNotBlank() }
        // ČT / cizí adresa bez klíče → Filmy by nevěděly, co pustit; zůstává ve Slovu.
        if (jf == null && key?.startsWith("yt:") != true) return false
        val uri = Uri.Builder().scheme("showlyfin").authority("play").apply {
            jf?.let { appendQueryParameter("jf", it) }
            key?.let { appendQueryParameter("key", it) }
            appendQueryParameter("title", entry.title)
        }.build()
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(FILMY_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) return false
        return runCatching { context.startActivity(intent) }
            .onFailure { Timber.w(it, "[SPOJKA] Filmy se nepodařilo otevřít") }
            .isSuccess
            .also { if (it) Timber.i("[SPOJKA] video ve Filmech: %s", uri) }
    }
}
