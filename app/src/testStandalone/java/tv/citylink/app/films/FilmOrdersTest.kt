package tv.citylink.app.films

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.ai.FilmProposal
import tv.citylink.app.ai.ProposedMovie
import tv.citylink.app.ai.proposalRequest
import tv.citylink.app.ai.readProposal
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.LibraryUpsertRequest
import tv.citylink.app.data.api.dto.ProgressRequest
import tv.citylink.app.local.*

class FilmOrdersTest {
    private val guardians = filmGuide.single { it.id == "guardians" }
    private val starWars = filmGuide.single { it.id == "starwars" }
    private val prefs = TestFilmStore()
    private var aiCalls = 0
    private var clock = 1_700_000_000_000L
    private var answer: FilmProposal? = null

    private fun test(block: suspend (LocalEnv, FilmOrderRepository) -> Unit) = runBlocking {
        val env = LocalEnv(this)
        try { block(env, repository(env)) } finally { env.close() }
    }

    private fun repository(env: LocalEnv) = FilmOrderRepository(
        KareliaClient(env.http, minIntervalMs = 0, base = env.karelia::base), prefs, env.db,
        propose = { _, _, _ -> aiCalls++; answer }, now = { clock },
    )

    private fun FilmPart.card() = ContentDto(
        sourceSite = "video", sourceId = sourceId, title = title, ratingKpId = kp.toString(),
        year = year, contentType = "film", filesCount = 2,
    )

    @Test fun verifiedLineupsAndEverySuccessor() = test { env, repo ->
        val sequences = mapOf(
            "guardians" to "689066 841263 1044280",
            "starwars" to "333 338 447 6695 844 5619 714888 718223 718222",
            "potter" to "689 688 322 8408 48356 89515 276762 407636",
            "middle-earth" to "328 312 3498 278522 408876 694633",
            "pirates" to "4374 63991 102124 427076 575180",
            "matrix" to "301 299 316 1294123",
            "back-to-the-future" to "476 5502 7103",
            "wick" to "762738 885658 1009536 1267348",
            "dark-knight" to "47237 111543 437410",
            "mission" to "3961 3447 9552 472362 678549 926540 1229684 1229683",
            "fast" to "666 323 106079 395978 496943 594736 754481 894027 964318 959062",
            "indy" to "339 7122 472 38904 468846",
            "jurassic" to "7121 1060 2982 594554 924311 1115098 5450952",
            "hunger" to "468581 602373 661911 663715 1289334 5927239",
            "iron-man" to "61237 411924 462762",
            "deadpool" to "462360 961715 1008444",
        )
        val story = mapOf(
            "starwars" to "6695 844 5619 333 338 447 714888 718223 718222",
            "middle-earth" to "278522 408876 694633 328 312 3498",
            "fast" to "666 323 395978 496943 594736 106079 754481 894027 964318 959062",
            "indy" to "7122 339 472 38904 468846",
            "hunger" to "1289334 5927239 468581 602373 661911 663715",
        )
        assertEquals(sequences.keys, filmGuide.map { it.id }.toSet())
        val all = filmGuide.flatMap { it.parts }
        assertEquals(all.size, all.distinctBy { it.kp }.size)
        assertEquals(all.size, all.distinctBy { it.sourceId }.size)
        for (cycle in filmGuide) {
            for (byStory in listOf(false, true)) {
                val expected = (if (byStory) story[cycle.id] else null) ?: sequences.getValue(cycle.id)
                val ids = expected.split(" ").map { it.toInt() }
                repo.saveOrder(cycle.ordered(byStory))
                val restored = repository(env)
                for (part in cycle.releases) {
                    val order = checkNotNull(restored.find(part.card()))
                    assertEquals(byStory && cycle.id in story, order.story)
                    assertEquals(ids, order.movies.map { it.kp })
                    val next = ids.getOrNull(ids.indexOf(part.kp) + 1)
                    assertEquals(next, order.continuation(part.card())?.next?.kp)
                }
                for (extra in cycle.extras) {
                    val order = checkNotNull(restored.find(extra.card()))
                    assertNull(order.continuation(extra.card()))
                }
            }
        }
        assertEquals(0, aiCalls)
        assertTrue(env.karelia.requests.isEmpty())
    }

