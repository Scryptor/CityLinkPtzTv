package tv.citylink.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

sealed interface Result<out T> {
    data class Ok<T>(val value: T) : Result<T>
    data class Err(val message: String, val code: Int = 0) : Result<Nothing>
}

inline fun <T, R> Result<T>.map(f: (T) -> R): Result<R> = when (this) {
    is Result.Ok -> Result.Ok(f(value))
    is Result.Err -> this
}

fun <T> Result<T>.getOrNull(): T? = (this as? Result.Ok)?.value

/** Сеть/HTTP/парсинг → [Result.Err] с понятным русским текстом. Отмена корутины пробрасывается. */
suspend fun <T> runCatchingApi(block: suspend () -> T): Result<T> = try {
    Result.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: HttpException) {
    Result.Err("Ошибка сервера (${e.code()})", e.code())
} catch (e: IOException) {
    Result.Err("Сервер недоступен")
} catch (e: SerializationException) {
    Result.Err("Некорректный ответ сервера")
} catch (e: IllegalArgumentException) {
    Result.Err("Некорректный ответ сервера")
}
