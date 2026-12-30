package tv.citylink.app.local

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.util.Collections

/**
 * [SQLiteDriver] поверх xerial sqlite-jdbc: JVM-тесты гоняют тот же SQL на настоящей SQLite
 * (на приставке — sqlite-bundled с тем же поколением SQLite).
 */
class JdbcDriver : SQLiteDriver {
    override fun open(fileName: String): SQLiteConnection =
        JdbcConnection(DriverManager.getConnection("jdbc:sqlite:$fileName"))
}

private class JdbcConnection(private val c: Connection) : SQLiteConnection {
    override fun prepare(sql: String): SQLiteStatement = JdbcStatement(c.prepareStatement(sql))
    override fun close() = c.close()
}

private class JdbcStatement(private val ps: PreparedStatement) : SQLiteStatement {
    private var rs: ResultSet? = null
    private var executed = false

    override fun bindBlob(index: Int, value: ByteArray) = ps.setBytes(index, value)
    override fun bindDouble(index: Int, value: Double) = ps.setDouble(index, value)
    override fun bindLong(index: Int, value: Long) = ps.setLong(index, value)
    override fun bindText(index: Int, value: String) = ps.setString(index, value)
    override fun bindNull(index: Int) = ps.setNull(index, Types.NULL)

    private fun cur(): ResultSet = rs ?: error("no row")
    override fun getBlob(index: Int): ByteArray = cur().getBytes(index + 1)
    override fun getDouble(index: Int): Double = cur().getDouble(index + 1)
    override fun getLong(index: Int): Long = cur().getLong(index + 1)
    override fun getText(index: Int): String = cur().getString(index + 1) ?: ""
    override fun isNull(index: Int): Boolean = cur().getObject(index + 1) == null
    override fun getColumnCount(): Int = rs?.metaData?.columnCount ?: 0
    override fun getColumnName(index: Int): String = cur().metaData.getColumnName(index + 1)
    override fun getColumnType(index: Int): Int = when (cur().getObject(index + 1)) {
        null -> 5
        is Int, is Long -> 1
        is Double, is Float -> 2
        is ByteArray -> 4
        else -> 3
    }

    override fun step(): Boolean {
        if (!executed) {
            executed = true
            rs = if (ps.execute()) ps.resultSet else null
        }
        return rs?.next() ?: false
    }

    override fun reset() {
        rs?.close()
        rs = null
        executed = false
    }

    override fun clearBindings() = ps.clearParameters()

    override fun close() {
        rs?.close()
        ps.close()
    }
}

/** Тесты старых версий сначала открывают чистую БД с текущей схемой. */
internal fun Tx.removeV6EpisodeColumns() {
    exec("ALTER TABLE episodes DROP COLUMN source_title")
    exec("ALTER TABLE episodes DROP COLUMN folder_index")
    exec("ALTER TABLE episodes DROP COLUMN folder_title")
}

fun fixture(name: String): String =
    requireNotNull(JdbcDriver::class.java.getResourceAsStream("/karelia/$name")) { "fixture $name" }
        .bufferedReader().readText()

/**
 * Фейковый karelia.pro: все 4 сайта на одном MockWebServer под префиксами `/video/`, `/serial/`…
 * Ответ по умолчанию — 404; тест подставляет обработчики в [routes].
 */
class FakeKarelia {
    val server = MockWebServer()
    val requests: MutableList<String> = Collections.synchronizedList(ArrayList())

    /** (site, путь без префикса сайта, запрос) → ответ или null (404). */
    @Volatile
    var routes: (site: String, path: String, req: RecordedRequest) -> MockResponse? = { _, _, _ -> null }

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val segs = url.pathSegments
                val site = segs.firstOrNull().orEmpty()
                val path = segs.drop(1).joinToString("/")
                requests += "$site/$path" + (url.encodedQuery?.let { "?$it" } ?: "")
                return routes(site, path, request) ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    fun base(site: Site): HttpUrl = server.url("/${site.key}/")

    fun count(prefix: String) = synchronized(requests) { requests.count { it.startsWith(prefix) } }

    fun shutdown() = server.shutdown()
}

fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

/** Всё, что нужно LocalApi, поверх in-memory SQLite и [FakeKarelia]. */
class LocalEnv(scope: CoroutineScope, wallStart: Long = 1_700_000_000_000L) {
    var wall = wallStart
    val clock = Clock { wall }
    val karelia = FakeKarelia()
    val http = OkHttpClient()
    val db = LocalDb(JdbcDriver(), ":memory:", Dispatchers.IO)
    private fun client() = KareliaClient(http, minIntervalMs = 0, base = karelia::base)
    val sync = SyncEngine(db, client(), client(), clock, scope)
    val api = LocalApi(db, sync, client(), clock)

    fun close() = karelia.shutdown()
}
