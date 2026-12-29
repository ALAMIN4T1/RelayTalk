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

    @Test
    fun radioModesAndHalfDuplexFloorLockWork() {
        val idle = com.example.core.RadioSnapshot()
        assertEquals(false, idle.isChannelBusyByOther)

        val busy = idle.copy(activeSpeakerId = "peer-1", activeSpeakerName = "Karim")
        assertEquals(true, busy.isChannelBusyByOther)

        assertEquals(2, com.example.core.TalkMode.entries.size)
        assertEquals(2, com.example.core.MeshRadioMode.entries.size)
    }

    @Test
    fun lanPacketFramerHandlesBeaconsAndOutOfOrderPhotoReassembly() {
        val beaconBytes = com.example.network.LanPacketFramer.encodeBeacon(
            nodeId = "node-1",
            displayName = "Ali|Team",
            channelHash = "abc123",
            isHost = true
        )
        assertTrue(com.example.network.LanPacketFramer.isBeaconPacket(beaconBytes))
        val decoded = com.example.network.LanPacketFramer.decodeBeacon(beaconBytes)
        assertNotNull(decoded)
        assertEquals("node-1", decoded?.nodeId)
        assertEquals("Ali Team", decoded?.displayName)
        assertEquals("abc123", decoded?.channelHash)
        assertEquals(true, decoded?.isHost)

        val reassembler = com.example.network.LanPacketFramer.Reassembler()

        // Single-chunk fast path
        val smallPayload = "live voice packet".toByteArray()
        val smallFrames = com.example.network.LanPacketFramer.split(1, smallPayload)
        assertEquals(1, smallFrames.size)
        assertArrayEquals(smallPayload, reassembler.offer("192.168.43.2", smallFrames[0]))

        // Large 36 KB photo split, reassembled out-of-order with duplicate chunk
        val largePayload = ByteArray(36_000) { (it * 31 % 251).toByte() }
        val frames = com.example.network.LanPacketFramer.split(42, largePayload)
        assertTrue(frames.size > 30)

        var assembled: ByteArray? = null
        // Feed reversed order + one duplicate
        for (i in frames.indices.reversed()) {
            val res = reassembler.offer("192.168.43.5", frames[i])
            if (i > 0) {
                assertNull(res)
                // Duplicate feed must not corrupt progress
                assertNull(reassembler.offer("192.168.43.5", frames[i]))
            } else {
                assembled = res
            }
        }
        assertNotNull(assembled)
        assertArrayEquals(largePayload, assembled)

        // Corrupt packet ignored
        assertNull(reassembler.offer("192.168.43.5", byteArrayOf(0, 1, 2, 3)))
    }

    @Test
    fun lanSignalQualityLabelsClassifyDbmRanges() {
        assertEquals("Excellent", com.example.network.LocalLanMeshTransport.signalLabel(-48))
        assertEquals("Strong", com.example.network.LocalLanMeshTransport.signalLabel(-62))
        assertEquals("Good", com.example.network.LocalLanMeshTransport.signalLabel(-74))
        assertEquals("Fair", com.example.network.LocalLanMeshTransport.signalLabel(-82))
        assertEquals("Weak / Edge", com.example.network.LocalLanMeshTransport.signalLabel(-90))
    }

    @Test
    fun adminProtocolAndOverrideRulesWork() {
        val hashA = com.example.core.VoiceCrypto.adminPinHash("team-1", "1234")
        val hashB = com.example.core.VoiceCrypto.adminPinHash("TEAM-1", "1234")
        val wrong = com.example.core.VoiceCrypto.adminPinHash("TEAM-1", "9999")
        assertEquals(hashA, hashB)
        assertTrue(hashA != wrong)

        assertEquals(com.example.core.PacketType.ADMIN_CMD, com.example.core.PacketType.fromWire("admin_cmd"))
        assertEquals(com.example.core.AdminAction.MUTE_ALL, com.example.core.AdminAction.fromWire("mute_all"))
        assertEquals(com.example.core.AdminAction.UNMUTE_USER, com.example.core.AdminAction.fromWire("unmute_user"))

        val memberMuted = com.example.core.RadioSnapshot(isGroupAdmin = false, isChannelMutedByAdmin = true)
        assertEquals(true, memberMuted.isTxBlockedByAdmin)

        val adminMutedExempt = com.example.core.RadioSnapshot(isGroupAdmin = true, isChannelMutedByAdmin = true)
        assertEquals(false, adminMutedExempt.isTxBlockedByAdmin)
    }

    @Test
    fun gpsTelemetryHelpersWork() {
        val northBearing = com.example.core.GeoUtils.bearingDegrees(23.8100, 90.4100, 23.8110, 90.4100)
        assertEquals("N", com.example.core.GeoUtils.cardinalDirection(northBearing))

        val eastBearing = com.example.core.GeoUtils.bearingDegrees(23.8100, 90.4100, 23.8100, 90.4110)
        assertEquals("E", com.example.core.GeoUtils.cardinalDirection(eastBearing))

        val southBearing = com.example.core.GeoUtils.bearingDegrees(23.8110, 90.4100, 23.8100, 90.4100)
        assertEquals("S", com.example.core.GeoUtils.cardinalDirection(southBearing))

        assertEquals("0.0 km/h", com.example.core.GeoUtils.formatSpeedKmh(null))
        assertEquals("0.0 km/h", com.example.core.GeoUtils.formatSpeedKmh(0.1f))
        assertEquals("18.0 km/h", com.example.core.GeoUtils.formatSpeedKmh(5.0f))

        assertEquals("Strong", com.example.core.GeoUtils.gpsQualityLabel(4f, 10))
        assertEquals("Good", com.example.core.GeoUtils.gpsQualityLabel(12f, 5))
        assertEquals("Fair", com.example.core.GeoUtils.gpsQualityLabel(28f, 3))
        assertEquals("Weak", com.example.core.GeoUtils.gpsQualityLabel(80f, 1))
        assertEquals(2, com.example.core.GpsMode.entries.size)
        assertEquals("23.81030, 90.41250", com.example.core.GeoUtils.formatCoordinates(23.8103, 90.4125))
    }
}
