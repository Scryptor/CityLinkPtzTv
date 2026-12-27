package tv.citylink.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.security.SecureRandom

internal data class CameraOptions(
    val installationId: String? = null,
    val favorites: Set<String> = emptySet(),
    val sound: Boolean = true,
    val lastId: String? = null,
)

/** Локальный ключ установки. Не читаем MAC устройства и не выдаём ключ за UID провайдера. */
internal class CameraPreferences(private val store: DataStore<Preferences>) {
    private object Keys {
        val installationId = stringPreferencesKey("cameras.installation")
        val favorites = stringSetPreferencesKey("cameras.favorites")
        val sound = booleanPreferencesKey("cameras.sound")
        val lastId = stringPreferencesKey("cameras.last")
    }

    val options = store.data.map { p ->
        CameraOptions(p[Keys.installationId], p[Keys.favorites].orEmpty(), p[Keys.sound] ?: true, p[Keys.lastId])
    }.distinctUntilChanged()

    suspend fun getOrCreateId(): String = saveId(replace = false)
    suspend fun regenerateId(): String = saveId(replace = true)

    private suspend fun saveId(replace: Boolean): String {
        val saved = store.edit { p ->
            val old = p[Keys.installationId]
            if (replace || old == null || !localId.matches(old)) {
                val random = SecureRandom()
                val bytes = ByteArray(6)
                var id: String
                do {
                    random.nextBytes(bytes)
                    bytes[0] = ((bytes[0].toInt() and 0xfc) or 2).toByte() // local, unicast
                    id = bytes.joinToString(":") { "%02X".format(it) }
                } while (id == old)
                p[Keys.installationId] = id
            }
        }
        return checkNotNull(saved[Keys.installationId])
    }

    suspend fun toggleFavorite(id: String) {
        store.edit { p ->
            val ids = p[Keys.favorites].orEmpty()
            p[Keys.favorites] = if (id in ids) ids - id else ids + id
        }
    }

    suspend fun setLast(id: String) {
        store.edit { it[Keys.lastId] = id }
    }

    suspend fun setSound(enabled: Boolean) {
        store.edit { it[Keys.sound] = enabled }
    }

    private companion object {
        val localId = Regex("[0-9A-F][26AE](:[0-9A-F]{2}){5}")
    }
}