    @Test fun searchReordersRealPostersWithoutChangingNormalResultsOrCallingAi() = test { env, repo ->
        val gotg = listOf(689066, 1044280, 4295653, 841263).map { id -> guardians.parts.single { it.kp == id }.card() }
        val order = checkNotNull(repo.suggest("Стражи Галактики", gotg)?.order)
        assertEquals(listOf(2014, 2017, 2023), order.movies.map { it.year })
        assertEquals(2022, order.cycle.extras.single().year)
        assertEquals(1044280, gotg[1].ratingKpId.toInt())
        assertEquals(gotg.last(), repo.resolve(order.movies[1]))
        val sw = starWars.parts.reversed().map { it.card() }
        val jedi = sw.single { it.year == 1983 }
        for (q in listOf("Звездные войны", "звёздные войны", " ЗВЁЗДНЫЕ   ВОЙНЫ ")) {
            val result = checkNotNull(repo.suggest(q, sw)?.order)
            assertEquals(1977, result.movies.first().year)
            assertEquals(2, result.movies.indexOf(starWars.part(jedi)))
            assertEquals(1999, result.continuation(jedi)!!.next.year)
        }
        repo.saveOrder(starWars.ordered(true))
        val changed = checkNotNull(repository(env).find(jedi))
        assertEquals(5, changed.movies.indexOf(starWars.part(jedi)))
        assertEquals(2015, changed.continuation(jedi)!!.next.year)
        assertEquals(0, aiCalls)
        assertTrue(env.karelia.requests.isEmpty())
    }

    @Test fun rejectsUnrelatedResultsRemakesAndWrongSource() = test { _, repo ->
        val one = guardians.releases.first().card()
        assertNull(repo.find(one.copy(contentType = "series", sourceSite = "serial")))
        assertNull(repo.find(one.copy(year = 1979)))
        assertNull(repo.find(one.copy(ratingKpId = "999")))
        assertNull(repo.find(one.copy(title = "Другое", ratingKpId = "")))
        assertEquals(guardians, repo.find(one.copy(ratingKpId = ""))?.cycle)
        assertNull(repo.suggest("Актёр", guardians.parts.map { it.card() }))
        assertNull(repo.suggest("Стражи", listOf(one.copy(contentType = "series", sourceSite = "serial"))))
        val ballerina = filmGuide.single { it.id == "wick" }.extras.single().card()
        val homonym = ballerina.copy(year = 2023, sourceId = 983, ratingKpId = "4934962")
        assertNull(repo.suggest("Балерина", listOf(homonym, ballerina)))
        assertNull(repo.find(homonym))
        assertEquals("wick", repo.find(ballerina)?.cycle?.id)
    }

    @Test fun absentMovieKeepsItsNumberAndWrongIdWillNotOpen() = test { env, repo ->
        val (first, second, third) = guardians.releases
        env.karelia.routes = { _, path, _ ->
            when (path) {
                "ajax/search" -> json("""{"videos":[${video(first)},${video(third)}]}""")
                "ajax/video/${second.sourceId}" -> json("""{"video":${video(second.copy(kp = 123456))}}""")
                else -> null
            }
        }
        val order = checkNotNull(repo.find(first.card()))
        assertEquals(setOf(first.kp, third.kp), repo.available(guardians))
        assertEquals(second, order.next(first))
        assertNull(repo.resolve(second))
        assertEquals(third.kp.toString(), repo.resolve(third)?.ratingKpId)
        val moved = second.copy(sourceId = 100010)
        env.karelia.routes = { _, path, _ -> if (path == "ajax/search") json("""{"videos":[${video(moved)}]}""") else null }
        assertEquals(moved.sourceId, repo.resolve(second)?.sourceId)
    }

    private fun video(m: FilmPart) = KareliaJson.encodeToString(SourceVideo(
        id = m.sourceId, title = m.title, year = m.year, kinopoiskId = m.kp.toString(), filesCount = 1,
    ))

    @Test fun newSeriesRequiresRealMoviesAndCacheExpires() = test { env, repo ->
        val a = FilmPart(101, 2005, "Дорога", 1)
        val b = FilmPart(102, 2008, "Возвращение", 2)
        val items = listOf(a, b)
        env.karelia.routes = { _, _, _ -> json("""{"videos":[${video(b)},${video(a)}]}""") }
        val proposed = items.map { ProposedMovie(it.title, "", it.year) }
        answer = FilmProposal("Дорога", proposed, listOf(2, 1))
        assertNull(repo.discover(a.card(), model = null))
        assertEquals(0, aiCalls)
        val result = checkNotNull(repo.discover(a.card(), model = AiModel.ULTRA))
        assertEquals(OrderSource.AI, result.cycle.source)
        assertEquals(items, result.movies)
        assertEquals(result, repository(env).discover(b.card(), model = AiModel.ULTRA))
        assertEquals(1, aiCalls)
        clock += 8 * 86_400_000L
        assertNull(repo.find(b.card()))
        answer = FilmProposal("Дорога", listOf(proposed.first(), proposed.last().copy(year = 2013)), emptyList())
        assertNull(repo.discover(a.card(), model = AiModel.ULTRA))
        assertEquals(2, aiCalls)
    }

