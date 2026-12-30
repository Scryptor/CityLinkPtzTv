package tv.citylink.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.SkipMode
import tv.citylink.app.data.api.ApiJson
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.data.api.fixture

private fun ep(id: Int, s: Int, e: Int, watched: Boolean = false, pos: Int = 0, dur: Int = 0) =
    EpisodeDto(id = id, seasonNum = s, episodeNum = e, watched = watched, positionSec = pos, durationSec = dur)

private fun series(vararg seasons: List<EpisodeDto>, wp: WatchProgressDto? = null) = ContentDto(
    id = 1, contentType = "series", watchProgress = wp,
    seasons = seasons.mapIndexed { i, eps -> SeasonDto(id = 100 + i, seasonNum = i + 1, episodes = eps) },
)

class SeekAccelTest {
    @Test fun seekSteps() {
        assertEquals(10, SeekAccel.step(10, 0))
        assertEquals(10, SeekAccel.step(10, 3))
        assertEquals(30, SeekAccel.step(10, 4))
        assertEquals(30, SeekAccel.step(10, 8))
        assertEquals(60, SeekAccel.step(10, 9))
    }

    @Test fun markSteps() {
        assertEquals(1, SeekAccel.markStep(4))
        assertEquals(3, SeekAccel.markStep(5))
        assertEquals(3, SeekAccel.markStep(14))
        assertEquals(5, SeekAccel.markStep(15))
    }
}

class ProgressLogicTest {
    @Test fun filmMinutesUseStrictBoundariesBeforeRounding() {
        val dur = 7_200_321L
        fun remaining(ms: Long, settings: AppSettings = AppSettings()) =
            ProgressLogic.filmProgress(dur - ms, dur, settings)
        assertEquals(FilmProgress.IN_PROGRESS, remaining(840_000))
        assertEquals(FilmProgress.ASK_ON_EXIT, remaining(839_999))
        assertEquals(FilmProgress.ASK_ON_EXIT, remaining(300_000))
        assertEquals(FilmProgress.FINISHED, remaining(299_999))
        val custom = AppSettings(filmAutoMinutes = 1, filmPromptMinutes = 10)
        assertEquals(FilmProgress.IN_PROGRESS, remaining(600_000, custom))
        assertEquals(FilmProgress.ASK_ON_EXIT, remaining(60_000, custom))
        assertEquals(FilmProgress.FINISHED, remaining(59_999, custom))
        val disabled = AppSettings(filmAutoMinutes = 0, filmPromptMinutes = 0)
        assertEquals(FilmProgress.IN_PROGRESS, remaining(1, disabled))
        assertEquals(FilmProgress.FINISHED, remaining(0, disabled))
        assertEquals(FilmProgress.IN_PROGRESS, ProgressLogic.filmProgress(100, 0, custom))
        assertEquals(FilmProgress.IN_PROGRESS, ProgressLogic.filmProgress(0, 50_000, custom))
        assertEquals(FilmProgress.ASK_ON_EXIT, ProgressLogic.filmProgress(1_000, 50_000, custom))
    }

    @Test fun finishedThreshold() {
        assertTrue(ProgressLogic.isFinished(950, 1000))   // порог 100
        assertFalse(ProgressLogic.isFinished(800, 1000))
        assertTrue(ProgressLogic.isFinished(3301, 3600))  // порог 300 (а не 360), строго меньше — как на сервере
        assertFalse(ProgressLogic.isFinished(3300, 3600))
        assertFalse(ProgressLogic.isFinished(0, 1000))
        assertFalse(ProgressLogic.isFinished(10, 0))
    }

    @Test fun startPosition() {
        assertEquals(754_000L, ProgressLogic.startPosition(ep(1, 1, 1, pos = 754, dur = 1500), null))
        assertEquals(0L, ProgressLogic.startPosition(ep(1, 1, 1, pos = 1490, dur = 1500), null))
        assertEquals(0L, ProgressLogic.startPosition(ep(1, 1, 1), null))
        // фильм: позиция только в watchProgress
        val wp = WatchProgressDto(episodeId = 1, positionSec = 300, durationSec = 6000)
        assertEquals(300_000L, ProgressLogic.startPosition(ep(1, 0, 0), wp))
        assertEquals(0L, ProgressLogic.startPosition(ep(2, 0, 0), wp))
    }

    @Test fun filmSharesSecondsWithoutRescalingOrCrossingTheEndOfAShorterCut() {
        val latest = WatchProgressDto(episodeId = 1, positionSec = 300, durationSec = 1800)
        val other = ep(2, 0, 0, pos = 890, dur = 1000)
        assertEquals(300_000L, ProgressLogic.startPosition(other, latest, isFilm = true))
        assertEquals(890_000L, ProgressLogic.startPosition(other, latest))
        assertEquals(0L, ProgressLogic.startPosition(other.copy(durationSec = 300), latest, isFilm = true))
        assertEquals(0L, ProgressLogic.startPosition(other, latest.copy(positionSec = 0), isFilm = true))
    }
}

