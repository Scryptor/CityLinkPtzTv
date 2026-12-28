package tv.citylink.app.data

import tv.citylink.app.data.api.dto.ContentDto

/** В интерфейс попадает только итог, без исходных отзывов и учётных данных. */
data class AiSummary(
    val impression: String,
    val choice: String,
    val opinions: Int,
    val sources: List<String>,
)

enum class AiStage { SEARCHING, WRITING }

open class AiReviewError(val explanation: String, val needsKey: Boolean = false) : Exception(explanation)

interface AiReviews {
    suspend fun hasKey(): Boolean
    /** Всегда проверяем ключ через OAuth. Запрос на генерацию не отправляем. */
    suspend fun checkKey()
    /** Сохраняет ключ после проверки. Пустая строка удаляет ключ локально. */
    suspend fun configure(key: String)
    suspend fun summary(content: ContentDto, refresh: Boolean, stage: (AiStage) -> Unit): AiSummary
}
