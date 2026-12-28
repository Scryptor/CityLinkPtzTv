package tv.citylink.app

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import tv.citylink.app.ai.createAiReviews
import tv.citylink.app.data.NetworkModule
import tv.citylink.app.data.ReviewRepository
import tv.citylink.app.films.FilmOrderRepository
import tv.citylink.app.films.LocalFilmOrders
import tv.citylink.app.lists.LocalListDocuments
import tv.citylink.app.lists.LocalWatchLists
import tv.citylink.app.lists.api.ListApi
import tv.citylink.app.lists.api.ListLanController
import tv.citylink.app.local.Clock
import tv.citylink.app.local.KareliaClient
import tv.citylink.app.local.KareliaReviewSource
import tv.citylink.app.local.LocalApi
import tv.citylink.app.local.LocalDb
import tv.citylink.app.local.SyncEngine
import tv.citylink.app.local.SyncScheduler
import java.util.concurrent.TimeUnit

/** Флейвор standalone: локальная SQLite + karelia.pro напрямую, сервер не используется вовсе. */
fun createBackend(context: Context, scope: CoroutineScope): Backend = StandaloneBackend(context, scope)

private class StandaloneBackend(context: Context, private val scope: CoroutineScope) : Backend {
    private val clock = Clock()

    override val okHttp: OkHttpClient = NetworkModule.okHttp(context.cacheDir).newBuilder()
        .addInterceptor(ThumbFallback())
        .build()

    private val db = LocalDb(
        BundledSQLiteDriver(),
        context.getDatabasePath(DB_NAME).also { it.parentFile?.mkdirs() }.path,
    )

    // У фоновой синхронизации, открытия карточек и отзывов отдельные очереди запросов.
    private val background = KareliaClient(okHttp)
    private val interactive = KareliaClient(okHttp)

    override val aiReviews by lazy { createAiReviews(context, okHttp) }
    override val filmOrders by lazy {
        FilmOrderRepository(
            KareliaClient(okHttp.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()),
            LocalFilmOrders(context.getSharedPreferences("film_orders", Context.MODE_PRIVATE)),
            db, aiReviews::proposeFilms,
        )
    }
    override val reviews = ReviewRepository(KareliaReviewSource(
        KareliaClient(okHttp.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()),
    ))
    private val sync = SyncEngine(db, background, interactive, clock, scope)

    /** Автономная сборка проверяет GitHub Releases напрямую. */
    override val updateBaseUrl: String? = null
    override val api = LocalApi(db, sync, interactive, clock)
    override val listDocuments by lazy { LocalListDocuments(context) }
    override val watchLists by lazy { LocalWatchLists(db, api, interactive) }
    override val listApi = ListLanController(context, scope) { changed ->
        ListApi(db, watchLists, interactive, changed)
    }
    override val description: String = "автономно · karelia.pro"
    override val imageCacheBytes: Long = 2L * 1024 * 1024 * 1024
    override val dataChanged: Flow<Unit> = sync.changed

    override fun thumbUrl(site: String, hash: String): String? =
        if (hash.isEmpty()) null else "http://$site.karelia.pro/uploads/images/thumbs/$hash"

    override fun imageUrl(site: String, hash: String): String? =
        if (hash.isEmpty()) null else "http://$site.karelia.pro/uploads/images/$hash"

    /** Прокси нет — пути из LocalApi уже абсолютные. */
    override fun absolute(path: String): String = path

    override fun start() {
        ProcessLifecycleOwner.get().lifecycle.apply {
            addObserver(SyncScheduler(sync, scope, clock))
            addObserver(listApi)
        }
    }

    private companion object { const val DB_NAME = "citylink.db" }
}

/** Нет уменьшенного постера у источника — берём полный (как image-прокси сервера). */
private class ThumbFallback : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val resp = chain.proceed(req)
        val path = req.url.encodedPath
        if (resp.code != 404 || !path.contains(THUMBS)) return resp
        resp.close()
        val full = req.url.newBuilder().encodedPath(path.replace(THUMBS, "/uploads/images/")).build()
        return chain.proceed(req.newBuilder().url(full).build())
    }

    private companion object { const val THUMBS = "/uploads/images/thumbs/" }
}
