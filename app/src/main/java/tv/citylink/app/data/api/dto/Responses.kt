package tv.citylink.app.data.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class ItemsResponse(
    val items: List<ContentDto> = emptyList(),
    val page: Int = 1,
    val pages: Int = 0,
    val total: Int = 0,
    val isLastPage: Boolean = false,
)

@Serializable
data class LibraryResponse(
    val items: List<ContentDto> = emptyList(),
    val page: Int = 1,
    val pages: Int = 0,
    val counts: Map<String, Int> = emptyMap(),
)

/** `url` — путь через HLS-прокси сервера, `directUrl` — исходный поток (пусто на старом сервере). */
@Serializable
data class StreamResponse(val url: String = "", val directUrl: String = "")

@Serializable
data class ProgressRequest(
    val contentId: Int,
    val episodeId: Int,
    val position: Int,
    val duration: Int,
    /** Решение плеера для фильма в автономном режиме. null оставляет обычный порог. */
    @kotlinx.serialization.Transient val filmCompleted: Boolean? = null,
)

@Serializable
data class LibraryUpsertRequest(val status: String? = null, val rating: Int? = null)

@Serializable
data class SkipSaveRequest(val introStartSec: Int, val introEndSec: Int, val outroOffsetSec: Int)

@Serializable
data class AppVersionDto(
    val versionCode: Int = 0,
    val versionName: String = "",
    val url: String = "",
    val sha256: String = "",
)

@Serializable
data class StatusResponse(
    val status: String = "",
    @kotlinx.serialization.Transient val libraryStatus: String? = null,
)
