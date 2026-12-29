package com.example.network

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure-JVM MTU-safe UDP packet framer and beacon codec for RelayTalk's offline
 * Wi-Fi Hotspot / Local LAN transport.
 *
 * Frame layout ("RT2"):
 *   [0..2]  Magic bytes: 'R', 'T', '2'
 *   [3..6]  32-bit frameId
 *   [7..8]  uint16 chunkIndex (0-based)
 *   [9..10] uint16 totalChunks (1..256)
 *   [11..]  Encrypted RelayEnvelope JSON fragment
 *
 * Beacon layout ("RTB"):
 *   [0..2]  Magic bytes: 'R', 'T', 'B'
 *   [3..]   UTF-8 "nodeId|displayName|channelHash|isHost"
 */
object LanPacketFramer {
    const val MAGIC_0: Byte = 'R'.code.toByte()
    const val MAGIC_1: Byte = 'T'.code.toByte()
    const val MAGIC_DATA: Byte = '2'.code.toByte()
    const val MAGIC_BEACON: Byte = 'B'.code.toByte()

    const val HEADER_SIZE = 11
    const val MAX_CHUNK_BYTES = 1_100
    const val MAX_TOTAL_CHUNKS = 256
    private const val MAX_CONCURRENT_FRAMES = 64
    private const val FRAME_TTL_MS = 4_500L

    data class LanBeacon(
        val nodeId: String,
        val displayName: String,
        val channelHash: String,
        val isHost: Boolean
    )

    fun isDataPacket(bytes: ByteArray, length: Int = bytes.size): Boolean =
        length >= HEADER_SIZE &&
            bytes[0] == MAGIC_0 &&
            bytes[1] == MAGIC_1 &&
            bytes[2] == MAGIC_DATA

    fun isBeaconPacket(bytes: ByteArray, length: Int = bytes.size): Boolean =
        length > 3 &&
            bytes[0] == MAGIC_0 &&
            bytes[1] == MAGIC_1 &&
            bytes[2] == MAGIC_BEACON

    fun encodeBeacon(
        nodeId: String,
        displayName: String,
        channelHash: String,
        isHost: Boolean
    ): ByteArray {
        val safeName = displayName.replace("|", " ").trim().take(24).ifBlank { "Phone" }
        val safeId = nodeId.replace("|", "").trim().take(24)
        val safeHash = channelHash.replace("|", "").trim().take(24)
        val flag = if (isHost) "1" else "0"
        val body = "$safeId|$safeName|$safeHash|$flag".toByteArray(StandardCharsets.UTF_8)
        return ByteArray(3 + body.size).also { out ->
            out[0] = MAGIC_0
            out[1] = MAGIC_1
            out[2] = MAGIC_BEACON
            System.arraycopy(body, 0, out, 3, body.size)
        }
    }

    fun decodeBeacon(bytes: ByteArray, length: Int = bytes.size): LanBeacon? {
        if (!isBeaconPacket(bytes, length)) return null
        return try {
            val text = String(bytes, 3, length - 3, StandardCharsets.UTF_8)
            val parts = text.split("|")
            if (parts.size < 3) return null
            LanBeacon(
                nodeId = parts[0],
                displayName = parts[1].ifBlank { "Teammate" },
                channelHash = parts[2],
                isHost = parts.getOrNull(3) == "1"
            )
        } catch (_: Exception) {
            null
        }
    }

    fun split(frameId: Int, payload: ByteArray, maxChunkBytes: Int = MAX_CHUNK_BYTES): List<ByteArray> {
        if (payload.isEmpty() || maxChunkBytes <= 0) return emptyList()
        val totalChunks = (payload.size + maxChunkBytes - 1) / maxChunkBytes
        if (totalChunks > MAX_TOTAL_CHUNKS) return emptyList()

        val frames = ArrayList<ByteArray>(totalChunks)
        for (i in 0 until totalChunks) {
            val start = i * maxChunkBytes
            val end = minOf(start + maxChunkBytes, payload.size)
            val chunkLen = end - start
            val buf = ByteBuffer.allocate(HEADER_SIZE + chunkLen)
            buf.put(MAGIC_0)
            buf.put(MAGIC_1)
            buf.put(MAGIC_DATA)
            buf.putInt(frameId)
            buf.putShort(i.toShort())
            buf.putShort(totalChunks.toShort())
            buf.put(payload, start, chunkLen)
            frames.add(buf.array())
        }
        return frames
    }

    class Reassembler {
        private class PartialFrame(
            val totalChunks: Int,
            var createdAtMs: Long,
            val chunks: Array<ByteArray?> = arrayOfNulls(totalChunks)
        ) {
            var receivedCount = 0

            fun add(index: Int, data: ByteArray): ByteArray? {
                if (index < 0 || index >= totalChunks) return null
                if (chunks[index] == null) {
                    chunks[index] = data
                    receivedCount++
                }
                if (receivedCount < totalChunks) return null

                var totalSize = 0
                for (c in chunks) totalSize += (c?.size ?: return null)
                val merged = ByteArray(totalSize)
                var pos = 0
                for (c in chunks) {
                    val part = c ?: return null
                    System.arraycopy(part, 0, merged, pos, part.size)
                    pos += part.size
                }
                return merged
            }
        }

        private val inFlight = ConcurrentHashMap<String, PartialFrame>()

        fun offer(senderKey: String, packet: ByteArray, length: Int = packet.size, nowMs: Long = System.currentTimeMillis()): ByteArray? {
            if (!isDataPacket(packet, length)) return null
            val buf = ByteBuffer.wrap(packet, 3, length - 3)
            val frameId = buf.int
            val chunkIndex = buf.short.toInt() and 0xFFFF
            val totalChunks = buf.short.toInt() and 0xFFFF
            if (totalChunks !in 1..MAX_TOTAL_CHUNKS || chunkIndex >= totalChunks) return null

            val chunkLen = length - HEADER_SIZE
            val chunkData = packet.copyOfRange(HEADER_SIZE, HEADER_SIZE + chunkLen)

            // Fast path: single-chunk packet avoids map allocation entirely
            if (totalChunks == 1) {
                return chunkData
            }

            pruneExpired(nowMs)
            val key = "$senderKey:$frameId"
            val partial = inFlight.computeIfAbsent(key) {
                if (inFlight.size >= MAX_CONCURRENT_FRAMES) {
                    pruneExpired(nowMs, forceOldest = true)
                }
                PartialFrame(totalChunks = totalChunks, createdAtMs = nowMs)
            }
            if (partial.totalChunks != totalChunks) {
                inFlight.remove(key)
                return null
            }

            val complete = synchronized(partial) {
                partial.createdAtMs = nowMs
                partial.add(chunkIndex, chunkData)
            }
            if (complete != null) {
                inFlight.remove(key)
            }
            return complete
        }

        fun clear() {
            inFlight.clear()
        }

        private fun pruneExpired(nowMs: Long, forceOldest: Boolean = false) {
            val iter = inFlight.entries.iterator()
            var oldestKey: String? = null
            var oldestTime = Long.MAX_VALUE
            while (iter.hasNext()) {
                val entry = iter.next()
                val age = nowMs - entry.value.createdAtMs
                if (age > FRAME_TTL_MS) {
                    iter.remove()
                } else if (entry.value.createdAtMs < oldestTime) {
                    oldestTime = entry.value.createdAtMs
                    oldestKey = entry.key
                }
            }
            if (forceOldest && oldestKey != null) {
                inFlight.remove(oldestKey)
            }
        }
    }
}
