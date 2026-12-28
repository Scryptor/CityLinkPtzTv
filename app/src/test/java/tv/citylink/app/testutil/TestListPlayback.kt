package tv.citylink.app.testutil

import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto

class TestListPlayback(private val card: ContentDto, season: Int?, withNext: Boolean = true) : ListPlayback {
    val current = WatchEntry(42, card.listTitle(season), false)
    var removed = false
    var next = if (withNext) WatchEntry(87, ListTitle("serial",33763,"Ванда/Вижн",2021),false) else null
    var started: Int? = null
    var finished: Int? = null
    var reset: Pair<Int, Int>? = null
    override suspend fun resetSeason(contentId: Int, season: Int) { reset = contentId to season }
    override suspend fun finish(entryId: Int) { finished = entryId }
    override suspend fun step(entryId: Int) =
        if (!removed && entryId == 42) WatchStep("Marvel",15,26,current,next) else null
    override suspend fun open(item: ListTitle) = card
    override suspend fun start(entryId: Int) { started = entryId }
}
