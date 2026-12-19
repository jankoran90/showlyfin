package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.ui.rememberKioskActive
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Aktivní profil pro rozhodnutí o systémovém sdílení (tester 2.0.5: dítě mimo kiosk mělo Sdílet). */
@HiltViewModel
class ShareGateViewModel @Inject constructor(profileRepository: ProfileRepository) : ViewModel() {
    val activeProfile = profileRepository.activeProfile
}

/**
 * Smí se ukázat systémové „Sdílet“? Ne v kiosku (otevře jinou appku) a ne u dětského profilu
 * (stejně jako Upravit/Smazat/Sdílet v nabídce knihy; neznámý profil = opatrně jako dítě).
 */
@Composable
fun rememberShareAllowed(vm: ShareGateViewModel = hiltViewModel()): Boolean {
    val kiosk = rememberKioskActive()
    val profile by vm.activeProfile.collectAsStateWithLifecycle()
    return !kiosk && profile?.isAdmin == true
}