class SkipLogicTest {
    private val seg = SkipSegmentDto(introStartSec = 10, introEndSec = 90, outroOffsetSec = 60)

    @Test fun intro() {
        assertEquals(SkipAction.Intro(90), SkipLogic.decide(30.0, 1500.0, seg, SkipMode.BUTTON, true, false))
        assertEquals(SkipAction.Intro(90), SkipLogic.decide(10.0, 1500.0, seg, SkipMode.AUTO, false, false))
        assertEquals(SkipAction.None, SkipLogic.decide(90.0, 1500.0, seg, SkipMode.BUTTON, true, false))
        assertEquals(SkipAction.None, SkipLogic.decide(9.0, 1500.0, seg, SkipMode.BUTTON, true, false))
    }

    @Test fun outro() {
        assertEquals(SkipAction.Outro, SkipLogic.decide(1445.0, 1500.0, seg, SkipMode.AUTO, true, false))
        assertEquals(SkipAction.None, SkipLogic.decide(1445.0, 1500.0, seg, SkipMode.AUTO, false, false))
        assertEquals(SkipAction.None, SkipLogic.decide(1445.0, 1500.0, seg, SkipMode.AUTO, true, true))
        assertEquals(SkipAction.None, SkipLogic.decide(1400.0, 1500.0, seg, SkipMode.AUTO, true, false))
    }

    @Test fun offAndMissing() {
        assertEquals(SkipAction.None, SkipLogic.decide(30.0, 1500.0, seg, SkipMode.OFF, true, false))
        assertEquals(SkipAction.None, SkipLogic.decide(30.0, 1500.0, null, SkipMode.BUTTON, true, false))
        assertEquals(SkipAction.None, SkipLogic.decide(30.0, 0.0, seg, SkipMode.BUTTON, true, false))
    }
}

class EpisodeLogicTest {
    private fun mixed(wp: Int? = null, done: Boolean = false) = ContentDto(
        contentType = "series",
        seasons = listOf(
            SeasonDto(seasonNum = 0, title = "Неудавшиеся дубли и доп. материалы",
                episodes = listOf(ep(8, 0, 0), ep(9, 0, 0))),
            SeasonDto(seasonNum = 1, episodes = listOf(ep(1, 1, 0, done), ep(2, 1, 1, done))),
            SeasonDto(seasonNum = 12, episodes = listOf(ep(3, 12, 24, done))),
        ),
        watchProgress = wp?.let { WatchProgressDto(episodeId = it) },
    )

    @Test fun numberedSeasonsLeadEvenWithAZeroEpisodeAndAfterTheFinale() {
        val card = mixed()
        assertEquals(listOf(1, 2, 3, 8, 9), EpisodeLogic.ordered(card).map { it.id })
        assertEquals(1, EpisodeLogic.firstToPlay(card)?.id)
        assertEquals(2, EpisodeLogic.next(card, 1)?.id)
        assertEquals(1, EpisodeLogic.prev(card, 2)?.id)
        assertEquals(1, EpisodeLogic.firstToPlay(mixed(done = true))?.id)
        assertEquals(1, EpisodeLogic.firstToPlay(mixed(wp = 999))?.id)
    }

    @Test fun extrasResumeByFileButNeverCrossIntoTheMainStory() {
        val card = mixed(wp = 9)
        assertEquals(9, EpisodeLogic.firstToPlay(card)?.id)
        assertEquals(9, EpisodeLogic.next(card, 8)?.id)
        assertEquals(8, EpisodeLogic.prev(card, 9)?.id)
        assertNull(EpisodeLogic.next(card, 9))
        assertNull(EpisodeLogic.prev(card, 1))
        assertNull(EpisodeLogic.next(card, 3))
        assertNull(EpisodeLogic.prev(card, 8))
    }

    @Test fun onlyZeroSeasonStillPlaysWhenOtherSeasonsAreEmpty() {
        val card = mixed().copy(seasons = listOf(mixed().seasons.first(), SeasonDto(seasonNum = 1)))
        assertEquals(8, EpisodeLogic.firstToPlay(card)?.id)
        assertEquals(9, EpisodeLogic.next(card, 8)?.id)
    }

    @Test fun filmHasNoNext() {
        val film = ApiJson.decodeFromString<ContentDto>(fixture("detail_film.json"))
        val e = film.seasons[0].episodes[0]
        assertNull(EpisodeLogic.next(film, e.id))
        assertNull(EpisodeLogic.prev(film, e.id))
        assertFalse(EpisodeLogic.isSeries(film))
    }

