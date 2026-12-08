package tv.citylink.app.data.api

import kotlinx.serialization.json.Json
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap
import tv.citylink.app.data.api.dto.AppVersionDto
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.data.api.dto.LibraryResponse
import tv.citylink.app.data.api.dto.LibraryUpsertRequest
import tv.citylink.app.data.api.dto.ProgressRequest
import tv.citylink.app.data.api.dto.SkipSaveRequest
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.StatusResponse
import tv.citylink.app.data.api.dto.StreamResponse

val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/** 1:1 с маршрутами internal/api/server.go:routes() (кроме PWA/статики/прокси). */
interface CityLinkApi {
    @GET("api/watch/continue") suspend fun continueWatching(): ItemsResponse
    @GET("api/watch/history") suspend fun history(@Query("limit") limit: Int): ItemsResponse
    @GET("api/updates") suspend fun updates(@Query("page") page: Int): ItemsResponse

    @GET("api/content/{id}") suspend fun content(@Path("id") id: Int): ContentDto
    @POST("api/content/resolve") suspend fun resolve(@Body item: ContentDto): ContentDto
    @POST("api/content/{id}/refresh") suspend fun refresh(@Path("id") id: Int): ContentDto

    @GET("api/search") suspend fun search(@Query("q") q: String, @Query("type") type: String?): ItemsResponse
    @GET("api/catalog") suspend fun catalog(@QueryMap params: Map<String, String>): ItemsResponse
    @GET("api/genres") suspend fun genres(): List<GenreDto>

    @GET("api/stream/{episodeId}") suspend fun stream(@Path("episodeId") episodeId: Int): StreamResponse
    @POST("api/watch/progress") suspend fun saveProgress(@Body body: ProgressRequest): StatusResponse
    @DELETE("api/watch/continue/{contentId}") suspend fun dismissContinue(@Path("contentId") contentId: Int): StatusResponse

    @GET("api/library") suspend fun library(
        @Query("status") status: String?,
        @Query("new_episodes") newEpisodes: Int?,
        @Query("page") page: Int,
    ): LibraryResponse
    @POST("api/library/{contentId}") suspend fun libraryUpsert(
        @Path("contentId") contentId: Int,
        @Body body: LibraryUpsertRequest,
    ): StatusResponse
    @DELETE("api/library/{contentId}") suspend fun libraryRemove(@Path("contentId") contentId: Int): StatusResponse

    @GET("api/seasons/{seasonId}/skip") suspend fun skip(@Path("seasonId") seasonId: Int): SkipSegmentDto
    @PUT("api/seasons/{seasonId}/skip") suspend fun saveSkip(
        @Path("seasonId") seasonId: Int,
        @Body body: SkipSaveRequest,
    ): SkipSegmentDto

    @POST("api/sync/updates") suspend fun syncUpdates(): StatusResponse
    @GET("api/app/version") suspend fun appVersion(): AppVersionDto
}
