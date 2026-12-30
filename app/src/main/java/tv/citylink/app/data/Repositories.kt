package tv.citylink.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emptyFlow
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.data.api.dto.LibraryResponse
import tv.citylink.app.data.api.dto.LibraryUpsertRequest
import tv.citylink.app.data.api.dto.ProgressRequest
import tv.citylink.app.data.api.dto.SkipSaveRequest
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.StreamResponse
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.domain.EpisodeLogic

data class ProgressEvent(
    val contentId: Int,
    val episodeId: Int,
    val positionSec: Int,
    val durationSec: Int,
    val filmCompleted: Boolean? = null,
    val libraryStatus: String? = null,
)

/** В локальной БД можно выбрать прогресс сразу для нужных тайтлов, вне лимита главной. */
interface ProgressLookup {
    suspend fun progressFor(contentIds: List<Int>): Map<Int, WatchProgressDto>
}

class WatchRepository(private val api: CityLinkApi) {
    private val _events = MutableSharedFlow<ProgressEvent>(extraBufferCapacity = 16)

    /** Сохранённый прогресс — Detail/Главная обновляются без перезапроса. */
    val events: SharedFlow<ProgressEvent> = _events

    suspend fun continueWatching(): Result<List<ContentDto>> = runCatchingApi { api.continueWatching().items }

    suspend fun progressFor(contentIds: List<Int>): Map<Int, WatchProgressDto> {
        if (contentIds.isEmpty()) return emptyMap()
        return runCatchingApi {
            if (api is ProgressLookup) api.progressFor(contentIds)
            else api.continueWatching().items.filter { it.id in contentIds }.mapNotNull { item ->
                item.watchProgress?.let { item.id to it }
            }.toMap()
        }.getOrNull().orEmpty()
    }

    suspend fun history(limit: Int = 100): Result<List<ContentDto>> = runCatchingApi { api.history(limit).items }
    suspend fun dismiss(contentId: Int): Result<Unit> = runCatchingApi { api.dismissContinue(contentId); Unit }
    suspend fun stream(episodeId: Int): Result<StreamResponse> = runCatchingApi { api.stream(episodeId) }

    suspend fun saveProgress(
        contentId: Int,
        episodeId: Int,
        positionSec: Int,
        durationSec: Int,
        filmCompleted: Boolean? = null,
    ): Result<Unit> = runCatchingApi {
        val saved = api.saveProgress(ProgressRequest(contentId, episodeId, positionSec, durationSec, filmCompleted))
        _events.tryEmit(ProgressEvent(contentId, episodeId, positionSec, durationSec, filmCompleted, saved.libraryStatus))
        Unit
    }
}

class ContentRepository(
    private val api: CityLinkApi,
    /** Фоновая синхронизация (автономный режим) принесла новые данные. */
    val dataChanged: Flow<Unit> = emptyFlow(),
) {
    suspend fun detail(id: Int): Result<ContentDto> = runCatchingApi { EpisodeLogic.inDisplayOrder(api.content(id)) }
    suspend fun resolve(item: ContentDto): Result<ContentDto> = runCatchingApi { EpisodeLogic.inDisplayOrder(api.resolve(item)) }
    suspend fun refresh(id: Int): Result<ContentDto> = runCatchingApi { EpisodeLogic.inDisplayOrder(api.refresh(id)) }
    suspend fun updates(page: Int): Result<List<ContentDto>> = runCatchingApi { api.updates(page).items }

    /** `true` — запущена, `false` — уже идёт (429). */
    suspend fun syncNow(): Result<Boolean> = when (val r = runCatchingApi { api.syncUpdates() }) {
        is Result.Ok -> Result.Ok(true)
        is Result.Err -> if (r.code == 429) Result.Ok(false) else r
    }
}

class SearchRepository(private val api: CityLinkApi) {
    suspend fun search(q: String, type: String, pages: Map<String, Int>? = null): Result<SearchPage> =
        runCatchingApi {
            val filter = type.ifEmpty { null }
            if (api is DiscoverySource) api.searchPage(q, filter, pages)
            else SearchPage(api.search(q, filter).items)
        }
}

data class CatalogFilter(
    val type: String = "film",
    val sorting: String = "",
    val genres: String = "",
    val yearFrom: Int = 0,
    val yearTo: Int = 0,
    val kpFrom: Double = 0.0,
    val quality: String = "",
    val section: CatalogSection = CatalogSection.CATALOG,
    val country: Int = 0,
    val kpTo: Double = 0.0,
    val ascending: Boolean = false,
    // У провайдера есть только включение. Исключения не меняют запрос и ключ кеша исходной страницы.
    val excludedGenres: Set<Int> = emptySet(),
) {
    val includedGenres = genres.split(',').mapNotNull(String::toIntOrNull)
    val hasGenreFilter get() = includedGenres.isNotEmpty() || excludedGenres.isNotEmpty()

    fun toQuery(page: Int): Map<String, String> = buildMap {
        put("type", type)
        if (section != CatalogSection.CATALOG) {
            put("section", section.key)
        } else {
            if (sorting.isNotEmpty() || ascending) put("sorting", sorting.ifEmpty { "created" })
            if (ascending) put("sortOrder", "asc")
        }
        if (country != 0) put("country", country.toString())
        if (genres.isNotEmpty()) put("genres", genres)
        if (yearFrom > 0) put("yearFrom", yearFrom.toString())
        if (yearTo > 0) put("yearTo", yearTo.toString())
        if (kpFrom > 0) put("kpFrom", if (kpFrom % 1.0 == 0.0) kpFrom.toInt().toString() else kpFrom.toString())
        if (kpTo > 0) put("kpTo", kpTo.toInt().toString())
        if (quality.isNotEmpty()) put("quality", quality)
        put("page", page.toString())
    }
}

