package tv.citylink.app.camera

import kotlinx.serialization.Serializable
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import tv.citylink.app.data.api.ApiJson
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Один экземпляр на гостевую сессию текущего подключения. */
internal interface CameraSource {
    suspend fun list(): List<Camera>
    suspend fun playlist(id: String): String?
}

@Serializable private data class YardCamera(val id: Long, val name: String = "", val img: String? = null)
@Serializable private data class CameraPlaylist(val url: String? = null)

private interface YardApi {
    @POST("session/init") suspend fun init()
    @GET("cameras/yard/nearby")
    suspend fun page(@Query("page") index: Int, @Query("page_size") size: Int): Response<List<YardCamera>>
    @GET("camera/{id}/playlist") suspend fun playlist(@Path("id") id: String): Response<CameraPlaylist>
}

private fun <T> Response<T>.checkedBody(): T? {
    if (!isSuccessful) throw HttpException(this)
    return body()
}

internal class CitylinkCameraSource(
    client: OkHttpClient,
    baseUrl: HttpUrl = "https://moidom.citylink.pro/web/api/v2/".toHttpUrl(),
) : CameraSource {
    // Куки нужны только API «Мой Дом». Обложки и плеер используют клиент без этой сессии.
    private val api = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(
            // После смены сети session/init не должен уйти через ещё живой сокет старой сети.
            client.newBuilder().connectionPool(ConnectionPool()).cache(null).cookieJar(SessionCookies())
                .callTimeout(10, TimeUnit.SECONDS).followRedirects(false).build(),
        )
        .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
        .build().create(YardApi::class.java)

    override suspend fun list(): List<Camera> {
        api.init()
        val cameras = linkedMapOf<String, Camera>()
        var page = 1
        do {
            val rows = api.page(page++, PAGE_SIZE).checkedBody() ?: throw IOException("Нет списка камер")
            val previousSize = cameras.size
            for (row in rows) {
                val id = row.id.toString()
                cameras.putIfAbsent(id, Camera(id, row.name.trim().ifEmpty { "Камера" }, providerUrl(row.img)))
            }
        } while (rows.size == PAGE_SIZE && cameras.size > previousSize)
        return cameras.values.toList()
    }

    override suspend fun playlist(id: String): String? = providerUrl(api.playlist(id).checkedBody()?.url)

    private fun providerUrl(value: String?): String? = value?.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
            (it.host.endsWith(".citylink.pro") || it.host.endsWith(".karelia.pro"))
    }?.toString()

    private companion object {
        const val PAGE_SIZE = 10
    }
}

private class SessionCookies : CookieJar {
    private val jar = mutableListOf<Cookie>()

    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            jar.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
            if (c.expiresAt > System.currentTimeMillis()) jar.add(c)
        }
    }

    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> =
        jar.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
}
