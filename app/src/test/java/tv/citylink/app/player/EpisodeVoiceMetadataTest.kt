package tv.citylink.app.player

import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto

class EpisodeVoiceMetadataTest {
    private val series = ContentDto(id = 1, title = "Сериал", contentType = "series")

    @Test fun usesCatalogNumbersBeforeTheFileName() {
        val value = EpisodeVoiceItem.from(series, EpisodeDto(id = 1, seasonNum = 4, episodeNum = 1834,
            title = "с1834.1834 - Не надейся.avi"))
        assertEquals(4, value.season)
        assertEquals(1834, value.episode)
        assertNull(value.title)
    }

    @Test fun fillsMissingNumbersFromAnExplicitCodeOrBareFilename() {
        val numbered = EpisodeVoiceItem.from(series, EpisodeDto(id = 1, seasonNum = 14,
            title = "с001.Doctor.Who.s14e01.WEBRip.XviD.avi"))
        assertEquals(14, numbered.season)
        assertEquals(1, numbered.episode)
        val bare = EpisodeVoiceItem.from(series, EpisodeDto(id = 2, title = "02.avi"))
        assertNull(bare.season)
        assertEquals(2, bare.episode)
        assertFalse(bare.special)
    }

    @Test fun treatsExplicitZeroEpisodeAndExtrasAsSpecials() {
        val zero = EpisodeVoiceItem.from(series, EpisodeDto(id = 1, seasonNum = 24, title = "South.Park.S24E00.mkv"))
        assertTrue(zero.special)
        assertNull(zero.episode)
        val extra = EpisodeVoiceItem.from(series, EpisodeDto(id = 2, episodeNum = 2021,
            title = "с2021.South.Park.Post.COVID.mkv"), supplementary = true)
        assertTrue(extra.special)
        assertNull(extra.episode)
    }
}
