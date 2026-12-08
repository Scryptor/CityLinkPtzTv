package tv.citylink.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.WatchProgressDto

class BadgesTest {
    @Test fun kpRating() {
        val b = cardBadges(ContentDto(ratingKp = 7.84, libraryRating = 9))
        assertEquals("7.8", b.rating)
        assertNull(b.userRating)
    }

    @Test fun userRatingWhenNoKp() {
        assertEquals("★8", cardBadges(ContentDto(libraryRating = 8)).userRating)
    }

    @Test fun quality() {
        assertEquals("1080p", cardBadges(ContentDto(has1080 = true, has720 = true)).quality)
        assertEquals("720p", cardBadges(ContentDto(has720 = true)).quality)
        assertNull(cardBadges(ContentDto()).quality)
    }

    @Test fun episodeOnlyForSeries() {
        val wp = WatchProgressDto(seasonNum = 1, episodeNum = 5)
        assertEquals("S1 E5", cardBadges(ContentDto(contentType = "series", watchProgress = wp)).episode)
        assertNull(cardBadges(ContentDto(contentType = "film", watchProgress = wp)).episode)
        assertEquals("E5", cardBadges(ContentDto(contentType = "anime", watchProgress = WatchProgressDto(episodeNum = 5))).episode)
    }

    @Test fun newEpisodesAndProgress() {
        val b = cardBadges(ContentDto(newEpisodesCount = 3, watchProgress = WatchProgressDto(positionSec = 50, durationSec = 100)))
        assertEquals("+3", b.newEpisodes)
        assertEquals(0.5f, b.progress!!, 0.0001f)
        assertNull(cardBadges(ContentDto(watchProgress = WatchProgressDto(positionSec = 0, durationSec = 100))).progress)
    }

    @Test fun meta() {
        val c = ContentDto(year = 2021, contentType = "series", genres = listOf(GenreDto(1, "Драма"), GenreDto(14, "Комедия")))
        assertEquals("2021 · Сериал · Драма, Комедия", cardBadges(c).meta)
        assertEquals("Мульт", cardBadges(ContentDto(contentType = "cartoon")).meta)
    }
}
