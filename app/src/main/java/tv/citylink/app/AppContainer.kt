package tv.citylink.app

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.IOException
import okhttp3.OkHttpClient
import tv.citylink.app.data.api.dto.ContentDto
import java.util.concurrent.ConcurrentHashMap
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.LibraryRepository
import tv.citylink.app.data.SearchRepository
import tv.citylink.app.data.SettingsStore
import tv.citylink.app.data.SkipRepository
import tv.citylink.app.data.UpdateRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.tv.TvGuideRepository
import tv.citylink.app.tv.TvPlaylistRepository
import tv.citylink.app.tv.TvStreamStatusRepository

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
    /** null — у сборки нет самообновления. */
    val updates: UpdateRepository? = backend.updateBaseUrl?.let { UpdateRepository(api, okHttp, it) }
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

    init {
        if (BuildConfig.FLAVOR == "standalone") appScope.launch {
            try {
                settings.cameras.getOrCreateId()
            } catch (_: IOException) {
                // Раздел повторит инициализацию с обработкой ошибки при первом открытии.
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
