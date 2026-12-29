package tv.citylink.app.data

import kotlinx.serialization.Serializable
import tv.citylink.app.data.api.dto.ContentDto

private val separators = Regex("""[^\p{L}\p{N}]+""")

internal fun filmName(title: String): String =
    title.lowercase().replace('ё', 'е').replace(separators, " ").trim()

/** Позиция в киноцикле относится к фильму целиком. Файлы, переводы и версии сюда не попадают. */
@Serializable
data class FilmPart(
    val kp: Int,
    val year: Int,
    val title: String,
    val sourceId: Int,
    val label: String = title,
) {
    fun matches(card: ContentDto): Boolean {
        if (!card.isFilm || card.sourceSite != "video" || card.sourceId <= 0) return false
        if (card.year > 0 && card.year != year) return false
        val actualKp = card.ratingKpId.toIntOrNull()?.takeIf { it > 0 }
        if (actualKp != null) return actualKp == kp
        return sourceId == card.sourceId && filmName(card.title) == filmName(title)
    }
}

@Serializable
enum class OrderSource { GUIDE, CATALOG, AI }

@Serializable
data class FilmCycle(
    val id: String,
    val name: String,
    val releases: List<FilmPart>,
    /** Номера в порядке выхода, начиная с 1. Пусто, если различий нет. */
    val chronology: List<Int> = emptyList(),
    val extras: List<FilmPart> = emptyList(),
    val queries: List<String> = listOf(name),
    val source: OrderSource = OrderSource.GUIDE,
) {
    init {
        require(id.isNotBlank() && name.isNotBlank() && releases.size in 2..40)
        require(chronology.isEmpty() || chronology.sorted() == (1..releases.size).toList())
        require(releases.zipWithNext().all { (a, b) -> a.year <= b.year })
        require(extras.size <= 20 && queries.isNotEmpty())
        val parts = releases + extras
        require(parts.all { it.kp > 0 && it.year >= 1888 && it.title.isNotBlank() && it.sourceId > 0 })
        require(parts.distinctBy { it.kp }.size == parts.size)
        require(parts.distinctBy { it.sourceId }.size == parts.size)
    }

    val parts get() = releases + extras
    fun part(card: ContentDto) = parts.firstOrNull { it.matches(card) }
    fun ordered(story: Boolean) = FilmOrder(this, story && chronology.isNotEmpty())
}

data class FilmOrder(val cycle: FilmCycle, val story: Boolean) {
    val movies = if (story) cycle.chronology.map { cycle.releases[it - 1] } else cycle.releases
    val label get() = if (story) "По сюжету" else "По дате выхода"
    fun next(current: FilmPart?): FilmPart? {
        val index = movies.indexOf(current)
        return if (index < 0) null else movies.getOrNull(index + 1)
    }
}

data class FilmContinuation(val order: FilmOrder, val next: FilmPart)

fun FilmOrder.continuation(film: ContentDto): FilmContinuation? =
    next(cycle.part(film))?.let { FilmContinuation(this, it) }

data class FilmSuggestion(val anchor: ContentDto, val order: FilmOrder?)

/** Здесь нет команд воспроизведения. Переход возможен только после явного выбора зрителя. */
interface FilmOrders {
    suspend fun find(film: ContentDto): FilmOrder?
    suspend fun suggest(query: String, results: List<ContentDto>): FilmSuggestion?
    suspend fun discover(film: ContentDto, model: AiModel?): FilmOrder?
    suspend fun saveOrder(order: FilmOrder)
    suspend fun watched(cycle: FilmCycle): Set<Int>
    suspend fun available(cycle: FilmCycle): Set<Int>
    suspend fun resolve(part: FilmPart): ContentDto?
}
