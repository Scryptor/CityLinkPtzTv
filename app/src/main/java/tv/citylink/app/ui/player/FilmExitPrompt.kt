package tv.citylink.app.ui.player

import tv.citylink.app.data.FilmContinuation
import tv.citylink.app.data.WatchStep
import tv.citylink.app.data.api.dto.ContentDto

/** Окно выхода показывает тот же порядок, который будет использован при нажатии ОК. */
data class FilmExitPrompt(
    val title: String,
    val poster: String?,
    val positionMs: Long,
    val durationMs: Long,
    val wasPlaying: Boolean,
    val list: WatchStep? = null,
    val sequel: FilmContinuation? = null,
    val busy: Boolean = false,
    val error: String? = null,
) {
    val note get() = list?.current?.item?.note.orEmpty()
    val nextTitle get() = list?.next?.item?.label ?: sequel?.next?.title
    val nextLabel get() = when {
        list?.next != null -> "Далее в списке «${list.name}»  ·  ${list.number + 1} из ${list.total}"
        sequel != null -> {
            val caption = if (sequel.order.story) "Дальше по сюжету" else "Следующая часть"
            val parts = sequel.order.movies
            "$caption  ·  ${parts.indexOf(sequel.next) + 1} из ${parts.size}"
        }
        else -> null
    }
}

sealed interface NextPlayback {
    data class ListItem(val id: Int) : NextPlayback
    data class Film(val card: ContentDto, val kp: Int) : NextPlayback
}
