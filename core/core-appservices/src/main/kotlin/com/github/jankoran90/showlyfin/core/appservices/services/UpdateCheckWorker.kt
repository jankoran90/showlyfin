package com.github.jankoran90.showlyfin.core.appservices.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.github.jankoran90.showlyfin.core.ui.KioskMode
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.github.jankoran90.showlyfin.core.appservices.AppServices
import com.github.jankoran90.showlyfin.core.domain.InstallGuard
import timber.log.Timber
import java.util.concurrent.TimeUnit

private const val CHANNEL_ID = "showlyfin_updates"
private const val CHANNEL_NAME = "Aktualizace"
private const val NOTIFICATION_ID = 4711
private const val WORK_NAME = "showlyfin_update_check"

const val EXTRA_OPEN_UPDATE_DIALOG = "open_update_dialog"

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        // Kiosek (dětský telefon): aktualizaci instaluje Dětský launcher, systémový instalátor by tu neprošel.
        if (KioskMode.isActive(ctx)) {
            // Notifikace nabídnutá ještě před zamčením by vedla na zablokovaný instalátor.
            cancelNotification(ctx)
            return Result.success()
        }
        val checker = UpdateChecker()
        val manifest = checker.fetchManifest(ctx)
        UpdatePreferences.storeCheckAt(ctx)
        if (manifest == null) return Result.retry()
        if (!checker.isUpdateAvailable(manifest)) {
            UpdatePreferences.clearAvailable(ctx)
            cancelNotification(ctx)
            return Result.success()
        }
        UpdatePreferences.storeAvailable(ctx, manifest)

        // EVERGREEN (SHW-64) — auto-update vypnut → jen notifikuj (ruční instalace z Nastavení / dialogu).
        if (!UpdatePreferences.isAutoUpdateEnabled(ctx)) {
            notifyUpdate(manifest.versionName)
            return Result.success()
        }

        // Stáhni novou verzi sám (na pozadí). Když selže, notifikuj a zkus příště.
        val apk = checker.downloadApk(ctx, manifest) { }
        if (apk == null) {
            notifyUpdate(manifest.versionName)
            return Result.retry()
        }

        // Tichá instalace jen když se nic neutne: appka NENÍ v popředí a nic nehraje (i se zhaslou
        // obrazovkou — MediaSession na pozadí). Jinak nech na ruční instalaci a zkus příští cyklus.
        val canSilent = UpdatePreferences.isSilentInstallEnabled(ctx) &&
            !AppServices.config.isAppInForeground() &&
            !InstallGuard.playbackActive
        if (canSilent && ApkInstaller.install(ctx, apk)) {
            // Instalace běží asynchronně; výsledek (vč. fallbacku na dialog) řeší InstallResultReceiver.
            return Result.success()
        }
        notifyUpdate(manifest.versionName)
        return Result.success()
    }

    private fun notifyUpdate(tag: String) {
        val ctx = applicationContext
        val notificationManager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Název appky z manifestu (Slovo / Filmy) — dřív natvrdo „Showlyfin“ z doby před rozdělením.
        val appName = runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }
            .getOrDefault("Nová verze")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW)
                channel.description = "Notifikace o nových verzích appky"
                notificationManager.createNotificationChannel(channel)
            }
        }
        val intent = Intent(ctx, AppServices.config.launcherActivityClass).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        val pi = PendingIntent.getActivity(
            ctx, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(AppServices.config.notificationIconRes)
            .setContentTitle("$appName $tag k dispozici")
            .setContentText("Klepněte pro instalaci")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
            .onFailure { Timber.w(it, "notify update failed") }
    }

    companion object {
        /** Oznámení o aktualizaci zmizí, jakmile už nic nečeká (verze se mezitím nainstalovala). */
        fun cancelNotification(context: Context) {
            runCatching {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
            }
        }

        fun enqueue(context: Context) {
            // Start appky: uložená nabídka není novější než nainstalovaná verze → staré oznámení pryč.
            if (UpdatePreferences.read(context) == null) cancelNotification(context)
            // EVERGREEN — „jen na Wi-Fi" = UNMETERED, jinak libovolné připojení. UPDATE (ne KEEP), aby se
            // změna toggle „jen Wi-Fi" propsala do constraintu (MainActivity volá enqueue při startu;
            // setWifiOnly re-enqueue hned). 6 h = svižnější doručení než dřívějších 12 h.
            val networkType =
                if (UpdatePreferences.isWifiOnly(context)) NetworkType.UNMETERED else NetworkType.CONNECTED
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
