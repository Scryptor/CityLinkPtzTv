package tv.citylink.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import okhttp3.OkHttpClient
import tv.citylink.app.data.NetworkModule
import tv.citylink.app.data.api.CityLinkApi

/** Флейвор server: всё через сервер CityLinkTV (`BuildConfig.SERVER_URL`). */
@Suppress("UNUSED_PARAMETER")
fun createBackend(context: Context, scope: CoroutineScope): Backend = ServerBackend(context)

private class ServerBackend(context: Context) : Backend {
    private val serverUrl: String = BuildConfig.SERVER_URL

    override val okHttp: OkHttpClient = NetworkModule.okHttp(context.cacheDir)
    override val api: CityLinkApi = NetworkModule.api(serverUrl, okHttp)
    override val updateBaseUrl: String = serverUrl
    override val description: String = serverUrl
    override val imageCacheBytes: Long = 256L * 1024 * 1024

    /** Синхронизирует сервер — клиенту о ней не сообщают. */
    override val dataChanged: Flow<Unit> = emptyFlow()

    override fun thumbUrl(site: String, hash: String): String? =
        if (hash.isEmpty()) null else "${serverUrl}proxy/image/$site/thumb/$hash"

    override fun imageUrl(site: String, hash: String): String? =
        if (hash.isEmpty()) null else "${serverUrl}proxy/image/$site/$hash"

    override fun absolute(path: String): String = serverUrl.trimEnd('/') + "/" + path.trimStart('/')
}
