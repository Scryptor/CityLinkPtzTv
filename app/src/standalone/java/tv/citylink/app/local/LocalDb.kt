package tv.citylink.app.local

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Локальная SQLite. Одно соединение под [Mutex]: запросы короткие, а сеть
 * (скрейпер) всегда вне блокировки. Соединение открывается лениво на [io].
 */
class LocalDb(
    private val driver: SQLiteDriver,
    private val path: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private var conn: SQLiteConnection? = null

    /** Чтение (и одиночные записи) без явной транзакции. */
    suspend fun <T> read(block: Tx.() -> T): T = mutex.withLock {
        withContext(io) { Tx(open()).block() }
    }

    /** Атомарная запись: всё или ничего. */
    suspend fun <T> write(block: Tx.() -> T): T = mutex.withLock {
        withContext(io) {
            val tx = Tx(open())
            tx.exec("BEGIN IMMEDIATE")
            try {
                tx.block().also { tx.exec("COMMIT") }
            } catch (e: Throwable) {
                runCatching { tx.exec("ROLLBACK") }
                throw e
            }
        }
    }

    private fun open(): SQLiteConnection = conn ?: driver.open(path).also { c ->
        val tx = Tx(c)
        tx.exec("PRAGMA foreign_keys = ON")
        tx.exec("PRAGMA journal_mode = WAL")
        tx.exec("PRAGMA synchronous = NORMAL")
        Schema.migrate(tx)
        conn = c
    }
}

/** Операции над открытым соединением. Параметры — Int/Long/Double/String/Boolean/null. */
class Tx(private val c: SQLiteConnection) {
    fun exec(sql: String, vararg args: Any?) {
        c.prepare(sql).use { st ->
            st.bindAll(args)
            while (st.step()) Unit
        }
    }

    fun <T> query(sql: String, vararg args: Any?, map: (Row) -> T): List<T> = c.prepare(sql).use { st ->
        st.bindAll(args)
        val row = Row(st)
        buildList { while (st.step()) add(map(row)) }
    }

    fun <T> one(sql: String, vararg args: Any?, map: (Row) -> T): T? = c.prepare(sql).use { st ->
        st.bindAll(args)
        if (st.step()) map(Row(st)) else null
    }

    fun long(sql: String, vararg args: Any?): Long? = one(sql, *args) { if (it.isNull(0)) null else it.long(0) }
    fun int(sql: String, vararg args: Any?): Int = long(sql, *args)?.toInt() ?: 0

    private fun SQLiteStatement.bindAll(args: Array<out Any?>) {
        args.forEachIndexed { i, v ->
            val idx = i + 1
            when (v) {
                null -> bindNull(idx)
                is Int -> bindLong(idx, v.toLong())
                is Long -> bindLong(idx, v)
                is Double -> bindDouble(idx, v)
                is Boolean -> bindLong(idx, if (v) 1L else 0L)
                is String -> bindText(idx, v)
                else -> throw IllegalArgumentException("unsupported SQL arg ${v::class}")
            }
        }
    }
}

/** Текущая строка результата; индексы колонок с 0. */
class Row(private val st: SQLiteStatement) {
    fun isNull(i: Int): Boolean = st.isNull(i)
    fun long(i: Int): Long = if (st.isNull(i)) 0L else st.getLong(i)
    fun int(i: Int): Int = long(i).toInt()
    fun intOrNull(i: Int): Int? = if (st.isNull(i)) null else st.getLong(i).toInt()
    fun bool(i: Int): Boolean = long(i) != 0L
    fun dbl(i: Int): Double = if (st.isNull(i)) 0.0 else st.getDouble(i)
    fun str(i: Int): String = if (st.isNull(i)) "" else st.getText(i)
}

/** `IN (?,?,…)` для списка. */
internal fun placeholders(n: Int): String = List(n) { "?" }.joinToString(",")
