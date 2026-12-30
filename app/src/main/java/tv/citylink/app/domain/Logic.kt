package tv.citylink.app.domain

import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.SkipMode
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.WatchProgressDto

object EpisodeLogic {
    /** Нулевая папка идёт после нумерованных. Внутри сезонов порядок по-прежнему числовой. */
    val seasonOrder = compareBy<Int>({ it == 0 }, { it })
    private val order = compareBy<EpisodeDto, Int>(seasonOrder) { it.seasonNum }
        .thenBy { it.folderIndex }.thenBy { it.episodeNum }.thenBy { it.id }

    fun inDisplayOrder(c: ContentDto): ContentDto {
        if (c.isFilm || c.seasons.size < 2) return c
        val sorted = c.seasons.sortedWith(compareBy(seasonOrder) { it.seasonNum })
        return if (sorted == c.seasons) c else c.copy(seasons = sorted)
    }

    fun ordered(c: ContentDto): List<EpisodeDto> = c.seasons.flatMap { it.episodes }.sortedWith(order)

    fun isSeries(c: ContentDto): Boolean = !c.isFilm && c.seasons.sumOf { it.episodes.size } > 1

    /**
     * Ключ серии: у одной серии бывает несколько файлов-озвучек с одинаковым
     * (сезон, номер). Файлы без номера (0) — каждый сам по себе.
     */
    private data class EpKey(val season: Int, val folder: Int, val number: Int, val id: Int)

    fun isSupplementary(c: ContentDto, episode: EpisodeDto): Boolean = episode.seasonNum == 0 &&
        !c.isFilm && c.seasons.any { (it.seasonNum > 0 && it.episodes.isNotEmpty()) ||
            (it.seasonNum == 0 && it.folderIndex == episode.folderIndex && it.title.equals("Дополнительно", ignoreCase = true)) }

    private fun EpisodeDto.key(c: ContentDto): EpKey {
        // В разделе «Дополнительно» вместо номера бывает год, общий у разных спецвыпусков.
        val hasYearInsteadOfNumber = episodeNum in 1900..2100 && isSupplementary(c, this)
        return EpKey(seasonNum, folderIndex, episodeNum, if (episodeNum == 0 || hasYearInsteadOfNumber) id else 0)
    }

    /** Группировка по тем же ключам, что используются при переходе к следующей серии. */
    internal fun versions(c: ContentDto): Collection<List<EpisodeDto>> =
        ordered(c).groupBy { it.key(c) }.values

    /** Серия для кнопки «Смотреть»: из прогресса → первая непросмотренная (в любой озвучке) → первая. */
    fun firstToPlay(c: ContentDto): EpisodeDto? {
        val all = ordered(c)
        val wpId = c.watchProgress?.episodeId ?: 0
        if (wpId != 0) all.firstOrNull { it.id == wpId }?.let { return it }
        val main = if (!c.isFilm && all.any { it.seasonNum > 0 }) all.filter { it.seasonNum > 0 } else all
        val watchedKeys = main.filter { it.watched }.map { it.key(c) }.toSet()
        return main.firstOrNull { it.key(c) !in watchedKeys } ?: main.firstOrNull()
    }

    /** При явном выборе папки сохраняем продолжение других сезонов в исходной карточке. */
    fun firstInSeason(c: ContentDto, season: SeasonDto): EpisodeDto? {
        val progress = c.watchProgress?.takeIf { p -> season.episodes.any { it.id == p.episodeId } }
            ?: season.latestProgress
        return firstToPlay(c.copy(seasons = listOf(season), watchProgress = progress))
    }

    /**
     * Следующая серия — следующий номер (не другая озвучка той же серии), по
     * возможности в той же озвучке. У фильма несколько файлов — это версии
     * (качество/перевод), а не серии: next/prev нет.
     */
    fun next(c: ContentDto, episodeId: Int): EpisodeDto? = neighbour(c, episodeId, forward = true)

    fun prev(c: ContentDto, episodeId: Int): EpisodeDto? = neighbour(c, episodeId, forward = false)

    fun nextUnwatched(c: ContentDto, episodeId: Int): EpisodeDto? =
        neighbour(c, episodeId, forward = true, skipWatched = true)

    private fun neighbour(c: ContentDto, episodeId: Int, forward: Boolean, skipWatched: Boolean = false): EpisodeDto? {
        if (c.isFilm) return null
        val all = ordered(c)
        val index = all.indexOfFirst { it.id == episodeId }
        val cur = all.getOrNull(index) ?: return null
        val key = cur.key(c)
        // Доходим до соседней серии в том же порядке, что в списке. Между основным
        // показом и дополнительными папками переход возможен только явным выбором.
        val indices = if (forward) index + 1..all.lastIndex else index - 1 downTo 0
        val watched = if (skipWatched) all.filter { it.watched }.map { it.key(c) }.toSet() else emptySet()
        val adjacent = indices.firstOrNull { i ->
            val candidate = all[i].key(c)
            candidate != key && candidate !in watched
        }?.let(all::get) ?: return null
        if ((cur.seasonNum == 0) != (adjacent.seasonNum == 0) || cur.folderIndex != adjacent.folderIndex) return null
        val target = adjacent.key(c)
        val group = all.filter { it.key(c) == target }
        return group.firstOrNull { it.translation == cur.translation } ?: group.first()
    }

    /** Просмотр последнего ролика из бонусной папки не завершает весь сериал в подборке. */
    fun endsStory(c: ContentDto, episodeId: Int): Boolean {
        if (c.isFilm) return true
        val ep = c.seasons.firstNotNullOfOrNull { s -> s.episodes.firstOrNull { it.id == episodeId } } ?: return false
        if (ep.seasonNum == 0 && c.seasons.any { it.seasonNum > 0 && it.episodes.isNotEmpty() }) return false
        return next(c, episodeId) == null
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

    /** У фильма важна последняя позиция тайтла, у сериала — позиция конкретной серии. */
    fun startPosition(ep: EpisodeDto, wp: WatchProgressDto?, isFilm: Boolean = false): Long {
        val progress = wp?.takeIf { isFilm || (ep.positionSec <= 0 && it.episodeId == ep.id) }
        val pos = progress?.positionSec ?: ep.positionSec
        val dur = progress?.durationSec ?: ep.durationSec
        // Монтаж может различаться. Не пересчитываем по проценту и не запускаем за концом файла.
        if (isFilm && progress != null && ep.id != progress.episodeId && ep.durationSec in 1..pos) return 0L
        // У фильма база возвращает только незавершённый прогресс, включая «Досмотрю позже».
        if (pos <= 0 || (dur > 0 && pos >= dur) || (!isFilm && isFinished(pos, dur))) return 0L
        return pos * 1000L
    }
}
