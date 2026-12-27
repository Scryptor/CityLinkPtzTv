package tv.citylink.app.local

import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.CountryDto
import tv.citylink.app.data.api.dto.GenreDto

internal fun SourceVideo.toCard(site: Site) = ContentDto(
    sourceSite = site.key,
    sourceId = id,
    title = title,
    originalTitle = originalTitle,
    description = description,
    contentType = site.contentType,
    year = year,
    ratingKp = kinopoiskIndex,
    ratingKpId = kinopoiskId,
    ratingImdb = imdbIndex,
    imageHash = extractImageHash(imagePath),
    has720 = has720,
    has1080 = has1080,
    filesCount = filesCount,
    commentsCount = commentsCount,
    likesCount = localVotesCount,
    countries = countriesCache.map { CountryDto(it.id, it.title, it.code) },
    genres = genresCache.map { GenreDto(it.id, it.title) },
)

/** Единая карточка для поиска, ленты и каталога. Обновление метаданных не освежает файлы. */
internal fun Tx.upsertCard(site: Site, item: ContentDto, now: Long): Int {
    val id = one(
        """INSERT INTO content (source_site, source_id, title, original_title, description, content_type,
               year, rating_kp, rating_kp_id, rating_imdb, image_hash, has_720, has_1080, files_count, created_at, updated_at, comments_count, likes_count)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT (source_site, source_id) DO UPDATE SET
               title = CASE WHEN excluded.title != '' THEN excluded.title ELSE content.title END,
               original_title = CASE WHEN excluded.original_title != '' THEN excluded.original_title ELSE content.original_title END,
               description = CASE WHEN excluded.description != '' THEN excluded.description ELSE content.description END,
               year = CASE WHEN excluded.year > 0 THEN excluded.year ELSE content.year END,
               rating_kp = CASE WHEN excluded.rating_kp > 0 THEN excluded.rating_kp ELSE content.rating_kp END,
               rating_kp_id = CASE WHEN excluded.rating_kp_id != '' THEN excluded.rating_kp_id ELSE content.rating_kp_id END,
               rating_imdb = CASE WHEN excluded.rating_imdb > 0 THEN excluded.rating_imdb ELSE content.rating_imdb END,
               image_hash = CASE WHEN excluded.image_hash != '' THEN excluded.image_hash ELSE content.image_hash END,
               has_720 = excluded.has_720 OR content.has_720,
               has_1080 = excluded.has_1080 OR content.has_1080,
               files_count = CASE WHEN excluded.files_count > 0 THEN excluded.files_count ELSE content.files_count END,
               comments_count = COALESCE(excluded.comments_count, content.comments_count),
               likes_count = COALESCE(excluded.likes_count, content.likes_count)
           RETURNING id""",
        site.key, item.sourceId, item.title, item.originalTitle, item.description, site.contentType,
        item.year, item.ratingKp, item.ratingKpId, item.ratingImdb, item.imageHash, item.has720, item.has1080, item.filesCount,
        now, now, item.commentsCount, item.likesCount,
    ) { it.int(0) } ?: error("upsert content failed")
    linkGenres(id, item.genres.map { it.title })
    linkCountries(id, item.countries)
    return id
}

internal fun Tx.linkCountries(contentId: Int, countries: List<CountryDto>) {
    for (country in countries) {
        if (country.title.isBlank()) continue
        exec(
            "INSERT INTO countries (title, code) VALUES (?, ?) ON CONFLICT (title) DO UPDATE SET code = excluded.code",
            country.title, country.code,
        )
        exec(
            "INSERT OR IGNORE INTO content_countries (content_id, country_id) SELECT ?, id FROM countries WHERE title = ?",
            contentId, country.title,
        )
    }
}
