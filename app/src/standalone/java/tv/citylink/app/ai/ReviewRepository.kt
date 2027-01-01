package tv.citylink.app.ai

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiModelInfo
import tv.citylink.app.data.AiProvider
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
    val cloud = giga.newBuilder().callTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()
    return ReviewRepository(ReviewKey(context), OnlineOpinions(sites), GigaReviews(giga),
        cloud = AiAccount(ReviewKey(context, "citylink.ai.cloudru", "cloud_auth"), CloudChat(cloud)),
        context = context.applicationContext)
}

internal interface KeyAccess {
    fun exists(): Boolean = read() != null
    fun read(): String?
    fun write(value: String)
}

private fun connectionFailure(error: IOException, provider: AiProvider): AiReviewError {
    val reason = when {
        error is SSLPeerUnverifiedException || error is SSLException &&
            generateSequence<Throwable>(error) { it.cause }.take(8).any { it is CertificateException } ->
            "Не удалось проверить сертификат GigaChat. Проверьте дату и время на устройстве."
        error is SSLException -> "Не удалось установить защищённое соединение с GigaChat. Проверьте дату, время и сеть."
        error is UnknownHostException -> "Не удалось найти сервер GigaChat. Проверьте подключение к интернету и DNS."
        else -> "Нет связи с GigaChat. Проверьте подключение к интернету."
    }
    return AiReviewError(if (provider == AiProvider.CLOUD) reason.replace("GigaChat", "Cloud.ru") else reason)
}

internal data class AiAccount(val keys: KeyAccess, val client: ChatClient)

internal class ReviewRepository(
    keys: KeyAccess,
    private val web: OnlineOpinions,
    ai: GigaReviews,
    private val now: () -> Long = System::currentTimeMillis,
    private val cloud: AiAccount? = null,
    context: Context? = null,
) : AiReviews {
    override val keyTransfer = context?.let { LocalKeyTransfer(it, ::configure) }
    private val sber = AiAccount(keys, ai)
    private fun account(provider: AiProvider) = when (provider) {
        AiProvider.SBER -> sber
        AiProvider.CLOUD -> cloud ?: throw AiReviewError("Cloud.ru не настроен.")
    }

    private val lock = Mutex()
    private data class CacheKey(val model: AiModel, val film: String)
    private val cache = linkedMapOf<CacheKey, Pair<Long, AiSummary>>()

    override suspend fun hasKey(provider: AiProvider): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            try { account(provider).keys.exists() } catch (_: Exception) {
                throw AiReviewError("Не удалось проверить хранилище ключей.", true)
            }
        }
    }

    private fun savedKey(provider: AiProvider): String = try { account(provider).keys.read() } catch (_: Exception) {
        throw AiReviewError("Не удалось прочитать ключ. Укажите его заново.", true)
    } ?: throw AiReviewError(if (provider == AiProvider.CLOUD) "Нужен API-ключ Cloud.ru."
        else "Для обзоров нужен личный ключ GigaChat API.", true)

    private suspend fun <T> request(
        provider: AiProvider, checking: Boolean = false, block: suspend AiAccount.() -> T,
    ): T = try {
        account(provider).block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiReviewError) {
        throw e
    } catch (e: HttpFailure) {
        val service = provider.title
        throw when (e.status) {
            400, 401, 403 -> when {
                checking && provider == AiProvider.SBER ->
                    AiReviewError("GigaChat отклонил ключ. Проверьте Authorization key для физлиц.", true)
                checking || e.status == 401 ->
                    AiReviewError("$service отклонил запрос. Проверьте ключ и доступ к модели.", true)
                else -> AiReviewError("$service отклонил запрос к этой модели. Выберите другую модель.")
            }
            402 -> AiReviewError("Лимит исчерпан или недостаточно средств ($service). Выберите другую модель.")
            429 -> AiReviewError("Слишком много запросов ($service). Повторите через минуту или выберите другую модель.")
            else -> AiReviewError("$service временно недоступен. Повторите позже.")
        }
    } catch (e: IOException) {
        throw connectionFailure(e, provider)
    } catch (_: Exception) {
        throw AiReviewError("Не удалось прочитать ответ сервиса ${provider.title}. Повторите попытку.")
    }

    override suspend fun models(provider: AiProvider): List<AiModelInfo> = withContext(Dispatchers.IO) {
        lock.withLock { request(provider) { client.models(savedKey(provider)) } }
    }

    override suspend fun checkKey(model: AiModel) = withContext(Dispatchers.IO) {
        lock.withLock { request(model.provider, checking = true) {
            client.checkKey(savedKey(model.provider), model)
        } }
    }

    override suspend fun configure(key: String, model: AiModel) = withContext(Dispatchers.IO) {
        val provider = model.provider
        lock.withLock {
            val (keys, client) = account(provider)
            val value = key.trim()
            if (key.isNotEmpty()) {
                when (provider) {
                    AiProvider.SBER -> if (!Regex("[a-zA-Z0-9+/=]{32,1024}").matches(value))
                        throw AiReviewError("Проверьте ключ авторизации GigaChat.", true)
                    AiProvider.CLOUD -> if (value.length !in 32..1024 || !Regex("[A-Za-z0-9_+/=-]+[.][A-Za-z0-9_+/=-]+").matches(value))
                        throw AiReviewError("Введите Key Secret Cloud.ru без префикса Bearer.", true)
                }
                request(provider, checking = true) { client.checkKey(value, model) }
            } else client.clear()
            try {
                currentCoroutineContext().ensureActive()
                keys.write(value)
            } catch (e: CancellationException) {
                client.clear()
                throw e
            } catch (_: Exception) {
                client.clear()
                throw AiReviewError("Не удалось изменить ключ на устройстве.", true)
            }
            cache.keys.removeAll { it.model.provider == provider }
            Unit
        }
    }

    suspend fun proposeFilms(film: ContentDto, candidates: List<ContentDto>, model: AiModel): FilmProposal? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                request(model.provider) {
                    val raw = client.complete(savedKey(model.provider), proposalRequest(film, candidates, model))
                    readProposal(raw, film)
                }
            }
        }

    override suspend fun summary(content: ContentDto, refresh: Boolean, model: AiModel, stage: (AiStage) -> Unit): AiSummary {
        val work = withContext(Dispatchers.Default) { Work(content) }
        val id = CacheKey(model, "${content.sourceSite}:${content.sourceId}:${work.year}:${work.series}:${work.title}:${work.original}")
        // Запрос и все повторы используют одну модель и один ключ. Смена ключа тоже проходит через lock.
        return lock.withLock {
            val key = withContext(Dispatchers.IO) { savedKey(model.provider) }
            cache[id]?.let { (at, summary) ->
                if (!refresh && now() - at in 0 until 86_400_000L) return@withLock summary
            }
            request(model.provider) {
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
                val review = client.write(key, work, found.opinions, found.ending, model) { stage(AiStage.RETRYING) }
                cache[id] = now() to review
                if (cache.size > 60) cache.remove(cache.keys.first())
                review
            }
        }
    }
}
