package com.example.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class PacketType(val wire: String) {
    VOICE("voice"),
    VOICE_LIVE("voice_live"),
    PRESENCE("presence"),
    PROFILE("profile"),
    CHAT("chat"),
    PHOTO("photo"),
    CALL_PING("call_ping"),
    ADMIN_CMD("admin_cmd"),
    ALARM("alarm"),
    ALARM_ACK("alarm_ack"),
    CHANNEL_CONFIG("channel_cfg");

    companion object {
        fun fromWire(value: String): PacketType =
            entries.firstOrNull { it.wire == value } ?: VOICE
    }
}

enum class AdminAction(val wire: String) {
    MUTE_USER("mute_user"),
    UNMUTE_USER("unmute_user"),
    MUTE_ALL("mute_all"),
    UNMUTE_ALL("unmute_all"),
    RELEASE_FLOOR("release_floor");

    companion object {
        fun fromWire(value: String): AdminAction? =
            entries.firstOrNull { it.wire == value }
    }
}

enum class ConnectionBadge {
    DIRECT_MESH,
    MESH_RELAY,
    BRIDGED,
    INTERNET,
    OFFLINE
}

enum class TalkMode {
    HOLD,
    LATCH
}

enum class MeshRadioMode(val label: String, val hint: String) {
    CLUSTER("Multi-Hop Mesh", "Best for relay chains across 7–20 phones"),
    STAR("Hub Star Range", "Stronger Wi-Fi Direct range from 1 center phone")
}

enum class GpsMode(val label: String, val hint: String) {
    HIGH_ACCURACY("High GPS", "3s updates · 1m precision"),
    BALANCED("Balanced", "10s updates · saves battery")
}

enum class PowerMode(
    val label: String,
    val heartbeatMinMs: Long,
    val heartbeatMaxMs: Long,
    val profileMinMs: Long,
    val profileMaxMs: Long,
    val gpsIntervalMs: Long
) {
    PERFORMANCE("Performance", 12_000L, 18_000L, 70_000L, 95_000L, 3_000L),
    BALANCED_ECO("Balanced Eco", 28_000L, 40_000L, 130_000L, 165_000L, 10_000L),
    ULTRA_SAVER("Ultra Saver", 52_000L, 68_000L, 210_000L, 260_000L, 25_000L)
}

enum class AppLanguage(val code: String, val nativeLabel: String) {
    ENGLISH("en", "English"),
    BANGLA("bn", "বাংলা");

    companion object {
        fun fromCode(code: String): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}

data class AlarmAlert(
    val id: String,
    val senderId: String,
    val senderName: String,
    val message: String,
    val timestampMs: Long,
    val routeSummary: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val acknowledgedBy: List<String> = emptyList()
)

data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timestampMs: Long,
    val altitudeMeters: Double? = null,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
    val provider: String = "GPS",
    val satellitesUsed: Int = 0,
    val satellitesInView: Int = 0
)

object GeoUtils {
    private const val EARTH_RADIUS_M = 6_371_000.0
    private val CARDINALS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_M * c
    }

    fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    fun cardinalDirection(degrees: Double): String {
        val norm = ((degrees % 360.0) + 360.0) % 360.0
        val idx = ((norm + 22.5) / 45.0).toInt() % 8
        return CARDINALS[idx]
    }

    fun formatDistance(meters: Double): String {
        return when {
            meters < 10.0 -> "${meters.toInt().coerceAtLeast(1)} m"
            meters < 1000.0 -> "${meters.toInt()} m"
            meters < 10_000.0 -> String.format(java.util.Locale.US, "%.1f km", meters / 1000.0)
            else -> "${(meters / 1000.0).toInt()} km"
        }
    }

    fun formatSpeedKmh(speedMps: Float?): String {
        if (speedMps == null || speedMps < 0.3f) return "0.0 km/h"
        return String.format(java.util.Locale.US, "%.1f km/h", speedMps * 3.6f)
    }

    fun formatCoordinates(lat: Double, lon: Double): String =
        String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon)

    fun gpsQualityLabel(accuracyMeters: Float?, satellitesUsed: Int): String {
        val acc = accuracyMeters ?: Float.MAX_VALUE
        return when {
            acc <= 5f || satellitesUsed >= 8 -> "Strong"
            acc <= 15f || satellitesUsed >= 5 -> "Good"
            acc <= 40f || satellitesUsed >= 3 -> "Fair"
            else -> "Weak"
        }
    }
}

