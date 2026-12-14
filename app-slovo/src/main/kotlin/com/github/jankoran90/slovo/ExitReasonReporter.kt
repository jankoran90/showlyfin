package com.github.jankoran90.slovo

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AudiotekaRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pád / ukončení appky na dálku (user 2026-12-13 09:34 „Nela… se jí odpojuje nebo přestává hrát Slovo“):
 * při startu pošle na server (`POST /api/logs` → `upload_temp/android_logs`) nová ukončení procesu z Androidu
 * (pád, ANR, zabití kvůli paměti / baterii) a poslední uložený pád (`last_crash.txt`). Každé jen jednou.
 */
internal object ExitReasonReporter {
    private const val PREFS = "slovo_exit_report"
    private const val KEY_LAST_EXIT = "last_exit_ts"
    private const val KEY_LAST_CRASH = "last_crash_mtime"

    // Start a návrat do appky můžou běžet souběžně → jedno odeslání naráz, ať nepřijde dvakrát.
    private val lock = Mutex()

    suspend fun report(context: Context, repo: AudiotekaRepository) = lock.withLock { reportLocked(context, repo) }

    private suspend fun reportLocked(context: Context, repo: AudiotekaRepository) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sb = StringBuilder()
        var newestExit = prefs.getLong(KEY_LAST_EXIT, 0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val am = context.getSystemService(ActivityManager::class.java)
            val exits = runCatching { am?.getHistoricalProcessExitReasons(context.packageName, 0, 10) }
                .getOrNull().orEmpty()
                .filter { it.timestamp > newestExit }
            for (e in exits.sortedBy { it.timestamp }) {
                sb.append(fmt(e.timestamp)).append("  ").append(reason(e.reason))
                    .append(" importance=").append(e.importance)
                    .append(" pss=").append(e.pss / 1024).append("MB")
                    .append(" popis=").append(e.description.orEmpty()).append('\n')
                newestExit = maxOf(newestExit, e.timestamp)
            }
        }
        val crash = File(context.filesDir, "last_crash.txt")
        val crashMtime = if (crash.exists()) crash.lastModified() else 0L
        val newCrash = crashMtime > prefs.getLong(KEY_LAST_CRASH, 0L)
        if (newCrash) sb.append('\n').append(runCatching { crash.readText().take(20_000) }.getOrDefault("(nečitelné)"))
        if (sb.isEmpty()) return
        val head = "[slovo-ukonceni] v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
            "${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE}\n"
        if (repo.postLog(head + sb)) {
            prefs.edit().putLong(KEY_LAST_EXIT, newestExit).putLong(KEY_LAST_CRASH, crashMtime).apply()
        }
    }

    private fun fmt(ts: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ts))

    private fun reason(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "PAD"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "PAD_NATIVNI"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "MALO_PAMETI"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "PRILIS_ZDROJU"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "UZIVATEL_UKONCIL"
        ApplicationExitInfo.REASON_USER_STOPPED -> "UZIVATEL_ZASTAVIL"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNAL(system)"
        ApplicationExitInfo.REASON_EXIT_SELF -> "SAMA_SKONCILA"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "ZAVISLOST"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "ZMENA_OPRAVNENI"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "SELHANI_STARTU"
        ApplicationExitInfo.REASON_OTHER -> "JINE"
        else -> "KOD_$r"
    }
}
