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
     * rate-limit) → [changed]. Фаза 2 — обновление ранее загруженных эпизодов → [changed].
     */
    private suspend fun runUpdates(): Outcome = coroutineScope {
        val perSite = Site.entries.map { site -> async { site to fetchAndUpsert(site) } }.awaitAll()
        val ok = perSite.count { it.second != null }
        // Если нужно обновлять файлы, показываем новую ленту сразу, до долгих запросов.
        if (perSite.any { !it.second.isNullOrEmpty() }) _changed.tryEmit(Unit)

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

    /**
     * Сначала читаем весь раздел, затем одной транзакцией заменяем только его позиции.
     * При ошибке второй/третьей страницы сохраняем предыдущую выдачу. Карточки, эпизоды
     * и пользовательские данные при выходе тайтла из ленты остаются в БД.
     */
    private suspend fun fetchAndUpsert(site: Site): List<Pair<Int, Int>>? {
        val items = try {
            bg.updates(site)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "updates $site: $e")
            return null
        }
        return db.write {
            val cached = query(
                """SELECT c.source_id, c.updated_at, f.changed_at FROM content c
                   LEFT JOIN update_feed f ON f.content_id = c.id
                   WHERE c.source_site = ? AND c.source_id IN (${placeholders(items.size)})
                     AND EXISTS (SELECT 1 FROM episodes e WHERE e.content_id = c.id)""",
                site.key, *items.map { it.id }.toTypedArray(),
            ) { r -> r.int(0) to (r.long(1) to r.str(2)) }.toMap()
            exec("DELETE FROM update_feed WHERE content_id IN (SELECT id FROM content WHERE source_site = ?)", site.key)
            items.mapIndexedNotNull { position, video ->
                val now = clock.now()
                val id = upsertCard(site, video.toCard(site), now)
                // Все четыре источника передают дату в одном формате и часовом поясе.
                val stamp = video.updateTime?.date.orEmpty()
                exec("INSERT INTO update_feed (content_id, changed_at, position) VALUES (?, ?, ?)", id, stamp, position)
                // Впервые файлы нужны при открытии. Уже загруженные обновляем в фоне.
                val (syncedAt, previous) = cached[video.id] ?: return@mapIndexedNotNull null
                val changed = previous.isNotEmpty() && stamp.isNotEmpty() && stamp != previous
                if (changed || now - syncedAt >= FRESH_UPDATE_MS) id to video.id else null
            }
        }
    }

    /** Сезоны и эпизоды тайтла (syncFilelist): сеть — вне транзакции, запись — одной транзакцией. */
    private suspend fun syncFilelist(client: KareliaClient, site: Site, videoId: Int, contentId: Int) {
        val fl = client.filelist(site, videoId)
        db.write {
            var nextFolder = 0
            for (season in fl.data) {
                // Номер 0 может принадлежать нескольким папкам. Не создаём новые
                // физические сезоны и не меняем ключи прогресса или разметки.
                val separateFolder = site != Site.VIDEO && season.season == 0
                val folder = if (separateFolder) nextFolder++ else 0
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
                               title, quality, translation, hls_url, file_size, source_title, folder_index, folder_title)
                           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                           ON CONFLICT (content_id, source_file_id) DO UPDATE SET
                               hls_url = excluded.hls_url, quality = excluded.quality,
                               translation = excluded.translation, file_size = excluded.file_size,
                               title = excluded.title, source_title = excluded.source_title,
                               folder_index = excluded.folder_index, folder_title = excluded.folder_title,
                               season_id = excluded.season_id, season_num = excluded.season_num, episode_num = excluded.episode_num
                           WHERE (episodes.hls_url,episodes.quality,episodes.translation,episodes.file_size,
                                  episodes.title,episodes.source_title,episodes.folder_index,episodes.folder_title,
                                  episodes.season_id,episodes.season_num,episodes.episode_num) IS NOT
                                 (excluded.hls_url,excluded.quality,excluded.translation,excluded.file_size,
                                  excluded.title,excluded.source_title,excluded.folder_index,excluded.folder_title,
                                  excluded.season_id,excluded.season_num,excluded.episode_num)""",
                        contentId, seasonId, f.id, season.season, f.episode,
                        f.filename, f.qualityTypeString, f.translation, f.convertedUrl, f.sizeText,
                        f.title, folder, if (separateFolder) season.title else "",
                    )
                }
            }
            // Иначе проверка «устарело» в onDemand будет вечно перекачивать тайтл.
            exec("UPDATE content SET updated_at = ? WHERE id = ?", clock.now(), contentId)
        }
    }

    suspend fun hasFileMetadata(contentId: Int): Boolean =
        db.read { int("SELECT $FILES_READY FROM content c WHERE c.id = ?", contentId) == 1 }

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
                              $FILES_READY
                       FROM content c WHERE c.id = ?""", contentId,
                ) { r -> OnDemandState(Site.of(r.str(0)), r.int(1), r.long(2), r.str(3), r.str(4), r.str(5), r.int(6), r.bool(7)) }
            } ?: return
            val site = st.site ?: return
            val needsFiles = !st.filesReady || clock.wall() - st.updatedAt >= ON_DEMAND_STALE_MS
            val needsMetadata = needsFiles || st.title.isEmpty() || st.imageHash.isEmpty() ||
                st.description.isEmpty() || st.countries == 0

            if (needsFiles) {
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
            linkCountries(contentId, v.toCard(site).countries)
        }
    }

    private data class OnDemandState(
        val site: Site?, val sourceId: Int, val updatedAt: Long,
        val title: String, val imageHash: String, val description: String,
        val countries: Int, val filesReady: Boolean,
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
        // У старого кеша сериалов source_title = NULL. У фильмов показываем версии
        // без подписей серий, поэтому после миграции их можно сразу открыть.
        private const val FILES_READY = """EXISTS (
            SELECT 1 FROM episodes e WHERE e.content_id=c.id
            AND (c.content_type='film' OR e.source_title IS NOT NULL)
        )"""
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
