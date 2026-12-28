package tv.citylink.app.data

import kotlinx.coroutines.flow.StateFlow

data class ListApiStatus(val enabled: Boolean, val url: String? = null, val problem: String? = null)

interface ListApiControl {
    val status: StateFlow<ListApiStatus>
    /** Увеличивается после успешной записи с другого устройства. */
    val changes: StateFlow<Long>
    fun setEnabled(enabled: Boolean)
}
