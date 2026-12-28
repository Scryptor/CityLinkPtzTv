package tv.citylink.app.ai

import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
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
import tv.citylink.app.data.api.dto.GenreDto

class AiReviewsTest {
    private val movie = ContentDto(title = "Сигнал", originalTitle = "Signal", year = 2024,
        contentType = "film", description = "PRIVATE", libraryRating = 2)
    private val work = Work(movie)
    private val opinions = (1..8).map { i -> Opinion("MyShows", "writer-$i", false,
        "Отзыв номер $i. Тишина и музыка меняют настроение сцен, даже разговоры здесь звучат тревожно.") }
    private val setup = "Радист на полярной станции принимает сигнал с заброшенного маяка."
    private val watch = "В паузах между словами слышно только, как кто-то дышит в микрофон."
    private val detail = "Даже обычный разговор по рации из-за этого звучит тревожно."
    private val choice = "Если хочется разгадать тайну самому, слушайте переговоры. В них спрятаны подсказки."
    private fun completion(
        basis: String = "1,2,3",
        intro: String = setup,
        finish: String = "stop",
        middle: String = "",
        extra: String = "",
        advice: String = choice,
    ): String {
        val digest = """{"setup":"$intro","watch":"$middle","detail":"$extra","choice":"$advice","basis":[$basis]}"""
        return """{"choices":[{"finish_reason":"$finish","message":{"content":${JsonPrimitive(digest)}}}]}"""
    }

    @Test fun samplesDistinctOpinionsAcrossSourcesAndRejectsSpam() {
        val other = opinions.first().copy(by = "critic", critic = true, site = "Metacritic", text = "Another " + opinions[0].text)
        val extra = listOf(
            opinions[1].copy(by = opinions[0].by),
            opinions[0].copy(by = "repost"),
            opinions[0].copy(by = "ad", text = "https://example.org " + opinions[0].text),
            opinions[0].copy(by = "leak", text = "Спойлер " + opinions[0].text),
        )
        val result = balance(listOf(listOf(opinions[0]) + extra + opinions.drop(2), listOf(other)))
        assertEquals(8, result.size)
        assertEquals(other, result[1])
        assertEquals(result.size, result.distinctBy { it.text }.size)
    }

    @Test fun matchesExactYearAndSeriesIncludingPilotInsteadOfNamesakeFilm() = runBlocking {
        val fixture = OnlineOpinions { url ->
            when {
                "myshows.me/search" in url -> """
                    <a class=MovieCard href='/movie/7/'><b class=MovieCard__title>Сигнал</b><i class=MovieCard__info-item>2024</i></a>
                    <a class=ShowCard href='/view/1/'><b class=ShowCard__title>Сигнал</b><i class=ShowCard__info-item>2015</i></a>
                    <a class=ShowCard href='/view/2/'><b class=ShowCard__title>Сигнал</b><i class=ShowCard__info-item>2024</i></a>"""
                url.endsWith("/view/2/") -> """<meta property="og:title" content="Сигнал (2024)"><div class="EpisodesBySeason__season"><h3 id="season-1">1 сезон</h3>
                    <div class="EpisodesBySeason__episode"><span class="RowEpisodeBySeason__skeleton-number">1</span>
                    <a class="RowEpisodeBySeason__skeleton-title" href="/view/episode/1/">Начало</a></div>
                    <div class="EpisodesBySeason__episode"><span class="RowEpisodeBySeason__skeleton-number">2</span>
                    <a class="RowEpisodeBySeason__skeleton-title" href="/view/episode/2/">Вторая</a></div>
                    <div class="EpisodesBySeason__episode"><span class="RowEpisodeBySeason__skeleton-number">8</span>
                    <a class="RowEpisodeBySeason__skeleton-title" href="/view/episode/8/">Итог</a></div></div>"""
                url.endsWith("/view/episode/1/") -> "<title>Сигнал 1 сезон 1 серия</title>" +
                    opinions.joinToString("") { "<div class=Comment__body><a class=Comment__name>${it.by}</a><div class=Comment__text>${it.text}</div></div>" }
                url.endsWith("/view/episode/2/") -> """<title>Сигнал 1 сезон 2 серия</title>
                    <div class=Comment__body><a class=Comment__name>second</a><div class=Comment__text>
                    Атмосфера города хорошо передана в этом сезоне. Саундтрек запомнился больше всего, музыка надолго осталась со мной.</div></div>"""
                "/tv/signal/" in url -> meta("TVSeries", "2015")
                "/tv/signal-2024/critic" in url -> meta("TVSeries", "2024")
                "/tv/signal-2024/user" in url -> throw IOException()
                else -> error("Unexpected URL: $url")
            }
        }
        val rows = fixture.find(Work(movie.copy(contentType = "series"))).opinions
        assertEquals(10, rows.size)
        assertEquals("2024", rows.single { it.critic }.by)
        assertEquals(9, rows.count { !it.critic })
    }

