package tv.citylink.app.lists.api

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import tv.citylink.app.lists.LocalWatchLists
import tv.citylink.app.local.*

class ListApiTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val env = LocalEnv(scope)
    private val catalog = KareliaClient(env.http, minIntervalMs = 0, base = env.karelia::base)
    private val service = LocalWatchLists(env.db, env.api, catalog)
    private var notifications = 0
    private val api = ListApi(env.db, service, catalog) { notifications++ }
    private val film = """{"id":77,"year":2010,"title":"Кино","kinopoiskId":"999","filesCount":1}"""
    private val show = """{"id":48895,"title":"Грех","year":2026,"kinopoiskId":"123","filesCount":6}"""
    private val addMovie = """{"op":"add","site":"video","sourceId":77,"kp":"999"}"""
    private val addShow = """{"op":"add","site":"serial","sourceId":48895,"season":2,"position":1}"""

    @Before fun catalogResponses() {
        env.karelia.routes = { site, path, _ ->
            when ("$site/$path") {
                "video/ajax/video/77" -> json("""{"video":$film}""")
                "video/ajax/video/78" -> json("""{"video":{"id":78,"title":"Скоро","filesCount":0}}""")
                "serial/ajax/video/48895" -> json("""{"video":$show}""")
                "serial/ajax/filelist/48895" -> json(fixture("filelist.json"))
                "video/ajax/search" -> json("""{"videos":[$film],"isLastPage":false}""")
                "video/ajax/search/2" -> json("""{"videos":[],"isLastPage":true}""")
                else -> null
            }
        }
    }

    @After fun tearDown() {
        scope.cancel()
        env.close()
    }

    private suspend fun send(
        path: String, method: String = "GET", body: String = "", etag: String? = null, expected: Int = 200,
    ): ListResponse = api.handle(ListRequest(method, "/api/v1/$path",body,etag)).also {
        assertEquals(it.body.take(250), expected, it.status)
    }

    private fun ListResponse.value(key: String) = Json.parseToJsonElement(body).jsonObject.getValue(key)

    @Test fun rootShowsTheApiContractWithoutReadingLibraryOrCatalog() = runBlocking {
        val response = api.handle(ListRequest("GET","/api/v1"))
        assertEquals(200,response.status)
        assertEquals(1,response.value("version").jsonPrimitive.int)
        assertTrue(response.body.contains("lists"))
        assertFalse(response.body.contains("Marvel"))
        assertTrue(env.karelia.requests.isEmpty())
    }

    @Test fun readsOneListWithoutExposingOtherListsOrStreams() = runBlocking {
        val extra = service.create("Другой")
        assertEquals(2, send("lists").value("lists").jsonArray.size)
        val single = send("lists/1")
        assertEquals(56, single.value("entries").jsonArray.size)
        assertFalse(single.body.contains("Другой"))
        assertFalse(single.body.contains("http"))
        assertTrue(send("lists/$extra").value("entries").jsonArray.isEmpty())
        assertEquals(single.etag, send("lists/1").etag)
        assertEquals(0, env.karelia.requests.size)
        assertEquals(0, notifications)
    }

    @Test fun createsEditsAndDeletesInOrderWithRealSqlite() = runBlocking {
        val created = send("lists","POST","""{"name":"Вечер","changes":[$addMovie,$addShow]}""",expected=201)
        val id = created.value("id").jsonPrimitive.int
        val entries = service.lists().single { it.id == id }.entries
        val (showEntry, movieEntry) = entries.map { it.id }
        assertEquals(2, entries.first().item.season)
        assertEquals(listOf("Грех","Кино"), entries.map { it.item.title })
        service.start(movieEntry)
        val changed = send("lists/$id","PATCH","""{"name":"На завтра","changes":[
            {"op":"move","entryId":$movieEntry,"position":1},
            {"op":"note","entryId":$movieEntry,"note":"С титрами"},
            {"op":"watched","entryId":$movieEntry,"watched":true}
        ]}""", send("lists/$id").etag)
        val now = service.lists().single { it.id == id }
        assertNotEquals(created.etag, changed.etag)
        assertEquals("На завтра", now.name)
        assertEquals(movieEntry, now.entries.first().id)
        assertEquals("С титрами",now.entries.first().item.note)
        assertTrue(now.entries.first().done)
        assertEquals(showEntry, now.resume?.id)
        val cleared = send("lists/$id","PATCH","""{"changes":[{"op":"watched","entryId":$movieEntry,"watched":null}]}""",changed.etag)
        assertEquals(movieEntry, cleared.value("resumeId").jsonPrimitive.int)
        val reduced = send("lists/$id","PATCH","""{"changes":[{"op":"remove","entryId":$movieEntry}]}""", cleared.etag)
        assertEquals(JsonNull, reduced.value("lastId"))
        assertEquals(1, reduced.value("entries").jsonArray.size)
        send("lists/$id","DELETE",etag=created.etag,expected=412)
        send("lists/$id","DELETE",etag=reduced.etag)
        send("lists/$id",expected=404)
        assertEquals(1, service.lists().size)
        assertEquals(5, notifications)
        assertEquals(0, env.db.read { int("SELECT count(*) FROM user_library") })
    }

    @Test fun rollbackDoesNotApplyPartialEditsOrAffectAnotherList() = runBlocking {
        val other = service.create("Другое")
        val original = send("lists/1")
        val entry = original.value("entries").jsonArray.first().jsonObject["id"]!!.jsonPrimitive.int
        fun patch(id: Int) = """{"name":"Обновлено","changes":[{"op":"remove","entryId":$id}]}"""
        send("lists/$other","PATCH",patch(entry),send("lists/$other").etag,404)
        send("lists/1","PATCH","""{"name":"Обновлено","changes":[$addMovie,$addMovie]}""",original.etag,409)
        send("lists/1","PATCH","""{"changes":[$addMovie,{"op":"move","entryId":$entry,"position":0}]}""",original.etag,400)
        send("lists","POST","""{"name":"Ошибка","changes":[$addMovie,$addMovie]}""",expected=409)
        assertEquals(2,service.lists().size)
        assertEquals("Другое",service.lists().last().name)
        assertEquals(original,send("lists/1"))
        assertEquals(0, notifications)
    }

    @Test fun changesOnTvWhileResolvingCatalogAreNotOverwritten() = runBlocking {
        val requested = CompletableDeferred<Unit>()
        env.karelia.routes = { _, _, _ ->
            requested.complete(Unit)
            json("""{"video":$film}""").setBodyDelay(400,TimeUnit.MILLISECONDS)
        }
        val before = send("lists/1")
        val pending = async {
            send("lists/1","PATCH","""{"changes":[$addMovie]}""",before.etag,412)
        }
        withTimeout(3000) { requested.await() }
        service.rename(1,"С пульта")
        pending.await()
        val result = service.lists().single()
        assertEquals("С пульта",result.name)
        assertEquals(56,result.entries.size)
        assertEquals(0, notifications)
    }

    @Test fun rejectsUnknownFieldsMissingPreconditionsAndUnavailableTitles() = runBlocking {
        val before = send("lists/1")
        send("lists/1","DELETE",expected=428)
        send("lists/1","PATCH","""{"name":"Тест"}""",expected=428)
        send("lists/1","PATCH","""{"changes":[$addMovie]}""","*",412)
        assertEquals(0,env.karelia.requests.size)
        for (body in listOf("{}", """{"name":" "}""","""{"name":"A","url":"http://other"}""",
                """{"name":"A","changes":[{"op":"play"}]}""", """{"name":"${"a".repeat(81)}"}""")) {
            send("lists","POST",body,expected=400)
        }
        send("lists","POST","""{"name":"Marvel"}""",expected=409)
        for ((change, code) in listOf(
            addMovie.replace("video","no") to 400,
            addMovie.replace("999","888") to 409,
            addMovie.replace("77","78") to 422,
            addShow.replace("season\":2","season\":3") to 422,
            addMovie.replace("77","123") to 502,
        )) send("lists/1","PATCH","""{"changes":[$change]}""",before.etag,code)
        assertEquals(before,send("lists/1"))
        assertEquals(0,notifications)
    }

    @Test fun searchUsesRequestedSectionAndEpisodesHonorSelectedSeason() = runBlocking {
        val hits = send("search?site=video&q=%D0%9A%D0%B8%D0%BD%D0%BE")
        assertEquals(1,hits.value("items").jsonArray.size)
        assertEquals(2,hits.value("next").jsonObject.getValue("video").jsonPrimitive.int)
        assertEquals(1, env.karelia.requests.size)
        assertTrue(send("search?q=test&site=video&page=2").value("items").jsonArray.isEmpty())
        send("search?q=a",expected=400)
        send("search?q=aa&q=bb",expected=400)
        assertEquals("[1,2]",send("catalog/serial/48895").value("seasons").toString())
        val created = send("lists","POST","""{"name":"Сезон","changes":[$addShow]}""",expected=201)
        val id = created.value("id").jsonPrimitive.int
        val row = service.lists().single { it.id == id }.entries.single()
        val data = send("lists/$id/entries/${row.id}/episodes")
        assertFalse(data.body.contains("http"))
        val episodes = data.value("episodes").jsonArray
        assertTrue(episodes.isNotEmpty())
        assertTrue(episodes.all { it.jsonObject.getValue("season").jsonPrimitive.int == 2 })
        assertEquals(1,episodes.count { it.jsonObject.getValue("resume").jsonPrimitive.boolean })
        send("lists/1/entries/${row.id}/episodes",expected=404)
        Unit
    }
}
