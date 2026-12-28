package tv.citylink.app.ui.nav

import kotlinx.serialization.Serializable

@Serializable data object Home
@Serializable data object Search
@Serializable data object Catalog
@Serializable data object Tv
@Serializable data object Cameras
@Serializable data class CameraWatch(val cameraId: String, val favouritesOnly: Boolean)
@Serializable data object Library
@Serializable data object Settings

/** id > 0 — тайтл в БД; иначе (результат поиска/каталога) — resolve по (sourceSite, sourceId). */
@Serializable
data class Detail(
    val id: Int = 0,
    val sourceSite: String = "",
    val sourceId: Int = 0,
    val searchQuery: String = "",
    val searchType: String = "",
    /** Зритель нажал «Смотреть» в предложении после окончания предыдущего фильма. */
    val playFilmKp: Int = 0,
    val listEntryId: Int = 0,
    val playListItem: Boolean = false,
)

@Serializable data class Player(val contentId: Int, val episodeId: Int, val listEntryId: Int = 0)
@Serializable data class TvWatch(val category: String, val url: String)
