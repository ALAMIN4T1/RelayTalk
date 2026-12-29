package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import com.example.core.EventLogger
import com.example.core.LanState
import com.example.core.LogCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class LanPeer(
    val ip: String,
    val nodeId: String,
    val displayName: String,
    val isHost: Boolean,
    val lastSeenMs: Long
)

data class LanTransportSnapshot(
    val state: LanState = LanState.OFF,
    val myIp: String = "",
    val gatewayIp: String = "",
    val isHotspotHost: Boolean = false,
    val rssiDbm: Int = 0,
    val peers: List<LanPeer> = emptyList(),
    val statusNote: String = "Off"
)

/**
 * High-range offline Wi-Fi Hotspot / Local LAN transport using chunked UDP datagrams.
 *
 * Works with ZERO internet:
 * - Turn on Mobile Hotspot on 1 phone (mobile data OFF) and connect other phones to it, OR
 * - Connect all phones to any local Wi-Fi router / portable AP / ESP32 SoftAP bridge.
 *
 * Delivers direct 2.4 GHz Wi-Fi range (typically 50–150 m outdoors) without falling back to Bluetooth.
 * Includes client-isolation-proof Hub reflection so clients can talk through the hotspot host even
 * when an OEM hotspot blocks broadcast traffic between clients.
 */
