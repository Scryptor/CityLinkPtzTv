package tv.citylink.app.local

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ReviewSourceTest {
    private val fake = FakeKarelia()
    private val client = KareliaClient(OkHttpClient(), minIntervalMs = 0, base = fake::base)
    private val source = KareliaReviewSource(client) { 1800000000L }

    @After fun close() = fake.shutdown()

    private fun htmlRow(id: Int) = """
        <div id="comment_$id" class="comment-wrapper" time="${1750000000 - id}">
          <div class="avatar" style="background-image: url( 'http://video.karelia.pro/uploads/avatars/abc123.jpeg' )"></div>
          <div class="comment">
            <div class="info"><div class="username"><a href="#">Даня &amp; Ваня</a></div>
            <div class="time"> 1 октября 2026 г. </div><div class="tools">Служебное</div></div>
            <div class="text">Было &lt;3<br>Очень <b>классно</b>! &#128077;</div>
          </div>
        </div>""".trimIndent()

    private fun reply(rows: List<String>) = json("""{"status":0,"data":{"comments":${KareliaJson.encodeToString(rows)}}}""")

    @Test fun realMarkupUsesCommentsOnlyAndLastTimestampForNextPage() = runBlocking {
        fake.routes = { _, path, _ ->
            when (path) {
                "ajax/comments/4970/1800000000" -> reply((1..30).map(::htmlRow))
                "ajax/comments/4970/1749999970" -> reply(listOf(htmlRow(31).replace("video.karelia.pro", "example.org")))
                else -> null
            }
        }
        val page = source.page("video", 4970, null)
        assertEquals("video/ajax/comments/4970/1800000000?html", fake.requests.single())
        assertEquals(30, page.items.size)
        val r = page.items.first()
        assertEquals("Даня & Ваня", r.author)
        assertEquals("1 октября 2026 г.", r.date)
        assertEquals("Было <3\nОчень классно! 👍", r.text)
        assertEquals("http://video.karelia.pro/uploads/avatars/abc123.jpeg", r.avatar)
        assertEquals(1749999970L, page.next)
        val last = source.page("video", 4970, page.next)
        assertNull(last.next)
        assertNull(last.items.single().avatar)
    }

    @Test fun validEmptyAndInvalidResponsesAreDifferent() = runBlocking {
        fake.routes = { _, _, _ -> reply(emptyList()) }
        assertTrue(source.page("serial", 43786, null).items.isEmpty())
        fake.routes = { _, _, _ -> reply(listOf("unknown markup")) }
        assertTrue(runCatching { source.page("serial", 43786, null) }.exceptionOrNull() is IOException)
        fake.routes = { _, _, _ -> json("""{"status":1,"data":{"comments":[]}}""") }
        assertTrue(runCatching { source.page("serial", 43786, null) }.exceptionOrNull() is IOException)
    }
}
