package tv.citylink.app.ai

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One ephemeral recipient per dialog. Only compact JWE ECDH-ES / A256GCM is accepted. */
internal class KeyEnvelope {
    private val pair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val publicKey = pair.public as ECPublicKey
    val recipient: String = with(publicKey.w) {
        Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(4) + affineX.fixed32() + affineY.fixed32())
    }

    private fun BigInteger.fixed32(): ByteArray {
        val bytes = toByteArray()
        return ByteArray(32 - bytes.size.coerceAtMost(32)) + bytes.takeLast(32).toByteArray()
    }

    @Serializable private class Header(val alg: String, val enc: String, val epk: Point)
    @Serializable private class Point(val kty: String, val crv: String, val x: String, val y: String)

    fun open(jwe: String): String {
        val parts = jwe.split('.', limit = 6)
        require(parts.size == 5 && parts[1].isEmpty() && parts[0].length <= 512)
        fun decode(encoded: String, length: Int) =
            Base64.getUrlDecoder().decode(encoded).also { require(it.size == length) }
        val header = Json.decodeFromString<Header>(Base64.getUrlDecoder().decode(parts[0]).decodeToString())
        require(header.alg == "ECDH-ES" && header.enc == "A256GCM")
        val point = with(header.epk) {
            require(kty == "EC" && crv == "P-256")
            ECPoint(BigInteger(1, decode(x, 32)), BigInteger(1, decode(y, 32)))
        }
        val peer = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, publicKey.params))
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(peer, true)
            generateSecret()
        }
        // RFC 7518 §4.6.2, one SHA-256 block, empty PartyUInfo and PartyVInfo.
        val input = ByteBuffer.allocate(4 + shared.size + 23)
            .putInt(1).put(shared).putInt(7).put("A256GCM".toByteArray()).putInt(0).putInt(0).putInt(256)
        val key = MessageDigest.getInstance("SHA-256").digest(input.array())
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, decode(parts[2], 12)))
            updateAAD(parts[0].toByteArray(Charsets.US_ASCII))
            doFinal(Base64.getUrlDecoder().decode(parts[3]) + decode(parts[4], 16)).decodeToString(throwOnInvalidSequence = true)
        }
    }
}
