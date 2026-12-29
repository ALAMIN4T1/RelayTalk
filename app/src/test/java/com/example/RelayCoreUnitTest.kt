package com.example

import com.example.core.AccountRole
import com.example.core.AlarmAlert
import com.example.core.BdPhoneValidator
import com.example.core.CrewPrivacyFilter
import com.example.core.OperatingSchedule
import com.example.core.PeerInfo
import com.example.core.PeerPresenceRegistry
import com.example.core.RadioSnapshot
import com.example.core.SafeUrlValidator
import com.example.core.ScheduleOverride
import com.example.core.TransportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RelayCoreUnitTest {

    @Test
    fun peerPresenceRegistry_deduplicatesNearbyAliasLanInternetAndBridgeIntoSingleUser() {
        val registry = PeerPresenceRegistry()
        val myId = "selfUid123456"
        val peerFullId = "peerAbcdef12"
        val peerShortAlias = peerFullId.take(8)
        val now = 1_000_000L

        // 1. Nearby Mesh reports 8-char truncated endpoint ID first
        registry.replaceDirectEndpoints(
            endpoints = listOf(peerShortAlias to "Rahim"),
            transport = TransportKind.MESH,
            nowMs = now,
            myCanonicalId = myId
        )
        // 2. Wi-Fi LAN reports full ID
        registry.replaceDirectEndpoints(
            endpoints = listOf(peerFullId to "Rahim"),
            transport = TransportKind.LAN,
            nowMs = now,
            myCanonicalId = myId
        )
        // 3. Internet reports same full ID
        registry.upsertFromPacket(
            rawSenderId = peerFullId,
            transport = TransportKind.INTERNET,
            nowMs = now,
            myCanonicalId = myId
        ) { existing ->
            (existing ?: PeerInfo(nodeId = peerFullId, displayName = "Rahim")).copy(
                displayName = "Rahim",
                peerHasInternet = true
            )
        }
        // 4. Bridge relays same user using short alias
        registry.upsertFromPacket(
            rawSenderId = peerShortAlias,
            transport = TransportKind.BRIDGE,
            nowMs = now,
            myCanonicalId = myId
        ) { existing ->
            (existing ?: PeerInfo(nodeId = peerShortAlias, displayName = "Rahim")).copy(
                bridgeGatewayName = "Bridge Phone"
            )
        }
        // 5. Self (both full and 8-char prefix) must never be counted
        registry.replaceDirectEndpoints(
            endpoints = listOf(myId to "Me", myId.take(8) to "Me"),
            transport = TransportKind.MESH,
            nowMs = now,
            myCanonicalId = myId
        )

        val (direct, all) = registry.materializeSnapshot(
            nowMs = now + 5_000L,
            internetTimeoutMs = 90_000L,
            directTimeoutMs = 120_000L,
            myCanonicalId = myId
        )

        assertEquals(1, all.size)
        assertEquals(1, direct.size)
        assertEquals(peerFullId, all.first().nodeId)
        assertTrue(all.first().isOnline)
        assertTrue(all.first().isDirectMesh)
        assertTrue(all.first().viaInternet)
        assertTrue(all.first().viaMesh)
    }

    @Test
    fun peerPresenceRegistry_expiresStaleTransportTimestamps() {
        val registry = PeerPresenceRegistry()
        val peerId = "driver998877"
        val t0 = 10_000L

        registry.upsertFromPacket(
            rawSenderId = peerId,
            transport = TransportKind.INTERNET,
            nowMs = t0,
            myCanonicalId = "admin00001"
        ) { PeerInfo(nodeId = peerId, displayName = "Driver 1") }

        val (_, afterExpiry) = registry.materializeSnapshot(
            nowMs = t0 + 120_000L,
            internetTimeoutMs = 60_000L,
            directTimeoutMs = 60_000L,
            myCanonicalId = "admin00001"
        )

        assertEquals(1, afterExpiry.size)
        assertFalse(afterExpiry.first().isOnline)
        assertFalse(afterExpiry.first().viaInternet)
        assertFalse(afterExpiry.first().viaMesh)
    }

    @Test
    fun bdPhoneValidator_acceptsValidBangladeshNumbersAndRejectsInvalid() {
        assertEquals("+8801712345678", BdPhoneValidator.normalizeToE164("01712345678"))
        assertEquals("+8801912345678", BdPhoneValidator.normalizeToE164("01912-345-678"))
        assertEquals("+8801312345678", BdPhoneValidator.normalizeToE164("+8801312345678"))
        assertEquals("+8801812345678", BdPhoneValidator.normalizeToE164("8801812345678"))

        assertNull(BdPhoneValidator.normalizeToE164("01212345678"))
        assertNull(BdPhoneValidator.normalizeToE164("0171234567"))
        assertNull(BdPhoneValidator.normalizeToE164("+15551234567"))
        assertNull(BdPhoneValidator.normalizeToE164(""))
    }

    @Test
    fun operatingSchedule_evaluatesDaytimeOvernightWeekdaysAndOverrides() {
        val tz = TimeZone.getTimeZone("Asia/Dhaka")
        fun epoch(year: Int, monthZeroBased: Int, day: Int, hour: Int, min: Int): Long {
            return Calendar.getInstance(tz).apply {
                set(year, monthZeroBased, day, hour, min, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        val dayShift = OperatingSchedule(
            enabled = true,
            startMin = 9 * 60,
            endMin = 18 * 60,
            daysMask = OperatingSchedule.ALL_DAYS_MASK,
            overrideMode = ScheduleOverride.AUTO
        )
        assertTrue(dayShift.evaluate(epoch(2026, Calendar.DECEMBER, 29, 10, 0), tz).systemActive)
        assertFalse(dayShift.evaluate(epoch(2026, Calendar.DECEMBER, 29, 20, 0), tz).systemActive)

        // Overnight shift: 22:00 -> 06:00 on Tuesday only (bit 1)
        val nightShift = OperatingSchedule(
            enabled = true,
            startMin = 22 * 60,
            endMin = 6 * 60,
            daysMask = 1 shl 1, // Tuesday
            overrideMode = ScheduleOverride.AUTO
        )
        // Tue 23:00 -> active
        assertTrue(nightShift.evaluate(epoch(2026, Calendar.DECEMBER, 29, 23, 0), tz).systemActive)
        // Wed 02:00 (carry-over from Tuesday night shift) -> active
        assertTrue(nightShift.evaluate(epoch(2026, Calendar.DECEMBER, 30, 2, 0), tz).systemActive)
        // Wed 08:00 -> inactive
        assertFalse(nightShift.evaluate(epoch(2026, Calendar.DECEMBER, 30, 8, 0), tz).systemActive)

        // Overrides
        assertTrue(dayShift.copy(overrideMode = ScheduleOverride.FORCE_ON).evaluate(epoch(2026, Calendar.DECEMBER, 29, 23, 0), tz).systemActive)
        assertFalse(dayShift.copy(overrideMode = ScheduleOverride.FORCE_OFF).evaluate(epoch(2026, Calendar.DECEMBER, 29, 10, 0), tz).systemActive)
    }

    @Test
    fun safeUrlValidator_allowsHttpHttpsAndBlocksDangerousSchemes() {
        assertEquals("https://example.com/orders", SafeUrlValidator.normalizeAndValidate("https://example.com/orders"))
        assertEquals("http://portal.example.com", SafeUrlValidator.normalizeAndValidate("http://portal.example.com"))
        assertEquals("https://example.com", SafeUrlValidator.normalizeAndValidate("example.com"))
        assertEquals("", SafeUrlValidator.normalizeAndValidate("   "))

        assertNull(SafeUrlValidator.normalizeAndValidate("javascript:alert(1)"))
        assertNull(SafeUrlValidator.normalizeAndValidate("file:///etc/passwd"))
        assertNull(SafeUrlValidator.normalizeAndValidate("content://media/external/images"))
        assertNull(SafeUrlValidator.normalizeAndValidate("data:text/html,<h1>Hi</h1>"))
        assertNull(SafeUrlValidator.normalizeAndValidate("intent://scan/#Intent;end"))
        assertFalse(SafeUrlValidator.isValidHttpUrl("javascript:alert(1)"))
        assertTrue(SafeUrlValidator.isValidHttpUrl("https://relaytalk.app"))
    }

    @Test
    fun crewPrivacyFilter_stripsPeerAndAlarmLocationsForCrewButKeepsForAdmin() {
        val peerWithLoc = PeerInfo(
            nodeId = "crew01",
            displayName = "Karim",
            latitude = 23.8103,
            longitude = 90.4125,
            locationAccuracy = 8f,
            locationUpdatedMs = 123456L,
            altitudeMeters = 12.0,
            speedMps = 4.5f,
            bearingDeg = 90f,
            satellitesUsed = 11,
            isOnline = true
        )
        val alarm = AlarmAlert(
            id = "alm1",
            senderId = "admin01",
            senderName = "Boss",
            message = "Check gate 2",
            routeSummary = "Internet",
            timestampMs = 123456L,
            latitude = 23.8103,
            longitude = 90.4125
        )
        val snapshot = RadioSnapshot(
            directMeshPeers = listOf(peerWithLoc),
            allPeers = listOf(peerWithLoc),
            activeAlarm = alarm
        )

        val forCrew = CrewPrivacyFilter.apply(snapshot, AccountRole.CREW)
        assertNull(forCrew.allPeers.first().latitude)
        assertNull(forCrew.allPeers.first().longitude)
        assertNull(forCrew.directMeshPeers.first().latitude)
        assertNull(forCrew.activeAlarm?.latitude)
        assertNull(forCrew.activeAlarm?.longitude)
        assertEquals(0, forCrew.allPeers.first().satellitesUsed)

        val forAdmin = CrewPrivacyFilter.apply(snapshot, AccountRole.ADMIN)
        assertNotNull(forAdmin.allPeers.first().latitude)
        assertEquals(23.8103, forAdmin.allPeers.first().latitude!!, 0.0001)
        assertEquals(90.4125, forAdmin.activeAlarm?.longitude!!, 0.0001)
    }
}
