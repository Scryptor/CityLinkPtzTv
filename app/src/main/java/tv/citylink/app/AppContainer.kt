package tv.citylink.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import tv.citylink.app.camera.CameraRepository
import tv.citylink.app.camera.CitylinkCameraSource
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.LibraryRepository
import tv.citylink.app.data.SearchRepository
import tv.citylink.app.data.SettingsStore
import tv.citylink.app.data.SkipRepository
import tv.citylink.app.data.UpdateRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.tv.TvGuideRepository
import tv.citylink.app.tv.TvPlaylistRepository
import tv.citylink.app.tv.TvStreamStatusRepository
import tv.citylink.app.update.GitHubUpdates
import tv.citylink.app.update.isOwnUpdate
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

private val Context.settingsDataStore by preferencesDataStore("settings")

/** Ручной DI: все синглтоны приложения. Источник данных — [Backend] флейвора. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val backend: Backend = createBackend(context.applicationContext, appScope)

    val okHttp: OkHttpClient = backend.okHttp
    val api: CityLinkApi = backend.api

    val watch = WatchRepository(api)
    val content = ContentRepository(api, backend.dataChanged)
    val search = SearchRepository(api)
    val catalog = CatalogRepository(api)
    val library = LibraryRepository(api)
    val skip = SkipRepository(api)
    /** Обновления серверного клиента и официального приложения Local независимы. */
    val updates: UpdateRepository? = backend.updateBaseUrl?.let { UpdateRepository(api, okHttp, it) }
    internal val githubUpdates = if (!BuildConfig.DEBUG && BuildConfig.FLAVOR == "standalone" &&
        BuildConfig.APPLICATION_ID == "tv.citylink.app.local"
    ) {
        GitHubUpdates(okHttp, context.cacheDir.resolve("github-updates"), BuildConfig.VERSION_NAME,
            context.applicationContext::isOwnUpdate)
    } else null
    val settings = SettingsStore(context.applicationContext.settingsDataStore, appScope)
    internal val tv = if (BuildConfig.FLAVOR == "standalone") {
        TvPlaylistRepository(okHttp, context.filesDir.resolve("tv.m3u"))
    } else {
        null
    }
    internal val tvStreamStatus = tv?.let { TvStreamStatusRepository(okHttp) }
    internal val tvGuide = tv?.let {
        TvGuideRepository(okHttp, context.filesDir)
    }

    internal val cameras = tv?.let { CameraRepository { CitylinkCameraSource(okHttp) } }

    private val connected = MutableStateFlow(true)
    internal val networkAvailable = connected.asStateFlow()

    init {
        cameras?.let { repo ->
            appScope.launch {
                try {
                    repo.installationChanged(settings.cameras.getOrCreateId())
                    settings.cameras.options.mapNotNull { it.installationId }
                        .distinctUntilChanged().collect(repo::installationChanged)
                } catch (_: IOException) {
                    // При открытии раздела повторяем инициализацию.
                }
            }
            // Срок жизни наблюдателя и репозитория совпадает со сроком жизни приложения.
            context.applicationContext.getSystemService(ConnectivityManager::class.java)?.let { manager ->
                val initial = manager.activeNetwork
                connected.value = initial != null
                if (initial == null) repo.networkChanged(false)
                manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                    private var active = initial

                    override fun onAvailable(network: Network) {
                        if (network == active) return
                        active = network
                        connected.value = true
                        repo.networkChanged(true)
                    }

                    override fun onLost(network: Network) {
                        if (network != active) return
                        active = null
                        connected.value = false
                        repo.networkChanged(false)
                    }
                })
            }
        }
    }

    /** Карточки из каталога/поиска, ожидающие resolve на Detail (ключ — site:sourceId). */
    val pendingResolve = ConcurrentHashMap<String, ContentDto>()

    /** Уменьшенный постер — карточки. */
    fun thumbUrl(site: String, hash: String): String? = backend.thumbUrl(site, hash)

    /** Полный постер — Detail/задник. */
    fun imageUrl(site: String, hash: String): String? = backend.imageUrl(site, hash)

    /** Абсолютный URL для относительного пути из ответа API (`/proxy/hls/...`). */
    fun absolute(path: String): String = backend.absolute(path)
}
