package com.example.core

import java.net.URI
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

enum class AccountRole {
    ADMIN,
    CREW;

    val isAdmin: Boolean get() = this == ADMIN

    companion object {
        fun fromRaw(raw: String?): AccountRole =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: CREW
    }
}

enum class ScheduleOverride {
    AUTO,
    FORCE_ON,
    FORCE_OFF;

    companion object {
        fun fromRaw(raw: String?): ScheduleOverride =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class PinnedLink(
    val title: String = "",
    val url: String = "",
    val updatedAtMs: Long = 0L
) {
    val isPresent: Boolean get() = url.isNotBlank() && SafeUrlValidator.isValidHttpUrl(url)
}

data class OperatingSchedule(
    val enabled: Boolean = false,
    val startMin: Int = 8 * 60,
    val endMin: Int = 22 * 60,
    val daysMask: Int = ALL_DAYS_MASK,
    val overrideMode: ScheduleOverride = ScheduleOverride.AUTO
) {
    companion object {
        // Mon=bit 0 (1), Tue=bit 1 (2), ..., Sun=bit 6 (64)
        const val ALL_DAYS_MASK = 127

        fun dayBitForCalendarDay(calendarDay: Int): Int = when (calendarDay) {
            Calendar.MONDAY -> 1 shl 0
            Calendar.TUESDAY -> 1 shl 1
            Calendar.WEDNESDAY -> 1 shl 2
            Calendar.THURSDAY -> 1 shl 3
            Calendar.FRIDAY -> 1 shl 4
            Calendar.SATURDAY -> 1 shl 5
            Calendar.SUNDAY -> 1 shl 6
            else -> 1 shl 0
        }

        fun formatMinutes(totalMin: Int): String {
            val safe = totalMin.coerceIn(0, 1439)
            val h = safe / 60
            val m = safe % 60
            val amPm = if (h < 12) "AM" else "PM"
            val hour12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            return String.format(Locale.US, "%d:%02d %s", hour12, m, amPm)
        }
    }

    fun evaluate(nowEpochMs: Long = System.currentTimeMillis(), timeZone: TimeZone = TimeZone.getDefault()): ScheduleStatus {
        return when (overrideMode) {
            ScheduleOverride.FORCE_ON -> ScheduleStatus(
                systemActive = true,
                reasonLabel = "Admin Override · ON",
                overrideActive = true
            )
            ScheduleOverride.FORCE_OFF -> ScheduleStatus(
                systemActive = false,
                reasonLabel = "Paused by Admin",
                overrideActive = true
            )
            ScheduleOverride.AUTO -> {
                if (!enabled) {
                    return ScheduleStatus(systemActive = true, reasonLabel = "Always Active (24/7)", overrideActive = false)
                }
                val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowEpochMs }
                val currentMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                val todayBit = dayBitForCalendarDay(cal.get(Calendar.DAY_OF_WEEK))
                val todayActive = (daysMask and todayBit) != 0

                val inWindow = if (startMin == endMin) {
                    // Identical start/end means 24h on selected days
                    todayActive
                } else if (startMin < endMin) {
                    // Daytime shift (e.g. 08:00 -> 22:00)
                    todayActive && currentMin in startMin until endMin
                } else {
                    // Overnight shift (e.g. 22:00 -> 06:00)
                    val prevDayCal = Calendar.getInstance(timeZone).apply {
                        timeInMillis = nowEpochMs
                        add(Calendar.DAY_OF_YEAR, -1)
                    }
                    val prevBit = dayBitForCalendarDay(prevDayCal.get(Calendar.DAY_OF_WEEK))
                    val prevActive = (daysMask and prevBit) != 0
                    (todayActive && currentMin >= startMin) || (prevActive && currentMin < endMin)
                }

                if (inWindow) {
                    ScheduleStatus(
                        systemActive = true,
                        reasonLabel = "On Duty · Until ${formatMinutes(endMin)}",
                        overrideActive = false
                    )
                } else {
                    ScheduleStatus(
                        systemActive = false,
                        reasonLabel = "Off Duty · Resumes ${formatMinutes(startMin)}",
                        overrideActive = false
                    )
                }
            }
        }
    }
}

data class ScheduleStatus(
    val systemActive: Boolean,
    val reasonLabel: String,
    val overrideActive: Boolean
)

object BdPhoneValidator {
    private val BD_LOCAL_REGEX = Regex("^01[3-9][0-9]{8}$")
    private val BD_INTL_REGEX = Regex("^\\+?8801[3-9][0-9]{8}$")

    fun normalizeToE164(raw: String): String? {
        val cleaned = raw.replace(Regex("[\\s\\-()]"), "")
        return when {
            BD_LOCAL_REGEX.matches(cleaned) -> "+880${cleaned.substring(1)}"
            BD_INTL_REGEX.matches(cleaned) -> if (cleaned.startsWith("+")) cleaned else "+$cleaned"
            else -> null
        }
    }

