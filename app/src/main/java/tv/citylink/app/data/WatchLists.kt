package tv.citylink.app.data

import tv.citylink.app.data.api.dto.ContentDto

/** Каталожная ссылка. Год сериала и год отдельного сезона могут отличаться. */
data class ListTitle(
    val site: String,
    val sourceId: Int,
    val title: String,
    val year: Int,
    val kp: String = "",
    val season: Int? = null,
    val displayYear: Int = year,
    val note: String = "",
) {
    val label get() = if (season == null) title else "$title · Сезон $season"
    val key get() = Triple(site, sourceId, season)

    fun matches(card: ContentDto): Boolean {
        if (card.sourceSite != site || card.sourceId <= 0) return false
        if (year > 0 && card.year > 0 && year != card.year) return false
        if (kp.isNotBlank() && card.ratingKpId.isNotBlank()) return kp == card.ratingKpId
        return sourceId == card.sourceId && filmName(title) == filmName(card.title)
    }
}

fun ContentDto.listTitle(season: Int? = null) = ListTitle(sourceSite, sourceId, title, year,
    ratingKpId.takeIf { (it.toIntOrNull() ?: 0) > 0 }.orEmpty(), season)

fun FilmOrder.listTitles() = movies.map { ListTitle("video", it.sourceId, it.title, it.year, it.kp.toString()) }

data class WatchEntry(val id: Int, val item: ListTitle, val done: Boolean)

data class WatchList(val id: Int, val name: String, val entries: List<WatchEntry>, val lastId: Int? = null) {
    val completed get() = entries.count { it.done }
    fun next(id: Int): WatchEntry? {
        val index = entries.indexOfFirst { it.id == id }
        return if (index < 0) null else entries.getOrNull(index + 1)
    }

    /** Начинаем с последнего выбранного пункта, сохраняя произвольную точку старта. */
    val resume: WatchEntry? get() {
        val from = entries.indexOfFirst { it.id == lastId }.coerceAtLeast(0)
        return entries.asSequence().drop(from).firstOrNull { !it.done } ?: entries.firstOrNull { !it.done }
    }
}

interface WatchLists {
    suspend fun lists(): List<WatchList>
    suspend fun create(name: String, titles: List<ListTitle> = emptyList()): Int
    suspend fun rename(id: Int, name: String)
    suspend fun delete(id: Int)
    suspend fun add(id: Int, titles: List<ListTitle>): Int
    suspend fun remove(entryId: Int)
    suspend fun move(entryId: Int, to: Int)
    suspend fun note(entryId: Int, text: String)
    suspend fun setWatched(entryId: Int, done: Boolean)
    suspend fun start(entryId: Int)
    suspend fun open(item: ListTitle): ContentDto?
    suspend fun lookup(row: ImportRow): ListTitle?
    suspend fun search(query: String): List<ContentDto>
    suspend fun seasons(card: ContentDto): List<Int>
}

suspend fun WatchLists.containing(entryId: Int) = lists().firstOrNull { list -> list.entries.any { it.id == entryId } }