    private fun meta(type: String, year: String) = """
        <script data-hid="product-reviews-json-ld" type="application/ld+json">
        {"@type":"$type","name":"Signal","datePublished":"$year-01-01"}</script>
        <div data-testid="review-card"><b data-testid="review-card-author">$year</b>
        <div data-testid="review-quote-text">Критик $year. Длинная вступительная сцена с тревожной музыкой создаёт настроение для всего фильма.</div></div>"""

    @Test fun rejectsOffSiteLinksWrongKindAndWrongYear() = runBlocking {
        val web = OnlineOpinions { url ->
            when {
                "myshows.me/search" in url -> """<a class="MovieCard" href="https://other.invalid/"><span class="MovieCard__title">Сигнал</span><i class="MovieCard__info-item">2024</i></a>"""
                "kritikanstvo.ru/search" in url -> """<div class=cat_movies><div class=info><h5><a href="/movies/signal/">Сигнал</a></h5></div></div>"""
                "kritikanstvo.ru/movies" in url -> critics("2012")
                "metacritic.com/movie" in url -> meta("TVSeries", "2024")
                "rottentomatoes.com/m/" in url -> throw HttpFailure(404)
                else -> error(url)
            }
        }
        assertTrue(web.find(work).opinions.isEmpty())
    }

    private fun critics(year: String) = """
        <h1><span itemprop="name">Сигнал</span></h1><div class=page_item_info><p>май $year года</p></div>""" +
        opinions.joinToString("") { "<div><div class=source><a>${it.by}</a></div><div class=author><p class=quote>${it.text}</p></div></div>" }

    @Test fun privateDataAndAuthorNamesNeverEnterThePrompt() {
        val json = reviewRequest(work, opinions).toString()
        for (secret in listOf("PRIVATE", "writer-", "libraryRating", "watchProgress", "sourceId", "karelia.pro"))
            assertFalse(json.contains(secret))
        assertTrue(json.contains("Сигнал"))
        assertTrue(json.contains(opinions[2].text))
        assertTrue(json.contains("json_schema"))
    }

    @Test fun onlyPublicGenresAndOpeningSentencesAccompanyOpinions() {
        val card = movie.copy(
            sourceSite = "video", sourceId = 123,
            genres = listOf(GenreDto(1, "Детектив"), GenreDto(2, "Триллер"), GenreDto(3, "https://bad.example")),
            description = "<p>На маяке пропал свет. &nbsp;Радист идёт на поиски.</p> Туман сгущается. Секрет раскрыт.",
        )
        val json = reviewRequest(Work(card), opinions)
        val message = json.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content
        val data = Json.parseToJsonElement(message).jsonObject
        assertEquals("На маяке пропал свет. Радист идёт на поиски. Туман сгущается.", data["начало описания"]?.jsonPrimitive?.content)
        assertEquals(listOf("Детектив", "Триллер"), data.getValue("жанры").jsonArray.map { it.jsonPrimitive.content })
        for (field in listOf("sourceId", "bad.example", "Секрет", "libraryRating", "writer-")) assertFalse(field in message)
        for (value in listOf("Слишком коротко.", "Без конца предложения", "Я".repeat(521) + ".",
            "В финале расследования раскрыта тайна.", "Подробности на https://example.org или у @author.")) {
            assertEquals("", Work(card.copy(description = value)).premise)
        }
        assertEquals("", Work(card.copy(sourceSite = "")).premise)
        assertEquals("", Work(card.copy(sourceId = 0)).premise)
    }

