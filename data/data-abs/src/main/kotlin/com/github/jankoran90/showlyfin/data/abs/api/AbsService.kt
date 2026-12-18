package com.github.jankoran90.showlyfin.data.abs.api

import com.github.jankoran90.showlyfin.data.abs.model.AbsLibrariesResponse
import com.github.jankoran90.showlyfin.data.abs.model.AbsLibraryItem
import com.github.jankoran90.showlyfin.data.abs.model.AbsLibraryItemsResponse
import com.github.jankoran90.showlyfin.data.abs.model.AbsPodcastFeedRequest
import com.github.jankoran90.showlyfin.data.abs.model.AbsPodcastFeedResponse
import com.github.jankoran90.showlyfin.data.abs.model.AbsLoginRequest
import com.github.jankoran90.showlyfin.data.abs.model.AbsLoginResponse
import com.github.jankoran90.showlyfin.data.abs.model.AbsMediaUpdate
import com.github.jankoran90.showlyfin.data.abs.model.AbsMeResponse
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlayRequest
import com.github.jankoran90.showlyfin.data.abs.model.AbsPlaySession
import com.github.jankoran90.showlyfin.data.abs.model.AbsProgressUpdate
import com.github.jankoran90.showlyfin.data.abs.model.AbsSyncRequest
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.Part
import retrofit2.http.POST
import retrofit2.http.Url

/**
 * Audiobookshelf REST API. Plné URL se předávají přes `@Url` (host = uložená ABS instance),
 * autorizace přes `@Header("Authorization") Bearer <token>`. 401 → AbsAuthInterceptor relogin.
 */
interface AbsService {

    @POST
    @Headers("x-return-tokens: true")
    suspend fun login(@Url url: String, @Body request: AbsLoginRequest): AbsLoginResponse

    @GET
    suspend fun getLibraries(@Url url: String, @Header("Authorization") bearer: String): AbsLibrariesResponse

    @GET
    suspend fun getLibraryItems(@Url url: String, @Header("Authorization") bearer: String): AbsLibraryItemsResponse

    @GET
    suspend fun getItem(@Url url: String, @Header("Authorization") bearer: String): AbsLibraryItem

    @GET
    suspend fun getMe(@Url url: String, @Header("Authorization") bearer: String): AbsMeResponse

    /**
     * F8 — čtení CIZÍHO účtu (Matyho). Hlavička [NO_RELOGIN] vypne auto-relogin v AbsAuthInterceptoru:
     * ten by po 401 přihlásil DOSPĚLÉHO a vrátil jeho průběh místo Matyho.
     */
    @GET
    @Headers("$NO_RELOGIN: 1")
    suspend fun getMeAs(@Url url: String, @Header("Authorization") bearer: String): AbsMeResponse

    @POST
    @Headers("x-return-tokens: true", "$NO_RELOGIN: 1")
    suspend fun loginAs(@Url url: String, @Body request: AbsLoginRequest): AbsLoginResponse

    @POST
    suspend fun play(@Url url: String, @Header("Authorization") bearer: String, @Body request: AbsPlayRequest): AbsPlaySession

    /** [noRelogin] ≠ null = session cizího účtu (F8), interceptor po 401 nepřihlašuje dospělého. */
    @POST
    suspend fun syncProgress(
        @Url url: String,
        @Header("Authorization") bearer: String,
        @Header(NO_RELOGIN) noRelogin: String?,
        @Body request: AbsSyncRequest,
    ): Response<ResponseBody>

    @POST
    suspend fun closeSession(
        @Url url: String,
        @Header("Authorization") bearer: String,
        @Header(NO_RELOGIN) noRelogin: String?,
        @Body request: AbsSyncRequest,
    ): Response<ResponseBody>

    /** F8 — play session pod Matyho účtem (bez reloginu dospělého). */
    @POST
    @Headers("$NO_RELOGIN: 1")
    suspend fun playAs(@Url url: String, @Header("Authorization") bearer: String, @Body request: AbsPlayRequest): AbsPlaySession

    /** Označení epizody/položky přehráno/nepřehráno: PATCH /api/me/progress/{itemId}[/{episodeId}]. */
    @PATCH
    suspend fun patchProgress(@Url url: String, @Header("Authorization") bearer: String, @Body body: AbsProgressUpdate): Response<ResponseBody>

    /** User (2026-08-15 16:49) — „Reset poslechu": úplně smaže progress na ABS serveru: DELETE /api/me/progress/{itemId}. */
    @DELETE
    suspend fun deleteProgress(@Url url: String, @Header("Authorization") bearer: String): Response<ResponseBody>

    /** Úprava media položky (ABS server auto-download): PATCH /api/items/{itemId}/media. */
    @PATCH
    suspend fun patchMedia(@Url url: String, @Header("Authorization") bearer: String, @Body body: AbsMediaUpdate): Response<ResponseBody>

    /** DROPSHIP F2c — úprava metadata audioknihy (title/author/...): PATCH /api/items/{itemId}/media. */
    @PATCH
    suspend fun patchMediaMetadata(@Url url: String, @Header("Authorization") bearer: String, @Body body: com.github.jankoran90.showlyfin.data.abs.model.AbsMediaMetadataUpdate): Response<ResponseBody>

    /** DROPSHIP F2c — upload cover obrázku: POST /api/items/{itemId}/cover (multipart "cover"). */
    @Multipart
    @POST
    suspend fun uploadCover(@Url url: String, @Header("Authorization") bearer: String, @Part cover: MultipartBody.Part): Response<ResponseBody>

    /** Naparsovat RSS feed a vrátit všechny epizody: POST /api/podcasts/feed {rssFeed}. */
    @POST
    suspend fun getPodcastFeed(@Url url: String, @Header("Authorization") bearer: String, @Body body: AbsPodcastFeedRequest): AbsPodcastFeedResponse

    /** Zařadit epizody ke stažení na ABS server: POST /api/podcasts/{itemId}/download-episodes (tělo = HOLÉ pole). */
    @POST
    suspend fun downloadEpisodesToServer(@Url url: String, @Header("Authorization") bearer: String, @Body episodes: List<com.google.gson.JsonObject>): Response<ResponseBody>

    companion object {
        /** Požadavek s cizím tokenem — interceptor ho při 401 nepřihlašuje jako dospělého. */
        const val NO_RELOGIN = "X-Slovo-No-Relogin"
    }
}
