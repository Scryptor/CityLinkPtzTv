package tv.citylink.app.domain

import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.SkipMode
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.WatchProgressDto

object EpisodeLogic {
    private val order = compareBy<EpisodeDto>({ it.seasonNum }, { it.episodeNum }, { it.id })

    fun ordered(c: ContentDto): List<EpisodeDto> = c.seasons.flatMap { it.episodes }.sortedWith(order)

    fun isSeries(c: ContentDto): Boolean = !c.isFilm && c.seasons.sumOf { it.episodes.size } > 1

    /**
     * Ключ серии: у одной серии бывает несколько файлов-озвучек с одинаковым
     * (сезон, номер). Файлы без номера (0) — каждый сам по себе.
     */
    private data class EpKey(val season: Int, val number: Int, val id: Int) : Comparable<EpKey> {
        override fun compareTo(other: EpKey) = compareValuesBy(this, other, { it.season }, { it.number }, { it.id })
    }

    fun isSupplementary(c: ContentDto, episode: EpisodeDto): Boolean = episode.seasonNum == 0 &&
        c.seasons.any { it.seasonNum == 0 && it.title.equals("Дополнительно", ignoreCase = true) }

    private fun EpisodeDto.key(c: ContentDto): EpKey {
        // В разделе «Дополнительно» вместо номера бывает год, общий у разных спецвыпусков.
        val hasYearInsteadOfNumber = episodeNum in 1900..2100 && isSupplementary(c, this)
        return EpKey(seasonNum, episodeNum, if (episodeNum == 0 || hasYearInsteadOfNumber) id else 0)
    }

    /** Группировка по тем же ключам, что используются при переходе к следующей серии. */
    internal fun versions(c: ContentDto): Collection<List<EpisodeDto>> =
        ordered(c).groupBy { it.key(c) }.values

    /** Серия для кнопки «Смотреть»: из прогресса → первая непросмотренная (в любой озвучке) → первая. */
    fun firstToPlay(c: ContentDto): EpisodeDto? {
        val all = ordered(c)
        val wpId = c.watchProgress?.episodeId ?: 0
        if (wpId != 0) all.firstOrNull { it.id == wpId }?.let { return it }
        val watchedKeys = all.filter { it.watched }.map { it.key(c) }.toSet()
        return all.firstOrNull { it.key(c) !in watchedKeys } ?: all.firstOrNull()
    }

    /**
     * Следующая серия — следующий номер (не другая озвучка той же серии), по
     * возможности в той же озвучке. У фильма несколько файлов — это версии
     * (качество/перевод), а не серии: next/prev нет.
     */
    fun next(c: ContentDto, episodeId: Int): EpisodeDto? = neighbour(c, episodeId, forward = true)

    fun prev(c: ContentDto, episodeId: Int): EpisodeDto? = neighbour(c, episodeId, forward = false)

    private fun neighbour(c: ContentDto, episodeId: Int, forward: Boolean): EpisodeDto? {
        if (c.isFilm) return null
        val all = ordered(c)
        val cur = all.firstOrNull { it.id == episodeId } ?: return null
        val k = cur.key(c)
        val side = all.filter { if (forward) it.key(c) > k else it.key(c) < k }
        val target = (if (forward) side.minOfOrNull { it.key(c) } else side.maxOfOrNull { it.key(c) }) ?: return null
        val group = side.filter { it.key(c) == target }
        return group.firstOrNull { it.translation == cur.translation } ?: group.first()
    }

    fun seasonIndexOf(c: ContentDto, episodeId: Int): Int =
        c.seasons.indexOfFirst { s -> s.episodes.any { it.id == episodeId } }.coerceAtLeast(0)

    /** Сезон, открытый по умолчанию — тот, где серия «продолжить». */
    fun initialSeasonIndex(c: ContentDto): Int = firstToPlay(c)?.let { seasonIndexOf(c, it.id) } ?: 0
}

object SeekAccel {
    /** Шаг перемотки при удержании: ×1 / ×3 / ×6 (как getSeekStep веба). */
    fun step(baseSec: Int, repeat: Int): Int = when {
        repeat < 4 -> baseSec
        repeat < 9 -> baseSec * 3
        else -> baseSec * 6
    }

    /** Шаг в режиме разметки заставки: 1 / 3 / 5 с. */
    fun markStep(repeat: Int): Int = when {
        repeat < 5 -> 1
        repeat < 15 -> 3
        else -> 5
    }
}

sealed interface SkipAction {
    data object None : SkipAction
    data class Intro(val toSec: Int) : SkipAction
    data object Outro : SkipAction
}

object SkipLogic {
    /** Что предложить в текущей позиции. Кнопка или авто — решает вызывающий по [SkipMode]. */
    fun decide(
        posSec: Double,
        durSec: Double,
        seg: SkipSegmentDto?,
        mode: SkipMode,
        hasNext: Boolean,
        outroDone: Boolean,
    ): SkipAction {
        if (seg == null || mode == SkipMode.OFF || durSec <= 0) return SkipAction.None
        if (seg.introEndSec > 0 && posSec >= seg.introStartSec && posSec < seg.introEndSec) {
            return SkipAction.Intro(seg.introEndSec)
        }
        if (seg.outroOffsetSec > 0 && posSec >= durSec - seg.outroOffsetSec && hasNext && !outroDone) {
            return SkipAction.Outro
        }
        return SkipAction.None
    }
}

enum class FilmProgress { IN_PROGRESS, ASK_ON_EXIT, FINISHED }

object ProgressLogic {
    /** Оба порога проверяем до округления позиции для SQLite. */
    fun filmProgress(posMs: Long, durMs: Long, settings: AppSettings): FilmProgress {
        if (durMs <= 0 || posMs <= 0) return FilmProgress.IN_PROGRESS
        val left = durMs - posMs
        val auto = settings.filmAutoMinutes * 60_000L
        return when {
            left <= 0 -> FilmProgress.FINISHED
            // Короткометражку, которая целиком помещается в порог, не списываем при запуске.
            left < (if (auto >= durMs) durMs / 10 else auto) -> FilmProgress.FINISHED
            left < settings.filmPromptMinutes * 60_000L -> FilmProgress.ASK_ON_EXIT
            else -> FilmProgress.IN_PROGRESS
        }
    }

    /** Порог «досмотрено»: последние 10% серии, но не более 300 с (зеркало сервера). */
    fun isFinished(posSec: Int, durSec: Int): Boolean {
        if (durSec <= 0 || posSec <= 0) return false
        return durSec - posSec < minOf(durSec / 10, 300)
    }

    /** Позиция старта, мс. Досмотренная серия начинается сначала. */
    fun startPosition(ep: EpisodeDto, wp: WatchProgressDto?, isFilm: Boolean = false): Long {
        var pos = ep.positionSec
        var dur = ep.durationSec
        if (pos <= 0 && wp != null && wp.episodeId == ep.id) {
            pos = wp.positionSec
            dur = wp.durationSec
        }
        // У фильма база возвращает только незавершённый прогресс, включая «Досмотрю позже».
        if (pos <= 0 || (dur > 0 && pos >= dur) || (!isFilm && isFinished(pos, dur))) return 0L
        return pos * 1000L
    }
}
