package tv.citylink.app.data

import java.io.Closeable
import tv.citylink.app.data.api.dto.ContentDto

const val MAX_LIST_BYTES = 2 * 1024 * 1024
const val MAX_LIST_TEXT = 128_000
const val MAX_NOTE_LENGTH = 500
const val MAX_LIST_NAME = 80

/** Приём только по запросу и только до закрытия диалога. */
interface ListReceiver : Closeable {
    val url: String
    val qrCode: Array<BooleanArray>
    suspend fun receive(): ByteArray
}

interface ListDocuments {
    suspend fun text(bytes: ByteArray): String
    fun receiver(): ListReceiver
}

data class ImportRow(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val site: String? = null,
    val note: String = "",
) {
    val label get() = listOfNotNull(title, season?.let { "сезон $it" }, year).joinToString(" · ")

    fun match(cards: List<ContentDto>): ContentDto? {
        val query = filmName(title)
        return cards.filter {
            (site == null || it.sourceSite == site) &&
                (season == null || it.sourceSite != "video") &&
                // Год второго сезона может быть позже премьеры сериала.
                (year == null || it.year == year || season != null && season > 1 && it.year in 1888..year) &&
                (filmName(it.title) == query || filmName(it.originalTitle) == query)
        }.distinctBy { it.sourceSite to it.sourceId }.singleOrNull()
    }

    fun linked(card: ContentDto): ListTitle {
        val item = card.listTitle(season)
        return item.copy(displayYear = if (season != null && year != null) year else item.displayYear, note = note)
    }
}

data class ListDraft(val name: String, val rows: List<ImportRow>)

private val pdfRow = Regex("""^(\d{1,3})[.)]?\s+(.+?)\s+((?:18|19|20)\d\d)\s*№\s*\d+\s*$""")
private val numbering = Regex("""^(?:№\s*\d{1,3}|\d{1,3}[.)]|[•*-])\s+""")
private val trailingYear = Regex("""\s+[(\[]?((?:18|19|20)\d\d)[)\]]?$""")
private val trailingSeason = Regex("""(?:\s*[·,–—:-])?\s+(?:сезон\s*|season\s*|s)(\d{1,3})$""", RegexOption.IGNORE_CASE)
private val miniSeries = Regex("""(?:\s*[·,–—:-])?\s+мини[- ]сериал$""", RegexOption.IGNORE_CASE)
private val spaces = Regex("""[\s\u00a0]+""")

/** Формат TXT: # название, далее «Фильм (год) | заметка». Для таблиц не принимаем пояснения за фильмы. */
fun parseListText(text: String): ListDraft {
    require(text.length <= MAX_LIST_TEXT) { "Слишком много текста для одного списка" }
    val lines = text.removePrefix("\uFEFF").lineSequence().map { it.replace(spaces, " ").trim() }
        .filter { it.isNotEmpty() }.toList()
    val heading = lines.firstOrNull()?.takeIf { it.startsWith('#') }
    val name = heading?.removePrefix("#")?.trim().orEmpty()
    require(name.length <= MAX_LIST_NAME) { "Сократите название списка до $MAX_LIST_NAME символов" }
    val table = lines.any { pdfRow.matches(it) }
    val rows = mutableListOf<ImportRow>()
    var lastTableRow = false
    for (line in lines.drop(if (heading == null) 0 else 1)) {
        val pdf = pdfRow.matchEntire(line)
        if (table && pdf == null) {
            if (lastTableRow && line.contains("титр", ignoreCase = true))
                rows[rows.lastIndex] = rows.last().copy(note = line)
            lastTableRow = false
            continue
        }
        lastTableRow = pdf != null
        val note = line.substringAfter('|', "").trim()
        var title = pdf?.groupValues?.get(2) ?: line.substringBefore('|').trim().replaceFirst(numbering, "")
        val year = pdf?.groupValues?.get(3)?.toInt() ?: trailingYear.find(title)?.groupValues?.get(1)?.toInt()
        if (pdf == null) title = title.replace(trailingYear, "")
        val season = trailingSeason.find(title)?.groupValues?.get(1)?.toInt()
        val site = if (miniSeries.containsMatchIn(title)) "serial" else null
        title = title.replace(trailingSeason, "").replace(miniSeries, "").trim()
        require(title.isNotBlank() && title.length <= 240 && note.length <= MAX_NOTE_LENGTH) {
            "Проверьте название и заметку в строке ${rows.size + 1}"
        }
        rows += ImportRow(title, year, season, site, note)
    }
    require(rows.size in 1..500) { "Нужно от 1 до 500 пунктов" }
    return ListDraft(name, rows)
}
