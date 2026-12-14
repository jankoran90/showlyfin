package com.github.jankoran90.showlyfin.feature.listen.service

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * ČT díly jen s DRM (2026-12-14, „Decentní večer“): část pořadů pouští ČT jen šifrovaně (Widevine,
 * i zvuková stopa). Server je posílá přes `/api/ctv/manifest/…` stejně jako volné díly, jen manifest
 * nese `ContentProtection`. Klíč si přehrávač vyžádá přes náš server (`/api/ctv/license`), který ho
 * předá licenčnímu serveru ČT — jedna IP s obsahem a záznam v logu serveru.
 *
 * Widevine se přidá ke KAŽDÉ položce `/api/ctv/manifest/` — u volných dílů se DRM sezení neotevře
 * (manifest nemá `ContentProtection`), takže je to neškodné. Ostatní zdroje jdou beze změny.
 */
@OptIn(UnstableApi::class)
internal class CtvDrmMediaSourceFactory(context: Context) : MediaSource.Factory {

    private val delegate = DefaultMediaSourceFactory(context)

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory =
        apply { delegate.setDrmSessionManagerProvider(provider) }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory =
        apply { delegate.setLoadErrorHandlingPolicy(policy) }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource =
        delegate.createMediaSource(withCtvDrm(mediaItem))
}

/** Přidá Widevine (licence přes náš server) k ČT manifestu; jiné položky vrátí beze změny. */
internal fun withCtvDrm(item: MediaItem): MediaItem {
    val local = item.localConfiguration ?: return item
    if (local.drmConfiguration != null) return item
    val license = ctvLicenseUrl(local.uri) ?: return item
    return item.buildUpon()
        .setMimeType(MimeTypes.APPLICATION_MPD)
        .setDrmConfiguration(
            MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                .setLicenseUri(license)
                .setMultiSession(false)
                .build(),
        )
        .build()
}

/**
 * `https://host/api/ctv/manifest/<idec>.mpd?audio=1&key=…` → `https://host/api/ctv/license?key=…`.
 * Bez klíče (`key`) nebo u jiné adresy null.
 */
internal fun ctvLicenseUrl(uri: Uri): String? {
    val path = uri.path ?: return null
    val at = path.indexOf(CTV_MANIFEST_PATH)
    if (at < 0) return null
    val key = uri.getQueryParameter("key")?.takeIf { it.isNotBlank() } ?: return null
    return uri.buildUpon()
        .path(path.substring(0, at) + CTV_LICENSE_PATH)
        .clearQuery()
        .appendQueryParameter("key", key)
        .fragment(null)
        .build()
        .toString()
}

private const val CTV_MANIFEST_PATH = "/api/ctv/manifest/"
private const val CTV_LICENSE_PATH = "/api/ctv/license"