data class RelayEnvelope(
    val msgId: String,
    val type: PacketType,
    val senderId: String,
    val senderName: String,
    val recipientId: String = "", // "" = team broadcast, non-empty = private 1-to-1
    val timestampMs: Long,
    val ttl: Int,
    val maxTtl: Int = DEFAULT_TTL,
    val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    val durationMs: Long = 0L,
    val routeTrail: List<String> = emptyList(),
    val encryptedPayloadB64: String,
    val hasInternet: Boolean = false,
    val nearbyCount: Int = 0,
    val streamId: String = "",
    val seq: Int = 0,
    val isFinal: Boolean = false,
    val isAdmin: Boolean = false
) {
    val hops: Int get() = (routeTrail.size - 1).coerceAtLeast(0)
    val isPrivate: Boolean get() = recipientId.isNotBlank()

    fun toJsonBytes(): ByteArray {
        val obj = JSONObject().apply {
            put("v", 4)
            put("id", msgId)
            put("t", type.wire)
            put("sid", senderId)
            put("sn", senderName)
            if (recipientId.isNotBlank()) put("rid", recipientId)
            put("ts", timestampMs)
            put("ttl", ttl)
            put("mttl", maxTtl)
            put("sr", sampleRate)
            put("dur", durationMs)
            put("inet", hasInternet)
            put("nc", nearbyCount)
            if (isAdmin) put("adm", true)
            if (streamId.isNotBlank()) {
                put("stm", streamId)
                put("seq", seq)
                put("fin", isFinal)
            }
            put("rt", JSONArray(routeTrail))
            put("p", encryptedPayloadB64)
        }
        return obj.toString().toByteArray(StandardCharsets.UTF_8)
    }

    fun encryptedBytes(): ByteArray = Base64.decode(encryptedPayloadB64, Base64.NO_WRAP)

    companion object {
        const val DEFAULT_TTL = 7
        const val DEFAULT_SAMPLE_RATE = 8000

        fun fromJsonBytes(bytes: ByteArray): RelayEnvelope? {
            return try {
                val obj = JSONObject(String(bytes, StandardCharsets.UTF_8))
                val trailArray = obj.optJSONArray("rt")
                val trail = buildList {
                    if (trailArray != null) {
                        for (i in 0 until trailArray.length()) {
                            add(trailArray.optString(i))
                        }
                    }
                }
                RelayEnvelope(
                    msgId = obj.getString("id"),
                    type = PacketType.fromWire(obj.optString("t", "voice")),
                    senderId = obj.getString("sid"),
                    senderName = obj.optString("sn", "Teammate"),
                    recipientId = obj.optString("rid", ""),
                    timestampMs = obj.optLong("ts", System.currentTimeMillis()),
                    ttl = obj.optInt("ttl", DEFAULT_TTL),
                    maxTtl = obj.optInt("mttl", DEFAULT_TTL),
                    sampleRate = obj.optInt("sr", DEFAULT_SAMPLE_RATE),
                    durationMs = obj.optLong("dur", 0L),
                    routeTrail = trail,
                    encryptedPayloadB64 = obj.optString("p", ""),
                    hasInternet = obj.optBoolean("inet", false),
                    nearbyCount = obj.optInt("nc", 0),
                    streamId = obj.optString("stm", ""),
                    seq = obj.optInt("seq", 0),
                    isFinal = obj.optBoolean("fin", false),
                    isAdmin = obj.optBoolean("adm", false)
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class IncomingCallAlert(
    val id: String,
    val callerId: String,
    val callerName: String,
    val timestampMs: Long,
    val routeSummary: String
)

enum class InternetState {
    OFF,
    CONNECTING,
    ONLINE,
    ERROR
}

enum class MeshState {
    OFF,
    UNAVAILABLE,
    NEEDS_PERMISSION,
    NEEDS_RADIOS,
    SCANNING,
    CONNECTED
}

enum class LanState {
    OFF,
    NO_WIFI,
    LISTENING,
    CONNECTED
}

data class PeerInfo(
    val nodeId: String,
    val displayName: String,
    val role: String = "",
    val statusNote: String = "Available",
    val phoneNumber: String = "",
    val avatarBase64: String = "",
    val viaMesh: Boolean = false,
    val viaInternet: Boolean = false,
    val lastSeenMs: Long = 0L,
    val hopsAway: Int = 1,
    val isDirectMesh: Boolean = false,
    val peerHasInternet: Boolean = false,
    val peerNearbyCount: Int = 0,
    val bridgeGatewayName: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracy: Float? = null,
    val locationUpdatedMs: Long? = null,
    val altitudeMeters: Double? = null,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
    val satellitesUsed: Int = 0,
    val gpsEnabled: Boolean = true,
    val locationPermissionGranted: Boolean = true,
    val isOnline: Boolean = true,
    val isAdmin: Boolean = false
) {
    val hasLocation: Boolean get() = latitude != null && longitude != null
    val isGpsOffWhileOnline: Boolean get() = isOnline && (!gpsEnabled || !locationPermissionGranted)

    val connectionBadge: ConnectionBadge
        get() = when {
            !isOnline -> ConnectionBadge.OFFLINE
            isDirectMesh && peerHasInternet -> ConnectionBadge.BRIDGED
            isDirectMesh -> ConnectionBadge.DIRECT_MESH
            viaInternet && !peerHasInternet && bridgeGatewayName.isNotBlank() -> ConnectionBadge.BRIDGED
            viaMesh && hopsAway > 1 -> ConnectionBadge.MESH_RELAY
            viaInternet -> ConnectionBadge.INTERNET
            viaMesh -> ConnectionBadge.DIRECT_MESH
            else -> ConnectionBadge.OFFLINE
        }
}

data class ReadinessIssue(
    val id: String,
    val title: String,
    val explanation: String,
    val actionLabel: String,
    val actionType: ReadinessAction
)

enum class ReadinessAction {
    REQUEST_PERMISSIONS,
    ENABLE_BLUETOOTH,
    ENABLE_WIFI,
    ENABLE_LOCATION
}

data class LiveRoutePulse(
    val id: Long,
    val label: String,
    val fromMesh: Boolean,
    val toMesh: Boolean,
    val fromInternet: Boolean,
    val toInternet: Boolean,
    val timestampMs: Long
)

data class RadioSnapshot(
    val internetState: InternetState = InternetState.OFF,
    val internetBrokerLabel: String = "Standby",
    val internetError: String? = null,
    val hasDeviceInternet: Boolean = false,
    val meshState: MeshState = MeshState.OFF,
    val meshStatusNote: String = "Starting nearby radar...",
    val lanState: LanState = LanState.OFF,
    val lanPeerCount: Int = 0,
    val lanMyIp: String = "",
    val lanGatewayIp: String = "",
    val lanIsHotspotHost: Boolean = false,
    val lanRssiDbm: Int = 0,
    val lanStatusNote: String = "Off",
    val bluetoothOn: Boolean = true,
    val wifiOn: Boolean = true,
    val locationOn: Boolean = true,
    val permissionsGranted: Boolean = false,
    val locationPermissionGranted: Boolean = false,
    val playServicesAvailable: Boolean = true,
    val myLocation: LocationFix? = null,
    val gpsMode: GpsMode = GpsMode.HIGH_ACCURACY,
    val gnssSatellitesUsed: Int = 0,
    val gnssSatellitesInView: Int = 0,
    val locationTrail: List<LocationFix> = emptyList(),
    val compassHeadingDeg: Float = 0f,
    val directMeshPeers: List<PeerInfo> = emptyList(),
    val allPeers: List<PeerInfo> = emptyList(),
    val relayedCount: Int = 0,
    val sentCount: Int = 0,
    val receivedCount: Int = 0,
    val lastPulse: LiveRoutePulse? = null,
    val activeRoutingRule: String = "Checking available paths...",
    val activeGatewayName: String = "",
    val readinessIssues: List<ReadinessIssue> = emptyList(),
    val isBridgeActive: Boolean = false,
    val activeSpeakerId: String = "",
    val activeSpeakerName: String = "",
    val activeSpeakerIsAdmin: Boolean = false,
    val isInExternalCall: Boolean = false,
    val autoStatusLabel: String = "Away · Scanning",
    val isGroupAdmin: Boolean = false,
    val isMutedByAdmin: Boolean = false,
    val isChannelMutedByAdmin: Boolean = false,
    val mutedNodeIds: Set<String> = emptySet(),
    val adminNotice: String = "",
    val powerMode: PowerMode = PowerMode.BALANCED_ECO,
    val activeAlarm: AlarmAlert? = null,
    val lastSentAlarmId: String = "",
    val lastAlarmAckNames: List<String> = emptyList(),
    val accountRole: AccountRole = AccountRole.CREW,
    val pinnedLink: PinnedLink = PinnedLink(),
    val schedule: OperatingSchedule = OperatingSchedule(),
    val scheduleActive: Boolean = true,
    val scheduleReasonLabel: String = "Always Active (24/7)"
) {
    val isChannelBusyByOther: Boolean get() = activeSpeakerId.isNotBlank()
    val isTxBlockedByAdmin: Boolean get() = !isGroupAdmin && (isMutedByAdmin || isChannelMutedByAdmin)
    val totalOnlinePeers: Int get() = allPeers.count { it.isOnline }
    val directMeshCount: Int get() = directMeshPeers.size
    val remoteInternetCount: Int get() = allPeers.count { it.isOnline && it.viaInternet && !it.isDirectMesh }
    val bridgedOfflineCount: Int get() = allPeers.count { it.isOnline && !it.peerHasInternet && (it.isDirectMesh || it.bridgeGatewayName.isNotBlank()) }
    val hasOfflineLink: Boolean get() = directMeshCount > 0 || lanPeerCount > 0
}
