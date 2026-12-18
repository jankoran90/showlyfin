package com.github.jankoran90.showlyfin.feature.listen.books

import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.github.jankoran90.showlyfin.core.domain.AbsCreds
import com.github.jankoran90.showlyfin.core.domain.ProfileConfig
import com.github.jankoran90.showlyfin.data.abs.AbsAccountProgress
import javax.inject.Inject

/** FOLIANT F8 — vlastní ABS účet dětského profilu (Maty), pod kterým appka dospělého čte a pouští jeho knihy. */
class KidAbsAccount @Inject constructor(
    private val profiles: ProfileRepository,
    private val accounts: AbsAccountProgress,
) {
    suspend fun kidConfigs(): List<ProfileConfig> =
        profiles.getAll().filterNot { it.isAdmin }.map { ProfileConfig.fromJson(it.configJson) }

    /** null = Děti sdílí účet přihlášeného (jeho průběh už sedí, není co přepínat). */
    fun credsOf(kids: List<ProfileConfig>): AbsCreds? =
        kids.mapNotNull { it.credentials.abs }
            .firstOrNull { it.username.isNotBlank() && !accounts.isActiveAccount(it) }

    suspend fun creds(): AbsCreds? = credsOf(kidConfigs())
}
