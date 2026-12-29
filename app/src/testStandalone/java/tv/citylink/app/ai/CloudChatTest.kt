package tv.citylink.app.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiProvider
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.api.dto.ContentDto
import java.io.IOException

class CloudChatTest {
    private val movie = ContentDto(title = "Сигнал", originalTitle = "Signal", year = 2024, contentType = "film")
    private val secret = "A".repeat(48) + "." + "b".repeat(32)
    private val personal = "C".repeat(64)
    private class Keys(var value: String? = null) : KeyAccess {
        override fun read() = value
        override fun write(value: String) { this.value = value.ifEmpty { null } }
    }
    private val sber = Keys(personal)
    private val cloud = Keys()
    private val opinions = OnlineOpinions { url ->
        when {
            "kritikanstvo.ru/search" in url -> """<div class=cat_movies><div class=info><h5><a href="/movies/signal/">Сигнал</a></h5></div></div>"""
            "kritikanstvo.ru/movies" in url ->
                """<h1><span itemprop="name">Сигнал</span></h1><div class=page_item_info><p>май 2024 года</p></div>""" +
                    (1..4).joinToString("") { n ->
                        """<div><div class=source><a>writer-$n</a></div><div class=author><p class=quote>Мнение $n. Тишина и музыка меняют настроение сцен, даже разговоры здесь звучат тревожно.</p></div></div>"""
                    }
            else -> throw IOException()
        }
    }
    private fun repo(server: MockWebServer): ReviewRepository {
        val http = OkHttpClient.Builder().followRedirects(false).build()
        return ReviewRepository(sber, opinions,
            GigaReviews(http, server.url("/oauth").toString(), server.url("/v1/chat/completions").toString()),
            cloud = AiAccount(cloud, CloudChat(http, server.url("/cloud/v1").toString())))
    }
    private fun digest(name: String) = MockResponse().setBody(
        """{"choices":[{"finish_reason":"stop","message":{"reasoning":"hidden","content":""" +
            JsonPrimitive("""{"setup":"Радист слышит сигнал с полярной станции.","watch":"$name. Щелчки в наушниках звучат тревожно.","detail":"","choice":"Если любите загадки, прислушайтесь к переговорам.","basis":[1,2,3]}""") +
            """}}],"usage":{"total_tokens":2049}}""")

    @Test fun isolatedKeysCheckAccessEvenIfListIsPublicAndPreserveOldOnFailure() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            assertFalse(repo.hasKey(AiProvider.CLOUD))
            assertTrue(repo.hasKey())
            for ((key, model) in listOf(personal to AiModel.FOUR, secret to AiModel.ULTRA)) {
                assertThrows(AiReviewError::class.java) { runBlocking { repo.configure(key, model) } }
            }
            assertEquals(0, server.requestCount)
            server.enqueue(MockResponse().setBody("""{"choices":[{"finish_reason":"length"}]}"""))
            repo.configure(secret, AiModel.FOUR)
            val check = server.takeRequest()
            assertEquals("/cloud/v1/chat/completions", check.path)
            assertEquals("Bearer $secret", check.getHeader("Authorization"))
            assertFalse(check.body.readUtf8().contains(movie.title))
            server.enqueue(MockResponse().setResponseCode(401))
            assertThrows(AiReviewError::class.java) { runBlocking { repo.configure(secret + "X", AiModel.FOUR) } }
            assertEquals(secret, cloud.value)
            assertEquals(2, server.requestCount)
            repo.configure("", AiModel.FOUR)
            assertNull(cloud.value)
            assertEquals(personal, sber.value)
        }
    }

    @Test fun changingModelChangesTransportSchemaAndCacheWithoutCrossProviderFallback() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            cloud.value = secret
            server.enqueue(MockResponse().setBody("""{"access_token":"sber-token","expires_at":4102444800000}"""))
            server.enqueue(digest("Первый"))
            server.enqueue(digest("Второй"))
            server.enqueue(digest("Третий"))
            val ultra = repo.summary(movie, false) {}
            val four = repo.summary(movie, false, AiModel.FOUR) {}
            val max = repo.summary(movie, false, AiModel.MAX) {}
            assertEquals(3, setOf(ultra, four, max).size)
            assertEquals(2049, four.tokens)
            assertFalse(four.toString().contains("hidden"))
            assertEquals("Basic $personal", server.takeRequest().getHeader("Authorization"))
            for (model in listOf(AiModel.ULTRA, AiModel.FOUR, AiModel.MAX)) {
                val req = server.takeRequest()
                val cloudRequest = model.provider == AiProvider.CLOUD
                assertEquals(if (cloudRequest) "/cloud/v1/chat/completions" else "/v1/chat/completions", req.path)
                assertEquals(if (cloudRequest) "Bearer $secret" else "Bearer sber-token", req.getHeader("Authorization"))
                val json = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
                assertEquals(model.id, json.getValue("model").jsonPrimitive.content)
                assertEquals(if (cloudRequest) 6144 else 850, json.getValue("max_tokens").jsonPrimitive.int)
                assertEquals(!cloudRequest, "function_call" in json)
                assertEquals(cloudRequest, "json_schema" in json.getValue("response_format").jsonObject)
            }
            assertEquals(four, repo.summary(movie, false, AiModel.FOUR) { fail() })
            repo.configure("", AiModel.FOUR)
            assertEquals(ultra, repo.summary(movie, false) { fail() })
            assertTrue(assertThrows(AiReviewError::class.java) {
                runBlocking { repo.summary(movie, false, AiModel.FOUR) {} }
            }.needsKey)
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun cloudFilmRequestUsesSeparateBudgetAndDoesNotRepeatOnQuota() = runBlocking {
        MockWebServer().use { server ->
            val repo = repo(server)
            cloud.value = secret
            server.enqueue(MockResponse().setResponseCode(402))
            val error = assertThrows(AiReviewError::class.java) {
                runBlocking { repo.proposeFilms(movie, listOf(movie), AiModel.FOUR) }
            }
            assertTrue("другую модель" in error.explanation)
            assertFalse(error.needsKey)
            val req = server.takeRequest()
            assertEquals("Bearer $secret", req.getHeader("Authorization"))
            val json = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
            assertEquals("GigaChat/GigaChat-4-708B-A41", json.getValue("model").jsonPrimitive.content)
            assertEquals(8192, json.getValue("max_tokens").jsonPrimitive.int)
            assertEquals("films", json.getValue("response_format").jsonObject.getValue("json_schema")
                .jsonObject.getValue("name").jsonPrimitive.content)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun catalogIgnoresOtherProvidersEmbeddingsAndUnknownEndpoints() {
        val data = """{"data":[{"id":"GigaChat-3-Ultra"},{"id":"GigaChat-Pro"},{"id":"Embeddings"},
            {"id":"GigaChat/GigaChat-4-708B-A41","metadata":{"prompt_tokens_cost":0,"generated_tokens_cost":0}},
            {"id":"GigaChat/GigaChat-4-37B-A3","metadata":{"generated_tokens_cost":25}}]}"""
        val personal = parseModelList(data, AiProvider.SBER, mapOf("GigaChat-Ultra" to 3400L))
        assertEquals(listOf(AiModel.ULTRA, AiModel.PRO), personal.map { it.model })
        assertEquals(3400L, personal.first().remaining)
        val models = parseModelList(data, AiProvider.CLOUD)
        assertEquals(listOf(AiModel.FOUR, AiModel.FOUR_SMALL), models.map { it.model })
        assertFalse(models.first().paid)
        assertTrue(models.last().paid)
    }
}
