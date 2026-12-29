package tv.citylink.app.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Личный ключ хранится только на устройстве, в зашифрованном виде. */
internal class ReviewKey(
    private val context: Context,
    private val alias: String = "citylink.ai.reviews",
    private val field: String = "auth",
) : KeyAccess {
    private val prefs by lazy { context.getSharedPreferences("ai_reviews", Context.MODE_PRIVATE) }
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    override fun exists() = prefs.contains(field)

    override fun read(): String? {
        val encoded = prefs.getString(field, null) ?: return null
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, store.getKey(alias, null), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    override fun write(value: String) {
        if (value.isEmpty()) {
            if (!prefs.edit().remove(field).commit()) throw IOException()
            store.deleteEntry(alias)
            return
        }
        val secret = store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val data = cipher.iv + cipher.doFinal(value.toByteArray())
        if (!prefs.edit().putString(field, Base64.encodeToString(data, Base64.NO_WRAP)).commit()) throw IOException()
    }
}
