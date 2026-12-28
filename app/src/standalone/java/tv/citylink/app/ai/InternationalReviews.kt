package tv.citylink.app.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import tv.citylink.app.data.api.ApiJson

private val imdbLink = Regex("""https://(?:www\.)?imdb\.com/title/(tt\d{7,10})/?""")
private val imdbKey = Regex("""tt\d{7,10}""")
private fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.content.orEmpty()

// Учитываем только ссылку из блока рейтингов, не из комментариев. Сам URL не открываем.
internal fun imdbId(card: Document) = card.select("a.RatingProviders__item[href]")
    .mapNotNull { imdbLink.matchEntire(it.attr("href"))?.groupValues?.get(1) }
    .distinct().singleOrNull()

internal suspend fun internationalTitle(fetch: suspend (String) -> String, id: String, w: Work): String? {
    if (!imdbKey.matches(id)) return null
    val data = ApiJson.parseToJsonElement(fetch("https://v3.sg.media-imdb.com/suggestion/t/$id.json")) as? JsonObject
    val titles = data?.get("d") as? JsonArray ?: return null
    val match = titles.filterIsInstance<JsonObject>().singleOrNull { it.field("id") == id } ?: return null
    if (match.field("y").toIntOrNull() != w.year) return null
    val type = match.field("qid")
    if (w.series && type !in setOf("tvSeries", "tvMiniSeries") || !w.series && type != "movie") return null
    return match.field("l").trim().takeIf { it.length in 1..180 && !unsafeText.containsMatchIn(it) }
}

private fun JsonObject.matchesTitle(w: Work, alias: String): Boolean {
    if (w.series) {
        if (field("@type") != "TVSeason" || field("name") != "Season 1") return false
        val show = get("partOfSeries") as? JsonObject ?: return false
        return show.field("@type") == "TVSeries" &&
            w.matches(show.field("name").removeSuffix(" (${w.year})"), show.field("startDate"), alias)
    }
    return field("@type") == "Movie" &&
        w.matches(field("name").removeSuffix(" (${w.year})"), field("dateCreated"), alias)
}

/** Берём только опубликованные на самой карточке тексты. Ссылки на внешние рецензии не открываем. */
internal suspend fun tomatoes(
    fetch: suspend (String) -> String, work: Work, name: String, slug: String,
): List<Opinion> {
    val base = slug.replace('-', '_')
    val paths = if (work.series) listOf("tv/$base/s01")
        else listOf("m/$base", "m/${base}_${work.year}")
    for (path in paths) {
        val doc = try {
            Jsoup.parse(fetch("https://www.rottentomatoes.com/$path"))
        } catch (e: HttpFailure) {
            if (e.status == 404) continue else throw e
        }
        val matches = doc.select("script[type=application/ld+json]").any {
            val info = ApiJson.parseToJsonElement(it.data()) as? JsonObject
            info?.matchesTitle(work, name) == true
        }
        if (!matches) continue
        return doc.select("review-card-critic, review-card-audience").mapNotNull { row ->
            val by = row.selectFirst("[slot=name]")?.text() ?: return@mapNotNull null
            val critic = row.tagName() == "review-card-critic"
            val text = row.selectFirst("[slot=review]")?.text() ?: return@mapNotNull null
            if (!critic && (row.hasAttr("spoiler") || row.hasAttr("has-spoilers") ||
                    row.select("[slot=review] [class*=spoiler]").isNotEmpty() || offTopic.containsMatchIn(text))
            ) return@mapNotNull null
            Opinion(if (work.series) "Rotten Tomatoes (1 сезон)" else "Rotten Tomatoes", by, critic, text)
        }
    }
    return emptyList()
}

private val offTopic = Regex(
    """\b(?:wrong (?:screening|movie|theat(?:er|re))|switched auditoriums|did(?:n't|n’t| not) (?:even )?(?:see|watch) (?:this|the movie))\b""",
    RegexOption.IGNORE_CASE,
)
