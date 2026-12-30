package tv.citylink.app.data.api.dto

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * Зеркало models.Content / models.SearchResult (Go). У результатов каталога
 * и поиска `id == 0` — тайтл ещё не в БД, открывается через resolve.
 */
@Immutable
@Serializable
data class ContentDto(
    val id: Int = 0,
    val sourceSite: String = "",
    val sourceId: Int = 0,
    val title: String = "",
    val originalTitle: String = "",
    val description: String = "",
    val contentType: String = "",
    val year: Int = 0,
    val ratingKp: Double = 0.0,
    val ratingKpId: String = "",
    val ratingImdb: Double = 0.0,
    val imageHash: String = "",
    val has720: Boolean = false,
    val has1080: Boolean = false,
    val filesCount: Int = 0,
    val genres: List<GenreDto> = emptyList(),
    val countries: List<CountryDto> = emptyList(),
    val seasons: List<SeasonDto> = emptyList(),
    val watchProgress: WatchProgressDto? = null,
    val libraryStatus: String = "",
    val libraryRating: Int? = null,
    val newEpisodesCount: Int = 0,
    val commentsCount: Int? = null,
    val likesCount: Int? = null,
) {
    val isFilm: Boolean get() = contentType == "film"
}

@Immutable
@Serializable
data class SeasonDto(
    val id: Int = 0,
    val contentId: Int = 0,
    val seasonNum: Int = 0,
    val title: String = "",
    val episodes: List<EpisodeDto> = emptyList(),
    val skipSegment: SkipSegmentDto? = null,
    /** Локальная позиция конкретного сезона. Не меняет протокол сервера. */
    @kotlinx.serialization.Transient val latestProgress: WatchProgressDto? = null,
) {
    /** У нескольких папок S0 одна запись сезона в БД, но разные списки файлов. */
    val folderIndex: Int get() = episodes.firstOrNull()?.folderIndex ?: 0
}

@Immutable
@Serializable
data class EpisodeDto(
    val id: Int = 0,
    val contentId: Int = 0,
    val seasonId: Int = 0,
    val sourceFileId: Int = 0,
    val seasonNum: Int = 0,
    val episodeNum: Int = 0,
    val title: String = "",
    val quality: String = "",
    val translation: String = "",
    val hlsUrl: String = "",
    val fileSize: String = "",
    val watched: Boolean = false,
    val positionSec: Int = 0,
    val durationSec: Int = 0,
    /** Исходное title Ситилинка отдельно от имени файла в поле title старого протокола. */
    @kotlinx.serialization.Transient val sourceTitle: String = "",
    @kotlinx.serialization.Transient val folderIndex: Int = 0,
)

@Immutable
@Serializable
data class SkipSegmentDto(
    val id: Int = 0,
    val seasonId: Int = 0,
    val introStartSec: Int = 0,
    val introEndSec: Int = 0,
    val outroOffsetSec: Int = 0,
)

@Immutable
@Serializable
data class WatchProgressDto(
    val contentId: Int = 0,
    val episodeId: Int = 0,
    val positionSec: Int = 0,
    val durationSec: Int = 0,
    val completed: Boolean = false,
    val seasonNum: Int = 0,
    val episodeNum: Int = 0,
)

@Immutable
@Serializable
data class GenreDto(val id: Int = 0, val title: String = "")

@Immutable
@Serializable
data class CountryDto(val id: Int = 0, val title: String = "", val code: String = "")
