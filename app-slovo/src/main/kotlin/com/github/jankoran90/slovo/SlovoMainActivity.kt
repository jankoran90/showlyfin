package com.github.jankoran90.slovo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.github.jankoran90.showlyfin.core.appservices.debug.DebugCaptureGestureHost
import com.github.jankoran90.showlyfin.core.appservices.debug.DebugCaptureManager
import com.github.jankoran90.showlyfin.core.appservices.services.ApkInstaller
import com.github.jankoran90.showlyfin.core.appservices.services.EXTRA_OPEN_UPDATE_DIALOG
import com.github.jankoran90.showlyfin.data.abs.download.AudiobookDownloadManager
import com.github.jankoran90.showlyfin.core.appservices.services.UpdateCheckWorker
import com.github.jankoran90.showlyfin.core.appservices.services.UpdateChecker
import com.github.jankoran90.showlyfin.core.appservices.services.UpdatePreferences
import com.github.jankoran90.showlyfin.core.appservices.ui.UpdateOverlayController
import com.github.jankoran90.showlyfin.core.appservices.ui.UpdateOverlayHost
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.ui.DebugCaptureLauncher
import com.github.jankoran90.showlyfin.core.ui.FormFactor
import com.github.jankoran90.showlyfin.core.ui.LocalDebugCaptureLauncher
import com.github.jankoran90.showlyfin.core.ui.LocalFormFactor
import com.github.jankoran90.showlyfin.core.ui.LocalUpdateLauncher
import com.github.jankoran90.showlyfin.core.ui.UpdateCheckResult
import com.github.jankoran90.showlyfin.core.ui.UpdateLauncher
import com.github.jankoran90.showlyfin.feature.listen.player.DirectResumeStore
import com.github.jankoran90.showlyfin.feature.listen.player.FavoriteSourcesStore
import com.github.jankoran90.showlyfin.ui.slovophone.SlovoPhoneShell
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * EXCISE (SHW-103) — hostitelská aktivita appky „Slovo". Klon [com.github.jankoran90.filmy.FilmyMainActivity]
 * BEZ leanback/TV větve (Slovo = jen telefon → napřímo [SlovoPhoneShell]) a bez film per-profil vrstvy
 * (single-user). Ponechává OTA (UpdateChecker/overlay) + debug capture + backend uploader login pro poslech.
 */
@AndroidEntryPoint
class SlovoMainActivity : ComponentActivity() {

    @Inject lateinit var profileRepository: ProfileRepository
    @Inject lateinit var slovoProfileManager: SlovoProfileManager