    @Test fun withoutKeyUsesCycleMembershipNotActorOrTitle() = test { env, repo ->
        val a = FilmPart(101, 2005, "Путь", 1)
        val b = FilmPart(102, 2008, "Путь 2", 2)
        val c = FilmPart(103, 2010, "Путь домой", 3)
        val parts = listOf(a, b, c)
        env.karelia.routes = { _, path, _ ->
            if (path == "ajax/search") json("""{"videos":[${parts.reversed().joinToString { video(it) }}]}""")
            else {
                val film = parts.single { it.sourceId == path.substringAfterLast('/').toInt() }
                json("""{"video":${video(film)},"moviecycles":[{"id":${if (film == c) 2 else 1},"title":"Путь"}]}""")
            }
        }
        val result = checkNotNull(repo.discover(b.card(), model = null))
        assertEquals(listOf(a, b), result.movies)
        assertEquals(OrderSource.CATALOG, result.cycle.source)
        assertEquals(0, aiCalls)
    }

    @Test fun newMovieWithoutCycleMustNotBeHiddenByShorterCachedList() = test { env, repo ->
        val items = listOf(FilmPart(101, 2005, "Путь", 1), FilmPart(102, 2008, "Путь 2", 2),
            FilmPart(103, 2015, "Путь и время", 3))
        env.karelia.routes = { _, path, _ ->
            if (path == "ajax/search") json("""{"videos":[${items.joinToString { video(it) }}]}""")
            else {
                val movie = items.single { it.sourceId == path.substringAfterLast('/').toInt() }
                val groups = if (movie == items.last()) "[]" else """[{"id":3,"title":"Путь"}]"""
                json("""{"video":${video(movie)},"moviecycles":$groups}""")
            }
        }
        val anchor = items.first().card()
        assertNull(repo.discover(anchor, model = null))
        assertNull(repository(env).find(anchor))
        assertEquals(0, aiCalls)
        answer = FilmProposal("Путь", items.map { ProposedMovie(it.title, "", it.year) }, emptyList())
        assertEquals(items, repo.discover(anchor, model = AiModel.ULTRA)?.movies)
        assertEquals(1, aiCalls)
    }

    @Test fun promptSendsOnlyPublicMetadataAndRejectsInvalidOrders() {
        val anchor = guardians.releases.first().card().copy(description = "НЕ ПЕРЕДАВАТЬ", libraryRating = 1)
        val prompt = proposalRequest(anchor, listOf(anchor)).toString()
        assertFalse(prompt.contains("НЕ ПЕРЕДАВАТЬ"))
        assertFalse(prompt.contains("libraryRating"))
        fun response(p: FilmProposal): String {
            val text = KareliaJson.encodeToString(KareliaJson.encodeToString(p))
            return """{"choices":[{"finish_reason":"stop","message":{"content":$text}}]}"""
        }
        val films = guardians.releases.map { ProposedMovie(it.title, "", it.year) }
        val proposal = FilmProposal("Стражи", films, listOf(2, 2, 3))
        assertTrue(readProposal(response(proposal), anchor)!!.story.isEmpty())
        assertNull(readProposal(response(proposal.copy(films = films.drop(1))), anchor))
        assertNull(readProposal(response(proposal.copy(films = films.reversed())), anchor))
        assertNull(readProposal(response(proposal.copy(name = "https://example.org/")), anchor))
    }

    @Test fun watchedStatusCoversAnyVersionAndRespectsManualLibrary() = test { env, repo ->
        val (a, b, c) = guardians.releases
        val id = env.db.write {
            val film = upsertCard(Site.VIDEO, a.card(), env.wall)
            upsertCard(Site.VIDEO, b.card(), env.wall)
            upsertCard(Site.VIDEO, c.card(), env.wall)
            exec("INSERT INTO seasons (id, content_id, season_num) VALUES (701, ?, 0)", film)
            for (v in 1..2) exec(
                "INSERT INTO episodes (id,content_id,season_id,source_file_id,episode_num) VALUES (?,?,701,?,?)",
                v, film, v, v,
            )
            film
        }
        env.api.libraryUpsert(id + 1, LibraryUpsertRequest("completed"))
        env.api.libraryUpsert(id + 2, LibraryUpsertRequest("planned"))
        env.api.saveProgress(ProgressRequest(id, 1, 100, 7200))
        assertEquals(setOf(b.kp), repo.watched(guardians))
        env.api.saveProgress(ProgressRequest(id, 1, 7200, 7200))
        assertEquals(setOf(a.kp, b.kp), repo.watched(guardians))
        assertTrue(env.api.continueWatching().items.isEmpty())
        assertEquals(setOf(id, id + 1), env.api.library("completed", null, 1).items.map { it.id }.toSet())
    }
}
