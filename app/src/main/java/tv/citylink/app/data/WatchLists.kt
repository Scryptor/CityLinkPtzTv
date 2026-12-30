package tv.citylink.app.data

import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.WatchProgressDto

/** Каталожная ссылка. Год сериала и год отдельного сезона могут отличаться. */
data class ListTitle(
    val site: String,
    val sourceId: Int,
    val title: String,
    val year: Int,
    val kp: String = "",
    val season: Int? = null,
    val displayYear: Int = if (season == null || season == 1) year else 0,
    val note: String = "",
) {
    val label get() = when (season) {
        null -> title
        0 -> "$title · Дополнительно"
        else -> "$title · Сезон $season"
    }
    val key get() = Triple(site, sourceId, season)

    /** Ограничиваем сам набор серий, включая автопереход, голос и панель плеера. */
    fun scope(card: ContentDto): ContentDto? {
        if (!matches(card)) return null
        val selectedNumber = season ?: return card
        val selected = card.seasons.filter { it.seasonNum == selectedNumber && it.episodes.isNotEmpty() }
        if (selected.isEmpty()) return null
        val episodes = selected.flatMap { it.episodes }
        val progress = card.watchProgress?.takeIf { p -> episodes.any { it.id == p.episodeId } }
            ?: selected.firstNotNullOfOrNull { s -> s.latestProgress?.takeIf { p -> s.episodes.any { it.id == p.episodeId } } }
            ?: episodes.firstOrNull { it.positionSec > 0 }?.let {
                WatchProgressDto(card.id, it.id, it.positionSec, it.durationSec, seasonNum = selectedNumber, episodeNum = it.episodeNum)
            }
        return card.copy(seasons = selected, watchProgress = progress)
    }

    fun matches(card: ContentDto): Boolean {
        if (card.sourceSite != site || card.sourceId <= 0) return false
        if (year > 0 && card.year > 0 && year != card.year) return false
        if (kp.isNotBlank() && (card.ratingKpId.toIntOrNull() ?: 0) > 0) return kp == card.ratingKpId
        return sourceId == card.sourceId && filmName(title) == filmName(card.title)
    }
}

fun ContentDto.listTitle(season: Int? = null) = ListTitle(sourceSite, sourceId, title, year,
    ratingKpId.takeIf { (it.toIntOrNull() ?: 0) > 0 }.orEmpty(), season)

fun FilmOrder.listTitles() = movies.map { ListTitle("video", it.sourceId, it.title, it.year, it.kp.toString()) }

data class WatchEntry(val id: Int, val item: ListTitle, val done: Boolean, val imageHash: String = "")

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

data class WatchStep(
    val name: String,
    val number: Int,
    val total: Int,
    val current: WatchEntry,
    val next: WatchEntry?,
) {
    fun scope(card: ContentDto): ContentDto? = current.item.scope(card)
}

interface ListPlayback {
    suspend fun step(entryId: Int): WatchStep?
    suspend fun start(entryId: Int)
    suspend fun finish(entryId: Int)
    suspend fun resetSeason(contentId: Int, season: Int)
    suspend fun open(item: ListTitle): ContentDto?
}

interface WatchLists : ListPlayback {
    override suspend fun step(entryId: Int): WatchStep? {
        for (list in lists()) {
            val index = list.entries.indexOfFirst { it.id == entryId }
            if (index >= 0) return WatchStep(list.name, index + 1, list.entries.size, list.entries[index], list.next(entryId))
        }
        return null
    }

    suspend fun lists(): List<WatchList>
    suspend fun create(name: String, titles: List<ListTitle> = emptyList()): Int
    suspend fun rename(id: Int, name: String)
    suspend fun delete(id: Int)
    suspend fun add(id: Int, titles: List<ListTitle>): Int
    suspend fun remove(entryId: Int)
    suspend fun move(entryId: Int, to: Int)
    suspend fun note(entryId: Int, text: String)
    suspend fun setWatched(entryId: Int, done: Boolean)
    suspend fun lookup(row: ImportRow): ListTitle?
    suspend fun search(query: String, pages: Map<String, Int>? = null): SearchPage
    suspend fun seasons(card: ContentDto): List<Int>
}
