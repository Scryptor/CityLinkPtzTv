package tv.citylink.app.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.api.ApiJson
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.local.Site
import java.io.IOException
import java.text.Normalizer

internal data class Opinion(val site: String, val by: String, val critic: Boolean, val text: String)

internal const val MIN_OPINIONS = 3
internal const val MAX_OPINIONS_PER_REQUEST = 16
private const val TARGET_OPINIONS = 6

private val separators = Regex("[^\\p{L}\\p{N}]+")
internal fun String.normal() = lowercase().replace('ё', 'е').replace(separators, "")

internal fun Opinion.authorKey() = (if (critic) "critic" else site) + "/" + by.normal()

internal class Work(c: ContentDto) {
    val title = c.title.trim().take(180)
    val original = c.originalTitle.trim().take(180)
    val year = c.year
    val series = when (c.contentType) {
        "film" -> false
        "series" -> true
        else -> c.seasons.size > 1 || c.seasons.sumOf { it.episodes.size } > 1
    }
    private val catalog = c.sourceId > 0 && Site.of(c.sourceSite) != null
    val genres = if (catalog) c.genres.map { it.title.trim() }
        .filter { genreName.matches(it) }.distinct().take(6) else emptyList()
    val premise = if (catalog) opening(c.description) else ""
    private val names = listOf(title, original).map { it.normal() }.filter { it.isNotBlank() }

    fun mentionsTitle(text: String) = names.any { it in text.normal() }

    fun matches(name: String, date: String, alias: String? = null) =
        year > 0 && date.take(4).toIntOrNull() == year &&
            (name.normal() in names || (alias != null && name.normal() == alias.normal()))
}

private val genreName = Regex("""[\p{L} -]{2,36}""")
private val spaces = Regex("""\s+""")
private val sentenceEnd = Regex("""[.!?][»”"]?(?=\s|$)""")
internal val unsafeText = Regex("""https?://|www\.|@|\b\d{7,}\b|(?:\+?\d[\s()–-]*){10}""", RegexOption.IGNORE_CASE)
internal val spoiler = Regex(
    """спойлер|spoiler|последн\p{L}* сцен\p{L}*|заканчивается тем|концовк|развязк|кульминаци|\bфинал\p{L}*|(?:в конце|конца) (?:сери|фильм|эпизод)|\b(?:finale|ending|final (?:act|scene|season)|last scene|twists?)\b""",
    RegexOption.IGNORE_CASE,
)

/** Берём только начало публичной аннотации. Не отправляем HTML, ссылки и оборванный хвост. */
private fun opening(description: String): String {
    if (description.isBlank()) return ""
    val text = Jsoup.parseBodyFragment(description.take(2048)).text().replace('\u0097', '—')
    val end = sentenceEnd.findAll(text).take(3).takeWhile { it.range.last < 500 }.lastOrNull() ?: return ""
    val start = text.take(end.range.last + 1)
    return start.takeIf { it.length >= 20 && !unsafeText.containsMatchIn(it) && !spoiler.containsMatchIn(it) }.orEmpty()
}

/** Ищем непосредственно в каталогах отзывов. Внешние URL из текста и ссылок не открываем. */
internal class OnlineOpinions(private val fetch: suspend (String) -> String) {
    constructor(client: OkHttpClient) : this({ url ->
        client.readText(Request.Builder().url(url).build(), 3_500_000)
    })

    private suspend fun page(url: String) = Jsoup.parse(fetch(url))

