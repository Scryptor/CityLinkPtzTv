package tv.citylink.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import tv.citylink.app.data.RecentSearch
import tv.citylink.app.data.SearchHistory
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.domain.ProgressLogic

internal data class RecentSearchRow(val entry: RecentSearch, val resume: WatchProgressDto?)

internal class RecentSearchesViewModel(
    private val history: SearchHistory,
    watch: WatchRepository,
) : ViewModel() {
    // Собирается только на экране поиска. При возврате из плеера перечитываем даже
    // неизменившийся список, в том числе после сброса прогресса на карточке.
    val rows = combine(history.entries, watch.events.map { Unit }.onStart { emit(Unit) }) { entries, _ ->
        val progress = watch.progressFor(entries.map { it.contentId })
        entries.map { entry ->
            val saved = progress[entry.contentId]?.takeIf {
                when {
                    it.episodeId <= 0 || it.completed -> false
                    entry.sourceSite == "video" -> it.positionSec > 0 && (it.durationSec <= 0 || it.positionSec < it.durationSec)
                    else -> !ProgressLogic.isFinished(it.positionSec, it.durationSec)
                }
            }
            RecentSearchRow(entry, saved)
        }
    }

    fun resume(entry: RecentSearch) { viewModelScope.launch { history.promote(entry) } }
    fun remove(entry: RecentSearch) { viewModelScope.launch { history.remove(entry) } }
    fun clear() { viewModelScope.launch { history.clear() } }
}
