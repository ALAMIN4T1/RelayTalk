package com.example.network

import android.content.Context
import com.example.core.EventLogger
import com.example.core.LogCategory
import com.example.core.MeshRadioMode
import com.example.core.MeshState
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

data class DirectMeshEndpoint(
    val endpointId: String,
    val nodeId: String,
    val displayName: String,
    val connectedAtMs: Long
)

/**
 * Real offline multi-radio mesh transport built on Google Play Services Nearby Connections
 * using Strategy.P2P_CLUSTER (automatically combines Bluetooth, BLE, Wi-Fi Direct, and LAN).
 * Continuously advertises, discovers, auto-recovers after Wi-Fi router disconnects, and
 * avoids dual-connect collisions so phones seamlessly fall back to Bluetooth & Wi-Fi Direct.
 */
class NearbyMeshTransport(
    private val context: Context,
    private val logger: EventLogger,
    private val onStateChanged: (MeshState, String) -> Unit,
    private val onPeersChanged: (List<DirectMeshEndpoint>) -> Unit,
    private val onPayloadReceived: (fromEndpointId: String, bytes: ByteArray) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var connectionsClient: ConnectionsClient? = null
    private var activeServiceId: String = ""
    private var localNodeId: String = ""
    private var localDisplayName: String = ""
    private var activeRadioMode: MeshRadioMode = MeshRadioMode.CLUSTER
    @Volatile
    private var running = false
    private var retryJob: Job? = null
    private var recoverJob: Job? = null
    private var watchdogJob: Job? = null
    @Volatile
    private var lastRecoverAtMs = 0L

    private val endpoints = ConcurrentHashMap<String, DirectMeshEndpoint>()
    private val pendingNames = ConcurrentHashMap<String, Pair<String, String>>()
    private val connectingSet = ConcurrentHashMap.newKeySet<String>()
    private val incomingStreams = ConcurrentHashMap<Long, Pair<String, Payload.Stream>>()
    private val retryConnectJobs = ConcurrentHashMap<String, Job>()

    fun isPlayServicesAvailable(): Boolean {
        return try {
            val status = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
            status == ConnectionResult.SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    fun start(
        serviceId: String,
        nodeId: String,
        displayName: String,
        radioMode: MeshRadioMode = MeshRadioMode.CLUSTER
    ) {
        val sameConfig = running &&
            activeServiceId == serviceId &&
            localNodeId == nodeId &&
            localDisplayName == displayName &&
            activeRadioMode == radioMode
        if (sameConfig) return

        stopInternal()
        activeServiceId = serviceId
        localNodeId = nodeId
        localDisplayName = displayName
        activeRadioMode = radioMode
        running = true

        if (!isPlayServicesAvailable()) {
            onStateChanged(MeshState.UNAVAILABLE, "Google Play Services unavailable on this device.")
            logger.log(LogCategory.MESH, "Nearby Mesh unavailable (no Google Play Services). Internet bridge still works.")
            return
        }

        val client = try {
            connectionsClient ?: Nearby.getConnectionsClient(context).also { connectionsClient = it }
        } catch (e: Exception) {
            onStateChanged(MeshState.UNAVAILABLE, "Nearby radar failed: ${e.message}")
            logger.log(LogCategory.ERROR, "Nearby init failed: ${e.message}")
            return
        }

        startAdvertisingAndDiscovery(client)
        startWatchdog()
    }

    /**
     * Cycles Nearby advertising & discovery cleanly after a Wi-Fi router disconnect
     * so stuck Wi-Fi LAN sockets switch automatically to Bluetooth & Wi-Fi Direct.
     */
    fun recoverAfterNetworkChange(reason: String, dropStaleEndpoints: Boolean = false) {
        if (!running || activeServiceId.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - lastRecoverAtMs < 2_500L) return
        lastRecoverAtMs = now

        recoverJob?.cancel()
        recoverJob = scope.launch {
            delay(900L)
            if (!running) return@launch
            val client = connectionsClient ?: return@launch

            logger.log(LogCategory.MESH, reason)
            try {
                client.stopAdvertising()
                client.stopDiscovery()
                if (dropStaleEndpoints) {
                    client.stopAllEndpoints()
                    endpoints.clear()
                    notifyPeers()
                }
            } catch (_: Exception) {
            }

            connectingSet.clear()
            pendingNames.clear()
            retryConnectJobs.values.forEach { it.cancel() }
            retryConnectJobs.clear()

            delay(500L)
            if (!running) return@launch
            startAdvertisingAndDiscovery(client)
        }
    }

    private fun startAdvertisingAndDiscovery(client: ConnectionsClient) {
        val serviceId = activeServiceId
        val advertisedName = encodeEndpointName(localNodeId, localDisplayName)
        if (endpoints.isEmpty()) {
            onStateChanged(MeshState.SCANNING, "Scanning Bluetooth & Wi-Fi Direct...")
        }

        val strategy = when (activeRadioMode) {
            MeshRadioMode.CLUSTER -> Strategy.P2P_CLUSTER
            MeshRadioMode.STAR -> Strategy.P2P_STAR
        }

        try {
            val advOptions = AdvertisingOptions.Builder()
                .setStrategy(strategy)
                .build()
            client.startAdvertising(advertisedName, serviceId, lifecycleCallback, advOptions)
                .addOnSuccessListener {
                    logger.log(LogCategory.MESH, "Nearby advertising active (${activeRadioMode.label}).")
                    updateMeshState()
                }
                .addOnFailureListener { e ->
                    // STATUS_ALREADY_ADVERTISING (8001) is harmless — avoid tight restart loops
                    if (e.message?.contains("8001") != true) {
                        logger.log(LogCategory.MESH, "Advertising paused: ${e.message}")
                        scheduleRestart()
                    }
                }

            val discOptions = DiscoveryOptions.Builder()
                .setStrategy(strategy)
                .build()
            client.startDiscovery(serviceId, discoveryCallback, discOptions)
                .addOnSuccessListener {
                    logger.log(LogCategory.MESH, "Nearby discovery active (${activeRadioMode.label}).")
                    updateMeshState()
                }
                .addOnFailureListener { e ->
                    // STATUS_ALREADY_DISCOVERING (8002) is harmless
                    if (e.message?.contains("8002") != true) {
                        logger.log(LogCategory.MESH, "Discovery paused: ${e.message}")
                        scheduleRestart()
                    }
                }
        } catch (e: SecurityException) {
            onStateChanged(MeshState.NEEDS_PERMISSION, "Grant nearby Bluetooth & Wi-Fi permissions.")
            logger.log(LogCategory.ERROR, "Missing nearby permission: ${e.message}")
        } catch (e: Exception) {
            onStateChanged(MeshState.NEEDS_RADIOS, "Turn on Bluetooth & Wi-Fi to link nearby.")
            logger.log(LogCategory.ERROR, "Nearby start error: ${e.message}")
            scheduleRestart()
        }
    }

    private fun startWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            while (isActive && running) {
                delay(18_000L)
                if (running && endpoints.isEmpty() && connectingSet.isEmpty()) {
                    val client = connectionsClient ?: continue
                    try {
                        client.stopAdvertising()
                        client.stopDiscovery()
                    } catch (_: Exception) {
                    }
                    delay(400L)
                    if (running && endpoints.isEmpty()) {
                        startAdvertisingAndDiscovery(client)
                    }
                }
            }
        }
    }

    fun stop() {
        running = false
        retryJob?.cancel()
        recoverJob?.cancel()
        watchdogJob?.cancel()
        stopInternal()
        onStateChanged(MeshState.OFF, "Nearby mesh paused.")
    }

    fun broadcast(bytes: ByteArray, excludeEndpointId: String? = null): Int {
        val client = connectionsClient ?: return 0
        val targets = endpoints.keys.filter { it != excludeEndpointId }
        if (targets.isEmpty()) return 0

        var sent = 0
        var failedAny = false
        for (targetId in targets) {
            try {
                // Stream payload for clips/photos over 28KB; fast bytes payload for live voice chunks!
                val payload = if (bytes.size <= 28_000) {
                    Payload.fromBytes(bytes)
                } else {
                    Payload.fromStream(ByteArrayInputStream(bytes))
                }
                client.sendPayload(targetId, payload)
                sent++
            } catch (e: Exception) {
                failedAny = true
                logger.log(LogCategory.ERROR, "Mesh send failed to $targetId: ${e.message}")
                endpoints.remove(targetId)
            }
        }
        if (failedAny) {
            notifyPeers()
            if (endpoints.isEmpty()) {
                recoverAfterNetworkChange("Stale mesh link cleared — reconnecting...")
            }
        }
        return sent
    }

    private fun stopInternal() {
        try {
            connectionsClient?.stopAdvertising()
            connectionsClient?.stopDiscovery()
            connectionsClient?.stopAllEndpoints()
        } catch (_: Exception) {
        }
        endpoints.clear()
        pendingNames.clear()
        connectingSet.clear()
        incomingStreams.clear()
        retryConnectJobs.values.forEach { it.cancel() }
        retryConnectJobs.clear()
        onPeersChanged(emptyList())
    }

    private fun scheduleRestart() {
        if (!running) return
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(5_000L)
            if (running && endpoints.isEmpty()) {
                val client = connectionsClient ?: return@launch
                try {
                    client.stopAdvertising()
                    client.stopDiscovery()
                } catch (_: Exception) {
                }
                delay(350L)
                if (running) startAdvertisingAndDiscovery(client)
            }
        }
    }

    private fun attemptConnect(endpointId: String, peerNodeId: String, peerName: String) {
        if (!running) return
        if (endpoints.containsKey(endpointId) || connectingSet.contains(endpointId)) return
        // Avoid duplicate link to same node ID
        if (endpoints.values.any { it.nodeId == peerNodeId }) return

        connectingSet.add(endpointId)
        try {
            connectionsClient?.requestConnection(
                encodeEndpointName(localNodeId, localDisplayName),
                endpointId,
                lifecycleCallback
            )?.addOnFailureListener {
                connectingSet.remove(endpointId)
                scheduleEndpointRetry(endpointId, peerNodeId, peerName)
            }
            logger.log(LogCategory.MESH, "Found nearby phone: $peerName. Linking...")
        } catch (e: Exception) {
            connectingSet.remove(endpointId)
            logger.log(LogCategory.ERROR, "Link request failed: ${e.message}")
            scheduleEndpointRetry(endpointId, peerNodeId, peerName)
        }
    }

    private fun scheduleEndpointRetry(endpointId: String, peerNodeId: String, peerName: String) {
        if (!running) return
        retryConnectJobs.remove(endpointId)?.cancel()
        retryConnectJobs[endpointId] = scope.launch {
            delay(3_800L)
            retryConnectJobs.remove(endpointId)
            if (running && !endpoints.containsKey(endpointId) && pendingNames.containsKey(endpointId)) {
                attemptConnect(endpointId, peerNodeId, peerName)
            }
        }
    }

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (!running) return
            val (peerNodeId, peerName) = decodeEndpointName(info.endpointName)
            if (peerNodeId == localNodeId) return
            if (endpoints.containsKey(endpointId) || connectingSet.contains(endpointId)) return

            pendingNames[endpointId] = peerNodeId to peerName
            // Clean tie-breaker prevents simultaneous dual-connect collisions after Wi-Fi drops
            if (localNodeId > peerNodeId) {
                attemptConnect(endpointId, peerNodeId, peerName)
            } else {
                // Delayed fallback in case the peer didn't initiate (e.g., mid-switch)
                retryConnectJobs.remove(endpointId)?.cancel()
                retryConnectJobs[endpointId] = scope.launch {
                    delay(3_200L)
                    retryConnectJobs.remove(endpointId)
                    if (running && !endpoints.containsKey(endpointId) && !connectingSet.contains(endpointId)) {
                        attemptConnect(endpointId, peerNodeId, peerName)
                    }
                }
            }
        }

        override fun onEndpointLost(endpointId: String) {
            connectingSet.remove(endpointId)
            pendingNames.remove(endpointId)
            retryConnectJobs.remove(endpointId)?.cancel()
        }
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val (peerNodeId, peerName) = decodeEndpointName(info.endpointName)
            pendingNames[endpointId] = peerNodeId to peerName
            retryConnectJobs.remove(endpointId)?.cancel()
            connectingSet.add(endpointId)
            try {
                connectionsClient?.acceptConnection(endpointId, payloadCallback)
            } catch (e: Exception) {
                connectingSet.remove(endpointId)
                logger.log(LogCategory.ERROR, "Accept failed for $peerName: ${e.message}")
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            connectingSet.remove(endpointId)
            val savedPair = pendingNames[endpointId]
            val (peerNodeId, peerName) = savedPair ?: (endpointId.take(8) to "Nearby Phone")

            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    pendingNames.remove(endpointId)
                    retryConnectJobs.remove(endpointId)?.cancel()
                    endpoints[endpointId] = DirectMeshEndpoint(
                        endpointId = endpointId,
                        nodeId = peerNodeId,
                        displayName = peerName,
                        connectedAtMs = System.currentTimeMillis()
                    )
                    logger.log(LogCategory.MESH, "Connected directly to $peerName!")
                    notifyPeers()
                }
                else -> {
                    logger.log(LogCategory.MESH, "Link retry queued for $peerName (code ${result.status.statusCode}).")
                    if (savedPair != null) {
                        scheduleEndpointRetry(endpointId, peerNodeId, peerName)
                    } else {
                        pendingNames.remove(endpointId)
                    }
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            connectingSet.remove(endpointId)
            retryConnectJobs.remove(endpointId)?.cancel()
            val removed = endpoints.remove(endpointId)
            if (removed != null) {
                logger.log(LogCategory.MESH, "Nearby link lost: ${removed.displayName}. Reconnecting...")
            }
            notifyPeers()
            if (running && endpoints.isEmpty()) {
                recoverAfterNetworkChange("Switching to Bluetooth / Wi-Fi Direct...")
            }
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            when (payload.type) {
                Payload.Type.BYTES -> {
                    val bytes = payload.asBytes() ?: return
                    onPayloadReceived(endpointId, bytes)
                }
                Payload.Type.STREAM -> {
                    val stream = payload.asStream() ?: return
                    incomingStreams[payload.id] = endpointId to stream
                    scope.launch {
                        try {
                            val bytes = stream.asInputStream().readBytes()
                            if (bytes.isNotEmpty()) {
                                onPayloadReceived(endpointId, bytes)
                            }
                        } catch (e: Exception) {
                            logger.log(LogCategory.ERROR, "Stream read error: ${e.message}")
                        } finally {
                            incomingStreams.remove(payload.id)
                        }
                    }
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Stream reads complete on their own IO coroutine
        }
    }

    private fun notifyPeers() {
        onPeersChanged(endpoints.values.toList())
        updateMeshState()
    }

    private fun updateMeshState() {
        if (!running) return
        if (endpoints.isNotEmpty()) {
            onStateChanged(
                MeshState.CONNECTED,
                "${endpoints.size} direct link${if (endpoints.size == 1) "" else "s"} ready"
            )
        } else {
            onStateChanged(MeshState.SCANNING, "Scanning Bluetooth & Wi-Fi Direct...")
        }
    }

    private fun encodeEndpointName(nodeId: String, displayName: String): String {
        val safeId = nodeId.replace("|", "").trim().take(28)
        val safeName = displayName.replace("|", " ").trim().take(24).ifBlank { "Phone" }
        return "$safeId|$safeName"
    }

    private fun decodeEndpointName(raw: String): Pair<String, String> {
        val parts = raw.split("|", limit = 2)
        return if (parts.size == 2) {
            parts[0].trim() to parts[1].trim().ifBlank { "Nearby Phone" }
        } else {
            raw.take(28) to raw.ifBlank { "Nearby Phone" }
        }
    }
}
