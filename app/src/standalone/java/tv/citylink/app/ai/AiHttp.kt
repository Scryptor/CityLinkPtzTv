package tv.citylink.app.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class HttpFailure(val status: Int) : IOException()

// Закрытие панели отменяет и загрузку страниц, и генерацию. Ограничение после распаковки gzip.
internal suspend fun OkHttpClient.readText(request: Request, limit: Long): String =
    suspendCancellableCoroutine { result ->
        val call = newCall(request)
        result.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = result.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                try {
                    val text = response.use {
                        if (!it.isSuccessful) throw HttpFailure(it.code)
                        val source = it.body?.source() ?: throw IOException()
                        if (source.request(limit + 1)) throw IOException()
                        source.readUtf8()
                    }
                    result.resume(text)
                } catch (e: IOException) {
                    result.resumeWithException(e)
                }
            }
        })
    }
