package tv.citylink.app.ai

internal data class ReviewSelection(val opinions: List<Opinion>, val ending: EndingNote?)
internal data class EndingNote(val sentence: String, val sources: Map<String, String>)

// «Сериал затянул меня» и «серии затянуты» выражают разные мысли.
internal val pace = Regex(
    """\b(?:темп(?:а|у|ом|е|ы)?|ритм(?:а|у|ом|е)?|неспеш\p{L}*|затянут(?:а|ы|о|ый|ая|ое|ые|ость|ости|ым|ой)?|""" +
        """провис(?:а\p{L}*|ы|ов)?|тянется|растянут\p{L}*|динамичн\p{L}*|долго раскачива\p{L}*|на одном дыхании|""" +
        """медленн(?:ое|ая|ый|ые) (?:развитие|повествование|начало|сюжет|события)|""" +
        """paced?|pacing|slow[- ](?:burn|paced|start|moving)|slow(?:ing|s|ed)? (?:things )?down|drags?|sluggish|overlong|rushed)\b""",
    RegexOption.IGNORE_CASE,
)

private val subject = """(?:финал(?:а|е|ом)?|концовк(?:ой|[аиуе])|развязк(?:ой|[аиуе]))"""
private val open = Regex(
    """\b(?:открыт(?:ый|ая|ую|ой|ым) $subject|$subject (?:оста[её]тся |оставили |здесь )?(?:открыт(?:ый|ая|ым|ой)?|неоднозначн(?:ый|ая))|""" +
        """(?:open[- ]ended|ambiguous) ending|ending (?:is |was |remains |is left )?(?:ambiguous|open[- ]ended|open to interpretation))\b""",
)
private val clear = Regex(
    """\b(?:$subject (?:вполне |абсолютно |мне )?(?:понят(?:ен|на|ный|ная)|яс(?:ен|на|ный|ная))|""" +
        """(?:в финале|к финалу|в конце) вс[её] (?:стало |становится )?(?:понятно|ясно)|""" +
        """ending (?:is|was) (?:clear|easy to understand)|(?:ending|conclusion) (?:ties up (?:all )?loose ends|answers all (?:the )?questions))\b""",
)
private val unclear = Regex(
    """\b(?:$subject (?:мне |так и остал(?:ся|ась) )?непонят(?:ен|на|ный|ная|ным|ной)|""" +
        """(?:так и )?не понял[аи]? (?:в )?$subject|$subject (?:так и )?не (?:совсем |до конца )?понял[аи]?|""" +
        """(?:confusing|unclear) ending|ending (?:was|is) (?:confusing|unclear))\b""",
)
private val debated = Regex(
    """\b(?:спор(?:ил[аи]?|ят|ов|ы)[^.!?]{0,32} (?:над|о|про|по поводу) $subject|$subject (?:до сих пор )?вызыва[ею]т споры|""" +
        """ending\b.{0,35}\b(?:spark(?:ed|s|ing)|prompt(?:ed|s|ing)) debates?)\b""",
)
private val unreliable = Regex("""\b(?:спойлер|spoiler|сериал\p{L}*|если бы|хотелось бы|другой фильм|not a clear|не (?:такой |был[а]? )?открыт\p{L}*|не (?:финал|концовка)|другого фильма|other movie|not (?:an? )?(?:open|ambiguous))\b""")

/**
 * Из обсуждений развязки используем только совпавшие оценки двух разных людей.
 * Сам текст из таких обсуждений не попадает ни в запрос к модели, ни на экран.
 * По первым сериям нельзя судить о том, чем завершился сериал.
 */
internal fun endingNote(rows: List<Opinion>, series: Boolean): EndingNote? {
    if (series) return null
    val seen = mutableSetOf<String>()
    val votes = rows.mapNotNull { row ->
        val text = row.text.take(2500).lowercase().trim()
        if (row.by.isBlank() || unsafeText.containsMatchIn(text) || unreliable.containsMatchIn(text)) return@mapNotNull null
        val type = listOf(open, clear, unclear, debated).firstOrNull { it.containsMatchIn(text) } ?: return@mapNotNull null
        if (!seen.add(text.normal().take(95))) return@mapNotNull null
        type to row
    }.distinctBy { it.second.authorKey() }.groupBy({ it.first }, { it.second })
    fun count(type: Regex) = votes[type].orEmpty().size
    fun note(type: Regex, line: String) = EndingNote(line, votes.getValue(type).take(2).associate { it.authorKey() to it.site })
    return when {
        count(clear) > 0 && (count(open) > 0 || count(unclear) > 0) -> null
        count(open) >= 2 -> note(open, "Финал открытый. Кое-что придётся додумать самому.")
        count(clear) >= 2 -> note(clear, "По отзывам, к финалу становится понятно, что произошло.")
        count(unclear) >= 2 -> note(unclear, "В нескольких отзывах пишут, что развязка осталась непонятной.")
        count(debated) >= 2 -> note(debated, "О том, как понимать финал, зрители спорят.")
        else -> null
    }
}
