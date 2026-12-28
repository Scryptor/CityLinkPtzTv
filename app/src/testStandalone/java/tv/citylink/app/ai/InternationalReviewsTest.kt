package tv.citylink.app.ai

import java.io.IOException
import java.util.Collections
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.api.dto.ContentDto

class InternationalReviewsTest {
    private val movie = ContentDto(title = "Сигнал", originalTitle = "Signeol", year = 2024, contentType = "film")
    private val id = "tt12345678"
    private val link = "https://www.imdb.com/title/$id/"
    private val search = """<a class=MovieCard href="/movie/7/"><b class=MovieCard__title>Сигнал</b>
        <i class=MovieCard__info-item>2024</i></a>"""
    private val reference = """<meta property="og:title" content="Сигнал (2024)">
        <a class=RatingProviders__item href="$link">IMDb</a>"""
    private val suggestion = """{"d":[{"id":"$id","l":"The Signal","qid":"movie","y":2024}]}"""
    private val movieInfo = """{"@type":"Movie","name":"The Signal (2024)","dateCreated":"2024-10-11"}"""
    private fun tomatoesPage(metadata: String) = """
        <script type="application/ld+json">$metadata</script>
        <review-card-critic><rt-link slot="name">M. Smith</rt-link>
        <span slot="review">The half-lit rooms of the station do more to build tension than all the background music.</span>
        <rt-link slot="review-link" href="https://outside.invalid/">More</rt-link></review-card-critic>
        <review-card-critic><rt-link slot="name">D. Rose</rt-link>
        <span slot="review">A very funny script who lets us see why these two pilots still have so much in common.</span></review-card-critic>
        <review-card-audience><span slot="name">Alex</span><drawer-more slot="review">
        <span slot="content">The pace gets a bit too slow for me in the middle because the detective keeps asking the same three questions.</span>
        </drawer-more></review-card-audience>
        <review-card-audience has-spoilers><span slot="name">Other</span>
        <span slot="review">This private plot recap is much too long to be displayed and should be excluded by the spoiler marker.</span></review-card-audience>"""
    private val meta = """
        <script data-hid="product-reviews-json-ld">{"@type":"Movie","name":"The Signal","datePublished":"2024-05-10"}</script>
        <div data-testid="review-card"><div data-testid="review-card-author">Some Paper</div>
        <span data-testid="review-author">By M. Smith</span>
        <div data-testid="review-quote-text">The cinematography and the music make this story work even when the dialogue feels repetitive.</div></div>
        <div data-testid="review-card"><div data-testid="review-card-author">Another Paper</div>
        <span data-testid="review-author">By L. Doe</span>
        <div data-testid="review-quote-text">This screenwriter is particularly interested in two friends who can barely speak to each other.</div></div>"""

    @Test fun followsOnlyVerifiedIdentifiersAndDeduplicatesCriticsAcrossAggregators() = runBlocking {
        val urls = Collections.synchronizedList(mutableListOf<String>())
        val sources = OnlineOpinions { url ->
            urls.add(url)
            when {
                "myshows.me/search" in url -> search
                url == "https://myshows.me/movie/7/" -> reference
                url == "https://v3.sg.media-imdb.com/suggestion/t/$id.json" -> suggestion
                "kritikanstvo.ru/search" in url -> ""
                "metacritic.com/movie/signeol" in url -> throw HttpFailure(404)
                url == "https://www.metacritic.com/movie/the-signal/critic-reviews/" -> meta
                url == "https://www.metacritic.com/movie/the-signal/user-reviews/" -> throw HttpFailure(404)
                url == "https://www.rottentomatoes.com/m/the_signal" -> tomatoesPage(movieInfo.replace("2024", "1996"))
                url == "https://www.rottentomatoes.com/m/the_signal_2024" -> tomatoesPage(movieInfo)
                else -> error(url)
            }
        }
        val rows = sources.find(Work(movie)).opinions
        assertEquals(setOf("M. Smith", "Alex", "D. Rose", "L. Doe"), rows.map { it.by }.toSet())
        assertEquals(4, rows.size)
        assertEquals(1, rows.count { !it.critic })
        assertEquals(setOf("Metacritic", "Rotten Tomatoes"), rows.map { it.site }.toSet())
        assertTrue(urls.any { it.endsWith("/m/the_signal_2024") })
        val prompt = reviewRequest(Work(movie), rows).toString()
        listOf(id, "M. Smith", "Alex", "Some Paper", "private plot", "outside.invalid").forEach { assertFalse(it in prompt) }
    }

    @Test fun rejectsUntrustedLinksMismatchedIdentifiersYearsAndTypes() = runBlocking {
        for (card in listOf(reference.replace("www.imdb.com", "www.imdb.com.example.org"),
            reference.replace("class=RatingProviders__item", "class=Comment__text"),
            reference.replace("tt12345678", "tt12345678/../../other"),
            reference + reference.replace(id, "tt55555555"))) {
            assertNull(imdbId(org.jsoup.Jsoup.parse(card)))
        }
        for (invalid in listOf(suggestion.replace(id, "tt11111111"), suggestion.replace("2024", "2004"),
            suggestion.replace("movie", "tvSeries"), """{"d":[]}""")) {
            assertNull(internationalTitle({ invalid }, id, Work(movie)))
        }
        for (bad in listOf(movieInfo.replace("Movie", "TVSeries"), movieInfo.replace("The Signal", "Other"),
            movieInfo.replace("2024-10", "1996-10"))) {
            assertTrue(tomatoes({ tomatoesPage(bad) }, Work(movie), "The Signal", "the-signal").isEmpty())
        }
    }

    @Test fun usesOnlySeasonOneOfTheMatchingSeries() = runBlocking {
        val series = Work(movie.copy(contentType = "series"))
        val season = """{"@type":"TVSeason","name":"Season 1","partOfSeries":
            {"@type":"TVSeries","name":"The Signal","startDate":"2024-01-01"}}"""
        for (info in listOf(season, movieInfo, season.replace("Season 1", "Season 2"),
            season.replace("2024", "2004"), season.replace("The Signal", "Other"))) {
            val result = tomatoes({ url ->
                assertEquals("https://www.rottentomatoes.com/tv/the_signal/s01", url)
                tomatoesPage(info)
            }, series, "The Signal", "the-signal")
            if (info == season) assertEquals(3, result.size) else assertTrue(result.isEmpty())
        }
    }

    @Test fun unavailableSitesAreDifferentFromEmptyResultsAndOneSiteStillWorks() = runBlocking {
        val work = Work(movie.copy(originalTitle = "The Signal"))
        assertTrue(OnlineOpinions { "" }.find(work).opinions.isEmpty())
        val recovered = OnlineOpinions { url ->
            if ("rottentomatoes.com" in url) tomatoesPage(movieInfo) else throw IOException()
        }.find(work)
        assertEquals(3, recovered.opinions.size)
        val failure = assertThrows(AiReviewError::class.java) {
            runBlocking { OnlineOpinions { throw IOException() }.find(work) }
        }
        assertTrue("недоступны" in failure.explanation)
    }
}
