package tv.citylink.app.ui.components

import androidx.compose.runtime.Immutable
import tv.citylink.app.data.api.dto.ContentDto
import java.util.Locale

@Immutable
data class CardBadges(
    val rating: String?,
    val userRating: String?,
    val quality: String?,
    val episode: String?,
    val newEpisodes: String?,
    val progress: Float?,
    val meta: String,
)

val TYPE_LABELS = mapOf("film" to "Фильм", "series" to "Сериал", "anime" to "Аниме", "cartoon" to "Мульт")

/** Бейджи карточки — правила 1:1 с web/static/js/components/card.js. */
fun cardBadges(item: ContentDto): CardBadges {
    val rating = if (item.ratingKp > 0) String.format(Locale.US, "%.1f", item.ratingKp) else null
    val userRating = if (rating == null && (item.libraryRating ?: 0) > 0) "★${item.libraryRating}" else null
    val quality = when {
        item.has1080 -> "1080p"
        item.has720 -> "720p"
        else -> null
    }
    val wp = item.watchProgress
    val episode = if (wp != null && !item.isFilm && (wp.seasonNum > 0 || wp.episodeNum > 0)) {
        listOfNotNull(
            wp.seasonNum.takeIf { it > 0 }?.let { "S$it" },
            wp.episodeNum.takeIf { it > 0 }?.let { "E$it" },
        ).joinToString(" ")
    } else null
    val newEp = if (item.newEpisodesCount > 0) "+${item.newEpisodesCount}" else null
    val progress = if (wp != null && wp.positionSec > 0 && wp.durationSec > 0) {
        (wp.positionSec.toFloat() / wp.durationSec).coerceAtMost(1f)
    } else null
    val meta = buildList {
        if (item.year > 0) add(item.year.toString())
        TYPE_LABELS[item.contentType]?.let(::add)
        if (item.genres.isNotEmpty()) add(item.genres.joinToString(", ") { it.title })
    }.joinToString(" · ")
    return CardBadges(rating, userRating, quality, episode, newEp, progress, meta)
}
