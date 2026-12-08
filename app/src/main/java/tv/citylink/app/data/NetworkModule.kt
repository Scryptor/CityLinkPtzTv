package tv.citylink.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import tv.citylink.app.data.api.ApiJson
import tv.citylink.app.data.api.CityLinkApi
import java.io.File
import java.util.concurrent.TimeUnit

object NetworkModule {
    /**
     * Один клиент на API, картинки и видео. readTimeout 60 с: первое открытие
     * тайтла блокирует сервер на on-demand sync с karelia.pro.
     */
    fun okHttp(cacheDir: File): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun api(baseUrl: String, client: OkHttpClient): CityLinkApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(CityLinkApi::class.java)
}
