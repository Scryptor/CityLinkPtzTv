package tv.citylink.app.local

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tv.citylink.app.data.CatalogSection

/** Сайт-источник ↔ тип контента (зеркало models.SourceSite / ContentType). */
enum class Site(val key: String, val contentType: String) {
    VIDEO("video", "film"),
    SERIAL("serial", "series"),
    ANIME("anime", "anime"),
    MULT("mult", "cartoon");

    val host: String get() = "$key.karelia.pro"

    companion object {
        fun of(key: String): Site? = entries.firstOrNull { it.key == key }

        /** Поиск: тип задан — один сайт, иначе все (models.SitesForContentType). */
        fun forType(type: String?): List<Site> = entries.firstOrNull { it.contentType == type }?.let(::listOf) ?: entries

        /** Каталог: неизвестный тип → фильмы (siteForType). */
        fun catalogSite(type: String?): Site = entries.firstOrNull { it.contentType == type } ?: VIDEO
    }
}

/** karelia.pro отдаёт null/числа где попало — разбираем снисходительно. */
internal val KareliaJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
    explicitNulls = false
}

@Serializable
data class SourceVideo(
    val id: Int = 0,
    val title: String = "",
    val originalTitle: String = "",
    val description: String = "",
    val year: Int = 0,
    val imagePath: String = "",
    val kinopoiskIndex: Double = 0.0,
    val kinopoiskId: String = "",
    val imdbIndex: Double = 0.0,
    val has720: Boolean = false,
    val has1080: Boolean = false,
    val filesCount: Int = 0,
    val commentsCount: Int? = null,
    val localVotesCount: Int? = null,
    val genresCache: List<SourceGenre> = emptyList(),
    val countriesCache: List<SourceCountry> = emptyList(),
    val updateTime: SourceTime? = null,
)

@Serializable
data class SourceTime(val date: String = "")

@Serializable
data class SourceGenre(val id: Int = 0, val title: String = "")

@Serializable
data class SourceCountry(val id: Int = 0, val title: String = "", val code: String = "")

@Serializable
data class SearchResponse(
    val videos: List<SourceVideo> = emptyList(),
    val isLastPage: Boolean? = null,
    @SerialName("videos_count") val videosCount: Int = 0,
    val nextPageUrl: String? = null,
) {
    fun hasMore(page: Int): Boolean {
        if (videos.isEmpty()) return false
        if (isLastPage != null) return !isLastPage
        return !nextPageUrl.isNullOrBlank() || videosCount > page * PAGE_SIZE
    }
}

internal const val PAGE_SIZE = 20
internal const val FEED_SIZE = 50

@Serializable
data class CatalogResponse(
    val videos: List<SourceVideo> = emptyList(),
    val isLastPage: Boolean = false,
    @SerialName("videos_count") val videosCount: Int = 0,
)

@Serializable
data class VideoResponse(val video: SourceVideo = SourceVideo())

@Serializable
internal data class VideoCycleResponse(
    val video: SourceVideo = SourceVideo(),
    val moviecycles: List<MovieCycle> = emptyList(),
)

@Serializable
internal data class MovieCycle(val id: Int = 0, val title: String = "")

@Serializable
data class FilelistResponse(val data: List<FilelistSeason> = emptyList())

@Serializable
data class FilelistSeason(
    val season: Int = 0,
    val title: String = "",
    val files: List<FilelistFile> = emptyList(),
)

@Serializable
data class FilelistFile(
    val id: Int = 0,
    val filename: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    val converted: Boolean = false,
    val convertedUrl: String = "",
    val translation: String = "",
    val qualityTypeString: String = "",
    val sizeText: String = "",
    val title: String = "",
)

/** Параметры каталога karelia.pro (scraper.CatalogParams). */
data class CatalogParams(
    val page: Int = 1,
    val genres: String = "",
    val yearFrom: Int = 0,
    val yearTo: Int = 0,
    val kpFrom: Double = 0.0,
    val kpTo: Double = 0.0,
    val quality: String = "",
    val sorting: String = "",
    val section: CatalogSection = CatalogSection.CATALOG,
    val country: Int = 0,
    val ascending: Boolean = false,
)

/** `/uploads/images/{hash}.jpg` → `{hash}.jpg` (scraper.ExtractImageHash). */
fun extractImageHash(imagePath: String): String {
    val prefix = "/uploads/images/"
    return if (imagePath.length > prefix.length) imagePath.substring(prefix.length) else imagePath
}
