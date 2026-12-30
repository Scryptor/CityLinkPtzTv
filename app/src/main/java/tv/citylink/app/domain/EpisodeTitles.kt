package tv.citylink.app.domain

import tv.citylink.app.data.api.dto.EpisodeDto

internal val VIDEO_FILE_EXTENSION = Regex("""\.(mkv|mp4|avi|m4v|ts|flv|mov|wmv|webm|mpg|mpeg)$""", RegexOption.IGNORE_CASE)
private val whitespace = Regex("""\s+""")
private val fileNumber = Regex("""^[cс]\d{1,4}[ ._-]+""", RegexOption.IGNORE_CASE)
private val fileCode = Regex("""(?:^|[ ._-])s\d{1,3}[ ._-]*e\d{1,4}(?:[ ._-]+|$)""", RegexOption.IGNORE_CASE)
private val numberedFile = Regex("""[ ._-]\d{1,3}$""")
private val technical = Regex(
    """(?:^|[ ._\[-])(?:s\d{1,3}[ ._-]*e\d+|(?:hd)?\d{3,4}p|web[ ._-]?dl\w*|[bh]d(?:tv|rip)|satrip|x26[45]|hevc|dvdrip)(?:$|[ ._\]-])""",
    RegexOption.IGNORE_CASE,
)
private val dubSuffix = Regex("""\s*\[[^]]+]\s*$""")
private val genericNumber = Regex("""^(?:серия|эпизод|episode|выпуск)\s*№?\s*(\d+)(?:\s*[-—–:]\s*|$)""", RegexOption.IGNORE_CASE)
private val paddedNumber = Regex("""^(0\d{1,3})\s+""")

/** Только текст для человека. Номера, ID файла, порядок и выбор озвучки от имени не зависят. */
internal fun EpisodeDto.episodeName(): String? {
    val raw = sourceTitle.ifBlank { title }.trim().replace(whitespace, " ")
    if (raw.isBlank()) return null
    val filename = VIDEO_FILE_EXTENSION.containsMatchIn(raw)
    val stem = if (filename) raw.replace(VIDEO_FILE_EXTENSION, "").replace(dubSuffix, "") else raw
    val bare = stem.replace(fileNumber, "")
    val code = fileCode.find(bare)
    var name = if (filename || code != null) {
        // House.M.D.S06E01 - Broken и S02E01.The.Bad.Fish.Paradigm содержат название
        // после кода. В The.Big.Bang.Theory.S01E01 есть только имя сериала.
        val part = if (code != null) bare.drop(code.range.last + 1) else bare
        val suffix = technical.find(part)
        if (seasonNum > 0 && code == null && (suffix != null || numberedFile.containsMatchIn(part) ||
                (' ' !in part && '.' in part))) return null
        val readable = if (suffix == null) part else part.take(suffix.range.first)
        readable.replace('_', ' ').let { if (' ' in it) it else it.replace('.', ' ') }.trim()
    } else bare
    // Удаляем только однозначный повтор номера. Обычные названия вроде «1 апреля» оставляем.
    val prefix = genericNumber.find(name) ?: paddedNumber.find(name)
    if (prefix != null && prefix.groupValues[1].toIntOrNull() == episodeNum) {
        name = name.drop(prefix.value.length).trim()
    }
    if (name.isBlank() || name.toIntOrNull() == episodeNum || (filename && name.all(Char::isDigit))) return null
    return name
}

internal fun EpisodeDto.episodeLabel(ordinal: Int, compact: Boolean = false, name: String? = episodeName()): String {
    if (seasonNum == 0 && episodeNum == 0) return name ?: "Выпуск $ordinal"
    val prefix = if (compact && seasonNum > 0) "S${seasonNum}E$episodeNum" else "Серия $episodeNum"
    return if (name == null) prefix else "$prefix — $name"
}