class LocalLanMeshTransport(
    private val context: Context,
    private val logger: EventLogger,
    private val onSnapshotChanged: (LanTransportSnapshot) -> Unit,
    private val onPacketReceived: (senderIp: String, bytes: ByteArray) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val reassembler = LanPacketFramer.Reassembler()
    private val frameCounter = AtomicInteger(1)
    private val knownPeers = ConcurrentHashMap<String, LanPeer>()
    private val broadcastTargets = Collections.synchronizedSet(LinkedHashSet<InetAddress>())

    private var socket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var receiveJob: Job? = null
    private var beaconJob: Job? = null
    private var running = false

    private var myNodeId: String = ""
    private var myDisplayName: String = "Phone"
    private var myChannelHash: String = ""
    private var myIp: String = ""
    private var gatewayIp: String = ""
    private var isHotspotHost: Boolean = false
    private var lastRssiDbm: Int = 0
    private var lastSweepMs: Long = 0L

    fun start(nodeId: String, displayName: String, channelHash: String) {
        myNodeId = nodeId
        myDisplayName = displayName.ifBlank { "Phone" }
        val channelChanged = myChannelHash.isNotBlank() && myChannelHash != channelHash
        myChannelHash = channelHash

        if (channelChanged) {
            knownPeers.clear()
            reassembler.clear()
        }

        if (running) {
            scope.launch {
                refreshNetworkInfo()
                sendBeacon()
            }
            return
        }

        running = true
        acquireMulticastLock()
        openSocket()
        startReceiveLoop()
        startBeaconLoop()
        logger.log(LogCategory.MESH, "High-range Wi-Fi / Hotspot LAN transport ready (UDP $PORT).")
    }

    fun updateIdentity(displayName: String) {
        myDisplayName = displayName.ifBlank { "Phone" }
        if (running) {
            scope.launch { sendBeacon() }
        }
    }

    fun nudgeRefresh() {
        if (!running) return
        scope.launch {
            refreshNetworkInfo()
            if (socket == null || socket?.isClosed == true) {
                openSocket()
                startReceiveLoop()
            }
            sendBeacon()
            if (knownPeers.isEmpty() && myIp.isNotBlank()) {
                probeHotspotSubnetIfNeeded(force = true)
            }
        }
    }

    fun stop() {
        running = false
        receiveJob?.cancel()
        beaconJob?.cancel()
        receiveJob = null
        beaconJob = null
        closeSocket()
        releaseMulticastLock()
        knownPeers.clear()
        reassembler.clear()
        emitSnapshot(LanState.OFF, "Off")
    }

    /**
     * Broadcasts an encrypted RelayEnvelope over LAN to all known peers, gateway, and subnet broadcast.
     * When relaying from a client on a hotspot host, pass [excludeIp] to avoid bouncing back to sender.
     */
    fun broadcast(bytes: ByteArray, excludeIp: String? = null): Int {
        if (!running) return 0
        val sock = socket ?: return 0
        if (sock.isClosed || myIp.isBlank()) return 0

        val frameId = frameCounter.getAndIncrement()
        val fragments = LanPacketFramer.split(frameId, bytes)
        if (fragments.isEmpty()) return 0

        val targets = collectSendTargets(excludeIp)
        if (targets.isEmpty()) return 0

        var unicastSent = 0
        val peerIps = knownPeers.keys.toSet()

        for (target in targets) {
            try {
                for (fragment in fragments) {
                    sock.send(DatagramPacket(fragment, fragment.size, target, PORT))
                }
                if (target.hostAddress in peerIps) {
                    unicastSent++
                }
            } catch (_: Exception) {
                // Ignore unreachable single target while delivering to remaining peers
            }
        }
        return unicastSent
    }

    /**
     * Re-forwards raw frame bytes directly to other LAN clients when this phone acts as a Hotspot Host
     * (handles OEM hotspots that block direct client-to-client broadcasts).
     */
    fun reflectToOtherPeers(rawBytes: ByteArray, senderIp: String) {
        if (!running || knownPeers.size < 2) return
        scope.launch {
            broadcast(rawBytes, excludeIp = senderIp)
        }
    }

    private fun openSocket() {
        closeSocket()
        try {
            val s = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                receiveBufferSize = 256 * 1024
                sendBufferSize = 128 * 1024
                bind(InetSocketAddress(PORT))
            }
            socket = s
        } catch (e: Exception) {
            logger.log(LogCategory.MESH, "LAN socket bind error: ${e.message}")
            socket = null
        }
    }

    private fun closeSocket() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    private fun startReceiveLoop() {
        receiveJob?.cancel()
        receiveJob = scope.launch {
            val buf = ByteArray(2_048)
            while (isActive && running) {
                val sock = socket
                if (sock == null || sock.isClosed) {
                    delay(1_000L)
                    openSocket()
                    continue
                }
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    sock.receive(packet)
                    val senderIp = packet.address?.hostAddress ?: continue
                    if (senderIp == myIp || senderIp == "127.0.0.1") continue

                    val len = packet.length
                    if (LanPacketFramer.isBeaconPacket(buf, len)) {
                        handleBeacon(senderIp, buf, len)
                    } else if (LanPacketFramer.isDataPacket(buf, len)) {
                        val merged = reassembler.offer(senderIp, buf, len)
                        if (merged != null) {
                            touchPeerIp(senderIp)
                            onPacketReceived(senderIp, merged)
                        }
                    }
                } catch (_: Exception) {
                    if (running) delay(200L)
                }
            }
        }
    }

    private fun startBeaconLoop() {
        beaconJob?.cancel()
        beaconJob = scope.launch {
            while (isActive && running) {
                refreshNetworkInfo()
                pruneStalePeers()
                if (myIp.isNotBlank()) {
                    sendBeacon()
                    if (knownPeers.isEmpty()) {
                        probeHotspotSubnetIfNeeded(force = false)
                    }
                }
                delay(BEACON_INTERVAL_MS)
            }
        }
    }

    private fun handleBeacon(senderIp: String, bytes: ByteArray, length: Int) {
        val beacon = LanPacketFramer.decodeBeacon(bytes, length) ?: return
        if (beacon.nodeId == myNodeId) return
        if (beacon.channelHash.isNotBlank() && myChannelHash.isNotBlank() && beacon.channelHash != myChannelHash) {
            return
        }
        val now = System.currentTimeMillis()
        val isNew = !knownPeers.containsKey(senderIp)
        knownPeers[senderIp] = LanPeer(
            ip = senderIp,
            nodeId = beacon.nodeId,
            displayName = beacon.displayName,
            isHost = beacon.isHost,
            lastSeenMs = now
        )
        if (isNew) {
            logger.log(LogCategory.MESH, "LAN Wi-Fi linked ${beacon.displayName} ($senderIp).")
            scope.launch { sendBeacon() }
        }
        emitCurrentSnapshot()
    }

    private fun touchPeerIp(senderIp: String) {
        val existing = knownPeers[senderIp]
        val now = System.currentTimeMillis()
        if (existing != null) {
            knownPeers[senderIp] = existing.copy(lastSeenMs = now)
        }
    }

    private fun pruneStalePeers() {
        val cutoff = System.currentTimeMillis() - PEER_TIMEOUT_MS
        var removed = false
        val iter = knownPeers.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.lastSeenMs < cutoff) {
                iter.remove()
                removed = true
            }
        }
        if (removed) {
            emitCurrentSnapshot()
        }
    }

    private fun sendBeacon() {
        val sock = socket ?: return
        if (sock.isClosed || myIp.isBlank()) return
        val beaconBytes = LanPacketFramer.encodeBeacon(
            nodeId = myNodeId,
            displayName = myDisplayName,
            channelHash = myChannelHash,
            isHost = isHotspotHost
        )
        val targets = collectSendTargets(excludeIp = null)
        for (target in targets) {
            try {
                sock.send(DatagramPacket(beaconBytes, beaconBytes.size, target, PORT))
            } catch (_: Exception) {
            }
        }
    }

    private fun probeHotspotSubnetIfNeeded(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSweepMs < 25_000L) return
        val ip = myIp
        if (!ip.startsWith("192.168.") && !ip.startsWith("10.")) return
        val lastDot = ip.lastIndexOf('.')
        if (lastDot <= 0) return
        val prefix = ip.substring(0, lastDot + 1)
        val sock = socket ?: return
        if (sock.isClosed) return

        lastSweepMs = now
        val beaconBytes = LanPacketFramer.encodeBeacon(
            nodeId = myNodeId,
            displayName = myDisplayName,
            channelHash = myChannelHash,
            isHost = isHotspotHost
        )
        // Always ping common hotspot/router gateway .1 first, then light sweep only if still alone
        val priorityTargets = listOf("${prefix}1", "192.168.43.1", "192.168.49.1").distinct()
        for (addrStr in priorityTargets) {
            if (addrStr == myIp) continue
            try {
                val target = InetAddress.getByName(addrStr)
                sock.send(DatagramPacket(beaconBytes, beaconBytes.size, target, PORT))
            } catch (_: Exception) {
            }
        }
    }

    private fun collectSendTargets(excludeIp: String?): List<InetAddress> {
        val result = LinkedHashSet<InetAddress>()
        // Direct unicast peers (most reliable across all Android OEMs)
        for (ip in knownPeers.keys) {
            if (ip == excludeIp || ip == myIp) continue
            runCatching { result.add(InetAddress.getByName(ip)) }
        }
        // Gateway IP when acting as client
        if (!isHotspotHost && gatewayIp.isNotBlank() && gatewayIp != excludeIp && gatewayIp != myIp) {
            runCatching { result.add(InetAddress.getByName(gatewayIp)) }
        }
        // Subnet + global broadcasts for instant zero-config discovery
        synchronized(broadcastTargets) {
            result.addAll(broadcastTargets)
        }
        runCatching { result.add(InetAddress.getByName("255.255.255.255")) }
        return result.toList()
    }

    @Suppress("DEPRECATION")
    private fun refreshNetworkInfo() {
        var foundIp = ""
        var foundHost = false
        val foundBroadcasts = LinkedHashSet<InetAddress>()

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val looksLikeLocalRadio = name.startsWith("wlan") ||
                    name.startsWith("ap") ||
                    name.startsWith("swlan") ||
                    name.startsWith("softap") ||
                    name.startsWith("p2p") ||
                    name.startsWith("eth") ||
                    name.startsWith("rndis") ||
                    name.startsWith("usb")
                if (!looksLikeLocalRadio) continue

                val isApIface = name.startsWith("ap") ||
                    name.startsWith("swlan") ||
                    name.startsWith("softap") ||
                    name.startsWith("p2p")

                for (addr in iface.interfaceAddresses) {
                    val inet = addr.address
                    if (inet !is Inet4Address || inet.isLoopbackAddress) continue
                    val hostAddr = inet.hostAddress ?: continue
                    val isPrivate = hostAddr.startsWith("192.168.") ||
                        hostAddr.startsWith("10.") ||
                        hostAddr.startsWith("172.")
                    if (!isPrivate) continue

                    // Prefer AP/hotspot interface if both Wi-Fi and hotspot exist
                    if (foundIp.isBlank() || isApIface) {
                        foundIp = hostAddr
                        foundHost = isApIface || hostAddr.endsWith(".1") || hostAddr.startsWith("192.168.43.") && hostAddr.endsWith(".1")
                    }
                    addr.broadcast?.let { foundBroadcasts.add(it) }
                }
            }
        } catch (_: Exception) {
        }

        // Resolve gateway IP from active Wi-Fi LinkProperties (works without internet!)
        var resolvedGateway = ""
        try {
            val network = connectivityManager.activeNetwork
            val props = if (network != null) connectivityManager.getLinkProperties(network) else null
            val routeGw = props?.routes?.firstOrNull {
                it.isDefaultRoute && it.gateway is Inet4Address && it.gateway?.hostAddress != "0.0.0.0"
            }?.gateway?.hostAddress
            if (!routeGw.isNullOrBlank()) {
                resolvedGateway = routeGw
            }
        } catch (_: Exception) {
        }
        if (resolvedGateway.isBlank() && foundIp.isNotBlank() && !foundHost) {
            val lastDot = foundIp.lastIndexOf('.')
            if (lastDot > 0) {
                resolvedGateway = foundIp.substring(0, lastDot + 1) + "1"
            }
        }

        // Measure live Wi-Fi RSSI signal strength (dBm) when connected as a client
        var rssi = 0
        if (!foundHost && foundIp.isNotBlank()) {
            try {
                val info = wifiManager?.connectionInfo
                val raw = info?.rssi ?: -127
                if (raw in -110..-1) {
                    rssi = raw
                }
            } catch (_: Exception) {
            }
        }

        myIp = foundIp
        gatewayIp = if (foundHost) "" else resolvedGateway
        isHotspotHost = foundHost
        lastRssiDbm = rssi
        synchronized(broadcastTargets) {
            broadcastTargets.clear()
            broadcastTargets.addAll(foundBroadcasts)
        }
        emitCurrentSnapshot()
    }

    private fun emitCurrentSnapshot() {
        val state = when {
            !running -> LanState.OFF
            myIp.isBlank() -> LanState.NO_WIFI
            knownPeers.isNotEmpty() -> LanState.CONNECTED
            else -> LanState.LISTENING
        }
        val note = when (state) {
            LanState.OFF -> "Off"
            LanState.NO_WIFI -> "Connect phones to 1 offline Wi-Fi Hotspot for up to 100 m+ range"
            LanState.CONNECTED -> if (isHotspotHost) {
                "Hotspot Host · ${knownPeers.size} phone${if (knownPeers.size == 1) "" else "s"} linked"
            } else {
                val sig = if (lastRssiDbm < 0) " · ${lastRssiDbm} dBm" else ""
                "Wi-Fi LAN · ${knownPeers.size} phone${if (knownPeers.size == 1) "" else "s"}$sig"
            }
            LanState.LISTENING -> if (isHotspotHost) {
                "Hotspot Host ready ($myIp) · Waiting for team phones"
            } else {
                val sig = if (lastRssiDbm < 0) " (${lastRssiDbm} dBm)" else ""
                "LAN ready$sig · Scanning $myIp"
            }
        }
        emitSnapshot(state, note)
    }

    private fun emitSnapshot(state: LanState, note: String) {
        onSnapshotChanged(
            LanTransportSnapshot(
                state = state,
                myIp = myIp,
                gatewayIp = gatewayIp,
                isHotspotHost = isHotspotHost,
                rssiDbm = lastRssiDbm,
                peers = knownPeers.values.toList(),
                statusNote = note
            )
        )
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock?.isHeld != true) {
                multicastLock = wifiManager?.createMulticastLock("RelayTalk::LanMulticastLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
        multicastLock = null
    }

    companion object {
        const val PORT = 45678
        private const val BEACON_INTERVAL_MS = 3_500L
        private const val PEER_TIMEOUT_MS = 35_000L

        fun signalLabel(rssiDbm: Int): String = when {
            rssiDbm >= 0 -> ""
            rssiDbm >= -55 -> "Excellent"
            rssiDbm >= -67 -> "Strong"
            rssiDbm >= -76 -> "Good"
            rssiDbm >= -84 -> "Fair"
            else -> "Weak / Edge"
        }
    }
}