    @Test fun independentlyNamedSpecialsInTheSameYearAreSeparateEpisodes() {
        val first = ep(1, 0, 2021).copy(title = "South Park Post COVID.mkv")
        val second = ep(2, 0, 2021).copy(title = "South Park The Return of COVID.mkv")
        val c = ContentDto(contentType = "series", seasons = listOf(
            SeasonDto(seasonNum = 0, title = "Дополнительно", episodes = listOf(first, second)),
        ))
        assertEquals(2, EpisodeLogic.next(c, first.id)?.id)
        assertEquals(1, EpisodeLogic.prev(c, second.id)?.id)
    }

    @Test fun nextCrossesSeason() {
        val c = series(listOf(ep(1, 1, 1), ep(2, 1, 2)), listOf(ep(3, 2, 1)))
        assertEquals(3, EpisodeLogic.next(c, 2)?.id)
        assertEquals(2, EpisodeLogic.prev(c, 3)?.id)
        assertNull(EpisodeLogic.next(c, 3))
        assertNull(EpisodeLogic.prev(c, 1))
        assertTrue(EpisodeLogic.isSeries(c))
    }

    @Test fun orderedSortsBySeasonEpisode() {
        val c = series(listOf(ep(2, 1, 2), ep(1, 1, 1)))
        assertEquals(listOf(1, 2), EpisodeLogic.ordered(c).map { it.id })
    }

    @Test fun firstToPlayPrefersProgress() {
        val c = series(listOf(ep(1, 1, 1, watched = true), ep(2, 1, 2)), listOf(ep(3, 2, 1)), wp = WatchProgressDto(episodeId = 3))
        assertEquals(3, EpisodeLogic.firstToPlay(c)?.id)
    }

    @Test fun firstToPlayFirstUnwatched() {
        val c = series(listOf(ep(1, 1, 1, watched = true), ep(2, 1, 2)))
        assertEquals(2, EpisodeLogic.firstToPlay(c)?.id)
        val all = series(listOf(ep(1, 1, 1, watched = true)))
        assertEquals(1, EpisodeLogic.firstToPlay(all)?.id)
        assertNull(EpisodeLogic.firstToPlay(ContentDto()))
    }

    @Test fun initialSeasonIndexFollowsProgress() {
        val c = series(listOf(ep(1, 1, 1)), listOf(ep(2, 2, 1)), wp = WatchProgressDto(episodeId = 2))
        assertEquals(1, EpisodeLogic.initialSeasonIndex(c))
        assertEquals(0, EpisodeLogic.initialSeasonIndex(ContentDto()))
    }

    @Test fun realSeriesFixture() {
        val c = ApiJson.decodeFromString<ContentDto>(fixture("detail_series.json"))
        val target = EpisodeLogic.firstToPlay(c)!!
        assertEquals(c.watchProgress!!.episodeId, target.id)
        assertEquals(5, EpisodeLogic.initialSeasonIndex(c)) // S6
    }
}

/** У серии бывает несколько файлов-озвучек с одинаковым (сезон, серия). */
class EpisodeTranslationsTest {
    private fun e(id: Int, s: Int, n: Int, tr: String, watched: Boolean = false) =
        EpisodeDto(id = id, seasonNum = s, episodeNum = n, translation = tr, watched = watched)

    private val c = ContentDto(
        id = 1, contentType = "series",
        seasons = listOf(
            SeasonDto(id = 1, seasonNum = 1, episodes = listOf(
                e(10, 1, 1, "Кубик"), e(11, 1, 1, "Amedia"),
                e(20, 1, 2, "Кубик"), e(21, 1, 2, "Amedia"),
                e(30, 1, 3, "Amedia"),
            )),
            SeasonDto(id = 2, seasonNum = 2, episodes = listOf(e(40, 2, 1, "Amedia"), e(41, 2, 1, "Кубик"))),
        ),
    )

    @Test fun nextSkipsOtherTranslationsOfSameEpisode() {
        assertEquals(20, EpisodeLogic.next(c, 10)?.id) // та же озвучка
        assertEquals(21, EpisodeLogic.next(c, 11)?.id)
    }

    @Test fun nextFallsBackToAnyTranslation() {
        assertEquals(30, EpisodeLogic.next(c, 20)?.id) // у S1E3 нет «Кубика»
        assertEquals(40, EpisodeLogic.next(c, 30)?.id) // озвучка «Amedia» есть в S2E1
    }

    @Test fun prevSymmetric() {
        assertEquals(10, EpisodeLogic.prev(c, 20)?.id)
        assertEquals(11, EpisodeLogic.prev(c, 21)?.id)
        assertNull(EpisodeLogic.prev(c, 11))
    }

    @Test fun watchedAnyTranslationCountsAsWatched() {
        val w = c.copy(seasons = c.seasons.map { s -> s.copy(episodes = s.episodes.map { if (it.id == 10) it.copy(watched = true) else it }) })
        assertEquals(20, EpisodeLogic.firstToPlay(w)?.id) // не 11 (та же серия, другая озвучка)
    }
}
