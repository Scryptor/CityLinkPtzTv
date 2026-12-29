package tv.citylink.app.ai

import kotlinx.serialization.json.*
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiModelInfo
import tv.citylink.app.data.AiProvider
import tv.citylink.app.data.api.ApiJson

internal fun parseModelList(
    raw: String, provider: AiProvider, balances: Map<String, Long?> = emptyMap(),
): List<AiModelInfo> {
    val rows = ApiJson.parseToJsonElement(raw).jsonObject.getValue("data").jsonArray
        .mapNotNull { it as? JsonObject }.associateBy { it["id"]?.jsonPrimitive?.content }
    return AiModel.entries.filter { it.provider == provider }.mapNotNull { model ->
        val usage = when (model) {
            AiModel.ULTRA -> "GigaChat-Ultra"
            AiModel.MAX -> "GigaChat-Max"
            AiModel.PRO -> "GigaChat-Pro"
            AiModel.LITE -> "GigaChat"
            else -> model.id
        }
        val row = rows[model.id] ?: rows[usage] ?: return@mapNotNull null
        val meta = row["metadata"] as? JsonObject
        val prices = listOf("prompt_tokens_cost", "generated_tokens_cost")
        val paid = provider == AiProvider.CLOUD && prices.any {
            (meta?.get(it) as? JsonPrimitive)?.doubleOrNull != 0.0
        }
        AiModelInfo(model, balances[model.id] ?: balances[usage], paid)
    }
}
