package tv.citylink.app.ai

import kotlinx.serialization.json.*
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiProvider

// Cloud.ru учитывает в max_tokens также рассуждения. У Сбера остаются прежние лимиты.
internal enum class ChatTask(val schemaName: String, val temperature: Double, val sberLimit: Int, val cloudLimit: Int) {
    REVIEW("review", 0.18, 850, 6144),
    FILMS("films", 0.05, 1450, 8192),
}

internal fun chatRequest(
    model: AiModel, task: ChatTask, format: JsonElement, instructions: String, data: JsonObject,
): JsonObject = buildJsonObject {
    put("model", model.id)
    put("temperature", task.temperature)
    when (model.provider) {
        AiProvider.SBER -> {
            put("max_tokens", task.sberLimit)
            put("function_call", "none")
            put("response_format", format)
        }
        AiProvider.CLOUD -> {
            put("max_tokens", task.cloudLimit)
            putJsonObject("response_format") {
                put("type", "json_schema")
                putJsonObject("json_schema") {
                    put("name", task.schemaName)
                    put("strict", true)
                    put("schema", format.jsonObject.getValue("schema"))
                }
            }
        }
    }
    putJsonArray("messages") {
        addJsonObject { put("role", "system"); put("content", instructions) }
        addJsonObject { put("role", "user"); put("content", data.toString()) }
    }
}
