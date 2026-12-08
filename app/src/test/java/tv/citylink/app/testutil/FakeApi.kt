package tv.citylink.app.testutil

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.AppVersionDto
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.data.api.dto.LibraryResponse
import tv.citylink.app.data.api.dto.LibraryUpsertRequest
import tv.citylink.app.data.api.dto.ProgressRequest
import tv.citylink.app.data.api.dto.SkipSaveRequest
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.StatusResponse
import tv.citylink.app.data.api.dto.StreamResponse
import java.io.IOException

fun down(): Nothing = throw IOException("down")

/** Подменяемые обработчики API; по умолчанию — «сервер недоступен». */
open class FakeApi : CityLinkApi {
    val calls = mutableListOf<String>()

    var onContinue: suspend () -> ItemsResponse = { down() }
    var onHistory: suspend (Int) -> ItemsResponse = { down() }
    var onUpdates: suspend (Int) -> ItemsResponse = { down() }
    var onContent: suspend (Int) -> ContentDto = { down() }
    var onResolve: suspend (ContentDto) -> ContentDto = { down() }
    var onRefresh: suspend (Int) -> ContentDto = { down() }
    var onSearch: suspend (String, String?) -> ItemsResponse = { _, _ -> down() }
    var onCatalog: suspend (Map<String, String>) -> ItemsResponse = { down() }
    var onStream: suspend (Int) -> StreamResponse = { down() }
    var onSaveProgress: suspend (ProgressRequest) -> StatusResponse = { StatusResponse("ok") }
    var onDismiss: suspend (Int) -> StatusResponse = { StatusResponse("ok") }
    var onLibrary: suspend (String?, Int?, Int) -> LibraryResponse = { _, _, _ -> down() }
    var onLibraryUpsert: suspend (Int, LibraryUpsertRequest) -> StatusResponse = { _, _ -> StatusResponse("ok") }
    var onLibraryRemove: suspend (Int) -> StatusResponse = { StatusResponse("ok") }
    var onSaveSkip: suspend (Int, SkipSaveRequest) -> SkipSegmentDto = { id, b ->
        SkipSegmentDto(seasonId = id, introStartSec = b.introStartSec, introEndSec = b.introEndSec, outroOffsetSec = b.outroOffsetSec)
    }
    var onSync: suspend () -> StatusResponse = { StatusResponse("sync started") }
    var onAppVersion: suspend () -> AppVersionDto = { down() }

    override suspend fun continueWatching() = onContinue().also { calls += "continue" }
    override suspend fun history(limit: Int) = onHistory(limit).also { calls += "history" }
    override suspend fun updates(page: Int) = onUpdates(page).also { calls += "updates:$page" }
    override suspend fun content(id: Int) = onContent(id).also { calls += "content:$id" }
    override suspend fun resolve(item: ContentDto) = onResolve(item).also { calls += "resolve" }
    override suspend fun refresh(id: Int) = onRefresh(id).also { calls += "refresh:$id" }
    override suspend fun search(q: String, type: String?) = onSearch(q, type).also { calls += "search:$q:$type" }
    override suspend fun catalog(params: Map<String, String>) = onCatalog(params).also { calls += "catalog:$params" }
    override suspend fun genres(): List<GenreDto> = emptyList()
    override suspend fun stream(episodeId: Int) = onStream(episodeId).also { calls += "stream:$episodeId" }
    override suspend fun saveProgress(body: ProgressRequest) = onSaveProgress(body).also { calls += "progress:${body.episodeId}:${body.position}" }
    override suspend fun dismissContinue(contentId: Int) = onDismiss(contentId).also { calls += "dismiss:$contentId" }
    override suspend fun library(status: String?, newEpisodes: Int?, page: Int) =
        onLibrary(status, newEpisodes, page).also { calls += "library:$status:$newEpisodes:$page" }
    override suspend fun libraryUpsert(contentId: Int, body: LibraryUpsertRequest) =
        onLibraryUpsert(contentId, body).also { calls += "upsert:$contentId:${body.status}:${body.rating}" }
    override suspend fun libraryRemove(contentId: Int) = onLibraryRemove(contentId).also { calls += "remove:$contentId" }
    override suspend fun skip(seasonId: Int) = SkipSegmentDto(seasonId = seasonId)
    override suspend fun saveSkip(seasonId: Int, body: SkipSaveRequest) =
        onSaveSkip(seasonId, body).also { calls += "skip:$seasonId:${body.introStartSec}:${body.introEndSec}:${body.outroOffsetSec}" }
    override suspend fun syncUpdates() = onSync().also { calls += "sync" }
    override suspend fun appVersion() = onAppVersion()
}

fun items(vararg ids: Int) = ItemsResponse(items = ids.map { ContentDto(id = it, title = "T$it", contentType = "series") })

/** Dispatchers.Main → тестовый диспетчер (viewModelScope). */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}
