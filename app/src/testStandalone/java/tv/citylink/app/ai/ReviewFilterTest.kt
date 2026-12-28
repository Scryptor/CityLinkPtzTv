package tv.citylink.app.ai

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.AiStage
import tv.citylink.app.data.api.dto.ContentDto

class ReviewFilterTest {
    private val film = ContentDto(title = "Сигнал", originalTitle = "Signal", year = 2024, contentType = "film")
    private val refused get() = MockResponse().setBody("""{"choices":[{"finish_reason":"blacklist","message":{"content":"FILTERED_CONTENT"}}]}""")
    private val advice = "Если любите разгадывать загадки, прислушайтесь к переговорам по рации."
    private fun done(basis: String = "1,2,3"): MockResponse {
        val text = """{"setup":"Радист слышит сигнал с заброшенного маяка.","watch":"В тишине слышно дыхание собеседника.","detail":"","choice":"$advice","basis":[$basis]}"""
        return MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":${JsonPrimitive(text)}}}]}""")
    }

    private fun session(authors: Int, vararg responses: MockResponse, extraSite: Boolean = false, test: (ReviewRepository, MockWebServer) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}"""))
            responses.forEach(server::enqueue)
            // Лишний запрос сразу провалит тест, не дожидаясь сетевого таймаута.
            server.enqueue(MockResponse().setResponseCode(429))
            val keys = object : KeyAccess {
                override fun read() = "test"
                override fun write(value: String) = error("Авторизацию менять не нужно")
            }
            val web = OnlineOpinions { url ->
                when {
                    "kritikanstvo.ru/search" in url -> """<div class=cat_movies><div class=info><h5><a href="/movies/signal/">Сигнал</a></h5></div></div>"""
                    "kritikanstvo.ru/movies" in url -> """
                        <h1><span itemprop="name">Сигнал</span></h1><div class=page_item_info><p>май 2024 года</p></div>""" +
                        (1..authors).joinToString("") { n ->
                            """<div><div class=source><a>writer-$n</a></div><div class=author><p class=quote>Мнение $n. Тишина и музыка меняют настроение сцен, даже разговоры здесь звучат тревожно.</p></div></div>"""
                        }
                    extraSite && "metacritic.com/movie/signal/critic" in url ->
                        """<script data-hid="product-reviews-json-ld">{"@type":"Movie","name":"Signal","datePublished":"2024-01-01"}</script>""" +
                            (1..authors).joinToString("") { n ->
                                """<div data-testid="review-card"><b data-testid="review-card-author">paper-$n</b>
                                <span data-testid="review-quote-text">Наблюдение $n. Темп фильма замедляется в середине, когда герои снова обсуждают загадку с маяком.</span></div>"""
                            }
                    else -> throw IOException()
                }
            }
            val client = OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build()
            val ai = GigaReviews(client, server.url("/oauth").toString(), server.url("/chat").toString())
            test(ReviewRepository(keys, web, ai), server)
        }
    }

    private fun MockWebServer.reviews(): List<String> {
        val request = takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("/chat", request.path)
        val body = request.body.readUtf8()
        assertFalse(body.contains("writer-"))
        assertFalse(body.contains("FILTERED_CONTENT"))
        val data = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray.last()
            .jsonObject.getValue("content").jsonPrimitive.content
        return Json.parseToJsonElement(data).jsonObject.getValue("отзывы").jsonArray.mapIndexed { i, item ->
            assertEquals(i + 1, item.jsonObject.getValue("номер").jsonPrimitive.int)
            item.jsonObject.getValue("текст").jsonPrimitive.content
        }
    }

    @Test fun retriesWithOtherAuthorsAndCachesOnlyTheSuccessfulOverview() {
        session(8, refused, done()) { repo, server ->
            val stages = mutableListOf<AiStage>()
            val summary = runBlocking { repo.summary(film, false) { stages.add(it) } }
            assertEquals(advice, summary.paragraphs.last())
            assertEquals(3, summary.opinions)
            assertEquals(listOf("Критиканство"), summary.sources)
            assertEquals(listOf(AiStage.SEARCHING, AiStage.WRITING, AiStage.RETRYING), stages)
            assertEquals(summary, runBlocking { repo.summary(film, false) { fail("Ожидался кеш") } })
            assertEquals(3, server.requestCount)
            assertEquals("/oauth", server.takeRequest().path)
            val original = server.reviews()
            val other = server.reviews()
            assertTrue(original.size >= 3 && other.size >= 3)
            assertTrue(original.intersect(other.toSet()).isEmpty())
        }
    }

    @Test fun keepsBothSitesAndAFullFirstSampleWhenThereArePlentyOfReviews() {
        session(14, refused, done("1,2,12"), extraSite = true) { repo, server ->
            val result = runBlocking { repo.summary(film, false) {} }
            assertEquals(setOf("Критиканство", "Metacritic"), result.sources.toSet())
            assertEquals(3, result.opinions)
            assertEquals("/oauth", server.takeRequest().path)
            val first = server.reviews()
            val other = server.reviews()
            assertEquals(16, first.size)
            assertEquals(12, other.size)
            assertEquals(28, (first + other).toSet().size)
            for (rows in listOf(first, other)) {
                assertTrue(rows.any { it.startsWith("Наблюдение") })
                assertTrue(rows.any { it.startsWith("Мнение") })
            }
        }
    }

    @Test fun twoRefusalsExplainTheFilterWithoutAThirdAttemptOrCachingTheFailure() {
        session(6, refused, refused, done()) { repo, server ->
            val error = assertThrows(AiReviewError::class.java) { runBlocking { repo.summary(film, false) {} } }
            assertEquals(3, server.requestCount)
            assertFalse(error.needsKey)
            assertTrue(error.explanation.contains("фильтр", ignoreCase = true))
            assertTrue(error.explanation.contains("обе"))
            assertFalse(error.explanation.contains("FILTERED_CONTENT"))
            assertEquals(advice, runBlocking { repo.summary(film, false) {} }.paragraphs.last())
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun refusesToRecycleTheSameAuthorsWhenThereAreFewerThanSix() {
        for (n in 3..5) session(n, refused) { repo, server ->
            val error = assertThrows(AiReviewError::class.java) { runBlocking { repo.summary(film, false) {} } }
            assertFalse(error.needsKey)
            assertEquals(2, server.requestCount)
            assertTrue(error.explanation.contains("фильтр", ignoreCase = true))
            assertTrue(error.explanation.contains("других авторов"))
        }
    }

    @Test fun secondAnswerMustStillCiteThreeAuthorsFromTheNewSample() {
        session(6, refused, done("1,2,4"), done()) { repo, server ->
            val error = assertThrows(AiReviewError::class.java) { runBlocking { repo.summary(film, false) {} } }
            assertTrue(error.explanation.contains("мнения"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun aServiceFailureCannotMultiplyTheModerationRetryInEitherOrder() {
        fun unavailable() = MockResponse().setResponseCode(503)
        session(8, refused, unavailable(), done()) { repo, server ->
            val error = assertThrows(AiReviewError::class.java) { runBlocking { repo.summary(film, false) {} } }
            assertTrue(error.explanation.contains("временно недоступен"))
            assertEquals(3, server.requestCount)
        }
        session(8, unavailable(), refused, done()) { repo, server ->
            val error = assertThrows(AiReviewError::class.java) { runBlocking { repo.summary(film, false) {} } }
            assertTrue(error.explanation.contains("фильтр", ignoreCase = true))
            assertFalse(error.explanation.contains("обе"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun moderationAndEditingShareOneRetry() {
        session(8, done("1"), refused, done()) { repo, server ->
            val error = assertThrows(AiReviewError::class.java) { runBlocking { repo.summary(film, false) {} } }
            assertTrue(error.explanation.contains("фильтр", ignoreCase = true))
            assertFalse(error.explanation.contains("обе"))
            assertEquals(3, server.requestCount)
        }
    }
}