/** Каталог — прокси к karelia.pro; LRU-кеш в памяти (как 90-секундный кеш сервера). */
class CatalogRepository(
    private val api: CityLinkApi,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val hasSections: Boolean get() = api is DiscoverySource
    private val genresByType = mutableMapOf<String, List<Pair<Int, String>>>()

    suspend fun genres(type: String): List<Pair<Int, String>> {
        if (api !is DiscoverySource) return emptyList()
        synchronized(genresByType) { genresByType[type]?.let { return it } }
        val choices = runCatchingApi { api.catalogGenres(type) }.getOrNull().orEmpty().map { it.id to it.title }
        if (choices.isNotEmpty()) synchronized(genresByType) { genresByType[type] = choices }
        return choices
    }

    private val cache = object : LinkedHashMap<Map<String, String>, Pair<Long, ItemsResponse>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Map<String, String>, Pair<Long, ItemsResponse>>) = size > 32
    }

    private fun cached(key: Map<String, String>): ItemsResponse? = synchronized(cache) {
        cache[key]?.takeIf { (at, _) -> now() - at < TTL_MS }?.second
    }

    // Перед исключением жанр был включён. Его пересечение с остальными условиями
    // часто уже есть в кеше. Для нескольких исключений суммы пересекались бы.
    internal fun cachedExcludedCount(filter: CatalogFilter): Int? {
        val id = filter.excludedGenres.singleOrNull() ?: return null
        val required = (filter.includedGenres + id).sorted().joinToString(",")
        val first = cached(filter.copy(genres = required).toQuery(1)) ?: return null
        return first.total.takeIf { it > 0 } ?: first.items.size.takeIf { first.isLastPage }
    }

    suspend fun page(filter: CatalogFilter, page: Int): Result<ItemsResponse> {
        val key = filter.toQuery(page)
        cached(key)?.let { return Result.Ok(it) }
        val r = runCatchingApi { api.catalog(key) }
        if (r is Result.Ok) synchronized(cache) { cache[key] = now() to r.value }
        return r
    }

    private companion object { const val TTL_MS = 90_000L }
}

enum class LibraryTab(val status: String, val newEpisodes: Boolean, val countKey: String, val label: String) {
    ALL("", false, "all", "Все"),
    WATCHING("watching", false, "watching", "Смотрю"),
    NEW("", true, "newEpisodes", "Новые серии"),
    PLANNED("planned", false, "planned", "Запланировано"),
    COMPLETED("completed", false, "completed", "Просмотрено"),
    DROPPED("dropped", false, "dropped", "Брошено"),
}

class LibraryRepository(private val api: CityLinkApi) {
    private val _changes = MutableSharedFlow<Int>(extraBufferCapacity = 16)

    /** contentId, у которого поменялся статус/оценка. */
    val changes: SharedFlow<Int> = _changes

    suspend fun list(tab: LibraryTab, page: Int): Result<LibraryResponse> = runCatchingApi {
        api.library(tab.status.ifEmpty { null }, if (tab.newEpisodes) 1 else null, page)
    }

    suspend fun setStatus(contentId: Int, status: String): Result<Unit> =
        upsert(contentId, LibraryUpsertRequest(status = status))

    /** 0 — снять оценку. */
    suspend fun setRating(contentId: Int, rating: Int): Result<Unit> =
        upsert(contentId, LibraryUpsertRequest(rating = rating))

    suspend fun remove(contentId: Int): Result<Unit> =
        runCatchingApi { api.libraryRemove(contentId); Unit }.also { if (it is Result.Ok) _changes.tryEmit(contentId) }

    private suspend fun upsert(contentId: Int, body: LibraryUpsertRequest): Result<Unit> =
        runCatchingApi { api.libraryUpsert(contentId, body); Unit }.also { if (it is Result.Ok) _changes.tryEmit(contentId) }
}

class SkipRepository(private val api: CityLinkApi) {
    suspend fun save(seasonId: Int, introStart: Int, introEnd: Int, outroOffset: Int): Result<SkipSegmentDto> =
        runCatchingApi { api.saveSkip(seasonId, SkipSaveRequest(introStart, introEnd, outroOffset)) }
}
