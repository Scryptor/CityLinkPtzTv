package tv.citylink.app.ai

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.AiReviews
import tv.citylink.app.data.AiStage
import tv.citylink.app.data.AiSummary
import tv.citylink.app.data.api.dto.ContentDto
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

internal fun createAiReviews(context: Context, http: OkHttpClient): ReviewRepository {
    val sites = http.newBuilder().callTimeout(7, TimeUnit.SECONDS).followRedirects(false).build()
    val giga = http.newBuilder().callTimeout(35, TimeUnit.SECONDS).followRedirects(false)
        .retryOnConnectionFailure(false).build()
    return ReviewRepository(ReviewKey(context), OnlineOpinions(sites), GigaReviews(giga))
}

internal interface KeyAccess {
    fun exists(): Boolean = read() != null
    fun read(): String?
    fun write(value: String)
}

private fun connectionFailure(error: IOException): AiReviewError {
    val reason = when {
        error is SSLPeerUnverifiedException || error is SSLException &&
            generateSequence<Throwable>(error) { it.cause }.take(8).any { it is CertificateException } ->
            "Не удалось проверить сертификат GigaChat. Проверьте дату и время на устройстве."
        error is SSLException -> "Не удалось установить защищённое соединение с GigaChat. Проверьте дату, время и сеть."
        error is UnknownHostException -> "Не удалось найти сервер GigaChat. Проверьте подключение к интернету и DNS."
        else -> "Нет связи с GigaChat. Проверьте подключение к интернету."
    }
    return AiReviewError(reason)
}

internal class ReviewRepository(
    private val keys: KeyAccess,
    private val web: OnlineOpinions,
    private val ai: GigaReviews,
    private val now: () -> Long = System::currentTimeMillis,
) : AiReviews {
    private val lock = Mutex()
    private val cache = linkedMapOf<String, Pair<Long, AiSummary>>()

    override suspend fun hasKey(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            try { keys.exists() } catch (_: Exception) {
                throw AiReviewError("Не удалось проверить хранилище ключей.", true)
            }
        }
    }

    private fun savedKey(): String = try { keys.read() } catch (_: Exception) {
        throw AiReviewError("Не удалось прочитать ключ. Укажите его заново.", true)
    } ?: throw AiReviewError("Для обзоров нужен личный ключ GigaChat API.", true)

    private suspend fun verify(value: String) {
        try {
            ai.checkKey(value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiReviewError) {
            throw e
        } catch (e: HttpFailure) {
            throw when (e.status) {
                400, 401, 403 -> AiReviewError("GigaChat отклонил ключ. Проверьте Authorization key для физлиц.", true)
                429 -> AiReviewError("Слишком много проверок. Повторите через минуту.")
                else -> AiReviewError("GigaChat временно недоступен. Повторите проверку позже.")
            }
        } catch (e: IOException) {
            throw connectionFailure(e)
        } catch (_: Exception) {
            throw AiReviewError("Не удалось проверить ключ. Повторите попытку.")
        }
    }

    override suspend fun checkKey() = withContext(Dispatchers.IO) {
        lock.withLock { verify(savedKey()) }
    }

    override suspend fun configure(key: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val value = key.trim()
            if (key.isNotEmpty()) {
                if (!Regex("[a-zA-Z0-9+/=]{32,1024}").matches(value))
                    throw AiReviewError("Проверьте ключ авторизации GigaChat.", true)
                // Запись только после свежей авторизации. Неверный ключ не заменит рабочий.
                verify(value)
            } else ai.clear()
            try {
                keys.write(value)
            } catch (_: Exception) {
                ai.clear()
                throw AiReviewError("Не удалось изменить ключ на устройстве.", true)
            }
            cache.clear()
        }
    }

    /** Общая с обзорами очередь персонального API. Вызывается только кнопкой поиска частей. */
    suspend fun proposeFilms(film: ContentDto, candidates: List<ContentDto>): FilmProposal? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val key = keys.read() ?: return@withLock null
                readProposal(ai.complete(key, proposalRequest(film, candidates)), film)
            }
        }

    override suspend fun summary(content: ContentDto, refresh: Boolean, stage: (AiStage) -> Unit): AiSummary {
        val work = withContext(Dispatchers.Default) { Work(content) }
        val id = "${content.sourceSite}:${content.sourceId}:${work.year}:${work.series}:${work.title}:${work.original}"
        // У личного тарифа один поток. Повторное открытие дожидается активного запроса.
        return lock.withLock {
            val key = withContext(Dispatchers.IO) { savedKey() }
            cache[id]?.let { (at, summary) ->
                if (!refresh && now() - at in 0 until 86_400_000L) return@withLock summary
            }
            try {
                stage(AiStage.SEARCHING)
                val found = web.find(work)
                val count = found.opinions.size
                if (count < MIN_OPINIONS) {
                    val type = if (work.series) "сериал" else "фильм"
                    val reason = when (count) {
                        0 -> "Подходящих отзывов пока не нашли. Возможно, $type вышел недавно или о нём мало пишут."
                        1 -> "Нашли только один подходящий отзыв. Для обзора нужны мнения хотя бы трёх авторов."
                        else -> "Нашли только два подходящих отзыва. Для обзора нужны мнения хотя бы трёх авторов."
                    }
                    throw AiReviewError(reason)
                }
                stage(AiStage.WRITING)
                val review = withContext(Dispatchers.Default) { ai.write(key, work, found.opinions, found.ending) }
                cache[id] = now() to review
                if (cache.size > 60) cache.remove(cache.keys.first())
                review
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiReviewError) {
                throw e
            } catch (e: HttpFailure) {
                throw when (e.status) {
                    401, 403 -> AiReviewError("GigaChat отклонил ключ. Проверьте его и доступ к Ultra.", true)
                    402 -> AiReviewError("Токены GigaChat Ultra закончились.")
                    429 -> AiReviewError("GigaChat занят. Повторите через минуту.")
                    else -> AiReviewError("GigaChat временно недоступен. Повторите позже.")
                }
            } catch (e: IOException) {
                throw connectionFailure(e)
            } catch (_: Exception) {
                throw AiReviewError("Не удалось прочитать ответ. Повторите попытку.")
            }
        }
    }
}
