package tv.citylink.app.domain

import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.api.dto.EpisodeDto

class EpisodeTitleTest {
    private val regular = EpisodeDto(seasonNum = 1, episodeNum = 1, title = "с001.S01E01.1080p.mkv")
    private val extra = EpisodeDto(seasonNum = 0, episodeNum = 0)

    @Test fun providerCaptionHasPriorityAndDoesNotReplaceTheNumber() {
        assertEquals("Серия 1 — Этюд в розовых тонах",
            regular.copy(sourceTitle = "  Этюд  в\nрозовых тонах ").episodeLabel(5))
        assertEquals("Серия 0 — Безобразная невеста",
            regular.copy(seasonNum = 4, episodeNum = 0, sourceTitle = "Безобразная невеста").episodeLabel(2))
        assertEquals("Серия 1 — 1984", regular.copy(sourceTitle = "1984").episodeLabel(5))
    }

    @Test fun technicalNamesAndRepeatedNumbersDoNotClutterOrdinaryEpisodes() {
        for (name in listOf("", "1", "01.avi", "Серия 1", "с001.House.M.D.S01E01.720p.WEB-DL.mkv",
            "The.Big.Bang.Theory.S01E01.mkv", "Hriech.S01E01.1080p.ColdFilm.mkv")) {
            assertEquals(name, "Серия 1", regular.copy(sourceTitle = name).episodeLabel(1))
        }
        assertEquals("Серия 1 — The Big Bran Hypothesis",
            regular.copy(sourceTitle = "S01E01 The Big Bran Hypothesis.mkv").episodeLabel(1))
    }

    @Test fun removesOnlyMatchingNumberPrefixesAndRecognisesRealNamesAfterCodes() {
        val examples = mapOf(
            "01 Супружеская конфигурация" to "Серия 1 — Супружеская конфигурация",
            "01 Со свистом.mkv" to "Серия 1 — Со свистом",
            "Серия 1 — Друзья" to "Серия 1 — Друзья",
            "02 Не тот номер" to "Серия 1 — 02 Не тот номер",
            "1 апреля" to "Серия 1 — 1 апреля",
            "33" to "Серия 1 — 33",
            "S02E01.The.Bad.Fish.Paradigm.mkv" to "Серия 1 — The Bad Fish Paradigm",
            "S04E01.Bdrip.1080p.mkv" to "Серия 1",
            "с001.TBBT.[S10E01].HD720p.KB.[qqss44].mkv" to "Серия 1",
        )
        examples.forEach { (title, expected) -> assertEquals(title, expected, regular.copy(sourceTitle = title).episodeLabel(1)) }
    }

    @Test fun findsRealNamesBetweenSeriesCodesAndEncodingDetails() {
        val examples = mapOf(
            "с001.House.M.D.S06E01 - Broken.mkv" to "Серия 1 — Broken",
            "South.Park.S25E01.Pajama.Day.720p.WEB-DL.H264.RU.EN.mkv" to "Серия 1 — Pajama Day",
            "South.Park.S27E01.Sermon.on.the.Mount" to "Серия 1 — Sermon on the Mount",
            "с001.The Pandemic Special" to "Серия 1 — The Pandemic Special",
            "Интерны 81.avi" to "Серия 1",
            "Интерны.01.avi" to "Серия 1",
            "The.Big.Bang.Theory.S01E01" to "Серия 1",
            "S01E01 1 апреля" to "Серия 1 — 1 апреля",
            "Семья 81" to "Серия 1 — Семья 81",
        )
        examples.forEach { (title, expected) ->
            assertEquals(title, expected, regular.copy(sourceTitle = title).episodeLabel(1))
        }
        assertEquals("South Park The Streaming Wars", extra.copy(
            sourceTitle = "с2022.South.Park.The.Streaming.Wars.1080p.mkv").episodeLabel(3))
    }

    @Test fun extrasPreferNameThenReadableFilenameThenOrdinal() {
        assertEquals("Интервью", extra.copy(title = "file.avi", sourceTitle = "Интервью").episodeLabel(1))
        assertEquals("Jim Parsons On CBS Early Show",
            extra.copy(title = "Jim Parsons On CBS Early Show[Kuraj-Bambey].avi").episodeLabel(1))
        assertEquals("Выпуск 3", extra.copy(title = "0.avi").episodeLabel(3))
        assertEquals("Выпуск 4", extra.episodeLabel(4))
        assertEquals("Серия 1 — The Break-In", extra.copy(episodeNum = 1, sourceTitle = "The Break-In").episodeLabel(1))
    }
}
