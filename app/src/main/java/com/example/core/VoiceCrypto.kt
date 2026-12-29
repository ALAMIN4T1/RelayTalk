package com.example.core

import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class DerivedTeamKeys(
    val topicHash: String,
    val serviceId: String,
    val aesKey: SecretKeySpec
)

object VoiceCrypto {

    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 10_000
    private const val KEY_BITS = 256
    private val secureRandom = SecureRandom()

    fun normalizeChannel(channel: String): String {
        return channel.trim().uppercase().replace(Regex("[^A-Z0-9_-]"), "").ifBlank { "TEAM-1" }
    }

    fun deriveKeys(channelCode: String, passphrase: String): DerivedTeamKeys {
        val cleanChannel = normalizeChannel(channelCode)
        val cleanPass = passphrase.trim().ifBlank { "relaytalk-default" }

        val md = MessageDigest.getInstance("SHA-256")
        val topicDigest = md.digest("relaytalk:topic:$cleanChannel:$cleanPass".toByteArray(StandardCharsets.UTF_8))
        val topicHash = topicDigest.take(12).joinToString("") { "%02x".format(it) }

        val meshDigest = MessageDigest.getInstance("SHA-256")
            .digest("relaytalk:mesh:$cleanChannel".toByteArray(StandardCharsets.UTF_8))
        val shortMeshId = meshDigest.take(4).joinToString("") { "%02x".format(it) }
        val serviceId = "com.aistudio.relaytalk.$shortMeshId"

        val salt = MessageDigest.getInstance("SHA-256")
            .digest("relaytalk:salt:$cleanChannel".toByteArray(StandardCharsets.UTF_8))
            .copyOf(16)

        val spec = PBEKeySpec(cleanPass.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec)
            .encoded

        return DerivedTeamKeys(
            topicHash = topicHash,
            serviceId = serviceId,
            aesKey = SecretKeySpec(keyBytes, "AES")
        )
    }

    fun encrypt(plainBytes: ByteArray, key: SecretKeySpec): ByteArray {
        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plainBytes)
        val combined = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
        return combined
    }

    fun decrypt(combined: ByteArray, key: SecretKeySpec): ByteArray? {
        if (combined.size <= GCM_IV_LENGTH + 16) return null
        return try {
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
            val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(cipherBytes)
        } catch (_: Exception) {
            null
        }
    }

    fun encodeInviteCode(channelCode: String, passphrase: String): String {
        val json = JSONObject().apply {
            put("v", 1)
            put("c", normalizeChannel(channelCode))
            put("p", passphrase.trim())
        }.toString()
        val encoded = Base64.encodeToString(
            json.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "RT1-$encoded"
    }

    fun decodeInviteCode(raw: String): Pair<String, String>? {
        val cleaned = raw.trim()
        val payload = if (cleaned.startsWith("RT1-")) cleaned.removePrefix("RT1-") else return null
        return try {
            val jsonBytes = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val obj = JSONObject(String(jsonBytes, StandardCharsets.UTF_8))
            val channel = normalizeChannel(obj.getString("c"))
            val pass = obj.getString("p").trim()
            if (pass.isEmpty()) null else channel to pass
        } catch (_: Exception) {
            null
        }
    }

    fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }

    fun adminPinHash(channelCode: String, pin: String): String {
        val cleanChannel = normalizeChannel(channelCode)
        val cleanPin = pin.trim().ifBlank { "1234" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("relaytalk:admin:$cleanChannel:$cleanPin".toByteArray(StandardCharsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