    fun isValid(raw: String): Boolean = normalizeToE164(raw) != null
}

object SafeUrlValidator {
    fun normalizeAndValidate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("javascript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("data:") ||
            lower.startsWith("intent:")
        ) {
            return null
        }
        val candidate = if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            "https://$trimmed"
        } else {
            trimmed
        }
        if (candidate.length > 500) return null
        return try {
            val uri = URI(candidate)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
            val host = uri.host ?: return null
            if ((scheme == "http" || scheme == "https") && host.isNotBlank() && host.contains(".")) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isValidHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        return normalizeAndValidate(trimmed) != null
    }
}

enum class TransportKind {
    MESH,
    LAN,
    INTERNET,
    BRIDGE
}

/**
 * Single-source-of-truth canonical peer registry that eliminates duplicate user counts
 * across Nearby Mesh (8-char endpoint IDs), Wi-Fi LAN (full ID), and Internet Bridge.
 *
 * Guarantees:
 * 1. Self ID (and its 8-char alias) is never stored or counted.
 * 2. A peer arriving via an 8-char prefix alias from Nearby Mesh is merged into the
 *    existing full canonical identity (and vice-versa) instead of creating a second row.
 * 3. Transport attachment uses freshness timestamps rather than sticky booleans.
 */
class PeerPresenceRegistry {

    private class Entry(
        var peer: PeerInfo,
        val transportLastSeen: MutableMap<TransportKind, Long> = ConcurrentHashMap()
    )

    private val entries = ConcurrentHashMap<String, Entry>()
    private val aliasToCanonical = ConcurrentHashMap<String, String>()

    @Synchronized
    fun clear() {
        entries.clear()
        aliasToCanonical.clear()
    }

    @Synchronized
    fun seedOffline(peer: PeerInfo, myCanonicalId: String) {
        if (isSelf(peer.nodeId, myCanonicalId)) return
        val canonical = resolveOrPromoteCanonicalId(peer.nodeId)
        if (isSelf(canonical, myCanonicalId)) return
        entries.putIfAbsent(canonical, Entry(peer.copy(nodeId = canonical, isOnline = false, viaMesh = false, viaInternet = false, isDirectMesh = false)))
        registerAlias(canonical)
    }

    @Synchronized
    fun replaceDirectEndpoints(
        endpoints: List<Pair<String, String>>,
        transport: TransportKind,
        nowMs: Long,
        myCanonicalId: String
    ) {
        val activeCanonicals = mutableSetOf<String>()
        for ((rawId, displayName) in endpoints) {
            if (rawId.isBlank() || isSelf(rawId, myCanonicalId)) continue
            val canonical = resolveOrPromoteCanonicalId(rawId)
            if (isSelf(canonical, myCanonicalId)) continue
            activeCanonicals.add(canonical)

            val existing = entries[canonical]
            if (existing == null) {
                entries[canonical] = Entry(
                    peer = PeerInfo(
                        nodeId = canonical,
                        displayName = displayName.ifBlank { "Nearby Phone" },
                        viaMesh = true,
                        isDirectMesh = true,
                        hopsAway = 1,
                        lastSeenMs = nowMs,
                        isOnline = true
                    )
                ).also { it.transportLastSeen[transport] = nowMs }
            } else {
                existing.transportLastSeen[transport] = nowMs
                existing.peer = existing.peer.copy(
                    displayName = if (displayName.isNotBlank() && existing.peer.displayName.startsWith("Nearby Phone")) displayName else existing.peer.displayName,
                    lastSeenMs = maxOf(existing.peer.lastSeenMs, nowMs),
                    hopsAway = 1
                )
            }
            registerAlias(canonical)
            if (rawId != canonical) aliasToCanonical[rawId] = canonical
        }

        // Remove live attachment for endpoints no longer directly connected on this transport
        entries.values.forEach { entry ->
            if (entry.peer.nodeId !in activeCanonicals) {
                entry.transportLastSeen.remove(transport)
            }
        }
    }

    @Synchronized
    fun upsertFromPacket(
        rawSenderId: String,
        transport: TransportKind,
        nowMs: Long,
        myCanonicalId: String,
        updater: (PeerInfo?) -> PeerInfo
    ): PeerInfo? {
        if (rawSenderId.isBlank() || isSelf(rawSenderId, myCanonicalId)) return null
        val canonical = resolveOrPromoteCanonicalId(rawSenderId)
        if (isSelf(canonical, myCanonicalId)) return null

        val entry = entries[canonical]
        val nextPeer = updater(entry?.peer).copy(
            nodeId = canonical,
            lastSeenMs = maxOf(entry?.peer?.lastSeenMs ?: 0L, nowMs)
        )
        if (entry == null) {
            entries[canonical] = Entry(nextPeer).also { it.transportLastSeen[transport] = nowMs }
        } else {
            entry.peer = nextPeer
            entry.transportLastSeen[transport] = nowMs
        }
        registerAlias(canonical)
        if (rawSenderId != canonical) aliasToCanonical[rawSenderId] = canonical
        return nextPeer
    }

