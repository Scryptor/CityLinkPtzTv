package tv.citylink.app.player

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.domain.VIDEO_FILE_EXTENSION
import tv.citylink.app.domain.episodeName

private val SEASON_EPISODE = Regex("""(?<!\p{L}|\d)s(\d{1,3})[ ._\-]*e(\d{1,4})(?!\d)""", RegexOption.IGNORE_CASE)
private val CROSS_EPISODE = Regex("""(?<!\p{L}|\d)(\d{1,2})x(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE)
private val BARE_EPISODE = Regex("""\d{1,3}""")
private val SPECIAL = Regex("""(?<!\p{L})(special|extra|ova|спецвыпуск)(?!\p{L})""", RegexOption.IGNORE_CASE)

@Serializable
data class EpisodeVoiceItem(
    val id: Int,
    val series: String,
    val season: Int?,
    val episode: Int?,
    val title: String?,
    val filename: String?,
    val special: Boolean,
) {
    companion object {
        fun from(series: ContentDto, episode: EpisodeDto, supplementary: Boolean = false): EpisodeVoiceItem {
            val name = episode.title.trim().take(400)
            val extension = VIDEO_FILE_EXTENSION.find(name)
            val stem = extension?.let { name.substring(0, it.range.first) }.orEmpty()
            val code = SEASON_EPISODE.find(name) ?: CROSS_EPISODE.find(name)
            val seasonInName = code?.groupValues?.get(1)?.toIntOrNull()
            val numberInName = code?.groupValues?.get(2)?.toIntOrNull()
            val season = episode.seasonNum.takeIf { it > 0 } ?: seasonInName?.takeIf { it > 0 }
            val special = !series.isFilm && (supplementary || episode.episodeNum == 0 &&
                (numberInName == 0 || SPECIAL.containsMatchIn(name)))
            val numberFromFile = if (seasonInName == season || seasonInName == 0) numberInName else null
            val number = if (special || series.isFilm) null else episode.episodeNum.takeIf { it > 0 }
                ?: numberFromFile?.takeIf { it > 0 }
                ?: stem.takeIf { BARE_EPISODE.matches(it) }?.toIntOrNull()?.takeIf { it > 0 }
            return EpisodeVoiceItem(
                id = episode.id,
                series = series.title.trim().take(200),
                season = season,
                episode = number,
                title = if (!series.isFilm && episode.sourceTitle.isNotBlank()) episode.episodeName()?.take(400)
                    else name.takeIf { it.isNotEmpty() && extension == null },
                filename = name.takeIf { extension != null },
                special = special,
            )
        }
    }
}

@Serializable
enum class EpisodeVoiceStatus {
    @SerialName("loading") LOADING,
    @SerialName("playing") PLAYING,
    @SerialName("paused") PAUSED,
    @SerialName("error") ERROR,
}

@Serializable
data class EpisodeVoicePlayback(
    @SerialName("content_id") val contentId: Int,
    @SerialName("is_film") val isFilm: Boolean,
    val current: EpisodeVoiceItem,
    val next: EpisodeVoiceItem?,
    val status: EpisodeVoiceStatus,
)

/** A closing player cannot clear or overwrite a newer player's snapshot. */
class EpisodeVoiceState {
    private var owner: Any? = null

    @Volatile
    var playback: EpisodeVoicePlayback? = null
        private set

    @Synchronized
    fun claim(owner: Any) {
        this.owner = owner
        playback = null
    }

    @Synchronized
    fun publish(owner: Any, value: EpisodeVoicePlayback) {
        if (this.owner === owner) playback = value
    }

    @Synchronized
    fun clear(owner: Any) {
        if (this.owner === owner) {
            this.owner = null
            playback = null
        }
    }

    companion object {
        val shared = EpisodeVoiceState()
    }
}
