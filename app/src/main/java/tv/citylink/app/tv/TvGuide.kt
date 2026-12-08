package tv.citylink.app.tv

import kotlinx.serialization.Serializable
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.xml.parsers.SAXParserFactory

@Serializable
internal data class TvProgramme(
    val startSecond: Long,
    val endSecond: Long,
    val title: String,
    val description: String?,
) {
    val start: Instant get() = Instant.ofEpochSecond(startSecond)
    val end: Instant get() = Instant.ofEpochSecond(endSecond)

    fun elapsedFraction(now: Instant): Float =
        ((now.epochSecond - startSecond).toFloat() / (endSecond - startSecond).coerceAtLeast(1)).coerceIn(0f, 1f)
}

internal data class TvSchedule(val current: TvProgramme? = null, val next: TvProgramme? = null)

internal data class TvGuides(
    val primary: TvGuide?,
    val backup: TvGuide?,
    val legacy: TvGuide?,
) {
    fun schedule(channel: TvChannel, time: Instant): TvSchedule {
        var upcoming = TvSchedule()
        for (guide in sequenceOf(primary, backup, legacy).filterNotNull()) {
            val schedule = guide.schedule(channel, time)
            if (schedule.current != null) return schedule
            if (upcoming.next == null) upcoming = schedule
        }
        return upcoming
    }
}

@Serializable
internal class TvGuide(
    private val names: Map<String, Set<String>>,
    private val programmes: Map<String, List<TvProgramme>>,
) {
    val isEmpty: Boolean get() = programmes.isEmpty()

    fun covers(time: Instant): Boolean = programmes.values.any { list ->
        list.any { it.startSecond <= time.epochSecond && time.epochSecond < it.endSecond }
    }

    fun schedule(channel: TvChannel, time: Instant): TvSchedule {
        val id = sequenceOf(channel.guideName, channel.name)
            .map(::normalizeName)
            .flatMap { sequenceOf(it, aliases[it]).filterNotNull() }
            .mapNotNull { names[it]?.singleOrNull() }
            .firstOrNull()
        val list = programmes[id] ?: return TvSchedule()
        val second = time.epochSecond
        return TvSchedule(
            current = list.lastOrNull { it.startSecond <= second && second < it.endSecond },
            next = list.firstOrNull { it.startSecond > second },
        )
    }

    companion object {
        // Названия в M3U Ситилинка и в XMLTV Телегида.
        private val aliases = mapOf(
            "5канал" to "пятыйканал",
            "россияк" to "культура",
            "твц" to "твцентр",
            "спас" to "спаств",
            // Ситилинк под этим именем также отдаёт эфир РЕН ТВ.
            "рентвникаплюс" to "рентв",
        )
    }
}

private fun normalizeName(value: String): String =
    value.lowercase(Locale.ROOT).replace('ё', 'е').filter(Char::isLetterOrDigit)

internal fun parseTvGuide(input: InputStream, now: Instant): TvGuide {
    val handler = XmlTvHandler(now)
    val reader = SAXParserFactory.newInstance().newSAXParser().xmlReader
    // В XMLTV есть внешний DTD. Для чтения расписания он не нужен.
    reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
    reader.contentHandler = handler
    reader.parse(InputSource(input))
    return TvGuide(handler.names, handler.programmes.mapValues { (_, list) -> list.sortedBy { it.startSecond } })
}

private class XmlTvHandler(now: Instant) : DefaultHandler() {
    val names = mutableMapOf<String, MutableSet<String>>()
    val programmes = mutableMapOf<String, MutableList<TvProgramme>>()
    private val earliest = now.minus(6, ChronoUnit.HOURS).epochSecond
    private val latest = now.plus(36, ChronoUnit.HOURS).epochSecond
    // Сравнение дат пропускает записи остальных дней без разбора времени и часового пояса.
    private val earliestDay = xmlDay.withZone(ZoneOffset.MIN).format(Instant.ofEpochSecond(earliest))
    private val latestDay = xmlDay.withZone(ZoneOffset.MAX).format(Instant.ofEpochSecond(latest))
    private val days = mutableMapOf<String, LocalDate>()
    private val offsets = mutableMapOf<String, Int>()
    private var channelId: String? = null
    private var programme: ProgrammeFields? = null
    private var field: String? = null
    private val text = StringBuilder()

    override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
        when (qName) {
            "channel" -> channelId = attributes.getValue("id")
            "programme" -> {
                val id = attributes.getValue("channel") ?: return
                val startText = attributes.getValue("start") ?: return
                val endText = attributes.getValue("stop") ?: return
                if (startText.take(8) > latestDay || endText.take(8) < earliestDay) return
                val start = parseSecond(startText) ?: return
                val end = parseSecond(endText) ?: return
                if (start < latest && end > earliest && end > start) programme = ProgrammeFields(id, start, end)
            }
            "display-name" -> if (channelId != null) capture(qName)
            "title", "desc" -> if (programme != null) capture(qName)
        }
    }

    override fun characters(chars: CharArray, start: Int, length: Int) {
        if (field == null) return
        val count = length.coerceAtMost(512 - text.length)
        if (count > 0) text.append(chars, start, count)
    }

    override fun endElement(uri: String, localName: String, qName: String) {
        if (qName == field) {
            val value = text.toString().trim()
            if (value.isNotEmpty()) when (qName) {
                "display-name" -> channelId?.let { names.getOrPut(normalizeName(value), ::mutableSetOf).add(it) }
                "title" -> programme?.let { if (it.title.isEmpty()) it.title = value }
                "desc" -> programme?.let { if (it.description == null) it.description = value }
            }
            field = null
        }
        when (qName) {
            "channel" -> channelId = null
            "programme" -> {
                programme?.let {
                    if (it.title.isNotEmpty()) {
                        programmes.getOrPut(it.channel, ::mutableListOf)
                            .add(TvProgramme(it.start, it.end, it.title, it.description))
                    }
                }
                programme = null
            }
        }
    }

    private fun capture(name: String) {
        field = name
        text.clear()
    }

    private fun parseSecond(value: String): Long? {
        if (value.length < 14) return null
        val time = value.substring(8, 14).toIntOrNull() ?: return null
        val hours = time / 10_000
        val minutes = time / 100 % 100
        val seconds = time % 100
        if (hours !in 0..23 || minutes !in 0..59 || seconds !in 0..59) return null
        return try {
            val date = days.getOrPut(value.substring(0, 8)) { LocalDate.parse(value.substring(0, 8), xmlDay) }
            val offset = value.substring(14).trim()
            val midnight = if (offset.isEmpty()) {
                date.atStartOfDay(tvGuideZone).toEpochSecond()
            } else {
                date.toEpochDay() * 86_400 - offsets.getOrPut(offset) { ZoneOffset.of(offset).totalSeconds }
            }
            midnight + hours * 3600 + minutes * 60 + seconds
        } catch (_: DateTimeException) {
            null
        }
    }

    private data class ProgrammeFields(
        val channel: String,
        val start: Long,
        val end: Long,
        var title: String = "",
        var description: String? = null,
    )
}

private val xmlDay = DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT)
internal val tvGuideZone: ZoneId = ZoneId.of("Europe/Moscow")
