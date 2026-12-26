package tv.citylink.app.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import tv.citylink.app.data.Review
import tv.citylink.app.data.ReviewCounts
import tv.citylink.app.data.ReviewPage
import tv.citylink.app.data.ReviewSource
import java.io.IOException

/** ?html нужен для имён и аватаров. Ссылки и разметку из текста не передаём в UI. */
internal class KareliaReviewSource(
    private val client: KareliaClient,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 + 1 },
) : ReviewSource {
    override suspend fun counters(site: String, id: Int): ReviewCounts {
        val video = client.video(requireNotNull(Site.of(site)), id)
        return ReviewCounts(video.commentsCount, video.localVotesCount)
    }

    override suspend fun page(site: String, id: Int, before: Long?): ReviewPage = withContext(Dispatchers.IO) {
        val body = client.comments(requireNotNull(Site.of(site)), id, before ?: nowSeconds())
        val response = KareliaJson.decodeFromString<Response>(body)
        val rows = response.data?.comments
        if (response.status != 0 || rows == null) throw IOException("Invalid comments response")
        val parsed = rows.mapNotNull { parse(it) }
        if (rows.isNotEmpty() && parsed.isEmpty()) throw IOException("Unknown comment markup")
        ReviewPage(parsed.map { it.first }, if (rows.size >= 30) parsed.lastOrNull()?.second else null)
    }

    private fun parse(html: String): Pair<Review, Long>? {
        val root = Jsoup.parseBodyFragment(html).selectFirst(".comment-wrapper") ?: return null
        val id = root.id().removePrefix("comment_").toLongOrNull() ?: return null
        val time = root.attr("time").toLongOrNull() ?: return null
        val text = root.selectFirst(".text")?.wholeText()?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val author = root.selectFirst(".username")?.text().orEmpty().ifBlank { "Зритель" }
        val date = root.selectFirst(".time")?.text().orEmpty()
        val style = root.selectFirst(".avatar")?.attr("style").orEmpty()
        val avatar = avatarPattern.find(style)?.groupValues?.get(1)
        return Review(id, author, avatar, date, text) to time
    }

    @Serializable private data class Response(val status: Int, val data: Comments? = null)
    @Serializable private data class Comments(val comments: List<String>)

    private companion object {
        val avatarPattern = Regex("""url\(\s*['"]?(https?://(?:video|serial|anime|mult)\.karelia\.pro/uploads/avatars/[a-zA-Z0-9_-]+\.[a-zA-Z0-9]+)['"]?\s*\)""")
    }
}