    @Synchronized
    fun materializeSnapshot(
        nowMs: Long,
        internetTimeoutMs: Long,
        directTimeoutMs: Long = 120_000L,
        myCanonicalId: String
    ): Pair<List<PeerInfo>, List<PeerInfo>> {
        val resultAll = mutableListOf<PeerInfo>()
        val resultDirect = mutableListOf<PeerInfo>()

        entries.entries.removeIf { (id, _) -> isSelf(id, myCanonicalId) }

        for ((id, entry) in entries) {
            val meshTs = entry.transportLastSeen[TransportKind.MESH]
            val lanTs = entry.transportLastSeen[TransportKind.LAN]
            val inetTs = entry.transportLastSeen[TransportKind.INTERNET]
            val bridgeTs = entry.transportLastSeen[TransportKind.BRIDGE]

            val hasMesh = meshTs != null && (nowMs - meshTs) <= directTimeoutMs
            val hasLan = lanTs != null && (nowMs - lanTs) <= directTimeoutMs
            val hasInet = inetTs != null && (nowMs - inetTs) <= internetTimeoutMs
            val hasBridge = bridgeTs != null && (nowMs - bridgeTs) <= internetTimeoutMs

            val isDirect = hasMesh || hasLan
            val isOnline = isDirect || hasInet || hasBridge

            val materialized = entry.peer.copy(
                nodeId = id,
                viaMesh = hasMesh || hasLan || hasBridge,
                viaInternet = hasInet || (hasBridge && !isDirect),
                isDirectMesh = isDirect,
                hopsAway = if (isDirect) 1 else entry.peer.hopsAway.coerceAtLeast(1),
                isOnline = isOnline
            )
            entry.peer = materialized
            resultAll.add(materialized)
            if (isDirect && isOnline) {
                resultDirect.add(materialized)
            }
        }

        resultAll.sortWith(
            compareByDescending<PeerInfo> { it.isOnline }
                .thenByDescending { it.isDirectMesh }
                .thenByDescending { it.viaInternet }
                .thenBy { it.displayName.lowercase(Locale.US) }
        )
        resultDirect.sortBy { it.displayName.lowercase(Locale.US) }
        return resultDirect to resultAll
    }

    @Synchronized
    fun findById(rawId: String): PeerInfo? {
        val canonical = aliasToCanonical[rawId] ?: rawId
        return entries[canonical]?.peer
    }

    private fun isSelf(id: String, myCanonicalId: String): Boolean {
        if (myCanonicalId.isBlank()) return false
        return id == myCanonicalId || (id.length >= 8 && myCanonicalId.startsWith(id))
    }

    private fun registerAlias(canonicalId: String) {
        aliasToCanonical[canonicalId] = canonicalId
        if (canonicalId.length > 8) {
            val prefix = canonicalId.take(8)
            aliasToCanonical.putIfAbsent(prefix, canonicalId)
        }
    }

    /**
     * If a short 8-char Nearby alias arrives first and the full 10+ char ID arrives later
     * (or vice versa), unify both into the longest canonical ID without creating a duplicate row.
     */
    private fun resolveOrPromoteCanonicalId(rawId: String): String {
        val mapped = aliasToCanonical[rawId]
        if (mapped != null && entries.containsKey(mapped)) return mapped

        // Case 1: rawId is an 8-char prefix matching an existing full ID
        if (rawId.length == 8) {
            val matchingFull = entries.keys.firstOrNull { it.length > 8 && it.startsWith(rawId) }
            if (matchingFull != null) {
                aliasToCanonical[rawId] = matchingFull
                return matchingFull
            }
        }

        // Case 2: rawId is a full ID and an existing 8-char placeholder entry already exists — promote it!
        if (rawId.length > 8) {
            val prefix = rawId.take(8)
            val placeholder = entries.remove(prefix)
            if (placeholder != null) {
                placeholder.peer = placeholder.peer.copy(nodeId = rawId)
                entries[rawId] = placeholder
                aliasToCanonical[prefix] = rawId
                aliasToCanonical[rawId] = rawId
                return rawId
            }
        }

        return rawId
    }
}

/**
 * Defense-in-depth location privacy filter: Crew users never receive peer coordinates,
 * altitudes, speeds, headings, or alarm sender locations.
 */
object CrewPrivacyFilter {
    fun apply(snapshot: RadioSnapshot, role: AccountRole): RadioSnapshot {
        if (role.isAdmin) return snapshot
        return snapshot.copy(
            directMeshPeers = snapshot.directMeshPeers.map { it.redactLocation() },
            allPeers = snapshot.allPeers.map { it.redactLocation() },
            activeAlarm = snapshot.activeAlarm?.copy(latitude = null, longitude = null)
        )
    }

    private fun PeerInfo.redactLocation(): PeerInfo = copy(
        latitude = null,
        longitude = null,
        locationAccuracy = null,
        locationUpdatedMs = null,
        altitudeMeters = null,
        speedMps = null,
        bearingDeg = null,
        satellitesUsed = 0
    )
}
