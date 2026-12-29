package tv.citylink.app.ai

import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiModelInfo
import tv.citylink.app.data.AiProvider
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.api.ApiJson

/** У Cloud.ru свой Bearer, без OAuth и сертификата Сбера. URL из каталога не используем. */
internal class CloudChat(
    private val http: OkHttpClient,
    private val base: String = "https://foundation-models.api.cloud.ru/v1",
) : ChatClient() {
    private fun request(path: String, key: String) = Request.Builder().url("$base/$path")
        .header("Authorization", "Bearer $key")

    override suspend fun models(key: String): List<AiModelInfo> {
        val raw = http.readText(request("models", key).build(), 2_097_152)
        return parseModelList(raw, AiProvider.CLOUD)
    }

    private suspend fun post(key: String, body: JsonObject): String {
        val req = request("chat/completions", key)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return http.readText(req, 262_144)
    }

    override suspend fun checkKey(key: String, model: AiModel) {
        require(model.provider == AiProvider.CLOUD)
        // /models публичный. Для проверки доступа используем только фиксированное сообщение.
        val response = post(key, buildJsonObject {
            put("model", model.id)
            put("max_tokens", 16)
            putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", "OK") } }
        })
        val choice = ApiJson.parseToJsonElement(response).jsonObject["choices"]?.jsonArray?.firstOrNull()
        if (choice?.jsonObject?.get("finish_reason")?.jsonPrimitive?.content !in setOf("stop", "length"))
            throw AiReviewError("Cloud.ru не подтвердил доступ к модели.")
    }

    override suspend fun send(key: String, request: JsonObject): String {
        val id = request.getValue("model").jsonPrimitive.content
        require(AiModel.entries.any { it.provider == AiProvider.CLOUD && it.id == id })
        return post(key, request)
    }
}
