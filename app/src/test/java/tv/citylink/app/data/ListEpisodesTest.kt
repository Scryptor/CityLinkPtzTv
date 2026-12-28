package tv.citylink.app.data

import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.api.dto.*

class ListEpisodesTest {
    private val title = ListTitle("serial", 35212, "Локи", 2021)
    private fun ep(id: Int, season: Int, number: Int, dub: String = "A", seen: Boolean = false, pos: Int = 0) =
        EpisodeDto(id = id, contentId = 30, seasonNum = season, episodeNum = number, translation = dub,
            watched = seen, positionSec = pos, durationSec = 1200, hlsUrl = "episode-$id")
    private fun show(vararg seasons: SeasonDto, latest: Int = 0) =
        ContentDto(id = 30, sourceSite = "serial", sourceId = 35212, title = "Локи", year = 2021,
            contentType = "series", seasons = seasons.toList(),
            watchProgress = latest.takeIf { it > 0 }?.let { WatchProgressDto(episodeId = it) })

    @Test fun aSeasonShowsOneButtonPerEpisodeWithItsOwnTranslationAndResumePoint() {
        val one = SeasonDto(seasonNum = 1, episodes = listOf(ep(1,1,1,"A"), ep(2,1,1,"B",true),
            ep(10,1,2), ep(11,1,2,"B",pos=74), ep(20,1,3), ep(21,1,3,"B")),
            latestProgress = WatchProgressDto(episodeId = 11, positionSec = 74, durationSec = 1200))
        val two = SeasonDto(seasonNum = 2, episodes = listOf(ep(30,2,1,"B",pos=17)))
        val card = show(one, two, latest=30)
        val row = title.copy(season = 1).episodesForList(card)!!
        assertEquals(30, row.contentId)
        assertEquals(listOf(1,2,3), row.items.map { it.number })
        assertEquals(1, row.completed)
        assertEquals(1, row.resumeIndex)
        assertEquals(74, row.items[1].positionSec)
        assertEquals(11, row.items[1].id)
        assertEquals(21, row.items[2].id)
        assertFalse(row.multipleSeasons)
        val second = title.copy(season = 2).episodesForList(card)!!
        assertEquals(17,second.items.single().positionSec)
        assertEquals(0,second.completed)
        assertEquals(30,second.items.single().id)
    }

    @Test fun aWholeSeriesOrdersSeasonsAndDistinguishesRepeatedNumbers() {
        val card = show(
            SeasonDto(seasonNum = 2, episodes = listOf(ep(5,2,2), ep(4,2,1))),
            SeasonDto(seasonNum = 1, episodes = listOf(ep(1,1,1,seen=true),ep(2,1,2,seen=true))),
            latest=4)
        val row = title.episodesForList(card)!!
        assertTrue(row.multipleSeasons)
        assertEquals(listOf("S1E1","S1E2","S2E1","S2E2"), row.items.map { it.label(true) })
        assertEquals(2,row.completed)
        assertEquals(2,row.resumeIndex)
        assertEquals(listOf(1,2,4,5),row.items.map { it.id })
    }

    @Test fun completedSeriesHasNoNextEpisodeAndDoesNotCountOtherDubs() {
        val s = SeasonDto(seasonNum = 1,episodes = listOf(ep(1,1,1),ep(2,1,1,"B",true),ep(3,1,2,seen=true)))
        val row = title.episodesForList(show(s))!!
        assertEquals(2,row.items.size)
        assertEquals(2,row.completed)
        assertNull(row.resumeIndex)
    }

    @Test fun supplementaryFilesWithTheSameYearOrNoNumberRemainSeparate() {
        val s = SeasonDto(seasonNum = 0, title = "Дополнительно", episodes = listOf(
            ep(1,0,0,seen=true),ep(2,0,0),ep(3,0,2025),ep(4,0,2025)))
        val row = title.copy(season = 0).episodesForList(show(s))!!
        assertEquals(4,row.items.size)
        assertEquals(listOf(1,2,3,4),row.items.map { it.number })
        assertEquals(1,row.completed)
        assertEquals(1,row.resumeIndex)
    }

    @Test fun unavailableSeasonAndFilmsNeverOfferTheWrongEpisode() {
        val s = SeasonDto(seasonNum = 1,episodes = listOf(ep(1,1,1),ep(2,1,2)))
        val card = show(s)
        assertNull(title.copy(season = 2).episodesForList(card))
        assertNull(title.episodesForList(card.copy(sourceId = 7)))
        assertNull(title.episodesForList(card.copy(contentType = "film")))
        assertNull(title.episodesForList(card.copy(seasons = emptyList())))
        assertNull(title.copy(site = "video").episodesForList(card.copy(sourceSite = "video")))
    }
}
