package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.abs

object AvatarUtils {

    private const val THUMB_SIZE_PX = 72
    private const val JPEG_QUALITY = 62

    fun uriToCompactBase64(context: Context, uri: Uri): String? {
        return try {
            val stream = context.contentResolver.openInputStream(uri) ?: return null
            val original = stream.use { BitmapFactory.decodeStream(it) } ?: return null
            val side = minOf(original.width, original.height)
            val x = (original.width - side) / 2
            val y = (original.height - side) / 2
            val cropped = Bitmap.createBitmap(original, x, y, side, side)
            val scaled = Bitmap.createScaledBitmap(cropped, THUMB_SIZE_PX, THUMB_SIZE_PX, true)

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            if (cropped !== original) cropped.recycle()
            if (scaled !== cropped) scaled.recycle()
            original.recycle()

            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Compresses a chat photo selected via the zero-permission Android Photo Picker so it
     * travels quickly and reliably over Bluetooth, Wi-Fi Direct, multi-hop relays, and MQTT
     * (typically 16–38 KB JPEG).
     */
    fun uriToChatPhotoBytes(context: Context, uri: Uri, maxDimPx: Int = 560, quality: Int = 58): ByteArray? {
        return try {
            val stream = context.contentResolver.openInputStream(uri) ?: return null
            val original = stream.use { BitmapFactory.decodeStream(it) } ?: return null
            val maxSide = maxOf(original.width, original.height)
            val scaled = if (maxSide > maxDimPx) {
                val ratio = maxDimPx.toFloat() / maxSide.toFloat()
                val w = (original.width * ratio).toInt().coerceAtLeast(1)
                val h = (original.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(original, w, h, true)
            } else {
                original
            }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val result = out.toByteArray()
            if (scaled !== original) scaled.recycle()
            original.recycle()
            result
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBase64(b64: String): Bitmap? {
        if (b64.isBlank()) return null
        return try {
            val bytes = Base64.decode(b64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    fun decodeFile(path: String): Bitmap? {
        if (path.isBlank()) return null
        return try {
            BitmapFactory.decodeFile(path)
        } catch (_: Exception) {
            null
        }
    }

    fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "U"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first()}${parts[1].first()}".uppercase()
        }
    }

    private val paletteHex = listOf(
        0xFF1A73E8L,
        0xFF1E8E3EL,
        0xFFE37400L,
        0xFFD93025L,
        0xFF9334E6L,
        0xFF007B83L,
        0xFFC2185BL,
        0xFF3949ABL
    )

    fun colorArgbForKey(key: String): Long {
        val idx = abs(key.hashCode()) % paletteHex.size
        return paletteHex[idx]
    }
}
