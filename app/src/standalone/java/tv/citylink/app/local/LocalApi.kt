package tv.citylink.app.local

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerializationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response
import tv.citylink.app.data.CatalogSection
import tv.citylink.app.data.DiscoverySource
import tv.citylink.app.data.SearchPage
import tv.citylink.app.data.ProgressLookup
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
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.domain.EpisodeLogic
import tv.citylink.app.domain.ProgressLogic
import tv.citylink.app.local.ContentQueries.COLS
import tv.citylink.app.local.ContentQueries.NCOLS
import tv.citylink.app.local.ContentQueries.content
import tv.citylink.app.local.ContentQueries.detail
import tv.citylink.app.local.ContentQueries.latestProgress
import tv.citylink.app.local.ContentQueries.withGenres
import java.io.IOException

/**
 * «Сервер» в процессе приложения: тот же [CityLinkApi], что у Retrofit, но поверх локальной
 * SQLite и karelia.pro. Логика — 1:1 с internal/api/handlers_*.go.
 * Наружу летят только исключения, которые понимает `runCatchingApi`.
 */
class LocalApi(
    private val db: LocalDb,
    private val sync: SyncEngine,
    private val karelia: KareliaClient,
    private val clock: Clock,
) : CityLinkApi, ProgressLookup, DiscoverySource {

    // ---- watch (handlers_watch.go) ----

    override suspend fun progressFor(contentIds: List<Int>): Map<Int, WatchProgressDto> = guard {
        db.read { latestProgress(contentIds) }
    }

    override suspend fun continueWatching(): ItemsResponse = guard {
        db.read {
            val items = query(
                """SELECT $COLS, wp.episode_id, wp.position_sec, wp.duration_sec,
                          COALESCE(e.season_num, 0), COALESCE(e.episode_num, 0)
                   FROM (SELECT *, ROW_NUMBER() OVER (PARTITION BY content_id ORDER BY watched_at DESC, id DESC) AS rn
                         FROM watch_progress WHERE completed = 0) wp
                   JOIN content c ON c.id = wp.content_id
                   LEFT JOIN episodes e ON e.id = wp.episode_id
                   WHERE wp.rn = 1
                   ORDER BY wp.watched_at DESC LIMIT 20""",
            ) { r ->
                content(r).copy(
                    watchProgress = tv.citylink.app.data.api.dto.WatchProgressDto(
                        contentId = r.int(0), episodeId = r.int(NCOLS), positionSec = r.int(NCOLS + 1),
                        durationSec = r.int(NCOLS + 2), seasonNum = r.int(NCOLS + 3), episodeNum = r.int(NCOLS + 4),
                    ),
                )
            }
            ItemsResponse(items = items)
        }
    }

    override suspend fun history(limit: Int): ItemsResponse = guard {
        val n = if (limit <= 0) 100 else limit.coerceAtMost(200)
        db.read {
            val items = query(
                """SELECT $COLS FROM (
                       SELECT content_id, MAX(watched_at) AS last_watched FROM watch_progress GROUP BY content_id
                   ) wp JOIN content c ON c.id = wp.content_id
                   ORDER BY wp.last_watched DESC LIMIT ?""", n,
            ) { content(it) }
            ItemsResponse(items = withGenres(items))
        }
    }

    override suspend fun saveProgress(body: ProgressRequest): StatusResponse = guard {
        val completed = body.filmCompleted ?: ProgressLogic.isFinished(body.position, body.duration)
        val libraryStatus = db.write {
            exec(
                """INSERT INTO watch_progress (content_id, episode_id, position_sec, duration_sec, completed, watched_at)
                   VALUES (?, ?, ?, ?, ?, ?)
                   ON CONFLICT (content_id, episode_id) DO UPDATE SET
                       position_sec = excluded.position_sec, duration_sec = excluded.duration_sec,
                       completed = excluded.completed, watched_at = excluded.watched_at""",
                body.contentId, body.episodeId, body.position, body.duration, completed, clock.now(),
            )
            // Авто-статус «Смотрю»; ручной статус (manual) не трогаем, но время активности обновляем.
            val now = clock.now()
            exec(
                """INSERT INTO user_library (content_id, status, manual, added_at, updated_at)
                   VALUES (?, 'watching', 0, ?, ?)
                   ON CONFLICT (content_id) DO UPDATE SET
                       status = CASE WHEN user_library.manual OR
                           (user_library.status='completed' AND EXISTS (
                               SELECT 1 FROM episodes e WHERE e.id=? AND e.season_num=0
                               AND EXISTS (SELECT 1 FROM episodes r WHERE r.content_id=e.content_id AND r.season_num>0)
                           )) THEN user_library.status ELSE 'watching' END,
                       updated_at = excluded.updated_at""",
                body.contentId, now, now, body.episodeId,
            )
            if (completed) onEpisodeCompleted(body.contentId, body.episodeId)
            // В карточке нет признака manual. Возвращаем фактический статус фильма после записи.
            if (body.filmCompleted != null) {
                one("SELECT status FROM user_library WHERE content_id = ?", body.contentId) { it.str(0) }
            } else null
        }
        StatusResponse("ok", libraryStatus)
    }

    private fun Tx.onEpisodeCompleted(contentId: Int, episodeId: Int) {
        exec(
            "INSERT OR IGNORE INTO episodes_watched (content_id, episode_id, watched_at) VALUES (?, ?, ?)",
            contentId, episodeId, clock.now(),
        )
        // В S0 несколько выпусков могут иметь один и тот же номер, включая 0.
        // Сравнение (сезон, номер) пропускало их все и переносило зрителя в S1.
        if (int("""SELECT 1 FROM episodes e JOIN content c ON c.id=e.content_id
                   WHERE e.id=? AND e.season_num=0 AND c.content_type!='film'""", episodeId) == 1) {
            val card = detail(contentId) ?: return
            val next = EpisodeLogic.nextUnwatched(card, episodeId)
            if (next != null) {
                exec(
                    """INSERT INTO watch_progress (content_id, episode_id, position_sec, duration_sec, completed, watched_at)
                       VALUES (?, ?, 0, 0, 0, ?)
                       ON CONFLICT (content_id, episode_id) DO UPDATE SET watched_at = excluded.watched_at""",
                    contentId, next.id, clock.now(),
                )
                return
            }
            if (!EpisodeLogic.endsStory(card, episodeId)) return
        }
        val lastId = long(
            """SELECT e.id FROM episodes e JOIN seasons s ON s.id = e.season_id
               WHERE s.content_id = ? ORDER BY e.season_num DESC, e.episode_num DESC, e.id DESC LIMIT 1""",
            contentId,
        )
        // Досмотр любой версии завершает фильм. Другую озвучку нельзя ставить в «Продолжить».
        if (lastId == episodeId.toLong() || int("SELECT content_type='film' FROM content WHERE id = ?", contentId) == 1) {
            exec("UPDATE watch_progress SET completed = 1 WHERE content_id = ? AND completed = 0", contentId)
            exec(
                "UPDATE user_library SET status = 'completed', updated_at = ? WHERE content_id = ? AND manual = 0",
                clock.now(), contentId,
            )
        } else {
            // Следующая непросмотренная серия становится записью «Продолжить» (позиция 0).
            exec(
                """INSERT INTO watch_progress (content_id, episode_id, position_sec, duration_sec, completed, watched_at)
                   SELECT ?1, e.id, 0, 0, 0, ?3
                   FROM episodes e
                   WHERE e.content_id = ?1
                     AND (e.season_num, e.episode_num) > (SELECT season_num, episode_num FROM episodes WHERE id = ?2)
                     AND NOT EXISTS (SELECT 1 FROM episodes_watched ew WHERE ew.content_id = ?1 AND ew.episode_id = e.id)
                   ORDER BY e.season_num, e.episode_num, e.id
                   LIMIT 1
                   ON CONFLICT (content_id, episode_id) DO UPDATE SET watched_at = excluded.watched_at""",
                contentId, episodeId, clock.now(),
            )
        }
    }

    override suspend fun dismissContinue(contentId: Int): StatusResponse = guard {
        db.read { exec("DELETE FROM watch_progress WHERE content_id = ? AND completed = 0", contentId) }
        StatusResponse("ok")
    }

    override suspend fun syncUpdates(): StatusResponse = guard {
        if (!sync.launchUpdates()) throw httpError(429, "Sync already in progress")
        StatusResponse("sync started")
    }

    // ---- content (handlers_content.go) ----

    override suspend fun updates(page: Int): ItemsResponse = guard {
        val p = page.coerceAtLeast(1)
        db.read {
            val items = query(
                """SELECT $COLS FROM update_feed f JOIN content c ON c.id = f.content_id
                   ORDER BY f.changed_at DESC, f.position, c.source_site, c.id LIMIT ? OFFSET ?""",
                PAGE_SIZE, (p - 1) * PAGE_SIZE,
            ) { content(it) }
            ItemsResponse(items = withGenres(items), page = p)
        }
    }

    override suspend fun content(id: Int): ContentDto = guard {
        // При первом открытии старого кеша запрашиваем подписи. При ошибке сети
        // остаются доступны прежние файлы и прогресс. Остальной кеш обновляем фоном.
        if (sync.hasFileMetadata(id)) sync.onDemandInBackground(id) else sync.onDemand(id)
        db.read { detail(id) } ?: throw httpError(404, "Content not found")
    }

    override suspend fun refresh(id: Int): ContentDto = guard {
        sync.refresh(id)
        db.read { detail(id) } ?: throw httpError(404, "Content not found")
    }

    override suspend fun resolve(item: ContentDto): ContentDto = guard {
        val site = Site.of(item.sourceSite)
        if (site == null || item.sourceId == 0) throw httpError(400, "sourceSite and sourceId required")
        val id = db.write {
            // Карточка из кеша поиска/подборки может быть старее уже загруженных подробностей.
            one("SELECT id FROM content WHERE source_site = ? AND source_id = ?", site.key, item.sourceId) { it.int(0) }
                ?: upsertCard(site, item, clock.now())
        }
        sync.onDemand(id)
        db.read { detail(id) } ?: throw httpError(500, "Database error")
    }

    override suspend fun search(q: String, type: String?): ItemsResponse {
        val page = searchPage(q, type, null)
        return ItemsResponse(items = page.items, isLastPage = page.next.isEmpty())
    }

    override suspend fun searchPage(query: String, type: String?, pages: Map<String, Int>?): SearchPage = guard {
        if (query.isBlank()) return@guard SearchPage(emptyList())
        val sites = Site.forType(type).filter { pages == null || it.key in pages }
        if (sites.isEmpty()) return@guard SearchPage(emptyList())
        val results = coroutineScope {
            sites.map { site ->
                async {
                    val number = pages?.get(site.key) ?: 1
                    val response = try {
                        karelia.search(site, query, number)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "search $site: ${e.javaClass.simpleName}")
                        null
                    }
                    Triple(site, number, response)
                }
            }.awaitAll()
        }
        val next = mutableMapOf<String, Int>()
        val items = results.flatMap { (site, number, response) ->
            // Ошибка одного раздела не прячет остальные и не сдвигает его страницу.
            when {
                response == null -> next[site.key] = number
                response.hasMore(number) -> next[site.key] = number + 1
            }
            response?.videos.orEmpty().filter { it.id > 0 }.map { it.toCard(site) }
        }
        if (items.isEmpty() && results.any { it.third == null }) throw IOException("karelia.pro unavailable")
        SearchPage(items.distinctBy { it.sourceSite to it.sourceId }, next)
    }

    override suspend fun catalogGenres(type: String): List<GenreDto> = guard {
        karelia.portalGenres(Site.catalogSite(type))
            .filter { it.id > 0 && it.title.isNotBlank() }
            .distinctBy { it.id }
            .map { GenreDto(it.id, it.title.trim()) }
    }

    override suspend fun catalog(params: Map<String, String>): ItemsResponse = guard {
        val site = Site.catalogSite(params["type"])
        val page = params["page"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val resp = karelia.catalog(
            site,
            CatalogParams(
                page = page,
                genres = params["genres"].orEmpty(),
                yearFrom = params["yearFrom"]?.toIntOrNull() ?: 0,
                yearTo = params["yearTo"]?.toIntOrNull() ?: 0,
                kpFrom = params["kpFrom"]?.toDoubleOrNull() ?: 0.0,
                kpTo = params["kpTo"]?.toDoubleOrNull() ?: 0.0,
                quality = params["quality"].orEmpty(),
                country = params["country"]?.toIntOrNull() ?: 0,
                ascending = params["sortOrder"] == "asc",
                sorting = params["sorting"].orEmpty(),
                section = CatalogSection.entries.firstOrNull { it.key == params["section"] } ?: CatalogSection.CATALOG,
            ),
        )
        ItemsResponse(
            items = resp.videos.map { it.toCard(site) },
            page = page,
            pages = if (resp.videosCount > 0) (resp.videosCount + PAGE_SIZE - 1) / PAGE_SIZE else 0,
            total = resp.videosCount,
            isLastPage = resp.isLastPage,
        )
    }

    override suspend fun genres(): List<GenreDto> = guard {
        db.read { query("SELECT id, title FROM genres ORDER BY title") { GenreDto(it.int(0), it.str(1)) } }
    }

    // ---- player (handlers_player.go) ----

    /** Прокси нет: `url` пуст, плеер играет `directUrl`. */
    override suspend fun stream(episodeId: Int): StreamResponse = guard {
        val hls = db.read { one("SELECT hls_url FROM episodes WHERE id = ?", episodeId) { it.str(0) } }
            ?: throw httpError(404, "Episode not found")
        if (hls.isEmpty()) throw httpError(404, "No stream URL available")
        StreamResponse(url = "", directUrl = hls)
    }

    // ---- library (handlers_library.go) ----

    override suspend fun library(status: String?, newEpisodes: Int?, page: Int): LibraryResponse = guard {
        val p = page.coerceAtLeast(1)
        val newOnly = newEpisodes == 1
        db.read {
            val counts = one(
                """SELECT COUNT(*),
                          SUM(status = 'watching'), SUM(status = 'planned'),
                          SUM(status = 'completed'), SUM(status = 'dropped')
                   FROM user_library""",
            ) { r ->
                mapOf(
                    "all" to r.int(0), "watching" to r.int(1), "planned" to r.int(2),
                    "completed" to r.int(3), "dropped" to r.int(4),
                )
            }.orEmpty()
            val newEp = "MAX(0, c.files_count - COALESCE(ew.cnt, 0))"
            val from = """FROM user_library ul
                JOIN content c ON c.id = ul.content_id
                LEFT JOIN (SELECT content_id, COUNT(*) AS cnt FROM episodes_watched GROUP BY content_id) ew ON ew.content_id = c.id"""
            val newWhere = "ul.status = 'watching' AND c.content_type != 'film' AND $newEp > 0"
            val newCount = int("SELECT COUNT(*) $from WHERE $newWhere")

            val where = if (newOnly) newWhere else "(?1 = '' OR ul.status = ?1)"
            val args = if (newOnly) arrayOf<Any?>() else arrayOf<Any?>(status.orEmpty())
            val total = int("SELECT COUNT(*) $from WHERE $where", *args)
            val rows = query(
                "SELECT $COLS, ul.status, ul.rating, $newEp $from WHERE $where ORDER BY ul.updated_at DESC LIMIT 20 OFFSET ${(p - 1) * 20}",
                *args,
            ) { r ->
                val c = content(r)
                c.copy(
                    libraryStatus = r.str(NCOLS),
                    libraryRating = r.intOrNull(NCOLS + 1),
                    newEpisodesCount = if (c.contentType != "film") r.int(NCOLS + 2) else 0,
                )
            }
            val wp = latestProgress(rows.map { it.id })
            LibraryResponse(
                items = withGenres(rows).map { c -> wp[c.id]?.let { c.copy(watchProgress = it) } ?: c },
                page = p,
                pages = (total + 19) / 20,
                counts = counts + ("newEpisodes" to newCount),
            )
        }
    }

    override suspend fun libraryUpsert(contentId: Int, body: LibraryUpsertRequest): StatusResponse = guard {
        val status = body.status.orEmpty()
        val hasStatus = status.isNotEmpty()
        val hasRating = body.rating != null
        val rating = body.rating?.takeIf { it > 0 }
        if (hasStatus && status !in STATUSES) throw httpError(400, "Invalid status")
        if (rating != null && rating > 10) throw httpError(400, "Invalid rating")
        db.read {
            val now = clock.now()
            // Новая запись без статуса — «Смотрю»; у существующей статус меняется только если прислан явно.
            exec(
                """INSERT INTO user_library (content_id, status, rating, manual, added_at, updated_at)
                   VALUES (?1, ?2, ?3, ?4, ?6, ?6)
                   ON CONFLICT (content_id) DO UPDATE SET
                       status = CASE WHEN ?4 THEN ?2 ELSE user_library.status END,
                       rating = CASE WHEN ?5 THEN ?3 ELSE user_library.rating END,
                       manual = CASE WHEN ?4 THEN 1 ELSE user_library.manual END,
                       updated_at = ?6""",
                contentId, status.ifEmpty { "watching" }, rating, hasStatus, hasRating, now,
            )
        }
        StatusResponse("ok")
    }

    override suspend fun libraryRemove(contentId: Int): StatusResponse = guard {
        db.read { exec("DELETE FROM user_library WHERE content_id = ?", contentId) }
        StatusResponse("ok")
    }

    // ---- skip segments (handlers_skip.go) ----

    override suspend fun skip(seasonId: Int): SkipSegmentDto = guard {
        db.read { skipRow(seasonId) } ?: SkipSegmentDto(seasonId = seasonId)
    }

    override suspend fun saveSkip(seasonId: Int, body: SkipSaveRequest): SkipSegmentDto = guard {
        if (body.introStartSec < 0 || body.introEndSec < 0 || body.outroOffsetSec < 0) {
            throw httpError(400, "Values must be >= 0")
        }
        if (body.introEndSec > 0 && body.introStartSec >= body.introEndSec) {
            throw httpError(400, "introStartSec must be less than introEndSec")
        }
        db.write {
            if (body.introStartSec == 0 && body.introEndSec == 0 && body.outroOffsetSec == 0) {
                exec("DELETE FROM skip_segments WHERE season_id = ?", seasonId)
                return@write SkipSegmentDto(seasonId = seasonId)
            }
            if (long("SELECT 1 FROM seasons WHERE id = ?", seasonId) == null) throw httpError(404, "Season not found")
            exec(
                """INSERT INTO skip_segments (season_id, intro_start_sec, intro_end_sec, outro_offset_sec, updated_at)
                   VALUES (?, ?, ?, ?, ?)
                   ON CONFLICT (season_id) DO UPDATE SET
                       intro_start_sec = excluded.intro_start_sec, intro_end_sec = excluded.intro_end_sec,
                       outro_offset_sec = excluded.outro_offset_sec, updated_at = excluded.updated_at""",
                seasonId, body.introStartSec, body.introEndSec, body.outroOffsetSec, clock.now(),
            )
            skipRow(seasonId) ?: SkipSegmentDto(seasonId = seasonId)
        }
    }

    private fun Tx.skipRow(seasonId: Int): SkipSegmentDto? = one(
        "SELECT id, season_id, intro_start_sec, intro_end_sec, outro_offset_sec FROM skip_segments WHERE season_id = ?",
        seasonId,
    ) { SkipSegmentDto(it.int(0), it.int(1), it.int(2), it.int(3), it.int(4)) }

    // ---- self-update ----

    /** GitHub Releases не использует API серверного клиента. */
    override suspend fun appVersion(): AppVersionDto = throw httpError(404, "No self-update")

    // ----

    /** Неожиданная ошибка (SQLite и пр.) → HTTP 500, а не падение приложения. */
    private suspend fun <T> guard(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: SerializationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "local api", e)
        throw httpError(500, e.message.orEmpty())
    }

    private companion object {
        const val TAG = "LocalApi"
        val STATUSES = setOf("watching", "planned", "completed", "dropped")
    }
}

internal fun httpError(code: Int, message: String): HttpException =
    HttpException(Response.error<Any>(code, message.toResponseBody("text/plain".toMediaType())))