    private suspend fun <T> source(timeout: Long = 11_000, load: suspend () -> T): T? =
        try {
            withTimeoutOrNull(timeout) { load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    suspend fun find(work: Work): ReviewSelection = withContext(Dispatchers.Default) {
        if (work.year <= 0 || work.title.isBlank()) throw AiReviewError("Не удалось уточнить название и год выпуска.")
        val original = work.original.ifBlank { work.title }
        val initialSlug = slug(original)
        val local = async { source { viewers(work) } }
        val critics = if (!work.series) async { source { russianCritics(work) } } else null
        val initialMeta = if (initialSlug.isNotEmpty()) async { source { meta(work, initialSlug) } } else null
        val card = local.await()
        val batches = listOfNotNull(card?.rows, critics?.await(), initialMeta?.await()).toMutableList()
        fun sample() = balance(batches.flatMap { rows -> rows.groupBy { it.critic }.values }, work.series)
        fun selection(rows: List<Opinion>) = ReviewSelection(rows,
            if (rows.size < MIN_OPINIONS) null else endingNote(batches.flatten(), work.series))
        val primary = sample()
        if (primary.size >= TARGET_OPINIONS && primary.any { it.site != primary.first().site }) return@withContext selection(primary)

        // Не угадываем перевод по похожему названию. Берём ID из проверенной карточки MyShows.
        val alias = card?.imdb?.let { id -> source(2_500) { internationalTitle(fetch, id, work) } }
        val name = alias?.takeIf { slug(it).isNotEmpty() } ?: original
        val alt = slug(name)
        if (alt.isNotEmpty()) {
            val extra = async { source(6_000) { tomatoes(fetch, work, name, alt) } }
            val translated = if (alt != initialSlug) async { source(6_000) { meta(work, alt, name) } } else null
            extra.await()?.let { batches.add(it) }
            translated?.await()?.let { batches.add(it) }
        }
        if (batches.isEmpty()) throw AiReviewError("Сайты с отзывами недоступны. Проверьте соединение и повторите поиск.")
        selection(sample())
    }

    private suspend fun russianCritics(w: Work): List<Opinion> {
        val root = "https://kritikanstvo.ru"
        val search = "$root/search/".toHttpUrl().newBuilder().addQueryParameter("s", w.title).build()
        val link = page(search.toString()).select(".cat_movies .info h5 a[href]")
            .filter { it.text().normal() == w.title.normal() }
            .map { it.attr("href") }.distinct().filter { it.matches(Regex("/movies/[A-Za-z0-9_-]+/")) }
        for (path in link.take(3)) {
            val doc = page(root + path)
            val title = doc.selectFirst("h1 [itemprop=name]")?.text() ?: continue
            val date = doc.selectFirst(".page_item_info [itemprop=datePublished]")?.attr("content")
                ?: Regex("""\b(19|20)\d{2}\b""").find(doc.select(".page_item_info p").text())?.value.orEmpty()
            if (!w.matches(title, date)) continue
            return doc.select(".author .quote").mapNotNull {
                val row = it.parent()?.parent() ?: return@mapNotNull null
                val publication = row.selectFirst(".source a")?.text() ?: return@mapNotNull null
                Opinion("Критиканство", publication, true, it.text())
            }
        }
        return emptyList()
    }

    private data class MyShows(val rows: List<Opinion> = emptyList(), val imdb: String? = null)

    private suspend fun viewers(w: Work): MyShows {
        val root = "https://myshows.me"
        val kind = if (w.series) "ShowCard" else "MovieCard"
        val path = if (w.series) Regex("/view/\\d+/") else Regex("/movie/\\d+/")
        val search = "$root/search/".toHttpUrl().newBuilder().addQueryParameter("q", w.title).build()
        val match = page(search.toString()).select("a.$kind[href]").filter { row ->
            val year = row.selectFirst(".${kind}__info-item")?.text().orEmpty()
            row.select(".${kind}__title, .${kind}__title-original").any { w.matches(it.text(), year) }
        }.map { it.attr("href") }.distinct().singleOrNull()?.takeIf { path.matches(it) } ?: return MyShows()
        val card = page(root + match)
        val title = card.selectFirst("meta[property=og:title]")?.attr("content").orEmpty()
        if (!title.contains(w.year.toString()) || !w.mentionsTitle(title)) return MyShows()
        val imdb = imdbId(card)
        if (!w.series) return MyShows(comments(card, false), imdb)

        // Для выбора перед просмотром важны первые впечатления. Не подмешиваем обсуждение развязки.
        val episodes = card.select(".EpisodesBySeason__season:has(#season-1) .EpisodesBySeason__episode")
            .mapNotNull { row ->
                val number = row.selectFirst(".RowEpisodeBySeason__skeleton-number")?.text()?.toIntOrNull()
                    ?: return@mapNotNull null
                val href = row.selectFirst("a.RowEpisodeBySeason__skeleton-title[href]")?.attr("href")
                    ?.takeIf { it.matches(Regex("/view/episode/\\d+/")) } ?: return@mapNotNull null
                number to href
            }.filter { it.first in 1..2 }.distinctBy { it.first }.sortedBy { it.first }
        if (episodes.isEmpty()) return MyShows(imdb = imdb)
        val rows = coroutineScope {
            episodes.map { (number, path) ->
                async {
                    try {
                        val episode = page(root + path)
                        if (episode.title().contains("1 сезон $number серия")) comments(episode, true) else emptyList()
                    } catch (_: IOException) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }
        return MyShows(rows, imdb)
    }

    private fun comments(doc: Document, series: Boolean) = doc.select(".Comment__body").mapNotNull {
        val author = it.selectFirst(".Comment__name")?.text() ?: return@mapNotNull null
        val body = it.selectFirst(".Comment__text") ?: return@mapNotNull null
        if (body.select("[class*=spoiler]").isNotEmpty()) return@mapNotNull null
        val text = body.text()
        if (series && !viewerImpression.containsMatchIn(text)) return@mapNotNull null
        Opinion(if (series) "MyShows (1 сезон)" else "MyShows", author, false, text)
    }

    private suspend fun meta(w: Work, slug: String, alias: String? = null): List<Opinion> {
        val section = if (w.series) "tv" else "movie"
        val type = if (w.series) "TVSeries" else "Movie"
        for (name in listOf(slug, "$slug-${w.year}")) {
            val base = "https://www.metacritic.com/$section/$name"
            val doc = try {
                page("$base/critic-reviews/")
            } catch (e: HttpFailure) {
                if (e.status == 404) continue else throw e
            }
            val metadata = doc.selectFirst("script[data-hid=product-reviews-json-ld]")?.data() ?: continue
            val info = ApiJson.parseToJsonElement(metadata) as? JsonObject ?: continue
            fun field(key: String) = (info[key] as? JsonPrimitive)?.content.orEmpty()
            if (field("@type") != type || !w.matches(field("name").removeSuffix(" (${w.year})"), field("datePublished"), alias)) continue
            val critics = metaRows(doc, true)
            // Только у критиков есть год и тип в JSON-LD. Читаем зрителей той же карточки.
            val viewers = try {
                withTimeoutOrNull(3_000) {
                    val audience = page("$base/user-reviews/")
                    if (audience.title().substringBefore(" User Reviews").normal() == field("name").normal())
                        metaRows(audience, false) else emptyList()
                }
            } catch (_: IOException) { null }
            return critics + viewers.orEmpty()
        }
        return emptyList()
    }

    private fun metaRows(doc: Document, critic: Boolean): List<Opinion> =
        doc.select("[data-testid=review-card]").mapNotNull {
            val publication = it.selectFirst("[data-testid=review-card-author]")?.text().orEmpty()
            val by = if (critic) it.selectFirst("[data-testid=review-author]")?.text()
                ?.removePrefix("By ")?.trim().orEmpty().ifBlank { publication } else publication
            val body = it.selectFirst("[data-testid=review-quote-text]")?.text() ?: return@mapNotNull null
            Opinion("Metacritic", by, critic, body)
        }

    private fun slug(name: String): String {
        val plain = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+|['’]"), "")
        if (plain.any { it.isLetter() && it !in 'a'..'z' }) return ""
        return plain.replace(Regex("[^a-z0-9]+"), "-").trim('-')
    }
}

private val viewerImpression = Regex(
    "атмосфер|акт[ёе]р|съ[её]м|игр[ау]|музык|впечатлен|ритм|постанов|режисс|сценар|картинк|саундтрек|динамик|темп|диалог|смотр|сюжет", RegexOption.IGNORE_CASE,
)
private val excluded = Regex(
    """убийц|убил|убит|убива|убийств|погиб|умира|умерл|избива|\b(?:killed|dies|death|twist)\b|\b(?:геймплей|gameplay|jugabilidad|playthrough)\b""",
    RegexOption.IGNORE_CASE,
)
private val laterSeason = Regex(
    """\b(?:season\s*(?:[2-9]|\d{2,})|(?:second|third|fourth|fifth|last) season|(?:[2-9]|\d{2,}|втор\p{L}*|трет\p{L}*) сезон\p{L}*)\b""",
    RegexOption.IGNORE_CASE,
)

// В длинных комментариях после впечатления часто идёт пересказ сюжета.
private fun excerpt(raw: String, critic: Boolean): String {
    val text = raw.replace(spaces, " ").trim()
    // Для длинного отзыва о темпе берём законченную фразу до лимита, без соседнего пересказа.
    val tempo = pace.find(text)
    if (tempo != null) {
        if (text.length <= 300) return text
        var start = 0
        for (stop in sentenceEnd.findAll(text)) {
            if (stop.range.last >= tempo.range.first) {
                val part = text.substring(start, stop.range.last + 1).trim()
                if (part.length in 64..300) return part
                break
            }
            start = stop.range.last + 1
        }
    }
    // Короткая цитата из рецензии бывает без последней точки. Не отбрасываем её вторую половину.
    if (critic && text.length <= 300) return text
    val end = sentenceEnd.findAll(text).take(2).takeWhile { it.range.last < 300 }.lastOrNull()
    return when {
        end != null && end.range.last >= 63 -> text.take(end.range.last + 1)
        text.length <= 300 -> text
        else -> ""
    }
}

/** Чередуем площадки и распределяем выборку по всей выдаче, включая низкие оценки. */
internal fun balance(batches: List<List<Opinion>>, series: Boolean = false): List<Opinion> {
    val seen = mutableSetOf<String>()
    val authors = mutableSetOf<String>()
    val lists = batches.map { rows ->
        val good = rows.mapNotNull { row ->
            val text = row.text
            if (row.by.normal().isEmpty() || text.length < 78 || unsafeText.containsMatchIn(text) ||
                spoiler.containsMatchIn(text) || excluded.containsMatchIn(text) ||
                (series && laterSeason.containsMatchIn(text))
            ) return@mapNotNull null
            excerpt(text, row.critic).takeIf { it.isNotEmpty() }?.let { row.copy(text = it) }
        }.distinctBy { it.by.normal() }
        val spread = if (good.size <= 14) good else List(14) { good[it * (good.size - 1) / 13] }
        // Оставляем место для оценки темпа, даже если она оказалась между шагами выборки.
        val tempo = good.firstOrNull { pace.containsMatchIn(it.text) }
        if (tempo == null) spread else listOf(tempo) + (spread - tempo).take(13)
    }
    val out = mutableListOf<Opinion>()
    for (i in 0 until 14) for (list in lists) {
        val opinion = list.getOrNull(i) ?: continue
        // Одна рецензия на двух агрегаторах часто цитируется разными фрагментами.
        val author = opinion.authorKey()
        if (author in authors) continue
        if (!seen.add(opinion.text.normal().take(95))) continue
        authors.add(author)
        out.add(opinion)
        // Обе подборки проходят общую проверку авторов и дубликатов.
        if (out.size == MAX_OPINIONS_PER_REQUEST * 2) return out
    }
    return out
}
