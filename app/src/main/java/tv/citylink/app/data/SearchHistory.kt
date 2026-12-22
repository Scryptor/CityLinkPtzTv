package tv.citylink.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import tv.citylink.app.data.api.ApiJson
import tv.citylink.app.data.api.dto.ContentDto
import java.io.IOException

/** Только метаданные открытой карточки. Серии, ссылки на поток и прогресс здесь не хранятся. */
@Serializable
data class RecentSearch(
    val contentId: Int,
    val sourceSite: String,
    val sourceId: Int,
    val title: String,
    val imageHash: String,
    val query: String,
    val type: String,
) {
    val key: String get() = "$sourceSite:$sourceId"
}

class SearchHistory(private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("recentSearches")

    val entries: Flow<List<RecentSearch>> = store.data.map { it[key] }.distinctUntilChanged()
        .map { decode(it) }
        .catch { if (it is IOException) emit(emptyList()) else throw it }

    private fun decode(raw: String?): List<RecentSearch> = try {
        if (raw == null) emptyList() else ApiJson.decodeFromString<List<RecentSearch>>(raw)
    } catch (_: SerializationException) {
        emptyList()
    }

    suspend fun record(content: ContentDto, query: String, type: String) {
        val q = query.trim()
        if (q.length < 2 || content.id <= 0 || content.title.isBlank() ||
            content.sourceSite.isBlank() || content.sourceId <= 0
        ) return
        val entry = RecentSearch(
            content.id, content.sourceSite, content.sourceId, content.title, content.imageHash, q, type,
        )
        edit { items -> listOf(entry) + items }
    }

    suspend fun promote(entry: RecentSearch) = edit { items -> items.sortedByDescending { it.key == entry.key } }

    suspend fun remove(entry: RecentSearch) = edit { items -> items.filterNot { it.key == entry.key } }

    suspend fun clear() = edit { emptyList() }

    private suspend fun edit(transform: (List<RecentSearch>) -> List<RecentSearch>) {
        try {
            store.edit { prefs ->
                val updated = transform(decode(prefs[key])).distinctBy { it.key }.take(6)
                if (updated.isEmpty()) prefs.remove(key) else prefs[key] = ApiJson.encodeToString(updated)
            }
        } catch (_: IOException) {
            // Ошибка записи истории не должна прерывать открытие карточки или воспроизведение.
        }
    }
}