    @Test fun skipsSpoilersGameReviewsAndLaterSeasonsBeforeSampling() {
        val rows = listOf("У героя убивают друга.", "Расскажу про финал.", "Great gameplay!",
            "Season 2 was different.", "Второй сезон был лучше.", "В кадре всё время идёт дождь.")
            .mapIndexed { i, text -> opinions[i].copy(text = "$text ${opinions[i].text}") }
        assertEquals(listOf(rows.last()), balance(listOf(rows), series = true))
    }

    @Test fun excerptsKeepCompleteSentencesAndSkipLongPlotRecaps() {
        val text = "В первой серии тихо и даже уютно. Затем музыка резко обрывается, и становится тревожно."
        val row = opinions[0].copy(text = "$text А дальше подробно перескажу все события.")
        val noStop = opinions[1].copy(text = "много подробностей ".repeat(30))
        val rows = balance(listOf(listOf(row, noStop)))
        assertEquals(listOf(row.copy(text = text)), rows)
    }

    @Test fun keepsOpeningAndDecisionWithZeroOneOrTwoDetails() {
        assertEquals(listOf(setup, choice), readSummary(completion(), opinions).paragraphs)
        assertEquals(listOf(setup, watch, choice), readSummary(completion(middle = watch), opinions).paragraphs)
        assertEquals(listOf(setup, watch, detail, choice),
            readSummary(completion(middle = watch, extra = detail), opinions).paragraphs)
    }

    @Test fun needsSeveralRealReferencesAndCompleteParagraphs() {
        val summary = readSummary(completion("3,1,2,1"), opinions)
        assertEquals(3, summary.opinions)
        assertEquals(listOf("MyShows"), summary.sources)
        assertEquals(choice, summary.paragraphs.last())
        val multiple = opinions + opinions.first().copy(site = "Критиканство", by = "Другое издание")
        assertThrows(AiReviewError::class.java) { readSummary(completion(), multiple) }
        assertEquals(2, readSummary(completion("1,3,9"), multiple).sources.size)
        for (invalid in listOf(completion(""), completion("1,1,1"), completion("1,2,12"), completion("0,1,2"),
            completion(intro = choice), completion(intro = "Спойлер! $setup"), completion(finish = "length"),
            completion(intro = ""), completion(advice = ""), completion(middle = watch, extra = watch.uppercase()),
            completion(extra = "В финале становится ясно, откуда пришёл первый сигнал."),
            completion(advice = "Любовь к космической фантастике решает восприятие."),
            completion(advice = "В отзыве №5 советуют следить за диалогами."),
            completion(middle = "Напряжение растёт от ощущения огромного, но тихого масштаба."),
            completion(intro = "https://example.com $setup"), completion(intro = setup.repeat(10)))) {
            assertThrows(AiReviewError::class.java) { readSummary(invalid, opinions) }
        }
    }

    @Test fun removesInlineReferencesAndTruncatedSentenceFromStructuredAnswer() {
        val raw = setup.dropLast(1) + " (отзывы 4, 13, 15). Сериал подойдёт тем, кто ищет не только научную"
        assertEquals(setup, readSummary(completion(intro = raw), opinions).paragraphs.first())
        assertEquals(setup, readSummary(completion(intro = setup + " [1, 2]"), opinions).paragraphs.first())
        assertThrows(AiReviewError::class.java) {
            readSummary(completion(intro = setup.dropLast(1)), opinions)
        }
    }

