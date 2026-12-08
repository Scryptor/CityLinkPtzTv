package tv.citylink.app.player

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Read-only snapshot for the existing ADB connection to Home Assistant. */
class EpisodeVoiceProvider : ContentProvider() {
    @Serializable
    private data class Response(val version: Int, val playback: EpisodeVoicePlayback?)

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri.path != "/playback" || mode != "r") throw FileNotFoundException()
        val snapshot = Json.encodeToString(Response.serializer(), Response(1, EpisodeVoiceState.shared.playback))
        return openPipeHelper(uri, "application/json", null, snapshot) { pipe, _, _, _, value ->
            ParcelFileDescriptor.AutoCloseOutputStream(pipe).use { it.write(value.orEmpty().toByteArray(Charsets.UTF_8)) }
        }
    }

    override fun getType(uri: Uri): String? = "application/json".takeIf { uri.path == "/playback" }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
