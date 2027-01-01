package tv.citylink.app.ai

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tv.citylink.app.data.AiKeyPhase
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiProvider
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.lists.api.KeyReply

/** A page load does not claim the session. Only the first paired browser can send a key. */
internal class KeySetupSession(
    private val model: AiModel,
    private val configure: suspend (String, AiModel) -> Unit,
    private val status: (AiKeyPhase, String?) -> Unit,
) {
    private val random = SecureRandom()
    private val envelope = KeyEnvelope()
    val code = random.nextInt(1_000_000).toString().padStart(6, '0')
    val secret = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(random::nextBytes))
    private val lock = Mutex()
    private var attempts = 0
    private var client: String? = null
    private var sequence = 0
    private var problem: String? = null
    var saved = false
        private set

    @Serializable private class Request(val hello: Boolean = false, val jwe: String? = null)
    @Serializable private class Submission(
        val client: String, val secret: String? = null, val sequence: Int = 0, val key: String? = null,
        val presence: Boolean? = null,
    )

    private fun error(message: String, expired: Boolean = false, finish: Boolean = false) =
        KeyReply(buildJsonObject { put("error", message); put("expired", expired) }.toString(), finish)

    suspend fun submit(body: String): KeyReply = lock.withLock {
        if (saved || attempts >= 5) return error("Откройте новую ссылку на ТВ.", expired = true)
        val data = try {
            val request = Json.decodeFromString<Request>(body)
            if (request.hello && request.jwe == null) {
                return KeyReply(buildJsonObject { put("recipient", envelope.recipient) }.toString())
            }
            require(!request.hello)
            Json.decodeFromString<Submission>(envelope.open(requireNotNull(request.jwe)))
        } catch (_: Exception) {
            return error("Проверьте адрес и откройте ссылку с телевизора заново.", expired = true)
        }
        if (!CLIENT.matches(data.client)) return error("Обновите страницу.", expired = true)
        if (data.secret != null && data.key == null) {
            if (client != null) return error("К телевизору уже подключён браузер.", expired = true)
            if (!matches(code, data.secret) && !matches(secret, data.secret)) {
                if (++attempts >= 5) return error(LOCKED, expired = true, finish = true)
                return error("Код не совпал. Сверьтесь с телевизором.")
            }
            client = data.client
            status(AiKeyPhase.CONNECTED, null)
            return KeyReply(buildJsonObject {
                put("model", model.label)
                put("cloud", model.provider == AiProvider.CLOUD)
            }.toString())
        }
        val paired = client
        if (paired == null || !matches(paired, data.client) || data.secret != null)
            return error("Откройте новую ссылку на ТВ.", expired = true)
        // Presence never carries a key or any state of the browser input.
        if (data.presence != null && data.key == null) {
            status(if (data.presence) AiKeyPhase.CONNECTED else AiKeyPhase.DISCONNECTED, problem)
            return KeyReply("""{"ok":true}""")
        }
        if (data.sequence <= sequence) return error("Этот запрос уже обработан.")
        sequence = data.sequence
        val value = data.key?.trim().orEmpty()
        // configure("") is the deletion command, never expose it over LAN.
        if (value.length !in 1..1024) return error("Укажите ключ длиной до 1024 символов.")
        status(AiKeyPhase.CHECKING, null)
        try {
            withTimeoutOrNull(140_000) { configure(value, model) }
                ?: throw AiReviewError("Сервис не ответил. Повторите попытку.")
        } catch (e: AiReviewError) {
            problem = e.explanation
            status(AiKeyPhase.CONNECTED, problem)
            return error(e.explanation)
        }
        saved = true
        return KeyReply("""{"saved":true}""", finish = true)
    }

    private fun matches(expected: String, value: String) =
        MessageDigest.isEqual(expected.toByteArray(), value.toByteArray())

    companion object {
        const val LOCKED = "Слишком много неверных попыток. Обновите код на телевизоре."
        private val CLIENT = Regex("[A-Za-z0-9_-]{32}")
    }
}
