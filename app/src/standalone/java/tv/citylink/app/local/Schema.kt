package tv.citylink.app.local

import tv.citylink.app.lists.expandMarvel
import tv.citylink.app.lists.seedMarvel

/**
 * Схема — повторяет Postgres-миграции 001–006 сервера (без устаревшей `favorites`).
 * Время — миллисекунды epoch. Новая версия = новый элемент [migrations].
 */
internal object Schema {
    private val migrations: List<List<String>> = listOf(
        listOf(
            """CREATE TABLE content (
                id             INTEGER PRIMARY KEY AUTOINCREMENT,
                source_site    TEXT    NOT NULL,
                source_id      INTEGER NOT NULL,
                title          TEXT    NOT NULL,
                original_title TEXT    NOT NULL DEFAULT '',
                description    TEXT    NOT NULL DEFAULT '',
                content_type   TEXT    NOT NULL,
                year           INTEGER NOT NULL DEFAULT 0,
                rating_kp      REAL    NOT NULL DEFAULT 0,
                rating_kp_id   TEXT    NOT NULL DEFAULT '',
                rating_imdb    REAL    NOT NULL DEFAULT 0,
                image_hash     TEXT    NOT NULL DEFAULT '',
                has_720        INTEGER NOT NULL DEFAULT 0,
                has_1080       INTEGER NOT NULL DEFAULT 0,
                files_count    INTEGER NOT NULL DEFAULT 0,
                created_at     INTEGER NOT NULL,
                updated_at     INTEGER NOT NULL,
                UNIQUE (source_site, source_id)
            )""",
            "CREATE INDEX idx_content_updated ON content(updated_at DESC)",

            "CREATE TABLE genres (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL UNIQUE)",
            """CREATE TABLE content_genres (
                content_id INTEGER NOT NULL REFERENCES content(id) ON DELETE CASCADE,
                genre_id   INTEGER NOT NULL REFERENCES genres(id),
                PRIMARY KEY (content_id, genre_id)
            )""",
            "CREATE TABLE countries (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL UNIQUE, code TEXT NOT NULL DEFAULT '')",
            """CREATE TABLE content_countries (
                content_id INTEGER NOT NULL REFERENCES content(id) ON DELETE CASCADE,
                country_id INTEGER NOT NULL REFERENCES countries(id),
                PRIMARY KEY (content_id, country_id)
            )""",

            """CREATE TABLE seasons (
                id         INTEGER PRIMARY KEY AUTOINCREMENT,
                content_id INTEGER NOT NULL REFERENCES content(id) ON DELETE CASCADE,
                season_num INTEGER NOT NULL,
                title      TEXT    NOT NULL DEFAULT '',
                UNIQUE (content_id, season_num)
            )""",
            """CREATE TABLE episodes (
                id             INTEGER PRIMARY KEY AUTOINCREMENT,
                content_id     INTEGER NOT NULL REFERENCES content(id) ON DELETE CASCADE,
                season_id      INTEGER NOT NULL REFERENCES seasons(id) ON DELETE CASCADE,
                source_file_id INTEGER NOT NULL,
                season_num     INTEGER NOT NULL DEFAULT 0,
                episode_num    INTEGER NOT NULL DEFAULT 0,
                title          TEXT    NOT NULL DEFAULT '',
                quality        TEXT    NOT NULL DEFAULT '',
                translation    TEXT    NOT NULL DEFAULT '',
                hls_url        TEXT    NOT NULL DEFAULT '',
                file_size      TEXT    NOT NULL DEFAULT '',
                UNIQUE (content_id, source_file_id)
            )""",
            "CREATE INDEX idx_episodes_season ON episodes(season_id)",

            """CREATE TABLE watch_progress (
                id           INTEGER PRIMARY KEY AUTOINCREMENT,
                content_id   INTEGER NOT NULL REFERENCES content(id) ON DELETE CASCADE,
                episode_id   INTEGER REFERENCES episodes(id) ON DELETE SET NULL,
                position_sec INTEGER NOT NULL DEFAULT 0,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                completed    INTEGER NOT NULL DEFAULT 0,
                watched_at   INTEGER NOT NULL,
                UNIQUE (content_id, episode_id)
            )""",
            "CREATE INDEX idx_watch_progress_continue ON watch_progress(content_id, watched_at DESC) WHERE completed = 0",
            "CREATE INDEX idx_watch_progress_recent ON watch_progress(watched_at DESC)",

            """CREATE TABLE episodes_watched (
                id         INTEGER PRIMARY KEY AUTOINCREMENT,
                content_id INTEGER NOT NULL REFERENCES content(id) ON DELETE CASCADE,
                episode_id INTEGER NOT NULL REFERENCES episodes(id) ON DELETE CASCADE,
                watched_at INTEGER NOT NULL,
                UNIQUE (content_id, episode_id)
            )""",

            """CREATE TABLE skip_segments (
                id               INTEGER PRIMARY KEY AUTOINCREMENT,
                season_id        INTEGER NOT NULL UNIQUE REFERENCES seasons(id) ON DELETE CASCADE,
                intro_start_sec  INTEGER NOT NULL DEFAULT 0,
                intro_end_sec    INTEGER NOT NULL DEFAULT 0,
                outro_offset_sec INTEGER NOT NULL DEFAULT 0,
                updated_at       INTEGER NOT NULL
            )""",

            """CREATE TABLE user_library (
                id         INTEGER PRIMARY KEY AUTOINCREMENT,
                content_id INTEGER NOT NULL UNIQUE REFERENCES content(id) ON DELETE CASCADE,
                status     TEXT    NOT NULL DEFAULT 'watching'
                           CHECK (status IN ('watching', 'planned', 'completed', 'dropped')),
                rating     INTEGER CHECK (rating IS NULL OR (rating >= 1 AND rating <= 10)),
                manual     INTEGER NOT NULL DEFAULT 0,
                added_at   INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )""",
            "CREATE INDEX idx_user_library_updated ON user_library(updated_at DESC)",

            "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        ),
        // NULL — старая карточка или источник ещё не передал счётчик.
        listOf(
            "ALTER TABLE content ADD COLUMN comments_count INTEGER",
            "ALTER TABLE content ADD COLUMN likes_count INTEGER",
        ),
        // Позиция в ленте независима от времени синхронизации файлов и от просмотров.
        listOf(
            """CREATE TABLE IF NOT EXISTS update_feed (
                   content_id INTEGER PRIMARY KEY REFERENCES content(id) ON DELETE CASCADE,
                   changed_at TEXT NOT NULL,
                   position INTEGER NOT NULL
               )""",
            // В старой базе время обновления файла задавало порядок ленты. Сохраняем
            // его до первой удачной синхронизации каждого из четырёх разделов.
            """INSERT OR IGNORE INTO update_feed (content_id, changed_at, position)
               SELECT id, '', position FROM (
                   SELECT id, ROW_NUMBER() OVER (ORDER BY updated_at DESC, id DESC) AS position,
                          ROW_NUMBER() OVER (PARTITION BY source_site ORDER BY updated_at DESC, id DESC) AS site_position
                   FROM content
               ) WHERE site_position <= $FEED_SIZE""",
        ),
        // Список хранит идентификаторы каталога. Открывать все карточки при обновлении не нужно.
        listOf(
            """CREATE TABLE IF NOT EXISTS watch_lists (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                last_item INTEGER
            )""",
            """CREATE TABLE IF NOT EXISTS watch_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                list_id INTEGER NOT NULL REFERENCES watch_lists(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                source_site TEXT NOT NULL,
                source_id INTEGER NOT NULL,
                title TEXT NOT NULL,
                year INTEGER NOT NULL,
                kp TEXT NOT NULL,
                season INTEGER NOT NULL DEFAULT -1,
                display_year INTEGER NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                manual INTEGER CHECK(manual IN (0,1)),
                UNIQUE(list_id,source_site,source_id,season)
            )""",
        ),
        // Чтение одной подборки через API и расширение стартового списка на месте.
        listOf("CREATE INDEX IF NOT EXISTS idx_watch_items_order ON watch_items(list_id,position)"),
        // NULL отличает старый кеш от ответа без названия. Существующие ID, прогресс
        // и разметка заставок сохраняются, даже когда источник недоступен.
        listOf(
            "ALTER TABLE episodes ADD COLUMN source_title TEXT",
            "ALTER TABLE episodes ADD COLUMN folder_index INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE episodes ADD COLUMN folder_title TEXT NOT NULL DEFAULT ''",
        ),
    )

    val version: Int get() = migrations.size

    fun migrate(tx: Tx) {
        val current = tx.int("PRAGMA user_version")
        if (current >= migrations.size) return
        tx.exec("BEGIN IMMEDIATE")
        try {
            for (v in current until migrations.size) migrations[v].forEach { tx.exec(it) }
            when {
                current < 4 -> tx.seedMarvel()
                current == 4 -> tx.expandMarvel()
            }
            tx.exec("PRAGMA user_version = ${migrations.size}")
            tx.exec("COMMIT")
        } catch (e: Throwable) {
            runCatching { tx.exec("ROLLBACK") }
            throw e
        }
    }
}
