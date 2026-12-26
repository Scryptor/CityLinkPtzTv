package tv.citylink.app.local

import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.CountryDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.WatchProgressDto

/** Чтение контента — порт handlers_content.go (contentSelectCols, getContent*, enrichContentFlags). */
internal object ContentQueries {
    /** 14 колонок, порядок как в contentSelectCols сервера. */
    const val COLS = """c.id, c.source_site, c.source_id, c.title, c.original_title, c.description,
        c.content_type, c.year, c.rating_kp, c.rating_imdb, c.image_hash, c.has_720, c.has_1080, c.files_count"""
    const val NCOLS = 14

    fun content(r: Row): ContentDto = ContentDto(
        id = r.int(0), sourceSite = r.str(1), sourceId = r.int(2), title = r.str(3),
        originalTitle = r.str(4), description = r.str(5), contentType = r.str(6), year = r.int(7),
        ratingKp = r.dbl(8), ratingImdb = r.dbl(9), imageHash = r.str(10),
        has720 = r.bool(11), has1080 = r.bool(12), filesCount = r.int(13),
    )

    /** Жанры для списка тайтлов одним запросом. */
    fun Tx.withGenres(items: List<ContentDto>): List<ContentDto> {
        if (items.isEmpty()) return items
        val ids = items.map { it.id }.distinct()
        val byContent = HashMap<Int, MutableList<GenreDto>>()
        query(
            """SELECT cg.content_id, g.id, g.title FROM genres g
               JOIN content_genres cg ON cg.genre_id = g.id
               WHERE cg.content_id IN (${placeholders(ids.size)}) ORDER BY g.title""",
            *ids.toTypedArray(),
        ) { byContent.getOrPut(it.int(0)) { ArrayList() }.add(GenreDto(it.int(1), it.str(2))) }
        return items.map { c -> byContent[c.id]?.let { c.copy(genres = it) } ?: c }
    }

    /** Полная карточка Detail: жанры, страны, сезоны с сериями/прогрессом/заставками, библиотека. */
    fun Tx.detail(id: Int): ContentDto? {
        val base = one("SELECT $COLS, c.rating_kp_id, c.comments_count, c.likes_count FROM content c WHERE c.id = ?", id) {
            content(it).copy(
                ratingKpId = it.str(NCOLS),
                commentsCount = it.intOrNull(NCOLS + 1),
                likesCount = it.intOrNull(NCOLS + 2),
            )
        } ?: return null
        val genres = query(
            """SELECT g.id, g.title FROM genres g JOIN content_genres cg ON cg.genre_id = g.id
               WHERE cg.content_id = ? ORDER BY g.title""", id,
        ) { GenreDto(it.int(0), it.str(1)) }
        val countries = query(
            """SELECT c.id, c.title, c.code FROM countries c JOIN content_countries cc ON cc.country_id = c.id
               WHERE cc.content_id = ? ORDER BY c.title""", id,
        ) { CountryDto(it.int(0), it.str(1), it.str(2)) }
        return flags(base.copy(genres = genres, countries = countries, seasons = seasons(id)))
    }

    private fun Tx.seasons(contentId: Int): List<SeasonDto> {
        val watched = query("SELECT episode_id FROM episodes_watched WHERE content_id = ?", contentId) { it.int(0) }.toHashSet()
        val progress = HashMap<Int, Pair<Int, Int>>()
        query(
            """SELECT episode_id, position_sec, duration_sec FROM watch_progress
               WHERE content_id = ? AND completed = 0 AND position_sec > 0 AND episode_id IS NOT NULL""", contentId,
        ) { progress[it.int(0)] = it.int(1) to it.int(2) }

        val episodes = HashMap<Int, MutableList<EpisodeDto>>()
        query(
            """SELECT id, content_id, season_id, source_file_id, season_num, episode_num,
                      title, quality, translation, hls_url, file_size
               FROM episodes WHERE content_id = ? ORDER BY season_id, episode_num, id""", contentId,
        ) { r ->
            val epId = r.int(0)
            val p = progress[epId]
            episodes.getOrPut(r.int(2)) { ArrayList() } += EpisodeDto(
                id = epId, contentId = r.int(1), seasonId = r.int(2), sourceFileId = r.int(3),
                seasonNum = r.int(4), episodeNum = r.int(5), title = r.str(6), quality = r.str(7),
                translation = r.str(8), hlsUrl = r.str(9), fileSize = r.str(10),
                watched = epId in watched, positionSec = p?.first ?: 0, durationSec = p?.second ?: 0,
            )
        }

        val skips = HashMap<Int, SkipSegmentDto>()
        query(
            """SELECT k.id, k.season_id, k.intro_start_sec, k.intro_end_sec, k.outro_offset_sec
               FROM skip_segments k JOIN seasons s ON s.id = k.season_id WHERE s.content_id = ?""", contentId,
        ) { skips[it.int(1)] = SkipSegmentDto(it.int(0), it.int(1), it.int(2), it.int(3), it.int(4)) }

        return query(
            "SELECT id, content_id, season_num, title FROM seasons WHERE content_id = ? ORDER BY season_num", contentId,
        ) { r ->
            val sid = r.int(0)
            SeasonDto(
                id = sid, contentId = r.int(1), seasonNum = r.int(2), title = r.str(3),
                episodes = episodes[sid].orEmpty(), skipSegment = skips[sid],
            )
        }
    }

    /** Статус/оценка библиотеки и последний незавершённый прогресс (enrichContentFlags). */
    private fun Tx.flags(c: ContentDto): ContentDto {
        val lib = one("SELECT status, rating FROM user_library WHERE content_id = ?", c.id) { it.str(0) to it.intOrNull(1) }
        val wp = latestProgress(listOf(c.id))[c.id]
        return c.copy(libraryStatus = lib?.first.orEmpty(), libraryRating = lib?.second, watchProgress = wp)
    }

    /** Последний незавершённый прогресс по каждому тайтлу (getWatchProgressForContents). */
    fun Tx.latestProgress(contentIds: List<Int>): Map<Int, WatchProgressDto> {
        if (contentIds.isEmpty()) return emptyMap()
        val out = HashMap<Int, WatchProgressDto>()
        query(
            """SELECT wp.content_id, wp.episode_id, wp.position_sec, wp.duration_sec,
                      COALESCE(e.season_num, 0), COALESCE(e.episode_num, 0)
               FROM (SELECT *, ROW_NUMBER() OVER (PARTITION BY content_id ORDER BY watched_at DESC, id DESC) AS rn
                     FROM watch_progress WHERE completed = 0 AND content_id IN (${placeholders(contentIds.size)})) wp
               LEFT JOIN episodes e ON e.id = wp.episode_id
               WHERE wp.rn = 1""",
            *contentIds.toTypedArray(),
        ) { r ->
            out[r.int(0)] = WatchProgressDto(
                contentId = r.int(0), episodeId = r.int(1), positionSec = r.int(2), durationSec = r.int(3),
                seasonNum = r.int(4), episodeNum = r.int(5),
            )
        }
        return out
    }
}
