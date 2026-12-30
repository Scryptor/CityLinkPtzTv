package tv.citylink.app.data

import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.domain.EpisodeLogic
import tv.citylink.app.domain.ProgressLogic
import tv.citylink.app.domain.episodeLabel

/** Один номер в списке независимо от числа озвучек и разрешений. */
internal data class ListEpisode(
    val id: Int,
    val season: Int,
    val number: Int,
    val watched: Boolean,
    val positionSec: Int,
    val durationSec: Int,
    val caption: String = "Серия $number",
) {
    fun label(multipleSeasons: Boolean) = if (multipleSeasons) "S${season}E$number" else number.toString()
}

internal data class ListEpisodes(
    val contentId: Int,
    val items: List<ListEpisode>,
    val resumeIndex: Int?,
) {
    val completed = items.count { it.watched }
    val multipleSeasons = items.first().season != items.last().season
}

internal fun ListTitle.episodesForList(card: ContentDto): ListEpisodes? {
    if (site == "video" || card.isFilm || card.id <= 0) return null
    val scoped = scope(card) ?: return null
    val target = EpisodeLogic.firstToPlay(scoped) ?: return null
    val latest = scoped.watchProgress
    val seasonProgress = scoped.seasons.mapNotNull { it.latestProgress }.associateBy { it.episodeId }
    val ordinals = mutableMapOf<Int, Int>()
    val items = EpisodeLogic.versions(scoped).map { group ->
        val season = group.first().seasonNum
        val ordinal = ordinals.getOrDefault(season, 0) + 1
        ordinals[season] = ordinal
        // При возврате с другой серии продолжаем начатый файл в той же озвучке.
        val file = group.firstOrNull { it.id == target.id && latest?.episodeId == it.id }
            ?: group.firstOrNull { it.id in seasonProgress }
            ?: group.firstOrNull { it.positionSec > 0 }
            ?: group.firstOrNull { it.translation == target.translation }
            ?: group.first()
        val number = if (season == 0 && (file.episodeNum == 0 || (file.episodeNum in 1900..2100 &&
            EpisodeLogic.isSupplementary(scoped, file)))) ordinal else file.episodeNum
        val progress = latest?.takeIf { it.episodeId == file.id } ?: seasonProgress[file.id]
        val position = (ProgressLogic.startPosition(file, progress) / 1000).toInt()
        ListEpisode(file.id, season, number, group.any { it.watched }, position,
            file.durationSec.takeIf { it > 0 } ?: progress?.durationSec ?: 0, file.episodeLabel(ordinal))
    }
    val hasRegular = items.any { it.season > 0 }
    val resume = items.indexOfFirst { it.id == target.id && (!it.watched || it.positionSec > 0) }.takeIf { it >= 0 }
        ?: items.indexOfFirst { !it.watched && (!hasRegular || it.season > 0) }.takeIf { it >= 0 }
    return ListEpisodes(card.id, items, resume)
}
