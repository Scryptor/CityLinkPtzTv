package tv.citylink.app.data

import tv.citylink.app.data.api.dto.ContentDto

enum class AiProvider(val title: String) { SBER("Сбер"), CLOUD("Cloud.ru") }

// Сохраняется ID API. Название, порядок и подсказки можно менять без миграции настроек.
enum class AiModel(
    val id: String,
    val title: String,
    val hint: String,
    val provider: AiProvider = AiProvider.SBER,
) {
    ULTRA("GigaChat-3-Ultra", "3 Ultra", "Обзоры и поиск частей"),
    PRO3("GigaChat-3-Pro", "3 Pro", "Анализ отзывов и списков"),
    LIGHTNING("GigaChat-3-Lightning", "3 Lightning", "Быстрые ответы"),
    MAX("GigaChat-2-Max", "2 Max", "Сложные подборки"),
    PRO("GigaChat-2-Pro", "2 Pro", "Сравнение мнений"),
    LITE("GigaChat-2", "2 Lite", "Простые задачи"),
    FOUR("GigaChat/GigaChat-4-708B-A41", "4 708B", "Preview · с рассуждениями", AiProvider.CLOUD),
    FOUR_SMALL("GigaChat/GigaChat-4-37B-A3", "4 37B", "Компактная версия", AiProvider.CLOUD),
    THREE_HALF("ai-sage/GigaChat3.5-432B-A28B", "3.5 432B", "Анализ текста", AiProvider.CLOUD),
    CLOUD_PRO("GigaChat/GigaChat-3-Pro", "3 Pro", "Сравнение мнений", AiProvider.CLOUD),
    SMALL("ai-sage/GigaChat3-10B-A1.8B", "3 10B", "Короткие ответы", AiProvider.CLOUD);

    val label get() = "GigaChat $title · ${provider.title}"
    val paid get() = provider == AiProvider.CLOUD && this != FOUR

    companion object {
        fun saved(id: String?) = entries.firstOrNull { it.id == id } ?: ULTRA
    }
}

data class AiModelInfo(val model: AiModel, val remaining: Long? = null, val paid: Boolean = model.paid)

/** В интерфейс попадает только итог, без исходных отзывов и учётных данных. */
data class AiSummary(
    val paragraphs: List<String>,
    val opinions: Int,
    val sources: List<String>,
    val tokens: Int? = null,
)

enum class AiStage { SEARCHING, WRITING, RETRYING }

open class AiReviewError(val explanation: String, val needsKey: Boolean = false) : Exception(explanation)

fun interface AiKeyTransfer {
    /** Возврат только после успешной записи. Отмена закрывает сокеты и прерывает проверку. */
    suspend fun receive(model: AiModel, show: (AiKeyTransferState) -> Unit)
}

enum class AiKeyPhase { WAITING, CONNECTED, CHECKING, DISCONNECTED }

data class AiKeyTransferState(
    val url: String,
    val qrCode: Array<BooleanArray>,
    val code: String,
    val expiresAtElapsedMs: Long,
    val phase: AiKeyPhase = AiKeyPhase.WAITING,
    val problem: String? = null,
) {
    override fun toString() = "AiKeyTransferState(phase=$phase)"
}

interface AiReviews {
    val keyTransfer: AiKeyTransfer? get() = null
    suspend fun hasKey(provider: AiProvider = AiProvider.SBER): Boolean
    suspend fun checkKey(model: AiModel = AiModel.ULTRA)
    /** Сохраняет ключ после проверки. Пустая строка удаляет только ключ выбранного сервиса. */
    suspend fun configure(key: String, model: AiModel = AiModel.ULTRA)
    suspend fun models(provider: AiProvider): List<AiModelInfo>
    suspend fun summary(
        content: ContentDto, refresh: Boolean, model: AiModel = AiModel.ULTRA, stage: (AiStage) -> Unit,
    ): AiSummary
}
