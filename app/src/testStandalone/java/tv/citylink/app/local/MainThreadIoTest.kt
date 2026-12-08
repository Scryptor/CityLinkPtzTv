package tv.citylink.app.local

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * Регрессия с приставки: после `await()` корутина возвращалась на Main, и тело ответа
 * читалось там → NetworkOnMainThreadException. В JVM StrictMode нет, поэтому интерцептор
 * запоминает, на каком потоке читается тело.
 */
@OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
class MainThreadIoTest {
    private val karelia = FakeKarelia()
    private val readers: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val main = newSingleThreadContext("fake-main")
    private val scope = CoroutineScope(SupervisorJob())

    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val resp = chain.proceed(chain.request())
        val body = resp.body ?: return@Interceptor resp
        val src = object : ForwardingSource(body.source()) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                readers += Thread.currentThread().name
                return super.read(sink, byteCount)
            }
        }
        resp.newBuilder().body(src.buffer().asResponseBody(body.contentType(), body.contentLength())).build()
    }).build()

    @After fun tearDown() {
        scope.cancel()
        main.close()
        karelia.shutdown()
    }

    @Test fun `karelia bodies are never read on the caller thread`() = runBlocking {
        karelia.routes = { _, path, _ ->
            when {
                path == "ajax/search" -> json(fixture("search.json"))
                else -> null
            }
        }
        val client = KareliaClient(http, minIntervalMs = 0, base = karelia::base)
        val env = LocalEnv(scope)
        val api = LocalApi(env.db, env.sync, client, env.clock)
        withContext(main) {
            client.search(Site.SERIAL, "дом")
            api.search("дом", "series")
        }
        env.close()
        assertTrue("тело читалось на: $readers", readers.isNotEmpty() && "fake-main" !in readers)
    }
}
