package tv.citylink.app.films

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import tv.citylink.app.data.FilmCycle
import tv.citylink.app.data.FilmPart
import tv.citylink.app.data.api.ApiJson
import tv.citylink.app.local.LocalDb
import tv.citylink.app.local.placeholders

internal interface FilmOrderStore {
    fun story(id: String): Boolean
    fun select(id: String, story: Boolean)
    fun saved(): List<StoredCycle>
    fun save(cycles: List<StoredCycle>)
}

@Serializable
internal data class StoredCycle(val time: Long, val cycle: FilmCycle)

/** Выбор порядка живёт независимо от кеша найденных фильмов. Никаких ключей и истории запросов. */
internal class LocalFilmOrders(private val prefs: SharedPreferences) : FilmOrderStore {
    override fun story(id: String) = prefs.getBoolean("story.$id", false)
    override fun select(id: String, story: Boolean) {
        prefs.edit().putBoolean("story.$id", story).apply()
    }
    override fun saved(): List<StoredCycle> = try {
        ApiJson.decodeFromString(prefs.getString("cycles.1", null) ?: "[]")
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
    override fun save(cycles: List<StoredCycle>) {
        prefs.edit().putString("cycles.1", ApiJson.encodeToString(cycles)).apply()
    }
}

/** Читаем отметки заново при открытии панели. Наличие прогресса само по себе не означает досмотр. */
internal suspend fun LocalDb.watchedFilms(parts: List<FilmPart>): Set<Int> {
    if (parts.isEmpty()) return emptySet()
    val byId = parts.associateBy { it.sourceId }
    val byKp = parts.associateBy { it.kp }
    val marks = placeholders(parts.size)
    return read {
        query(
            """SELECT c.rating_kp_id, c.source_id, c.year FROM content c
               WHERE c.source_site='video' AND (c.source_id IN ($marks) OR c.rating_kp_id IN ($marks))
               AND (EXISTS (SELECT 1 FROM user_library l WHERE l.content_id=c.id AND l.status='completed')
                 OR EXISTS (SELECT 1 FROM episodes_watched w WHERE w.content_id=c.id))""",
            *parts.map { it.sourceId }.toTypedArray(), *parts.map { it.kp.toString() }.toTypedArray(),
        ) {
            val kp = it.str(0).toIntOrNull()?.takeIf { n -> n > 0 }
            val part = if (kp != null) byKp[kp] else byId[it.int(1)]
            part?.takeIf { p -> it.int(2) == 0 || p.year == it.int(2) }?.kp
        }.filterNotNull().toSet()
    }
}
