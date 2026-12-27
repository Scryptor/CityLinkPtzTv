package tv.citylink.app.data

import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto

/** Подборки работают в автономном клиенте. Пустой раздел — обычный каталог. */
enum class CatalogSection(val key: String, val label: String) {
    CATALOG("", "Весь каталог"),
    CINEMA("cinema", "Недавно в кино"),
    WEEK("week", "Лучшее за неделю"),
    MONTH("month", "Лучшее за месяц"),
    YEAR("year", "Лучшее за год"),
    ALL_TIME("all", "Лучшее за всё время");

    fun supports(type: String) = this != CINEMA || type == "film" || type == "cartoon"
}

/** Каждый сайт заканчивает выдачу независимо. Пустое продолжение означает конец. */
data class SearchPage(
    val items: List<ContentDto>,
    val next: Map<String, Int> = emptyMap(),
)

/** Локальные возможности сверх контракта Retrofit. */
interface DiscoverySource {
    suspend fun catalogGenres(type: String): List<GenreDto>
    suspend fun searchPage(query: String, type: String?, pages: Map<String, Int>?): SearchPage
}
