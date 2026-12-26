package tv.citylink.app.local

/** Тайтл со страницы обновлений (scraper.UpdateItem). */
data class UpdateItem(
    val id: Int,
    val title: String,
    val originalTitle: String = "",
    val description: String = "",
    val genres: List<String> = emptyList(),
    val ratingKp: Double = 0.0,
    val ratingKpId: String = "",
    val imageHash: String = "",
    val commentsCount: Int? = null,
    val likesCount: Int? = null,
)

/**
 * Разбор HTML `/updates` — регулярки 1:1 с internal/scraper/updates.go.
 * Отличие: метаданные ищутся внутри своей карточки `<div class="video-updates…">`,
 * а не в окне ±байт вокруг `data-id` — так поля соседней карточки не подмешиваются.
 * `/ajax/updates/{N>1}` отдаёт JSON без id тайтлов, поэтому разбирается только первая страница.
 */
object UpdatesParser {
    private val cardRe = Regex("""<div class="video-updates[ "]""")
    private val titleRe = Regex("""class="title">\s*<a[^>]*data-id="(\d+)"[^>]*>([^<]+)</a>""")
    private val origTitleRe = Regex("""class="original-title">([^<]+)</div>""")
    private val descRe = Regex("""class="description">\s*([\s\S]*?)\s*</li>""")
    private val genresRe = Regex("""class="genres">\s*([\s\S]*?)\s*</li>""")
    private val kpLinkRe = Regex("""kinopoisk\.ru/film/(\d+)"""")
    private val kpRatingRe = Regex("""class="index"[^>]*>\s*(?:<svg[\s\S]*?</svg>)?\s*([\d.]+)""")
    private val commentsRe = Regex("""data-comments="true"[^>]*>\s*<svg[^>]*>[\s\S]*?</svg>\s*(\d+)""")
    private val likesRe = Regex("""class="like like-\d+"[^>]*>\s*<svg[^>]*>[\s\S]*?</svg>\s*<span>(\d+)</span>""")
    private val imageHashRe = Regex("""/uploads/images/(?:thumbs/)?([a-f0-9]+\.jpg)""")
    private val htmlTagRe = Regex("<[^>]+>")
    private val divRe = Regex("""<div\b|</div>""")

    fun parse(html: String): List<UpdateItem> {
        val starts = cardRe.findAll(html).map { it.range.first }.toList()
        val blocks = if (starts.isEmpty()) listOf(html)
        else starts.mapIndexed { i, s -> html.substring(s, cardEnd(html, s, starts.getOrElse(i + 1) { html.length })) }

        val seen = HashSet<Int>()
        val items = ArrayList<UpdateItem>()
        for (block in blocks) {
            for (m in titleRe.findAll(block)) {
                val id = m.groupValues[1].toIntOrNull() ?: 0
                if (id == 0 || !seen.add(id)) continue
                items += parseCard(id, m.groupValues[2].trim(), block)
            }
        }
        return items
    }

    /**
     * Конец карточки — её закрывающий `</div>` (с учётом вложенных div), но не дальше [limit].
     * Иначе последняя карточка захватывает сайдбар с чужими ссылками на Кинопоиск.
     */
    private fun cardEnd(html: String, start: Int, limit: Int): Int {
        var depth = 0
        for (m in divRe.findAll(html, start)) {
            if (m.range.first >= limit) break
            if (m.value == "</div>") {
                if (--depth == 0) return m.range.last + 1
            } else {
                depth++
            }
        }
        return limit
    }

    private fun parseCard(id: Int, title: String, block: String): UpdateItem {
        val genres = genresRe.find(block)?.groupValues?.get(1)
            ?.replace("&nbsp;", "")?.replace("\n", "")
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            .orEmpty()
        return UpdateItem(
            id = id,
            title = title,
            originalTitle = origTitleRe.find(block)?.groupValues?.get(1)?.trim().orEmpty(),
            description = descRe.find(block)?.groupValues?.get(1)?.let(::cleanHtml).orEmpty(),
            genres = genres,
            ratingKp = kpRatingRe.find(block)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0,
            ratingKpId = kpLinkRe.find(block)?.groupValues?.get(1).orEmpty(),
            commentsCount = commentsRe.find(block)?.groupValues?.get(1)?.toIntOrNull(),
            likesCount = likesRe.find(block)?.groupValues?.get(1)?.toIntOrNull(),
            imageHash = imageHashRe.find(block)?.groupValues?.get(1).orEmpty(),
        )
    }

    private fun cleanHtml(s: String): String = htmlTagRe.replace(s, "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .trim()
}