    @Test fun stripsEmptyEndingButRejectsARevealedOutcome() {
        val useful = "Ради игры актёров стоит посмотреть этот триллер."
        val padded = useful.dropLast(1) + ", который держит в напряжении до самого финала."
        assertEquals(useful, readSummary(completion(advice = padded), opinions).paragraphs.last())
        assertThrows(AiReviewError::class.java) {
            readSummary(completion(advice = "В финале выясняется, кто подал этот сигнал."), opinions)
        }
    }

    @Test fun retriesOnceWhenOnlyOneAvailableSiteWasUsed() {
        MockWebServer().use { server ->
            server.start()
            val mix = opinions + opinions.first().copy(site = "Критиканство", by = "Рецензент")
            server.enqueue(MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}"""))
            server.enqueue(MockResponse().setBody(completion("1,2,3")))
            server.enqueue(MockResponse().setBody(completion("1,2,5")))
            val chat = GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString())
            val result = runBlocking { chat.write("test-key", work, mix) }
            assertEquals(listOf("Критиканство", "MyShows"), result.sources)
            assertEquals(3, server.requestCount)
            server.takeRequest()
            assertTrue(server.takeRequest().body.readUtf8().contains("Критиканство — 9"))
            val retry = server.takeRequest().body.readUtf8()
            assertTrue(retry.contains("Критиканство — 1 / MyShows — 2,3,4,5."))
            assertFalse(retry.contains("Отзыв номер 5."))
        }
    }

    @Test fun retriesWhenTextHasNoReferencesButHonorsAnExplicitLackOfEvidence() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}"""))
            server.enqueue(MockResponse().setBody(completion(basis = "")))
            server.enqueue(MockResponse().setBody(completion()))
            server.enqueue(MockResponse().setBody(completion(basis = "", intro = "", advice = "")))
            val chat = GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString())
            assertEquals(3, runBlocking { chat.write("test-key", work, opinions) }.opinions)
            val error = assertThrows(AiReviewError::class.java) {
                runBlocking { chat.write("test-key", work, opinions) }
            }
            assertTrue("мало независимых отзывов" in error.explanation)
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun retriesOneTransientServiceErrorOnlyAndNeverRetriesQuotaOrModeration() {
        MockWebServer().use { server ->
            server.start()
            val client = GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString())
            server.enqueue(MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}"""))
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setBody(completion()))
            assertEquals(3, runBlocking { client.write("test", work, opinions) }.opinions)
            assertEquals(3, server.requestCount)
            listOf(503, 503, 429).forEach { server.enqueue(MockResponse().setResponseCode(it)) }
            server.enqueue(MockResponse().setBody(completion(finish = "blacklist")))
            for (expected in listOf(503, 429)) {
                val failure = assertThrows(HttpFailure::class.java) { runBlocking { client.write("test", work, opinions) } }
                assertEquals(expected, failure.status)
            }
            val blocked = assertThrows(AiReviewError::class.java) { runBlocking { client.write("test", work, opinions) } }
            assertTrue(blocked.explanation.contains("GigaChat"))
            assertEquals(7, server.requestCount)
        }
    }

    @Test fun retriesAVagueRecommendationOnceWithAnEditingHint() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}"""))
            server.enqueue(MockResponse().setBody(completion(advice = "Всё зависит от любви к космической фантастике.")))
            server.enqueue(MockResponse().setBody(completion(middle = watch)))
            val chat = GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString())
            val result = runBlocking { chat.write("test-key", work, opinions) }
            assertEquals(listOf(setup, watch, choice), result.paragraphs)
            assertEquals(3, server.requestCount)
            server.takeRequest()
            assertFalse("Перепиши короче" in server.takeRequest().body.readUtf8())
            assertTrue("Перепиши короче" in server.takeRequest().body.readUtf8())
        }
    }

    @Test fun handlesTruncatedAndMalformedAnswersWithoutShowingPartialText() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}"""))
            server.enqueue(MockResponse().setBody(completion(finish = "length")))
            server.enqueue(MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":"{}"}}]}"""))
            val chat = GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString())
            val error = assertThrows(AiReviewError::class.java) {
                runBlocking { chat.write("test-key", work, opinions) }
            }
            assertTrue("неполный обзор" in error.explanation)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun retriesAnUnfinishedParagraphOnceButNeverShowsIt() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}"""))
            repeat(2) { server.enqueue(MockResponse().setBody(completion(intro = setup.dropLast(1)))) }
            val chat = GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString())
            assertThrows(AiReviewError::class.java) {
                runBlocking { chat.write("test-key", work, opinions) }
            }
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun tooFewReviewsNeverReachTheModel() {
        val keys = object : KeyAccess {
            override fun read() = "unused"
            override fun write(value: String) = Unit
        }
        val stages = mutableListOf<AiStage>()
        val web = OnlineOpinions { "<html></html>" }
        val repo = ReviewRepository(keys, web, GigaReviews(OkHttpClient(), "invalid", "invalid"))
        val error = assertThrows(AiReviewError::class.java) {
            runBlocking { repo.summary(movie, false) { stages.add(it) } }
        }
        assertTrue(error.explanation.contains("мало"))
        assertEquals(listOf(AiStage.SEARCHING), stages)
    }

    @Test fun sparseResultsExplainTheCountWithoutSendingAnApiRequest() {
        val keys = object : KeyAccess {
            override fun read() = "unused"
            override fun write(value: String) = Unit
        }
        for (count in 0..2) {
            val fixture = OnlineOpinions { url ->
                when {
                    "kritikanstvo.ru/search" in url -> """<div class=cat_movies><div class=info><h5><a href="/movies/signal/">Сигнал</a></h5></div></div>"""
                    "kritikanstvo.ru/movies" in url -> critics("2024").split("<div><div class=source>")
                        .take(count + 1).joinToString("<div><div class=source>")
                    else -> ""
                }
            }
            val repo = ReviewRepository(keys, fixture, GigaReviews(OkHttpClient(), "invalid", "invalid"))
            val error = assertThrows(AiReviewError::class.java) {
                runBlocking { repo.summary(movie, false) { assertEquals(AiStage.SEARCHING, it) } }
            }
            assertTrue(error.explanation, listOf("фильм вышел недавно", "один подходящий отзыв", "два подходящих отзыва")[count] in error.explanation)
        }
        val series = ReviewRepository(keys, OnlineOpinions { "" }, GigaReviews(OkHttpClient(), "invalid", "invalid"))
        val error = assertThrows(AiReviewError::class.java) {
            runBlocking { series.summary(movie.copy(contentType = "series"), false) {} }
        }
        assertTrue("сериал вышел недавно" in error.explanation)
    }

    @Test fun resolutionNeedsIndependentAgreeingSourcesAndCannotRevealEvents() {
        fun row(i: Int, text: String) = opinions[i].copy(text = text)
        val first = row(0, "Финал открытый. Дальше автор пересказывает все события.")
        val second = row(1, "Мне понравилась открытая концовка. И вот чем кончается история.")
        val pair = listOf(first, second)
        assertNull(endingNote(pair, series = true))
        assertNull(endingNote(listOf(first), false))
        assertNull(endingNote(listOf(first, first.copy(by = "copy")), false))
        assertNull(endingNote(listOf(first, second.copy(by = first.by)), false))
        assertNull(endingNote(pair + row(2, "В конце всё стало понятно."), false))
        assertNull(endingNote(listOf(row(1, "Финал бесподобен."), row(2, "А мне концовка не понравилась.")), false))
        assertNull(endingNote(listOf(row(1, "Это не открытый финал."), second), false))
        assertNull(endingNote(listOf(first, row(2, "Спойлер. Финал открытый.")), false))
        val note = requireNotNull(endingNote(pair, false))
        val plain = listOf(opinions[2], opinions[3], opinions[4])
        val response = readSummary(completion(middle = watch, extra = detail), plain, note)
        assertEquals(5, response.opinions)
        assertEquals(choice, response.paragraphs.last())
        assertTrue("Финал открытый" in response.paragraphs[3])
        assertFalse(response.toString().contains("пересказывает"))
        val filtered = balance(listOf(plain + pair))
        val prompt = reviewRequest(work, filtered).toString()
        assertFalse("пересказывает все события" in prompt)
        assertFalse("вот чем кончается" in prompt)
        assertEquals(plain, filtered)
    }

    @Test fun fallsBackToSafeCatalogOpeningWhenCompressionChangesASeparationIntoCohabitation() {
        val original = "Во время шторма пропал радист. Его сестра годами слушает записи переговоров. Вдруг в эфире снова звучит знакомый голос."
        val bad = completion(intro = "Женщина много лет живёт с пропавшим братом и слушает записи его голоса.")
        assertEquals(original, readSummary(bad, opinions, premise = original).paragraphs.first())
        assertThrows(AiReviewError::class.java) { readSummary(bad, opinions) }
        assertThrows(AiReviewError::class.java) { readSummary(bad, opinions, premise = "$original В финале ответ.") }
        assertEquals(setup, readSummary(completion(), opinions, premise = original).paragraphs.first())
    }

    @Test fun distinguishesUnderstandingFromAnOpenEndingAndDiscussion() {
        fun note(a: String, b: String) = endingNote(listOf(opinions[1].copy(text = a), opinions[2].copy(text = b)), false)?.sentence.orEmpty()
        assertTrue("становится понятно" in note("К финалу всё понятно.", "The ending is clear."))
        assertTrue("осталась непонятной" in note("Я так и не понял концовку.", "Концовку не совсем поняла."))
        assertTrue("спорят" in note("Мы спорили о финале.", "The ending sparked debates among us."))
        assertTrue("открытый" in note("Финал остаётся открытым.", "An open-ended ending."))
    }

    @Test fun prioritizesPacingWithoutCopyingUnrelatedSentencesOrInventingPacing() {
        val tempo = "В середине действие провисает, поскольку герои трижды обсуждают одну и ту же улику."
        val long = opinions[1].copy(by = "new", text = "Долго описываю декорации. ".repeat(20) + tempo + " А потом расскажу сюжет.")
        val plain = (1..25).map { i -> opinions[0].copy(by = "author-$i", text = "Сцена $i. " + opinions[0].text) }
        val found = balance(listOf(plain + long))
        assertEquals(tempo, found.first().text)
        assertFalse(pace.containsMatchIn("Сериал затянул меня с первой же минуты."))
        assertTrue(pace.containsMatchIn("Сериал затянут, особенно в начале."))
        assertFalse(pace.containsMatchIn("Температура на планете низкая."))
        val result = completion(middle = tempo)
        assertThrows(AiReviewError::class.java) { readSummary(result, opinions) }
        assertEquals(tempo, readSummary(result, found).paragraphs[1])
        assertEquals(watch, readSummary(completion(middle = "$watch Темп не провисает."), opinions).paragraphs[1])
    }

    @Test fun authorizationDistinguishesCertificateTlsAndDnsErrorsWithoutLeakingExceptions() {
        val keys = object : KeyAccess {
            override fun read() = "test"
            override fun write(value: String) = error("Keep the current key")
        }
        val certificate = SSLHandshakeException("private").apply { initCause(CertificateException("private")) }
        for ((error, hint) in listOf(
            certificate to "сертификат",
            SSLPeerUnverifiedException("private") to "сертификат",
            SSLHandshakeException("private") to "защищённое соединение",
            UnknownHostException("private") to "DNS",
            IOException("private") to "Нет связи",
        )) {
            val client = OkHttpClient.Builder().addInterceptor { throw error }.build()
            val repo = ReviewRepository(keys, OnlineOpinions { error("No search") }, GigaReviews(client))
            val message = assertThrows(AiReviewError::class.java) { runBlocking { repo.checkKey() } }
            assertTrue(message.explanation.contains(hint))
            assertFalse(message.needsKey)
            assertFalse(message.explanation.contains("private"))
        }
    }

    @Test fun keyManagementChecksOAuthWithoutReadingSitesOrGeneratingAndKeepsWorkingKey() {
        MockWebServer().use { server ->
            server.start()
            val old = "K".repeat(64)
            val invalid = "Z".repeat(64)
            var stored: String? = null
            val store = object : KeyAccess {
                override fun read() = stored
                override fun write(value: String) { stored = value.ifEmpty { null } }
            }
            val repo = ReviewRepository(store, OnlineOpinions { error("No search in settings") },
                GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString()))
            fun ok() = MockResponse().setBody("""{"access_token":"valid","expires_at":4102444800000}""")
            assertFalse(runBlocking { repo.hasKey() })
            assertThrows(AiReviewError::class.java) { runBlocking { repo.checkKey() } }
            assertThrows(AiReviewError::class.java) { runBlocking { repo.configure("   ") } }
            assertEquals(0, server.requestCount)
            server.enqueue(ok())
            runBlocking { repo.configure(" $old ") }
            assertTrue(runBlocking { repo.hasKey() })
            server.enqueue(MockResponse().setResponseCode(401))
            assertThrows(AiReviewError::class.java) { runBlocking { repo.configure(invalid) } }
            assertEquals(old, stored)
            server.enqueue(ok())
            runBlocking { repo.checkKey() }
            server.enqueue(MockResponse().setResponseCode(503))
            assertThrows(AiReviewError::class.java) { runBlocking { repo.checkKey() } }
            assertEquals(old, stored)
            runBlocking { repo.configure("") }
            assertFalse(runBlocking { repo.hasKey() })
            assertEquals(4, server.requestCount)
            for (key in listOf(old, invalid, old, old)) {
                val request = server.takeRequest()
                assertEquals("/oauth", request.path)
                assertEquals("Basic $key", request.getHeader("Authorization"))
            }
        }
    }

    @Test fun realOAuthFlowWithFakeKeyCacheRefreshAndRemoval() {
        MockWebServer().use { server ->
            server.start()
            fun queued(body: String) { server.enqueue(MockResponse().setBody(body)) }
            fun token(name: String) { queued("""{"access_token":"$name","expires_at":4102444800000}""") }
            token("one")
            server.enqueue(MockResponse().setResponseCode(401))
            token("two")
            queued(completion())
            queued(completion())
            val keys = object : KeyAccess {
                private var key: String? = null
                override fun read() = key
                override fun write(value: String) { key = value.ifEmpty { null } }
            }
            var pages = 0
            val web = OnlineOpinions { url ->
                if ("kritikanstvo.ru" !in url) throw IOException()
                pages++
                if ("/search/" in url) """<div class=cat_movies><div class=info><h5><a href="/movies/signal/">Сигнал</a></h5></div></div>"""
                else critics("2024")
            }
            val chat = GigaReviews(OkHttpClient(), server.url("/oauth").toString(), server.url("/chat").toString())
            val repo = ReviewRepository(keys, web, chat)
            fun load(refresh: Boolean = false) = runBlocking { repo.summary(movie, refresh) {} }
            assertTrue(assertThrows(AiReviewError::class.java) { load() }.needsKey)
            assertEquals(0, pages)
            val key = "A".repeat(100)
            runBlocking { repo.configure(key) }
            val stages = mutableListOf<AiStage>()
            val result = runBlocking { repo.summary(movie, false) { stages.add(it) } }
            assertEquals(listOf(AiStage.SEARCHING, AiStage.WRITING), stages)
            assertEquals(result, load())
            assertEquals(2, pages)
            assertEquals(result, load(true))
            assertEquals(4, pages)
            assertEquals(5, server.requestCount)
            assertEquals("Basic $key", server.takeRequest().getHeader("Authorization"))
            assertEquals("Bearer one", server.takeRequest().getHeader("Authorization"))
            assertEquals("/oauth", server.takeRequest().path)
            assertEquals("Bearer two", server.takeRequest().getHeader("Authorization"))
            assertEquals("Bearer two", server.takeRequest().getHeader("Authorization"))
            runBlocking { repo.configure("") }
            assertTrue(assertThrows(AiReviewError::class.java) { load() }.needsKey)
        }
    }
}
