package com.example

import com.example.core.ImaAdpcmCodec
import com.example.core.VoiceCrypto
import com.example.network.MqttCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class RelayCoreUnitTest {

    @Test
    fun adpcmRoundTripPreservesSineWaveShapeAndCompresses4to1() {
        val samples = ShortArray(1600) { i ->
            (sin(2.0 * PI * 440.0 * i / 8000.0) * 12000.0).toInt().toShort()
        }
        val encoded = ImaAdpcmCodec.encode(samples)
        assertEquals(samples.size / 2, encoded.size) // 4-bit = 4:1 vs 16-bit PCM

        val decoded = ImaAdpcmCodec.decode(encoded)
        assertEquals(samples.size, decoded.size)

        val avgErr = samples.indices.map { abs(samples[it] - decoded[it]) }.average()
        assertTrue("ADPCM error too high: $avgErr", avgErr < 1500.0)
    }

    @Test
    fun voiceCryptoEncryptDecryptAndRejectsWrongKey() {
        val keysA = VoiceCrypto.deriveKeys("shop-1", "secret123")
        val keysB = VoiceCrypto.deriveKeys("SHOP-1", "secret123")
        val wrong = VoiceCrypto.deriveKeys("SHOP-1", "otherpass")

        assertEquals(keysA.topicHash, keysB.topicHash)
        assertEquals(keysA.serviceId, keysB.serviceId)

        val original = "RelayTalk voice payload check".toByteArray()
        val encrypted = VoiceCrypto.encrypt(original, keysA.aesKey)
        val decrypted = VoiceCrypto.decrypt(encrypted, keysB.aesKey)
        assertNotNull(decrypted)
        assertArrayEquals(original, decrypted)

        assertNull(VoiceCrypto.decrypt(encrypted, wrong.aesKey))
    }

    @Test
    fun mqttCodecParsesLargePublishAndMultiPacketBuffers() {
        val topic = "relaytalk/v1/abcdef012345"
        val bigPayload = ByteArray(18_000) { (it % 251).toByte() }
        val pub1 = MqttCodec.buildPublish(topic, bigPayload)
        val ping = MqttCodec.buildPingReq()
        val combined = pub1 + ping

        val (packets, consumed) = MqttCodec.parsePackets(combined)
        assertEquals(combined.size, consumed)
        assertEquals(2, packets.size)
        assertEquals(MqttCodec.TYPE_PUBLISH, packets[0].type)
        assertEquals(MqttCodec.TYPE_PINGREQ, packets[1].type)

        val extracted = MqttCodec.extractPublishPayload(packets[0].body, packets[0].flags)
        assertNotNull(extracted)
        assertArrayEquals(bigPayload, extracted)
    }

    @Test
    fun mqttCodecWaitsForIncompletePacket() {
        val pub = MqttCodec.buildPublish("relaytalk/v1/test", ByteArray(500) { 7 })
        val partial = pub.copyOfRange(0, 120)
        val (packets, consumed) = MqttCodec.parsePackets(partial)
        assertTrue(packets.isEmpty())
        assertEquals(0, consumed)
    }

    @Test
    fun geoDistanceAndFormattingAreAccurate() {
        val meters = com.example.core.GeoUtils.distanceMeters(23.8103, 90.4125, 23.8103, 90.4125)
        assertEquals(0.0, meters, 0.1)

        val shortDist = com.example.core.GeoUtils.distanceMeters(23.8103, 90.4125, 23.81034, 90.4125)
        assertTrue("Expected ~4.4m, got $shortDist", shortDist in 3.0..6.0)
        assertEquals("4 m", com.example.core.GeoUtils.formatDistance(shortDist))
        assertEquals("1.5 km", com.example.core.GeoUtils.formatDistance(1500.0))
    }

    @Test
    fun avatarInitialsExtractCleanly() {
        assertEquals("AR", com.example.data.AvatarUtils.initials("Ali Rahman"))
        assertEquals("UN", com.example.data.AvatarUtils.initials("Unit1"))
        assertEquals("U", com.example.data.AvatarUtils.initials("   "))
    }

    @Test
    fun relayEnvelopeV3SupportsPrivateRoutingAndNewPacketTypes() {
        val privateEnv = com.example.core.RelayEnvelope(
            msgId = "msg-123",
            type = com.example.core.PacketType.CHAT,
            senderId = "node-a",
            senderName = "Ali",
            recipientId = "node-b",
            timestampMs = 1_700_000_000_000L,
            ttl = 6,
            maxTtl = 7,
            routeTrail = listOf("Ali", "Bridge"),
            encryptedPayloadB64 = "cGF5bG9hZA==",
            hasInternet = false,
            nearbyCount = 2
        )
        assertTrue(privateEnv.isPrivate)
        assertEquals(1, privateEnv.hops)
        assertEquals("node-b", privateEnv.recipientId)
        assertEquals(com.example.core.PacketType.CHAT, com.example.core.PacketType.fromWire("chat"))
        assertEquals(com.example.core.PacketType.PHOTO, com.example.core.PacketType.fromWire("photo"))
        assertEquals(com.example.core.PacketType.CALL_PING, com.example.core.PacketType.fromWire("call_ping"))
    }
}