    // EXCISE (SHW-103) Fáze B — cross-device poslech: push/pull pozic + oblíbených na lifecycle.
    @Inject lateinit var directResumeStore: DirectResumeStore
    @Inject lateinit var externalPlay: com.github.jankoran90.showlyfin.feature.listen.external.ExternalPlayHandler
    @Inject lateinit var favoriteSourcesStore: FavoriteSourcesStore
    @Inject lateinit var savedPeopleStore: com.github.jankoran90.showlyfin.feature.listen.search.SavedPeopleStore
    // Dětský telefon (2026-11-19): offline poslech stažených knih → ABS po návratu sítě.
    @Inject lateinit var audiobookDownloads: AudiobookDownloadManager
    // Rodičovská správa R3 (2026-11-19): samostahování obsahu Dětí přes Wi-Fi + mazání odebraného.
    @Inject lateinit var kidsOfflineSync: com.github.jankoran90.showlyfin.feature.listen.kids.KidsOfflineSync
    // Pád / ukončení procesu na server (2026-12-13, Nela „přestává hrát“).
    @Inject lateinit var audiotekaRepository: com.github.jankoran90.showlyfin.data.uploader.audioteka.AudiotekaRepository
    private var skipFirstResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Zadání ř. 54 (test 1.0.112): výchozí enableEdgeToEdge() bere ikony lišt podle SYSTÉMOVÉHO režimu →
        // v denním režimu telefonu tmavé ikony na černé. Slovo je vždy AMOLED černé → světlé ikony napevno
        // (přehrávač si je dál přepíná podle obalu přes PlayerStatusBarIcons a po zavření vrací tenhle stav).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        UpdateCheckWorker.enqueue(applicationContext)
        runStartupUpdateCheck()
        maybeShowUpdateDialogFromIntent(intent)
        // Obnova po zabití procesu nese původní intent znovu → odkaz z Filmů přehraj jen při skutečném spuštění.
        if (savedInstanceState == null) maybePlayFromIntent(intent)
        // Příchod appky do popředí = pull čerstvých pozic/oblíbených z jiného zařízení; odchod = push lokálních.
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                directResumeStore.syncNow()
                favoriteSourcesStore.syncNow()
                savedPeopleStore.syncNow()   // P209 revize: změny z jiných telefonů i opakování po selhání
                lifecycleScope.launch { runCatching { audiobookDownloads.pushOfflineProgress() } }
                // Změna z webu rodic.jankoran.cz / jiného zařízení → config aktivního profilu znovu ze
                // serveru (dřív jen Filmy; Slovo ho bez přepnutí profilu nedotáhlo). První resume = start,
                // tam config stahuje restoreActive. Pak samostahování Dětí nad čerstvým configem.
                if (skipFirstResume) {
                    skipFirstResume = false
                } else {
                    // Hlášení ukončení: neodeslané (síť / server) zkusí znovu při každém návratu do appky.
                    lifecycleScope.launch { runCatching { ExitReasonReporter.report(applicationContext, audiotekaRepository) } }
                    lifecycleScope.launch {
                        val t0 = System.currentTimeMillis()
                        runCatching { profileRepository.refreshActiveConfig() }
                        kidsOfflineSync.trigger("návrat do appky", freshSince = t0)
                    }
                }
            }
            override fun onPause(owner: LifecycleOwner) {
                directResumeStore.syncNow()
            }
        })
        lifecycleScope.launch {
            // Single-user: naseeduj 1 pevný profil (idempotentně).
            slovoProfileManager.ensureSeeded()
            // Domů do 3 s (2026-12-20): skořápka čeká na profil — zveřejni poslední hned z DB, přihlášení a applier
            // dobíhají níž. Až po seedu (revize 2.0.11): opravy klíčů a whitelistu Dětí musí být v DB před zveřejněním.
            runCatching { profileRepository.publishLastActiveFast() }
            // Backend uploader login z build env PŘED aktivací profilu — nastaví `uploader_base_url`,
            // aby zdroje poslechu (podcasty/ČT/YouTube) naskočily. Idempotentní (isAvailable() guard).
            profileRepository.ensureUploaderLogin()
            // Hlášení ukončení až po přihlášení k serveru (revize: dřív mohlo běžet bez adresy serveru).
            launch { runCatching { ExitReasonReporter.report(applicationContext, audiotekaRepository) } }
            val restoreStartedAt = System.currentTimeMillis()
            profileRepository.restoreActive(preferTv = false)
            // Whitelist Dětí opravit i na serveru (2026-11-19) — AŽ po restoreActive a bez blokování: síť by
            // zdržela obnovu profilu a kiosek by po 4 s ukázal dospělé rozhraní (revize). Aktivní Děti
            // updateConfigIfChanged po opravě sám znovu promítne.
            launch { runCatching { slovoProfileManager.repairKidsLibrariesOnServer() } }
            // Samostahování Dětí: hned po startu (config už stáhl restoreActive) + periodicky na Wi-Fi.
            kidsOfflineSync.trigger("start appky", freshSince = restoreStartedAt, force = true)
            com.github.jankoran90.showlyfin.feature.listen.kids.KidsOfflineSyncWorker.schedule(applicationContext)
        }

        val launcher = object : UpdateLauncher {
            override fun checkNow(onResult: (UpdateCheckResult) -> Unit) {
                lifecycleScope.launch {
                    val checker = UpdateChecker()
                    val manifest = checker.fetchManifest(applicationContext)
                    UpdatePreferences.storeCheckAt(applicationContext)
                    if (manifest == null) {
                        onResult(UpdateCheckResult.Failed)
                        return@launch
                    }
                    if (!checker.isUpdateAvailable(manifest)) {
                        UpdatePreferences.clearAvailable(applicationContext)
                        onResult(UpdateCheckResult.UpToDate)
                        return@launch
                    }
                    UpdatePreferences.storeAvailable(applicationContext, manifest)
                    UpdateOverlayController.show(applicationContext)
                    onResult(UpdateCheckResult.Available(manifest.versionName))
                }
            }

            override fun lastCheckAt(): Long = UpdatePreferences.lastCheckAt(applicationContext)

            override fun availableVersion(): String? =
                UpdatePreferences.read(applicationContext)?.versionName

            override fun installNow() {
                val pending = UpdatePreferences.read(applicationContext) ?: return
                lifecycleScope.launch {
                    val checker = UpdateChecker()
                    val apk = checker.downloadApk(applicationContext, pending.toManifest()) {}
                    if (apk != null && !ApkInstaller.install(applicationContext, apk)) {
                        runCatching { startActivity(checker.buildInstallIntent(applicationContext, apk)) }
                    }
                }
            }

            override fun isAutoUpdateEnabled(): Boolean =
                UpdatePreferences.isAutoUpdateEnabled(applicationContext)
            override fun setAutoUpdateEnabled(value: Boolean) =
                UpdatePreferences.setAutoUpdateEnabled(applicationContext, value)
            override fun isSilentInstall(): Boolean =
                UpdatePreferences.isSilentInstallEnabled(applicationContext)
            override fun setSilentInstall(value: Boolean) =
                UpdatePreferences.setSilentInstallEnabled(applicationContext, value)
            override fun isWifiOnly(): Boolean = UpdatePreferences.isWifiOnly(applicationContext)
            override fun setWifiOnly(value: Boolean) {
                UpdatePreferences.setWifiOnly(applicationContext, value)
                UpdateCheckWorker.enqueue(applicationContext)
            }
        }

        val debugLauncher = object : DebugCaptureLauncher {
            override fun captureNow(onResult: (Boolean) -> Unit) {
                lifecycleScope.launch {
                    val ok = DebugCaptureManager.captureAndUpload(this@SlovoMainActivity)
                    onResult(ok)
                }
            }
        }

        setContent {
            CompositionLocalProvider(
                LocalUpdateLauncher provides launcher,
                LocalDebugCaptureLauncher provides debugLauncher,
                LocalFormFactor provides FormFactor.PHONE,
            ) {
                DebugCaptureGestureHost {
                    Box {
                        SlovoPhoneShell()
                        UpdateOverlayHost()
                        // Volba „Sdílet díl“ (Odkaz / Soubor) — nabídka dílu se mezitím zavře, proto host v shellu.
                        com.github.jankoran90.showlyfin.feature.listen.share.EpisodeShareDialogHost()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        maybeShowUpdateDialogFromIntent(intent)
        maybePlayFromIntent(intent)
    }

    /** SPOJKA: `slovo://play?key=…` z Filmů („Poslouchat ve Slovu“) → zvuk dílu od místa, kde skončilo video. */
    private fun maybePlayFromIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (!externalPlay.isOurs(uri)) return
        // Návrat z Nedávných nese původní intent znovu → díl z odkazu se nesmí pustit podruhé (revize P3).
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        intent.data = null   // stejný intent se při návratu do aktivity nepřehraje znovu
        lifecycleScope.launch {
            if (!externalPlay.handle(uri)) {
                android.widget.Toast.makeText(this@SlovoMainActivity, "Díl z Filmů se nepodařilo pustit.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun maybeShowUpdateDialogFromIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
            UpdateOverlayController.show(applicationContext)
        }
    }

    private fun runStartupUpdateCheck() {
        lifecycleScope.launch {
            val checker = UpdateChecker()
            val manifest = checker.fetchManifest(applicationContext) ?: return@launch
            UpdatePreferences.storeCheckAt(applicationContext)
            if (!checker.isUpdateAvailable(manifest)) {
                UpdatePreferences.clearAvailable(applicationContext)
                return@launch
            }
            UpdatePreferences.storeAvailable(applicationContext, manifest)
            UpdateOverlayController.show(applicationContext)
        }
    }
}
