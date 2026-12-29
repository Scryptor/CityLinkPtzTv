package tv.citylink.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class SkipMode { BUTTON, AUTO, OFF }

data class AppSettings(
    val autoplay: Boolean = true,
    val controlsTimeoutMs: Int = 5000,
    val seekStepSec: Int = 10,
    val skipMode: SkipMode = SkipMode.BUTTON,
    val saveIntervalMs: Int = 5000,
    val uiScale: Int = 100,
    val detailScale: Int = 100,
    val lastUpdateCheck: Long = 0L,
    val autoCheckUpdates: Boolean = true,
    val autoDownloadUpdates: Boolean = true,
    val showAiReviews: Boolean = true,
    val aiModel: AiModel = AiModel.ULTRA,
    val filmAutoMinutes: Int = 5,
    val filmPromptMinutes: Int = 14,
) {
    companion object {
        const val UI_SCALE_MIN = 50
        const val UI_SCALE_MAX = 120
        const val FILM_MINUTES_MAX = 30
    }
}

/** Замена localStorage веб-клиента (`Settings`). */
class SettingsStore(private val store: DataStore<Preferences>, scope: CoroutineScope) {
    val searchHistory = SearchHistory(store)
    internal val cameras = CameraPreferences(store)

    private object K {
        val autoplay = booleanPreferencesKey("autoplay")
        val controlsTimeout = intPreferencesKey("controlsTimeoutMs")
        val seekStep = intPreferencesKey("seekStepSec")
        val skipMode = stringPreferencesKey("skipMode")
        val saveInterval = intPreferencesKey("saveIntervalMs")
        val filmAuto = intPreferencesKey("filmAutoMinutes")
        val filmPrompt = intPreferencesKey("filmPromptMinutes")
        val uiScale = intPreferencesKey("uiScale")
        val detailScale = intPreferencesKey("detailScale")
        val lastUpdateCheck = longPreferencesKey("lastUpdateCheck")
        val autoCheckUpdates = booleanPreferencesKey("autoCheckUpdates")
        val autoDownloadUpdates = booleanPreferencesKey("autoDownloadUpdates")
        val aiModel = stringPreferencesKey("aiModel")
        val showAiReviews = booleanPreferencesKey("showAiReviews")
        val lastTvChannel = stringPreferencesKey("lastTvChannel")
        val tvPreview = booleanPreferencesKey("tvPreview")
        fun mono(contentId: Int) = booleanPreferencesKey("mono_$contentId")
    }

    private fun AppSettings.validFilmMinutes(): AppSettings {
        val auto = filmAutoMinutes.coerceIn(0, AppSettings.FILM_MINUTES_MAX)
        // Если весь интервал вопроса уже покрыт автоматической отметкой, вопрос выключен.
        val prompt = filmPromptMinutes.coerceAtMost(AppSettings.FILM_MINUTES_MAX).takeIf { it > auto } ?: 0
        return if (auto == filmAutoMinutes && prompt == filmPromptMinutes) this
        else copy(filmAutoMinutes = auto, filmPromptMinutes = prompt)
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            autoplay = this[K.autoplay] ?: d.autoplay,
            controlsTimeoutMs = this[K.controlsTimeout] ?: d.controlsTimeoutMs,
            seekStepSec = this[K.seekStep] ?: d.seekStepSec,
            skipMode = this[K.skipMode]?.let { runCatching { SkipMode.valueOf(it) }.getOrNull() } ?: d.skipMode,
            saveIntervalMs = this[K.saveInterval] ?: d.saveIntervalMs,
            filmAutoMinutes = this[K.filmAuto] ?: d.filmAutoMinutes,
            filmPromptMinutes = this[K.filmPrompt] ?: d.filmPromptMinutes,
            uiScale = (this[K.uiScale] ?: d.uiScale).coerceIn(AppSettings.UI_SCALE_MIN, AppSettings.UI_SCALE_MAX),
            detailScale = (this[K.detailScale] ?: d.detailScale).coerceIn(AppSettings.UI_SCALE_MIN, AppSettings.UI_SCALE_MAX),
            lastUpdateCheck = this[K.lastUpdateCheck] ?: d.lastUpdateCheck,
            autoCheckUpdates = this[K.autoCheckUpdates] ?: d.autoCheckUpdates,
            autoDownloadUpdates = this[K.autoDownloadUpdates] ?: d.autoDownloadUpdates,
            aiModel = AiModel.saved(this[K.aiModel]),
            showAiReviews = this[K.showAiReviews] ?: d.showAiReviews,
        ).validFilmMinutes()
    }

    val settings: StateFlow<AppSettings> =
        store.data.map { it.toSettings() }.stateIn(scope, SharingStarted.Eagerly, AppSettings())

    /** Текущее значение с диска (для мест, где важна точность сразу после старта). */
    suspend fun current(): AppSettings = store.data.first().toSettings()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val s = transform(p.toSettings()).validFilmMinutes()
            p[K.autoplay] = s.autoplay
            p[K.controlsTimeout] = s.controlsTimeoutMs
            p[K.seekStep] = s.seekStepSec
            p[K.skipMode] = s.skipMode.name
            p[K.saveInterval] = s.saveIntervalMs
            p[K.filmAuto] = s.filmAutoMinutes
            p[K.filmPrompt] = s.filmPromptMinutes
            p[K.uiScale] = s.uiScale.coerceIn(AppSettings.UI_SCALE_MIN, AppSettings.UI_SCALE_MAX)
            p[K.detailScale] = s.detailScale.coerceIn(AppSettings.UI_SCALE_MIN, AppSettings.UI_SCALE_MAX)
            p[K.lastUpdateCheck] = s.lastUpdateCheck
            p[K.autoCheckUpdates] = s.autoCheckUpdates
            p[K.autoDownloadUpdates] = s.autoDownloadUpdates
            p[K.showAiReviews] = s.showAiReviews
            p[K.aiModel] = s.aiModel.id
        }
    }

    fun monoFor(contentId: Int): Flow<Boolean> = store.data.map { it[K.mono(contentId)] ?: false }

    internal suspend fun lastTvChannel(): String? = store.data.first()[K.lastTvChannel]

    internal suspend fun setLastTvChannel(url: String) {
        store.edit { it[K.lastTvChannel] = url }
    }

    internal fun tvPreview(): Flow<Boolean> = store.data.map { it[K.tvPreview] ?: true }

    internal suspend fun setTvPreview(enabled: Boolean) {
        store.edit { it[K.tvPreview] = enabled }
    }

    suspend fun setMono(contentId: Int, on: Boolean) {
        store.edit { if (on) it[K.mono(contentId)] = true else it.remove(K.mono(contentId)) }
    }
}
