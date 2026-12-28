package tv.citylink.app

import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import tv.citylink.app.data.AiReviews
import tv.citylink.app.data.FilmOrders
import tv.citylink.app.data.ReviewRepository
import tv.citylink.app.data.ListApiControl
import tv.citylink.app.data.ListDocuments
import tv.citylink.app.data.WatchLists
import tv.citylink.app.data.api.CityLinkApi

/**
 * Откуда приложение берёт данные. Реализация выбирается флейвором сборки —
 * `createBackend()` в `src/server` (сервер CityLinkTV) или `src/standalone`
 * (локальная SQLite + karelia.pro напрямую). UI работает только через этот интерфейс.
 */
interface Backend {
    /** Один клиент на API, картинки и видео. */
    val okHttp: OkHttpClient
    val api: CityLinkApi
    val reviews: ReviewRepository? get() = null
    val listApi: ListApiControl? get() = null
    val listDocuments: ListDocuments? get() = null
    val watchLists: WatchLists? get() = null
    val filmOrders: FilmOrders? get() = null
    val aiReviews: AiReviews? get() = null

    /**
     * База самообновления (относительный `url` из version-JSON резолвится от неё).
     * null — серверный механизм выключен. Для CityLinkTV Local используется GitHub Releases.
     */
    val updateBaseUrl: String?

    /** Подпись в «Настройки → Версия». */
    val description: String

    /** Лимит дискового кеша постеров. */
    val imageCacheBytes: Long

    /** Фоновая синхронизация принесла новые данные — экранам стоит перечитать. */
    val dataChanged: Flow<Unit>

    /** Уменьшенный постер — карточки. */
    fun thumbUrl(site: String, hash: String): String?

    /** Полный постер — Detail/задник. */
    fun imageUrl(site: String, hash: String): String?

    /** Абсолютный URL для относительного пути из ответа API (`/proxy/hls/...`). */
    fun absolute(path: String): String

    /** Один раз из `Application.onCreate` (главный поток). */
    fun start() {}
}
