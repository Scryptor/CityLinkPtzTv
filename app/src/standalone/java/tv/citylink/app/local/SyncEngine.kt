package tv.citylink.app.local

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Монотонные миллисекунды: две записи подряд не получат одинаковый `watched_at`. */
class Clock(val wall: () -> Long = System::currentTimeMillis) {
    private val last = AtomicLong()
    fun now(): Long = last.updateAndGet { maxOf(it + 1, wall()) }
}

/**
 * Синхронизация с karelia.pro — порт internal/scraper/scraper.go.
 * [bg] — фоновая лента обновлений, [interactive] — открытие/обновление тайтла.
 */
class SyncEngine(
    private val db: LocalDb,
    private val bg: KareliaClient,
    private val interactive: KareliaClient,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val _changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Порция данных записана — главная подмешивает новое. */
    val changed: SharedFlow<Unit> = _changed

    private val running = AtomicBoolean(false)
    private val inflight: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    sealed interface Outcome {
        data object Busy : Outcome
        data class Done(val sitesOk: Int) : Outcome
    }

    /** Ручной запуск («Синхронизировать»): `false` — уже идёт. */
    fun launchUpdates(): Boolean {
        if (!running.compareAndSet(false, true)) return false
        scope.launch { try { runUpdates() } finally { running.set(false) } }
        return true
    }

    /** Синхронизация ленты обновлений всех сайтов (SyncUpdates). */
    suspend fun syncUpdates(): Outcome {
        if (!running.compareAndSet(false, true)) return Outcome.Busy
        return try { runUpdates() } finally { running.set(false) }
    }

    suspend fun lastSyncAt(): Long = db.read { long("SELECT CAST(value AS INTEGER) FROM meta WHERE key = 'last_sync'") } ?: 0L

    /**
     * Фаза 1 — метаданные со страниц обновлений (сайты параллельно, у каждого своя очередь
     * rate-limit) → [changed]. Фаза 2 — эпизоды новых/устаревших тайтлов → [changed].
     */
    private suspend fun runUpdates(): Outcome = coroutineScope {
        val perSite = Site.entries.map { site -> async { site to fetchAndUpsert(site) } }.awaitAll()
        val ok = perSite.count { it.second != null }
        if (ok > 0) _changed.tryEmit(Unit)

        perSite.map { (site, stale) ->
            async {
                stale.orEmpty().forEach { (contentId, sourceId) ->
                    logErrors("filelist $site/$sourceId") { syncFilelist(bg, site, sourceId, contentId) }
                }
            }
        }.awaitAll()

        if (ok > 0) {
            val now = clock.now()
            db.read { exec("INSERT INTO meta (key, value) VALUES ('last_sync', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", now.toString()) }
            _changed.tryEmit(Unit)
        }
        Outcome.Done(ok)
    }

    /** Страница обновлений сайта → upsert метаданных. Возвращает (contentId, sourceId) тех, кому нужны эпизоды; null — сайт недоступен. */
    private suspend fun fetchAndUpsert(site: Site): List<Pair<Int, Int>>? {
        val items = try {
            bg.updates(site)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "updates $site: $e")
            return null
        }
        return db.write { items.mapNotNull { upsertFromUpdate(site, it)?.let { id -> id to it.id } } }
    }

    /** syncFromUpdate без filelist: свежее 6 ч — пропуск. */
    private fun Tx.upsertFromUpdate(site: Site, item: UpdateItem): Int? {
        val updatedAt = long("SELECT updated_at FROM content WHERE source_site = ? AND source_id = ?", site.key, item.id)
        val now = clock.now()
        if (updatedAt != null && now - updatedAt < FRESH_UPDATE_MS) return null
        val id = one(
            """INSERT INTO content (source_site, source_id, title, original_title, description, content_type,
                   rating_kp, rating_kp_id, image_hash, created_at, updated_at, comments_count, likes_count)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
               ON CONFLICT (source_site, source_id) DO UPDATE SET
                   title = excluded.title, original_title = excluded.original_title,
                   description = CASE WHEN excluded.description != '' THEN excluded.description ELSE content.description END,
                   rating_kp = CASE WHEN excluded.rating_kp > 0 THEN excluded.rating_kp ELSE content.rating_kp END,
                   rating_kp_id = CASE WHEN excluded.rating_kp_id != '' THEN excluded.rating_kp_id ELSE content.rating_kp_id END,
                   image_hash = CASE WHEN excluded.image_hash != '' THEN excluded.image_hash ELSE content.image_hash END,
                   comments_count = COALESCE(excluded.comments_count, content.comments_count),
                   likes_count = COALESCE(excluded.likes_count, content.likes_count),
                   updated_at = excluded.updated_at
               RETURNING id""",
            site.key, item.id, item.title, item.originalTitle, item.description, site.contentType,
            item.ratingKp, item.ratingKpId, item.imageHash, now, now,
            item.commentsCount, item.likesCount,
        ) { it.int(0) } ?: return null
        linkGenres(id, item.genres)
        return id
    }

    /** Сезоны и эпизоды тайтла (syncFilelist): сеть — вне транзакции, запись — одной транзакцией. */
    private suspend fun syncFilelist(client: KareliaClient, site: Site, videoId: Int, contentId: Int) {
        val fl = client.filelist(site, videoId)
        db.write {
            for (season in fl.data) {
                val seasonId = one(
                    """INSERT INTO seasons (content_id, season_num, title) VALUES (?, ?, ?)
                       ON CONFLICT (content_id, season_num) DO UPDATE SET title = excluded.title
                       RETURNING id""",
                    contentId, season.season, season.title,
                ) { it.int(0) } ?: continue
                // Дубли по id файла — побеждает последний (как в сервере).
                val files = LinkedHashMap<Int, FilelistFile>()
                season.files.filter { it.converted && it.convertedUrl.isNotEmpty() }.forEach { files[it.id] = it }
                for (f in files.values) {
                    exec(
                        """INSERT INTO episodes (content_id, season_id, source_file_id, season_num, episode_num,
                               title, quality, translation, hls_url, file_size)
                           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                           ON CONFLICT (content_id, source_file_id) DO UPDATE SET
                               hls_url = excluded.hls_url, quality = excluded.quality,
                               translation = excluded.translation, file_size = excluded.file_size
                           WHERE episodes.hls_url IS NOT excluded.hls_url OR episodes.quality IS NOT excluded.quality
                              OR episodes.translation IS NOT excluded.translation OR episodes.file_size IS NOT excluded.file_size""",
                        contentId, seasonId, f.id, f.season, f.episode,
                        f.filename, f.qualityTypeString, f.translation, f.convertedUrl, f.sizeText,
                    )
                }
            }
            // Иначе проверка «устарело» в onDemand будет вечно перекачивать тайтл.
            exec("UPDATE content SET updated_at = ? WHERE id = ?", clock.now(), contentId)
        }
    }

    suspend fun hasEpisodes(contentId: Int): Boolean =
        db.read { long("SELECT 1 FROM episodes WHERE content_id = ? LIMIT 1", contentId) != null }

    /** Detail при наличии эпизодов: ответ сразу, досинхронизация — фоном (stale-while-revalidate). */
    fun onDemandInBackground(contentId: Int) {
        scope.launch { onDemand(contentId) }
    }

    /**
     * Докачать эпизоды/метаданные при открытии тайтла (SyncVideoOnDemand).
     * Параллельные вызовы по одному тайтлу схлопываются; ошибки сети — в лог, Detail покажет, что есть.
     */
    suspend fun onDemand(contentId: Int) {
        if (!inflight.add(contentId)) return
        try {
            val st = db.read {
                one(
                    """SELECT c.source_site, c.source_id, c.updated_at, c.title, c.image_hash, c.description,
                              (SELECT COUNT(*) FROM content_countries WHERE content_id = c.id),
                              (SELECT COUNT(*) FROM episodes WHERE content_id = c.id)
                       FROM content c WHERE c.id = ?""", contentId,
                ) { r -> OnDemandState(Site.of(r.str(0)), r.int(1), r.long(2), r.str(3), r.str(4), r.str(5), r.int(6), r.int(7)) }
            } ?: return
            val site = st.site ?: return
            val needsMetadata = st.title.isEmpty() || st.imageHash.isEmpty() || st.description.isEmpty() || st.countries == 0
            val stale = clock.wall() - st.updatedAt >= ON_DEMAND_STALE_MS
            if (st.episodes > 0 && !stale && !needsMetadata) return

            if (st.episodes == 0 || stale) {
                logErrors("on-demand filelist $contentId") { syncFilelist(interactive, site, st.sourceId, contentId) }
            }
            if (needsMetadata) logErrors("enrich $contentId") { enrich(site, st.sourceId, contentId) }
        } finally {
            inflight.remove(contentId)
        }
    }

    /** «Обновить» на Detail: метаданные + эпизоды; ошибка сети пробрасывается в UI. */
    suspend fun refresh(contentId: Int) {
        val (site, sourceId) = db.read {
            one("SELECT source_site, source_id FROM content WHERE id = ?", contentId) { Site.of(it.str(0)) to it.int(1) }
        } ?: return
        site ?: return
        logErrors("enrich $contentId") { enrich(site, sourceId, contentId) }
        syncFilelist(interactive, site, sourceId, contentId)
    }

    /** enrichFromVideoDetail: пустые значения источника не затирают имеющиеся. */
    private suspend fun enrich(site: Site, sourceId: Int, contentId: Int) {
        val v = interactive.video(site, sourceId)
        db.write {
            exec(
                """UPDATE content SET
                       title = CASE WHEN ?2 != '' THEN ?2 ELSE title END,
                       original_title = CASE WHEN ?3 != '' THEN ?3 ELSE original_title END,
                       description = CASE WHEN ?4 != '' THEN ?4 ELSE description END,
                       year = CASE WHEN ?5 > 0 THEN ?5 ELSE year END,
                       rating_kp = CASE WHEN ?6 > 0 THEN ?6 ELSE rating_kp END,
                       rating_kp_id = CASE WHEN ?7 != '' THEN ?7 ELSE rating_kp_id END,
                       rating_imdb = CASE WHEN ?8 > 0 THEN ?8 ELSE rating_imdb END,
                       image_hash = CASE WHEN ?9 != '' THEN ?9 ELSE image_hash END,
                       has_720 = ?10 OR has_720,
                       has_1080 = ?11 OR has_1080,
                       files_count = CASE WHEN ?12 > 0 THEN ?12 ELSE files_count END,
                       comments_count = COALESCE(?13, comments_count),
                       likes_count = COALESCE(?14, likes_count)
                   WHERE id = ?1""",
                contentId, v.title, v.originalTitle, v.description, v.year, v.kinopoiskIndex, v.kinopoiskId,
                v.imdbIndex, extractImageHash(v.imagePath), v.has720, v.has1080, v.filesCount, v.commentsCount, v.localVotesCount,
            )
            linkGenres(contentId, v.genresCache.map { it.title })
            for (c in v.countriesCache) {
                if (c.title.isEmpty()) continue
                exec(
                    "INSERT INTO countries (title, code) VALUES (?, ?) ON CONFLICT (title) DO UPDATE SET code = excluded.code",
                    c.title, c.code,
                )
                exec(
                    "INSERT OR IGNORE INTO content_countries (content_id, country_id) SELECT ?, id FROM countries WHERE title = ?",
                    contentId, c.title,
                )
            }
        }
    }

    private data class OnDemandState(
        val site: Site?, val sourceId: Int, val updatedAt: Long,
        val title: String, val imageHash: String, val description: String,
        val countries: Int, val episodes: Int,
    )

    private suspend fun logErrors(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$what: $e")
        }
    }

    companion object {
        private const val TAG = "SyncEngine"
        const val FRESH_UPDATE_MS = 6 * 3_600_000L
        const val ON_DEMAND_STALE_MS = 3_600_000L
    }
}

/** Привязка жанров к тайтлу по названию (batchUpsertGenres). */
internal fun Tx.linkGenres(contentId: Int, titles: List<String>) {
    for (t in titles) {
        if (t.isEmpty()) continue
        exec("INSERT OR IGNORE INTO genres (title) VALUES (?)", t)
        exec("INSERT OR IGNORE INTO content_genres (content_id, genre_id) SELECT ?, id FROM genres WHERE title = ?", contentId, t)
    }
}
