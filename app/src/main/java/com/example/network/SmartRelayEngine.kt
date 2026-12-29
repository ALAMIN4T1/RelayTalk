package com.example.network

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Base64
import androidx.core.content.ContextCompat
import com.example.audio.LiveChunkPlaybackRequest
import com.example.audio.LiveVoiceChunk
import com.example.audio.PlaybackRequest
import com.example.audio.RecordedVoiceClip
import com.example.audio.VoiceAudioManager
import com.example.core.AccountRole
import com.example.core.AdminAction
import com.example.core.AlarmAlert
import com.example.core.DerivedTeamKeys
import com.example.core.EventLogger
import com.example.core.ImaAdpcmCodec
import com.example.core.IncomingCallAlert
import com.example.core.InternetState
import com.example.core.LanState
import com.example.core.LiveRoutePulse
import com.example.core.LogCategory
import com.example.core.MeshState
import com.example.core.OperatingSchedule
import com.example.core.PacketType
import com.example.core.PeerInfo
import com.example.core.PeerPresenceRegistry
import com.example.core.PinnedLink
import com.example.core.PowerMode
import com.example.core.RadioSnapshot
import com.example.core.ReadinessAction
import com.example.core.ReadinessIssue
import com.example.core.RelayEnvelope
import com.example.core.SafeUrlValidator
import com.example.core.ScheduleOverride
import com.example.core.TransportKind
import com.example.core.VoiceCrypto
import com.example.data.AppSettings
import com.example.data.ChatMessageDao
import com.example.data.ChatMessageEntity
import com.example.data.TeamMemberDao
import com.example.data.TeamMemberEntity
import com.example.data.VoiceClipDao
import com.example.data.VoiceClipEntity
import com.example.location.TeamLocationTracker
import com.example.service.WalkieForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 20-Person Automatic Smart Router + Multi-Hop Mesh Relay + Bidirectional Internet Bridge.
 * Supports:
 * - Team broadcast & private 1-to-1 Voice Talk (with silent intermediate relay)
 * - Private Call Ping (ring/buzz alert on target device)
 * - Team & private 1-to-1 encrypted Text Chat and Photo sharing (works offline & online!)
 * - Presence, GPS Location, and Profile sync across all transports.
 */
class SmartRelayEngine(
    private val context: Context,
    private val audioManager: VoiceAudioManager,
    private val locationTracker: TeamLocationTracker,
    private val clipDao: VoiceClipDao,
    private val teamDao: TeamMemberDao,
    private val chatDao: ChatMessageDao,
    private val logger: EventLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clipsDir = File(context.filesDir, "clips").apply { mkdirs() }
    private val photosDir = File(context.filesDir, "chat_photos").apply { mkdirs() }

    private val _snapshot = MutableStateFlow(RadioSnapshot())
    val snapshot: StateFlow<RadioSnapshot> = _snapshot.asStateFlow()

    private val _incomingCallAlert = MutableStateFlow<IncomingCallAlert?>(null)
    val incomingCallAlert: StateFlow<IncomingCallAlert?> = _incomingCallAlert.asStateFlow()

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val seenMessageIds: MutableSet<String> = Collections.synchronizedSet(
        Collections.newSetFromMap(object : LinkedHashMap<String, Boolean>(1024, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
                return size > 1024
            }
        })
    )

    private val peerRegistry = PeerPresenceRegistry()
    private val liveReceiveBuffers = ConcurrentHashMap<String, LiveReceiveBuffer>()
    private val packetOriginLanIp = ConcurrentHashMap<String, String>()
    private var directEndpoints: List<DirectMeshEndpoint> = emptyList()
    private var lanPeers: List<LanPeer> = emptyList()
    private val pulseCounter = AtomicLong(1L)
    @Volatile private var scheduleActive: Boolean = true
    @Volatile private var scheduleReasonLabel: String = "Always Active (24/7)"
    var onRemoteChannelConfig: ((PinnedLink, OperatingSchedule) -> Unit)? = null

    private class LiveReceiveBuffer(
        val streamId: String,
        val senderId: String,
        val senderName: String,
        val isPrivate: Boolean,
        val sampleRate: Int,
        val routeText: String,
        val hops: Int,
        val transportKind: String,
        val timestampMs: Long
    ) {
        val chunks: MutableMap<Int, ShortArray> = Collections.synchronizedSortedMap(java.util.TreeMap())
        @Volatile var finalized: Boolean = false
        var idleJob: Job? = null
    }

    private var currentSettings: AppSettings = AppSettings()
    private var currentKeys: DerivedTeamKeys = VoiceCrypto.deriveKeys("TEAM-1", "relay2026")
    private var started = false
    private var heartbeatJob: Job? = null
    private var profileJob: Job? = null
    private var locationObserveJob: Job? = null
    private var callObserveJob: Job? = null
    private var floorLeaseJob: Job? = null
    private var receiversRegistered = false

    private val internetTransport = MqttInternetTransport(
        logger = logger,
        onStateChanged = { state, brokerLabel, error ->
            _snapshot.update { s ->
                s.copy(
                    internetState = state,
                    internetBrokerLabel = brokerLabel,
                    internetError = error
                )
            }
            recomputeDerivedState()
            if (state == InternetState.ONLINE) {
                scope.launch {
                    sendPresenceBeat()
                    delay(400)
                    sendProfileBroadcast()
                }
            }
        },
        onMessageReceived = { bytes ->
            handleIncomingRaw(bytes, fromInternet = true, fromEndpointId = null)
        }
    )

    private val meshTransport = NearbyMeshTransport(
        context = context,
        logger = logger,
        onStateChanged = { state, note ->
            _snapshot.update { s -> s.copy(meshState = state, meshStatusNote = note) }
            recomputeDerivedState()
        },
        onPeersChanged = { endpoints ->
            directEndpoints = endpoints
            val now = System.currentTimeMillis()
            peerRegistry.replaceDirectEndpoints(
                endpoints = endpoints.map { it.nodeId to it.displayName },
                transport = TransportKind.MESH,
                nowMs = now,
                myCanonicalId = currentSettings.nodeId
            )
            recomputeDerivedState()
            scope.launch {
                sendPresenceBeat()
                delay(350)
                sendProfileBroadcast()
            }
        },
        onPayloadReceived = { endpointId, bytes ->
            handleIncomingRaw(bytes, fromInternet = false, fromEndpointId = endpointId)
        }
    )

    private val lanTransport = LocalLanMeshTransport(
        context = context,
        logger = logger,
        onSnapshotChanged = { lanSnap ->
            lanPeers = lanSnap.peers
            val now = System.currentTimeMillis()
            peerRegistry.replaceDirectEndpoints(
                endpoints = lanSnap.peers.map { it.nodeId to it.displayName },
                transport = TransportKind.LAN,
                nowMs = now,
                myCanonicalId = currentSettings.nodeId
            )
            _snapshot.update { s ->
                s.copy(
                    lanState = lanSnap.state,
                    lanPeerCount = lanSnap.peers.size,
                    lanMyIp = lanSnap.myIp,
                    lanGatewayIp = lanSnap.gatewayIp,
                    lanIsHotspotHost = lanSnap.isHotspotHost,
                    lanRssiDbm = lanSnap.rssiDbm,
                    lanStatusNote = lanSnap.statusNote
                )
            }
            recomputeDerivedState()
        },
        onPacketReceived = { senderIp, bytes ->
            handleIncomingRaw(bytes, fromInternet = false, fromEndpointId = null, fromLanIp = senderIp)
        }
    )

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch {
                delay(300)
                refreshHardwareStatus()
                if (started && currentSettings.lanEnabled) {
                    lanTransport.nudgeRefresh()
                }
                if (started && currentSettings.internetEnabled) {
                    internetTransport.onNetworkChanged()
                }
                if (started && currentSettings.meshEnabled && directEndpoints.isEmpty()) {
                    meshTransport.recoverAfterNetworkChange("Network changed — refreshing nearby links...")
                }
            }
        }

        override fun onLost(network: Network) {
            scope.launch {
                delay(300)
                refreshHardwareStatus()
                if (started && currentSettings.lanEnabled) {
                    lanTransport.nudgeRefresh()
                }
                if (started && currentSettings.internetEnabled) {
                    internetTransport.onNetworkChanged()
                }
                if (started && currentSettings.meshEnabled) {
                    meshTransport.recoverAfterNetworkChange(
                        reason = "Wi-Fi disconnected — switching to Bluetooth & Wi-Fi Direct..."
                    )
                }
            }
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            refreshHardwareStatus()
        }
    }

    private val radioStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val prevLocOn = _snapshot.value.locationOn
            refreshHardwareStatus()
            if (!started) return
            if (intent?.action == LocationManager.PROVIDERS_CHANGED_ACTION) {
                val nowLocOn = _snapshot.value.locationOn
                if (nowLocOn != prevLocOn) {
                    logger.log(
                        LogCategory.SYSTEM,
                        if (nowLocOn) "GPS turned ON — broadcasting live status." else "GPS turned OFF — alerting team."
                    )
                    applyLocationState()
                    scope.launch { sendPresenceBeat() }
                }
                return
            }
            if (currentSettings.lanEnabled) {
                lanTransport.nudgeRefresh()
            }
            if (intent?.action == WifiManager.NETWORK_STATE_CHANGED_ACTION) {
                if (currentSettings.meshEnabled && directEndpoints.isEmpty()) {
                    meshTransport.recoverAfterNetworkChange(
                        reason = "Wi-Fi state changed — refreshing Bluetooth & Wi-Fi Direct..."
                    )
                }
            } else {
                applyTransports()
            }
        }
    }

    fun start(settings: AppSettings) {
        currentSettings = settings
        currentKeys = VoiceCrypto.deriveKeys(settings.channelCode, settings.passphrase)
        syncAudioAndPower(settings)

        if (!started) {
            started = true
            scope.launch { loadCachedRoster() }
            registerMonitors()
            startLocationObserver()
            startAudioStateObserver()
            startHeartbeat()
            startProfileRefreshLoop()
            logger.log(
                LogCategory.SYSTEM,
                "Smart Radio started on ${VoiceCrypto.normalizeChannel(settings.channelCode)} (v2 dispatch mesh, live floor lock & call mute)."
            )
        }

        refreshHardwareStatus()
        applyLocationState()
        applyTransports()
    }

    private fun syncAudioAndPower(settings: AppSettings) {
        audioManager.setRogerBeepEnabled(settings.rogerBeep)
        audioManager.updateAudioStudioConfig(
            micGain = settings.micGain,
            noiseSuppression = settings.noiseSuppressionEnabled,
            echoCancellation = settings.echoCancellationEnabled,
            speakerphone = settings.speakerphoneMode,
            alarmVolumePercent = settings.alarmVolumePercent,
            voiceVolumePercent = settings.voiceVolumePercent
        )
        locationTracker.setPowerMode(settings.powerMode)
        locationTracker.setMode(settings.gpsMode)
        _snapshot.update { it.copy(powerMode = settings.powerMode, gpsMode = settings.gpsMode) }
    }

    fun applySettings(settings: AppSettings) {
        val channelChanged = settings.channelCode != currentSettings.channelCode ||
            settings.passphrase != currentSettings.passphrase
        val profileChanged = settings.displayName != currentSettings.displayName ||
            settings.role != currentSettings.role ||
            settings.statusNote != currentSettings.statusNote ||
            settings.phoneNumber != currentSettings.phoneNumber ||
            settings.avatarBase64 != currentSettings.avatarBase64
        val locationPrefChanged = settings.shareLocation != currentSettings.shareLocation
        val powerModeChanged = settings.powerMode != currentSettings.powerMode
        val radioModeChanged = settings.meshRadioMode != currentSettings.meshRadioMode

        currentSettings = settings
        syncAudioAndPower(settings)
        if (powerModeChanged && started) {
            startHeartbeat()
            startProfileRefreshLoop()
            logger.log(LogCategory.SYSTEM, "Power mode switched to ${settings.powerMode.label}.")
        }

        if (channelChanged) {
            currentKeys = VoiceCrypto.deriveKeys(settings.channelCode, settings.passphrase)
            peerRegistry.clear()
            _snapshot.update {
                it.copy(
                    isMutedByAdmin = false,
                    isChannelMutedByAdmin = false,
                    mutedNodeIds = emptySet(),
                    adminNotice = ""
                )
            }
            logger.log(
                LogCategory.SYSTEM,
                "Switched to channel ${VoiceCrypto.normalizeChannel(settings.channelCode)}."
            )
            internetTransport.stop()
            meshTransport.stop()
            lanTransport.stop()
        } else if (radioModeChanged) {
            logger.log(LogCategory.MESH, "Switching radio mode to ${settings.meshRadioMode.label}...")
            meshTransport.stop()
        }
        val effectiveAdmin = settings.accountRole.isAdmin || settings.isGroupAdmin
        val adminChanged = effectiveAdmin != _snapshot.value.isGroupAdmin ||
            settings.accountRole != _snapshot.value.accountRole
        if (adminChanged) {
            _snapshot.update {
                it.copy(
                    isGroupAdmin = effectiveAdmin,
                    accountRole = settings.accountRole,
                    pinnedLink = settings.pinnedLink,
                    schedule = settings.operatingSchedule
                )
            }
        } else {
            _snapshot.update {
                it.copy(
                    pinnedLink = settings.pinnedLink,
                    schedule = settings.operatingSchedule
                )
            }
        }
        if (profileChanged && started && currentSettings.lanEnabled) {
            lanTransport.updateIdentity(settings.displayName)
        }

        if (started) {
            refreshHardwareStatus()
            if (locationPrefChanged) applyLocationState()
            applyTransports()
            if (profileChanged || channelChanged) {
                scope.launch {
                    sendPresenceBeat()
                    delay(200)
                    sendProfileBroadcast()
                }
            }
        }
    }

    fun stop() {
        started = false
        heartbeatJob?.cancel()
        profileJob?.cancel()
        locationObserveJob?.cancel()
        callObserveJob?.cancel()
        floorLeaseJob?.cancel()
        locationTracker.stop()
        internetTransport.stop()
        meshTransport.stop()
        lanTransport.stop()
        unregisterMonitors()
        logger.log(LogCategory.SYSTEM, "Radio stopped.")
    }

    fun dismissIncomingCallAlert() {
        _incomingCallAlert.value = null
    }

    fun refreshReadinessAndRestart() {
        refreshHardwareStatus()
        if (started) {
            applyLocationState()
            applyTransports()
            if (currentSettings.lanEnabled) {
                lanTransport.nudgeRefresh()
            }
            if (currentSettings.internetEnabled) {
                internetTransport.nudgeReconnect()
            }
            if (currentSettings.meshEnabled && directEndpoints.isEmpty()) {
                meshTransport.recoverAfterNetworkChange("Refreshing Bluetooth & Wi-Fi Direct links...")
            }
            scope.launch {
                sendPresenceBeat()
                sendProfileBroadcast()
            }
        }
    }

    fun requiredRuntimePermissions(): Array<String> {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        return perms.distinct().toTypedArray()
    }

    fun hasNearbyPermissions(): Boolean {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        }
        return needed.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun sendLiveVoiceChunk(
        chunk: LiveVoiceChunk,
        recipientId: String = "",
        recipientName: String = ""
    ) {
        scope.launch {
            val msgId = "${chunk.streamId}_${chunk.seq}"
            seenMessageIds.add(msgId)

            val payloadBytes = chunk.adpcmBytes
            val encrypted = VoiceCrypto.encrypt(payloadBytes, currentKeys.aesKey)
            val b64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)

            val envelope = RelayEnvelope(
                msgId = msgId,
                type = PacketType.VOICE_LIVE,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Me" },
                recipientId = recipientId,
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                sampleRate = chunk.sampleRate,
                durationMs = chunk.totalDurationMs,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Me" }),
                encryptedPayloadB64 = b64,
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size,
                streamId = chunk.streamId,
                seq = chunk.seq,
                isFinal = chunk.isFinal,
                isAdmin = currentSettings.isGroupAdmin
            )
            val bytes = envelope.toJsonBytes()
            val (meshSent, inetSent) = transmitBytes(bytes)

            if (chunk.seq == 0) {
                // Weak-edge pickup boost: duplicate the start packet once after short jitter on offline links
                if (currentSettings.meshEnabled || currentSettings.lanEnabled) {
                    scope.launch {
                        delay(Random.nextLong(115L, 175L))
                        if (currentSettings.meshEnabled) meshTransport.broadcast(bytes)
                        if (currentSettings.lanEnabled) lanTransport.broadcast(bytes)
                    }
                }
                val scopePrefix = if (recipientId.isNotBlank()) "Private live to ${recipientName.ifBlank { "teammate" }} · " else "Live · "
                emitPulse(
                    label = if (meshSent > 0 || inetSent) scopePrefix + formatSendLabel(meshSent, inetSent) else "TX (No link)",
                    fromMesh = false,
                    toMesh = meshSent > 0,
                    fromInternet = false,
                    toInternet = inetSent
                )
            }
        }
    }

    fun saveOutgoingLiveClip(
        clip: RecordedVoiceClip,
        recipientId: String = "",
        recipientName: String = "",
        viaVolumeButton: Boolean = false
    ) {
        scope.launch {
            val meshSent = if (currentSettings.meshEnabled) directEndpoints.size else 0
            val inetSent = currentSettings.internetEnabled && _snapshot.value.internetState == InternetState.ONLINE
            val savedFile = saveClipBytes(clip.streamId, clip.adpcmBytes)
            val scopePrefix = if (recipientId.isNotBlank()) "Private to ${recipientName.ifBlank { "teammate" }} · " else ""
            val keyHint = if (viaVolumeButton) " · Vol PTT" else ""
            val routeLabel = scopePrefix + formatSendLabel(meshSent, inetSent) + " · Live" + keyHint

            clipDao.insert(
                VoiceClipEntity(
                    id = clip.streamId,
                    senderName = currentSettings.displayName.ifBlank { "Me" },
                    isOutgoing = true,
                    timestampMs = System.currentTimeMillis(),
                    durationMs = clip.durationMs,
                    sampleRate = clip.sampleRate,
                    filePath = savedFile.absolutePath,
                    routeSummary = routeLabel,
                    hops = 0,
                    transportKind = transportKindOf(meshSent, inetSent),
                    waveformCsv = clip.waveform.joinToString(",") { "%.2f".format(it) },
                    peerId = recipientId
                )
            )
            pruneOldClips()

            _snapshot.update { it.copy(sentCount = it.sentCount + 1) }
            logger.log(LogCategory.AUDIO, "$routeLabel (${String.format("%.1f", clip.durationMs / 1000.0)}s)")
        }
    }

    fun sendVoiceClip(
        clip: RecordedVoiceClip,
        recipientId: String = "",
        recipientName: String = "",
        viaVolumeButton: Boolean = false
    ) {
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)

            val encrypted = VoiceCrypto.encrypt(clip.adpcmBytes, currentKeys.aesKey)
            val b64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)

            val envelope = RelayEnvelope(
                msgId = msgId,
                type = PacketType.VOICE,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Me" },
                recipientId = recipientId,
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                sampleRate = clip.sampleRate,
                durationMs = clip.durationMs,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Me" }),
                encryptedPayloadB64 = b64,
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size
            )
            val bytes = envelope.toJsonBytes()
            val (meshSent, inetSent) = transmitBytes(bytes)

            val savedFile = saveClipBytes(msgId, clip.adpcmBytes)
            val scopePrefix = if (recipientId.isNotBlank()) "Private to ${recipientName.ifBlank { "teammate" }} · " else ""
            val keyHint = if (viaVolumeButton) " · Vol PTT" else ""
            val routeLabel = scopePrefix + formatSendLabel(meshSent, inetSent) + keyHint

            clipDao.insert(
                VoiceClipEntity(
                    id = msgId,
                    senderName = currentSettings.displayName.ifBlank { "Me" },
                    isOutgoing = true,
                    timestampMs = envelope.timestampMs,
                    durationMs = clip.durationMs,
                    sampleRate = clip.sampleRate,
                    filePath = savedFile.absolutePath,
                    routeSummary = routeLabel,
                    hops = 0,
                    transportKind = transportKindOf(meshSent, inetSent),
                    waveformCsv = clip.waveform.joinToString(",") { "%.2f".format(it) },
                    peerId = recipientId
                )
            )
            pruneOldClips()

            _snapshot.update { it.copy(sentCount = it.sentCount + 1) }
            emitPulse(
                label = if (meshSent > 0 || inetSent) "TX → $routeLabel" else "TX (No link)",
                fromMesh = false,
                toMesh = meshSent > 0,
                fromInternet = false,
                toInternet = inetSent
            )
            logger.log(LogCategory.AUDIO, "$routeLabel (${String.format("%.1f", clip.durationMs / 1000.0)}s)")
        }
    }

    fun sendCallPing(recipientId: String, recipientName: String) {
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)
            val payload = JSONObject().apply {
                put("kind", "ring")
                put("caller", currentSettings.displayName.ifBlank { "Teammate" })
            }.toString().toByteArray(StandardCharsets.UTF_8)

            val encrypted = VoiceCrypto.encrypt(payload, currentKeys.aesKey)
            val env = RelayEnvelope(
                msgId = msgId,
                type = PacketType.CALL_PING,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Teammate" },
                recipientId = recipientId,
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Teammate" }),
                encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size
            )
            val (meshSent, inetSent) = transmitBytes(env.toJsonBytes())
            logger.log(LogCategory.RELAY, "Rang $recipientName (${formatSendLabel(meshSent, inetSent)})")
        }
    }

    fun sendChatMessage(text: String, recipientId: String = "") {
        val clean = text.trim()
        if (clean.isEmpty()) return
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)
            val payload = JSONObject().apply {
                put("txt", clean)
            }.toString().toByteArray(StandardCharsets.UTF_8)

            val encrypted = VoiceCrypto.encrypt(payload, currentKeys.aesKey)
            val env = RelayEnvelope(
                msgId = msgId,
                type = PacketType.CHAT,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Me" },
                recipientId = recipientId,
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Me" }),
                encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size
            )
            val (meshSent, inetSent) = transmitBytes(env.toJsonBytes())
            val threadId = recipientId.ifBlank { TEAM_THREAD_ID }
            val routeLabel = formatSendLabel(meshSent, inetSent)

            chatDao.insert(
                ChatMessageEntity(
                    id = msgId,
                    threadId = threadId,
                    senderId = currentSettings.nodeId,
                    senderName = currentSettings.displayName.ifBlank { "Me" },
                    isOutgoing = true,
                    timestampMs = env.timestampMs,
                    text = clean,
                    photoPath = "",
                    routeSummary = routeLabel,
                    transportKind = transportKindOf(meshSent, inetSent)
                )
            )
            chatDao.pruneToLatest(250)
            logger.log(LogCategory.RELAY, "Chat sent ($routeLabel)")
        }
    }

    fun sendPhotoMessage(photoBytes: ByteArray, caption: String = "", recipientId: String = "") {
        if (photoBytes.isEmpty()) return
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)
            val payload = JSONObject().apply {
                put("cap", caption.trim())
                put("img", Base64.encodeToString(photoBytes, Base64.NO_WRAP))
            }.toString().toByteArray(StandardCharsets.UTF_8)

            val encrypted = VoiceCrypto.encrypt(payload, currentKeys.aesKey)
            val env = RelayEnvelope(
                msgId = msgId,
                type = PacketType.PHOTO,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Me" },
                recipientId = recipientId,
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Me" }),
                encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size
            )
            val (meshSent, inetSent) = transmitBytes(env.toJsonBytes())
            val savedFile = savePhotoBytes(msgId, photoBytes)
            val threadId = recipientId.ifBlank { TEAM_THREAD_ID }
            val routeLabel = formatSendLabel(meshSent, inetSent)

            chatDao.insert(
                ChatMessageEntity(
                    id = msgId,
                    threadId = threadId,
                    senderId = currentSettings.nodeId,
                    senderName = currentSettings.displayName.ifBlank { "Me" },
                    isOutgoing = true,
                    timestampMs = env.timestampMs,
                    text = caption.trim(),
                    photoPath = savedFile.absolutePath,
                    routeSummary = routeLabel,
                    transportKind = transportKindOf(meshSent, inetSent)
                )
            )
            pruneOldPhotos()
            logger.log(LogCategory.RELAY, "Photo sent (${photoBytes.size / 1024} KB · $routeLabel)")
        }
    }

    private fun transmitBytes(bytes: ByteArray): Pair<Int, Boolean> {
        val meshSent = if (currentSettings.meshEnabled) meshTransport.broadcast(bytes) else 0
        val lanSent = if (currentSettings.lanEnabled) lanTransport.broadcast(bytes) else 0
        val inetSent = if (currentSettings.internetEnabled) internetTransport.publish(bytes) else false
        return (meshSent + lanSent) to inetSent
    }

    private fun formatSendLabel(meshSent: Int, inetSent: Boolean): String = when {
        meshSent > 0 && inetSent -> "Offline ($meshSent) + Net"
        meshSent > 0 && lanPeers.isNotEmpty() -> "Hotspot LAN ($meshSent)"
        meshSent > 0 -> "Nearby Mesh ($meshSent)"
        inetSent -> "Internet Bridge"
        else -> "Saved offline"
    }

    private fun transportKindOf(meshSent: Int, inetSent: Boolean): String = when {
        meshSent > 0 && inetSent -> "BOTH"
        meshSent > 0 -> "MESH"
        inetSent -> "INTERNET"
        else -> "LOCAL"
    }

    private fun handleIncomingRaw(
        rawBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?,
        fromLanIp: String? = null
    ) {
        scope.launch {
            val env = RelayEnvelope.fromJsonBytes(rawBytes) ?: return@launch
            if (env.senderId == currentSettings.nodeId) return@launch
            if (!seenMessageIds.add(env.msgId)) return@launch

            val decrypted = VoiceCrypto.decrypt(env.encryptedBytes(), currentKeys.aesKey)
            if (decrypted == null) {
                if (env.type == PacketType.VOICE || env.type == PacketType.CHAT || env.type == PacketType.PHOTO) {
                    logger.log(LogCategory.SYSTEM, "Ignored locked packet (different team passphrase).")
                }
                return@launch
            }

            if (fromLanIp != null && currentSettings.lanEnabled) {
                if (packetOriginLanIp.size > 512) packetOriginLanIp.clear()
                packetOriginLanIp[env.msgId] = fromLanIp
                // Reflect directly to other LAN peers so isolated OEM hotspots stay 100% connected
                if (lanPeers.size >= 2) {
                    lanTransport.reflectToOtherPeers(rawBytes, fromLanIp)
                }
            }

            when (env.type) {
                PacketType.PRESENCE -> handlePresence(env, decrypted, fromInternet, fromEndpointId)
                PacketType.PROFILE -> handleProfile(env, decrypted, fromInternet, fromEndpointId)
                PacketType.VOICE -> handleVoice(env, decrypted, fromInternet, fromEndpointId)
                PacketType.VOICE_LIVE -> handleVoiceLive(env, decrypted, fromInternet, fromEndpointId)
                PacketType.CALL_PING -> handleCallPing(env, fromInternet, fromEndpointId)
                PacketType.CHAT -> handleChat(env, decrypted, fromInternet, fromEndpointId)
                PacketType.PHOTO -> handlePhoto(env, decrypted, fromInternet, fromEndpointId)
                PacketType.ADMIN_CMD -> handleAdminCmd(env, decrypted, fromInternet, fromEndpointId)
                PacketType.ALARM -> handleAlarm(env, decrypted, fromInternet, fromEndpointId)
                PacketType.ALARM_ACK -> handleAlarmAck(env, decrypted, fromInternet, fromEndpointId)
                PacketType.CHANNEL_CONFIG -> handleChannelConfig(env, decrypted, fromInternet, fromEndpointId)
            }
            packetOriginLanIp.remove(env.msgId)
        }
    }

    private suspend fun handleVoiceLive(
        env: RelayEnvelope,
        adpcmChunk: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        // Always relay silently first so middle phones forward even private live calls in real time!
        val (meshRelayed, inetRelayed) = forwardPacketIfAllowed(
            env = env,
            fromInternet = fromInternet,
            fromEndpointId = fromEndpointId,
            isVoice = false
        )
        if (env.seq == 0 && (meshRelayed > 0 || inetRelayed)) {
            _snapshot.update { it.copy(relayedCount = it.relayedCount + 1) }
            val bridgeLabel = when {
                fromInternet && meshRelayed > 0 -> "Live bridge Net → $meshRelayed nearby"
                !fromInternet && inetRelayed -> "Live bridge ${env.senderName} → Net"
                else -> "Live relay hop to $meshRelayed nearby"
            }
            logger.log(LogCategory.RELAY, bridgeLabel)
            emitPulse(bridgeLabel, !fromInternet, meshRelayed > 0, fromInternet, inetRelayed)
        }

        // Private live call intended for another phone: DO NOT play or save locally
        if (env.isPrivate && env.recipientId != currentSettings.nodeId) return

        val streamKey = env.streamId.ifBlank { env.msgId }
        val routeText = buildRouteSummary(env, fromInternet)
        val transportKind = when {
            fromInternet && env.routeTrail.size > 1 -> "BOTH"
            fromInternet -> "INTERNET"
            env.hops > 0 -> "RELAY"
            else -> "MESH"
        }

        val isNewStream = !liveReceiveBuffers.containsKey(streamKey)
        val buffer = liveReceiveBuffers.getOrPut(streamKey) {
            LiveReceiveBuffer(
                streamId = streamKey,
                senderId = env.senderId,
                senderName = env.senderName,
                isPrivate = env.isPrivate,
                sampleRate = env.sampleRate,
                routeText = routeText,
                hops = env.hops,
                transportKind = transportKind,
                timestampMs = env.timestampMs
            )
        }

        val pcm = if (adpcmChunk.isNotEmpty()) ImaAdpcmCodec.decode(adpcmChunk) else ShortArray(0)
        if (pcm.isNotEmpty()) {
            buffer.chunks[env.seq] = pcm
        }

        // Admin Priority Override: if the Group Admin speaks live, preempt any non-admin speaker immediately!
        if (env.isAdmin && !env.isFinal && audioManager.isRecording.value && !currentSettings.isGroupAdmin) {
            audioManager.cancelRecording()
            _snapshot.update { it.copy(adminNotice = "Admin ${env.senderName} took priority") }
            logger.log(LogCategory.SYSTEM, "Admin ${env.senderName} took priority — local mic paused.")
        }

        // Strict half-duplex floor lock: while this speaker is live, others cannot talk (unless Admin overrides)
        if (env.isFinal) {
            releaseSpeakerFloor(env.senderId)
        } else {
            lockSpeakerFloor(env.senderId, env.senderName, isAdmin = env.isAdmin)
        }

        if (isNewStream) {
            val labelName = if (env.isAdmin) "ADMIN · ${env.senderName}" else env.senderName
            WalkieForegroundService.showLiveSpeakerAlert(
                context = context,
                speakerName = labelName,
                isPrivate = env.isPrivate,
                routeLabel = routeText
            )
            emitPulse(
                if (env.isAdmin) "ADMIN PRIORITY · ${env.senderName}" else "LIVE RX from ${env.senderName}",
                !fromInternet,
                false,
                fromInternet,
                false
            )
            logger.log(LogCategory.AUDIO, "Live ${if (env.isAdmin) "ADMIN " else ""}${if (env.isPrivate) "private " else ""}voice from ${env.senderName} ($routeText)")
        }

        // Auto-play live audio immediately regardless of whether user is active or screen is off
        // (automatically muted if the user is on a regular phone or WhatsApp call)
        if (currentSettings.autoPlayIncoming) {
            audioManager.enqueueLiveChunk(
                LiveChunkPlaybackRequest(
                    streamId = streamKey,
                    seq = env.seq,
                    senderName = when {
                        env.isAdmin -> "ADMIN · ${env.senderName}"
                        env.isPrivate -> "${env.senderName} (Private)"
                        else -> env.senderName
                    },
                    pcmSamples = pcm,
                    sampleRate = env.sampleRate,
                    isFinal = env.isFinal
                )
            )
        }

        buffer.idleJob?.cancel()
        if (env.isFinal) {
            finalizeLiveReceiveBuffer(buffer)
        } else {
            buffer.idleJob = scope.launch {
                delay(2_600L)
                finalizeLiveReceiveBuffer(buffer)
            }
        }
    }

    fun sendAdminCommand(action: AdminAction, targetNodeId: String = "", targetName: String = "") {
        if (!currentSettings.isGroupAdmin) return
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)
            val pinHash = VoiceCrypto.adminPinHash(currentSettings.channelCode, currentSettings.adminPin)
            val payload = JSONObject().apply {
                put("act", action.wire)
                put("tid", targetNodeId)
                put("tn", targetName)
                put("ph", pinHash)
            }.toString().toByteArray(StandardCharsets.UTF_8)

            val encrypted = VoiceCrypto.encrypt(payload, currentKeys.aesKey)
            val env = RelayEnvelope(
                msgId = msgId,
                type = PacketType.ADMIN_CMD,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Admin" },
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Admin" }),
                encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size + lanPeers.size,
                isAdmin = true
            )
            applyAdminActionLocally(action, targetNodeId, env.senderName, targetName)
            val (meshSent, inetSent) = transmitBytes(env.toJsonBytes())
            logger.log(LogCategory.SYSTEM, "Admin command ${action.wire} sent (${formatSendLabel(meshSent, inetSent)}).")
        }
    }

    private fun handleAdminCmd(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        // Relay silently across every equal peer node so offline phones get Admin updates immediately
        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)

        val obj = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull() ?: return
        val action = AdminAction.fromWire(obj.optString("act", "")) ?: return
        val receivedHash = obj.optString("ph", "")
        val expectedHash = VoiceCrypto.adminPinHash(currentSettings.channelCode, currentSettings.adminPin)
        if (receivedHash != expectedHash) {
            logger.log(LogCategory.SYSTEM, "Ignored unauthorized admin command from ${env.senderName}.")
            return
        }
        val targetNodeId = obj.optString("tid", "")
        val targetName = obj.optString("tn", "")
        applyAdminActionLocally(action, targetNodeId, env.senderName, targetName)
        logger.log(LogCategory.SYSTEM, "Admin ${env.senderName} applied ${action.wire}.")
    }

    private fun applyAdminActionLocally(
        action: AdminAction,
        targetNodeId: String,
        adminName: String,
        targetName: String
    ) {
        when (action) {
            AdminAction.MUTE_USER -> {
                if (targetNodeId.isBlank()) return
                val isMe = targetNodeId == currentSettings.nodeId
                if (isMe && !currentSettings.isGroupAdmin && audioManager.isRecording.value) {
                    audioManager.cancelRecording()
                }
                _snapshot.update { s ->
                    s.copy(
                        mutedNodeIds = s.mutedNodeIds + targetNodeId,
                        isMutedByAdmin = if (isMe) true else s.isMutedByAdmin,
                        adminNotice = if (isMe) "Muted by Admin $adminName" else "Admin muted ${targetName.ifBlank { "member" }}"
                    )
                }
            }
            AdminAction.UNMUTE_USER -> {
                if (targetNodeId.isBlank()) return
                val isMe = targetNodeId == currentSettings.nodeId
                _snapshot.update { s ->
                    s.copy(
                        mutedNodeIds = s.mutedNodeIds - targetNodeId,
                        isMutedByAdmin = if (isMe) false else s.isMutedByAdmin,
                        adminNotice = if (isMe) "Unmuted by Admin $adminName" else ""
                    )
                }
            }
            AdminAction.MUTE_ALL -> {
                if (!currentSettings.isGroupAdmin && audioManager.isRecording.value) {
                    audioManager.cancelRecording()
                }
                _snapshot.update { s ->
                    s.copy(
                        isChannelMutedByAdmin = true,
                        adminNotice = "Channel quieted by Admin $adminName"
                    )
                }
            }
            AdminAction.UNMUTE_ALL -> {
                _snapshot.update { s ->
                    s.copy(
                        isChannelMutedByAdmin = false,
                        isMutedByAdmin = false,
                        mutedNodeIds = emptySet(),
                        adminNotice = "Channel unlocked by Admin $adminName"
                    )
                }
            }
            AdminAction.RELEASE_FLOOR -> {
                if (audioManager.isRecording.value && !currentSettings.isGroupAdmin) {
                    audioManager.cancelRecording()
                }
                floorLeaseJob?.cancel()
                floorLeaseJob = null
                _snapshot.update {
                    it.copy(
                        activeSpeakerId = "",
                        activeSpeakerName = "",
                        activeSpeakerIsAdmin = false,
                        adminNotice = "Floor reset by Admin $adminName"
                    )
                }
            }
        }
        recomputeDerivedState()
    }

    private fun lockSpeakerFloor(speakerId: String, speakerName: String, isAdmin: Boolean = false) {
        val current = _snapshot.value
        if (!isAdmin && current.activeSpeakerIsAdmin && current.activeSpeakerId != speakerId) {
            // Non-admin speaker cannot overwrite an active Admin speaker lock
            return
        }
        floorLeaseJob?.cancel()
        _snapshot.update {
            it.copy(
                activeSpeakerId = speakerId,
                activeSpeakerName = speakerName,
                activeSpeakerIsAdmin = isAdmin
            )
        }
        recomputeDerivedState()
        // Auto-release lease if final packet drops so channel never stays stuck busy
        floorLeaseJob = scope.launch {
            delay(2_300L)
            releaseSpeakerFloor(speakerId)
        }
    }

    private fun releaseSpeakerFloor(speakerId: String) {
        val current = _snapshot.value.activeSpeakerId
        if (current.isNotBlank() && current != speakerId) return
        floorLeaseJob?.cancel()
        floorLeaseJob = null
        _snapshot.update {
            it.copy(
                activeSpeakerId = "",
                activeSpeakerName = "",
                activeSpeakerIsAdmin = false
            )
        }
        recomputeDerivedState()
    }

    fun hasAllMandatoryPermissions(): Boolean {
        val micOk = audioManager.hasMicPermission()
        val locOk = locationTracker.hasLocationPermission()
        val nearbyOk = hasNearbyPermissions()
        return micOk && locOk && nearbyOk
    }

    fun computeAutoStatus(): String {
        val s = _snapshot.value
        return when {
            audioManager.isInExternalCall.value -> "In a Call"
            audioManager.isRecording.value -> "Talking Live"
            audioManager.isPlaying.value -> "Listening"
            s.isBridgeActive -> "Online · Bridge"
            s.lanPeerCount > 0 -> "Online · Hotspot LAN"
            s.directMeshCount > 0 -> "Online · Mesh"
            s.internetState == InternetState.ONLINE -> "Online · Net"
            else -> "Away · Scanning"
        }
    }

    private suspend fun finalizeLiveReceiveBuffer(buffer: LiveReceiveBuffer) {
        if (buffer.finalized) return
        buffer.finalized = true
        buffer.idleJob?.cancel()
        liveReceiveBuffers.remove(buffer.streamId)
        releaseSpeakerFloor(buffer.senderId)
        WalkieForegroundService.clearLiveSpeakerAlert(context)

        val ordered = synchronized(buffer.chunks) { buffer.chunks.values.toList() }
        val totalSamples = ordered.sumOf { it.size }
        if (totalSamples < (buffer.sampleRate * 0.15f).toInt()) return

        val merged = ShortArray(totalSamples)
        var pos = 0
        for (arr in ordered) {
            System.arraycopy(arr, 0, merged, pos, arr.size)
            pos += arr.size
        }
        val durationMs = ((totalSamples * 1000L) / buffer.sampleRate.coerceAtLeast(4000)).coerceAtLeast(300L)
        val encoded = ImaAdpcmCodec.encode(merged)
        val waveform = ImaAdpcmCodec.computeWaveformBars(merged, 28)
        val savedFile = saveClipBytes(buffer.streamId, encoded)

        clipDao.insert(
            VoiceClipEntity(
                id = buffer.streamId,
                senderName = buffer.senderName,
                isOutgoing = false,
                timestampMs = buffer.timestampMs,
                durationMs = durationMs,
                sampleRate = buffer.sampleRate,
                filePath = savedFile.absolutePath,
                routeSummary = if (buffer.isPrivate) "Private · Live · ${buffer.routeText}" else "Live · ${buffer.routeText}",
                hops = buffer.hops,
                transportKind = buffer.transportKind,
                waveformCsv = waveform.joinToString(",") { "%.2f".format(it) },
                peerId = if (buffer.isPrivate) buffer.senderId else ""
            )
        )
        pruneOldClips()
        _snapshot.update { it.copy(receivedCount = it.receivedCount + 1) }
    }

    private suspend fun handleCallPing(
        env: RelayEnvelope,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        // Always relay silently across mesh/internet so target gets the ring even offline
        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)

        if (env.isPrivate && env.recipientId != currentSettings.nodeId) return

        val routeText = buildRouteSummary(env, fromInternet)
        _incomingCallAlert.value = IncomingCallAlert(
            id = env.msgId,
            callerId = env.senderId,
            callerName = env.senderName,
            timestampMs = env.timestampMs,
            routeSummary = routeText
        )
        audioManager.playIncomingRingTone()
        WalkieForegroundService.showIncomingMessageAlert(
            context = context,
            title = "${env.senderName} is ringing you",
            body = "Tap to open Private Direct Talk · $routeText"
        )
        logger.log(LogCategory.AUDIO, "Private call ring from ${env.senderName} ($routeText)")
    }

    fun sendUrgentAlarm(message: String, recipientId: String = "", recipientName: String = "") {
        if (!currentSettings.accountRole.isAdmin && !currentSettings.isGroupAdmin) {
            logger.log(LogCategory.SYSTEM, "Blocked alarm send — only Channel Admins can trigger urgent alarms.")
            return
        }
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)
            val cleanMsg = message.trim().ifBlank { "Urgent team alert — respond now!" }
            val myFix = if (currentSettings.shareLocation) locationTracker.currentFix.value else null
            val payload = JSONObject().apply {
                put("msg", cleanMsg)
                if (myFix != null) {
                    put("lat", myFix.latitude)
                    put("lng", myFix.longitude)
                }
            }.toString().toByteArray(StandardCharsets.UTF_8)

            val encrypted = VoiceCrypto.encrypt(payload, currentKeys.aesKey)
            val env = RelayEnvelope(
                msgId = msgId,
                type = PacketType.ALARM,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Dispatch" },
                recipientId = recipientId,
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Dispatch" }),
                encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size + lanPeers.size,
                isAdmin = currentSettings.isGroupAdmin
            )
            val rawBytes = env.toJsonBytes()
            val (meshSent, inetSent) = transmitBytes(rawBytes)
            _snapshot.update {
                it.copy(
                    lastSentAlarmId = msgId,
                    lastAlarmAckNames = emptyList()
                )
            }
            // Jittered burst re-send so urgent dispatch alarms pierce busy mesh collisions
            delay(Random.nextLong(150L, 230L))
            transmitBytes(rawBytes)

            val target = if (recipientId.isNotBlank()) recipientName.ifBlank { "teammate" } else "TEAM"
            logger.log(LogCategory.SYSTEM, "URGENT ALARM sent to $target (${formatSendLabel(meshSent, inetSent)}): $cleanMsg")
            emitPulse(
                label = "ALARM → $target",
                fromMesh = false,
                toMesh = meshSent > 0,
                fromInternet = false,
                toInternet = inetSent
            )
        }
    }

    fun acknowledgeActiveAlarm() {
        val alarm = _snapshot.value.activeAlarm ?: return
        silenceActiveAlarm()
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)
            val payload = JSONObject().apply {
                put("aid", alarm.id)
                put("ackBy", currentSettings.displayName.ifBlank { "Member" })
            }.toString().toByteArray(StandardCharsets.UTF_8)

            val encrypted = VoiceCrypto.encrypt(payload, currentKeys.aesKey)
            val env = RelayEnvelope(
                msgId = msgId,
                type = PacketType.ALARM_ACK,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Member" },
                recipientId = alarm.senderId,
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Member" }),
                encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size + lanPeers.size
            )
            transmitBytes(env.toJsonBytes())
            logger.log(LogCategory.SYSTEM, "Acknowledged urgent alarm from ${alarm.senderName}.")
        }
    }

    fun silenceActiveAlarm() {
        audioManager.stopUrgentAlarmSiren()
        WalkieForegroundService.clearUrgentAlarmNotification(context)
        _snapshot.update { it.copy(activeAlarm = null) }
    }

    private suspend fun handleAlarm(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        // Relay immediately across mesh/LAN/internet so every teammate hears the urgent alarm
        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)
        if (!env.isAdmin) {
            logger.log(LogCategory.SYSTEM, "Ignored alarm from non-admin ${env.senderName}.")
            return
        }
        if (env.isPrivate && env.recipientId != currentSettings.nodeId) return

        val obj = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull()
        val msg = obj?.optString("msg", "")?.trim().orEmpty().ifBlank { "Urgent team alert — respond now!" }
        val lat = if (obj?.has("lat") == true && !obj.isNull("lat")) obj.optDouble("lat") else null
        val lng = if (obj?.has("lng") == true && !obj.isNull("lng")) obj.optDouble("lng") else null
        val routeText = buildRouteSummary(env, fromInternet)

        _snapshot.update {
            it.copy(
                activeAlarm = AlarmAlert(
                    id = env.msgId,
                    senderId = env.senderId,
                    senderName = env.senderName,
                    message = msg,
                    timestampMs = env.timestampMs,
                    routeSummary = routeText,
                    latitude = lat,
                    longitude = lng
                )
            )
        }
        audioManager.startUrgentAlarmSiren()
        WalkieForegroundService.showUrgentAlarmNotification(context, env.senderName, msg)
        emitPulse("ALARM from ${env.senderName}", !fromInternet, false, fromInternet, false)
        logger.log(LogCategory.AUDIO, "URGENT ALARM from ${env.senderName} ($routeText): $msg")
    }

    private fun handleAlarmAck(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)
        val obj = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull() ?: return
        val alarmId = obj.optString("aid", "")
        val ackName = obj.optString("ackBy", env.senderName).ifBlank { env.senderName }
        _snapshot.update { s ->
            val updateLastSent = alarmId.isNotBlank() && alarmId == s.lastSentAlarmId
            val nextAckList = if (updateLastSent && ackName !in s.lastAlarmAckNames) {
                s.lastAlarmAckNames + ackName
            } else {
                s.lastAlarmAckNames
            }
            val nextActive = s.activeAlarm?.let { active ->
                if (active.id == alarmId && ackName !in active.acknowledgedBy) {
                    active.copy(acknowledgedBy = active.acknowledgedBy + ackName)
                } else active
            }
            s.copy(
                lastAlarmAckNames = nextAckList,
                activeAlarm = nextActive
            )
        }
        logger.log(LogCategory.RELAY, "Alarm ACK from $ackName.")
    }

    fun setMapVisible(visible: Boolean) {
        locationTracker.setMapScreenVisible(visible)
    }

    private suspend fun handleChat(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        // Relay silently for others first
        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)

        if (env.isPrivate && env.recipientId != currentSettings.nodeId) return

        val obj = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull() ?: return
        val text = obj.optString("txt", "").trim()
        if (text.isEmpty()) return

        val threadId = if (env.isPrivate) env.senderId else TEAM_THREAD_ID
        val routeText = buildRouteSummary(env, fromInternet)
        val kind = when {
            fromInternet && env.routeTrail.size > 1 -> "BOTH"
            fromInternet -> "INTERNET"
            env.hops > 0 -> "RELAY"
            else -> "MESH"
        }

        chatDao.insert(
            ChatMessageEntity(
                id = env.msgId,
                threadId = threadId,
                senderId = env.senderId,
                senderName = env.senderName,
                isOutgoing = false,
                timestampMs = env.timestampMs,
                text = text,
                photoPath = "",
                routeSummary = routeText,
                transportKind = kind
            )
        )
        chatDao.pruneToLatest(250)
        if (currentSettings.autoPlayIncoming) {
            audioManager.playMessageAlertChime()
        }
        WalkieForegroundService.showIncomingMessageAlert(
            context = context,
            title = if (env.isPrivate) "${env.senderName} (Private)" else env.senderName,
            body = text
        )
        logger.log(LogCategory.RELAY, "Message from ${env.senderName} ($routeText)")
    }

    private suspend fun handlePhoto(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        // Relay silently for others first
        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)

        if (env.isPrivate && env.recipientId != currentSettings.nodeId) return

        val obj = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull() ?: return
        val caption = obj.optString("cap", "").trim()
        val imgB64 = obj.optString("img", "")
        if (imgB64.isBlank()) return
        val photoBytes = runCatching { Base64.decode(imgB64, Base64.NO_WRAP) }.getOrNull() ?: return

        val savedFile = savePhotoBytes(env.msgId, photoBytes)
        val threadId = if (env.isPrivate) env.senderId else TEAM_THREAD_ID
        val routeText = buildRouteSummary(env, fromInternet)
        val kind = when {
            fromInternet && env.routeTrail.size > 1 -> "BOTH"
            fromInternet -> "INTERNET"
            env.hops > 0 -> "RELAY"
            else -> "MESH"
        }

        chatDao.insert(
            ChatMessageEntity(
                id = env.msgId,
                threadId = threadId,
                senderId = env.senderId,
                senderName = env.senderName,
                isOutgoing = false,
                timestampMs = env.timestampMs,
                text = caption,
                photoPath = savedFile.absolutePath,
                routeSummary = routeText,
                transportKind = kind
            )
        )
        pruneOldPhotos()
        if (currentSettings.autoPlayIncoming) {
            audioManager.playMessageAlertChime()
        }
        WalkieForegroundService.showIncomingMessageAlert(
            context = context,
            title = if (env.isPrivate) "${env.senderName} sent a private photo" else "${env.senderName} sent a photo",
            body = caption.ifBlank { "Tap to view photo · $routeText" }
        )
        logger.log(LogCategory.RELAY, "Photo from ${env.senderName} (${photoBytes.size / 1024} KB · $routeText)")
    }

    private suspend fun handlePresence(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        val now = System.currentTimeMillis()
        val meta = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull()
        val role = meta?.optString("role", "") ?: ""
        val statusNote = meta?.optString("st", "") ?: ""
        val hasLat = meta?.has("lat") == true && !meta.isNull("lat")
        val hasLng = meta?.has("lng") == true && !meta.isNull("lng")
        val lat = if (hasLat) meta?.optDouble("lat") else null
        val lng = if (hasLng) meta?.optDouble("lng") else null
        val acc = if (meta?.has("acc") == true && !meta.isNull("acc")) meta.optDouble("acc").toFloat() else null
        val locTs = if (meta?.has("lts") == true && !meta.isNull("lts")) meta.optLong("lts") else null
        val alt = if (meta?.has("alt") == true && !meta.isNull("alt")) meta.optDouble("alt") else null
        val spd = if (meta?.has("spd") == true && !meta.isNull("spd")) meta.optDouble("spd").toFloat() else null
        val brg = if (meta?.has("brg") == true && !meta.isNull("brg")) meta.optDouble("brg").toFloat() else null
        val sats = if (meta?.has("sats") == true && !meta.isNull("sats")) meta.optInt("sats") else null
        val hasInet = meta?.optBoolean("inet", env.hasInternet) ?: env.hasInternet
        val nc = meta?.optInt("nc", env.nearbyCount) ?: env.nearbyCount
        val peerIsAdmin = meta?.optBoolean("adm", env.isAdmin) ?: env.isAdmin
        val peerGpsOn = if (meta?.has("gpsOn") == true) meta.optBoolean("gpsOn", true) else (hasLat && hasLng)
        val peerLocPerm = if (meta?.has("locPerm") == true) meta.optBoolean("locPerm", true) else true

        val hops = (env.maxTtl - env.ttl).coerceAtLeast(1)
        val isDirect = !fromInternet && env.routeTrail.size <= 1
        val gateway = if (fromInternet && !hasInet && env.routeTrail.size > 1) {
            env.routeTrail.last()
        } else if (!fromInternet && env.routeTrail.size > 1) {
            env.routeTrail.last()
        } else ""

        val transport = when {
            fromInternet && !hasInet && gateway.isNotBlank() -> TransportKind.BRIDGE
            fromInternet -> TransportKind.INTERNET
            packetOriginLanIp.containsKey(env.msgId) -> TransportKind.LAN
            isDirect -> TransportKind.MESH
            else -> TransportKind.BRIDGE
        }

        val updated = peerRegistry.upsertFromPacket(
            rawSenderId = env.senderId,
            transport = transport,
            nowMs = now,
            myCanonicalId = currentSettings.nodeId
        ) { existing ->
            (existing ?: PeerInfo(
                nodeId = env.senderId,
                displayName = env.senderName,
                lastSeenMs = now
            )).copy(
                displayName = env.senderName,
                role = if (role.isNotBlank()) role else (existing?.role ?: ""),
                statusNote = if (statusNote.isNotBlank()) statusNote else (existing?.statusNote ?: "Available"),
                hopsAway = if (isDirect) 1 else hops,
                peerHasInternet = hasInet,
                peerNearbyCount = nc,
                bridgeGatewayName = if (gateway.isNotBlank()) gateway else (existing?.bridgeGatewayName ?: ""),
                latitude = lat ?: existing?.latitude,
                longitude = lng ?: existing?.longitude,
                locationAccuracy = acc ?: existing?.locationAccuracy,
                locationUpdatedMs = locTs ?: existing?.locationUpdatedMs,
                altitudeMeters = alt ?: existing?.altitudeMeters,
                speedMps = spd ?: existing?.speedMps,
                bearingDeg = brg ?: existing?.bearingDeg,
                satellitesUsed = sats ?: existing?.satellitesUsed ?: 0,
                gpsEnabled = peerGpsOn,
                locationPermissionGranted = peerLocPerm,
                isOnline = true,
                isAdmin = peerIsAdmin
            )
        }
        if (updated != null) {
            persistPeer(updated)
        }

        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)
        recomputeDerivedState()
    }

    private suspend fun handleProfile(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        val now = System.currentTimeMillis()
        val obj = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull() ?: return
        val transport = when {
            fromInternet -> TransportKind.INTERNET
            packetOriginLanIp.containsKey(env.msgId) -> TransportKind.LAN
            else -> TransportKind.MESH
        }
        val updated = peerRegistry.upsertFromPacket(
            rawSenderId = env.senderId,
            transport = transport,
            nowMs = now,
            myCanonicalId = currentSettings.nodeId
        ) { existing ->
            (existing ?: PeerInfo(
                nodeId = env.senderId,
                displayName = env.senderName,
                lastSeenMs = now
            )).copy(
                displayName = obj.optString("name", env.senderName).ifBlank { env.senderName },
                role = obj.optString("role", existing?.role ?: ""),
                statusNote = obj.optString("st", existing?.statusNote ?: "Available").ifBlank { "Available" },
                phoneNumber = obj.optString("ph", existing?.phoneNumber ?: ""),
                avatarBase64 = obj.optString("av", existing?.avatarBase64 ?: ""),
                lastSeenMs = now,
                isOnline = true,
                isAdmin = obj.optBoolean("adm", existing?.isAdmin ?: env.isAdmin)
            )
        }
        if (updated != null) {
            persistPeer(updated)
        }

        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)
        recomputeDerivedState()
    }

    fun setScheduleActive(active: Boolean, reasonLabel: String) {
        val changed = scheduleActive != active || scheduleReasonLabel != reasonLabel
        scheduleActive = active
        scheduleReasonLabel = reasonLabel
        if (!changed) return
        _snapshot.update { it.copy(scheduleActive = active, scheduleReasonLabel = reasonLabel) }
        if (started) {
            if (!active) {
                logger.log(LogCategory.SYSTEM, "System paused by schedule: $reasonLabel")
                locationTracker.stop()
                internetTransport.stop()
                meshTransport.stop()
                lanTransport.stop()
            } else {
                logger.log(LogCategory.SYSTEM, "System resumed by schedule: $reasonLabel")
                applyLocationState()
                applyTransports()
                scope.launch { sendPresenceBeat() }
            }
            recomputeDerivedState()
        }
    }

    fun resetPeerCache() {
        peerRegistry.clear()
        recomputeDerivedState()
    }

    fun broadcastChannelConfig(pinnedLink: PinnedLink, schedule: OperatingSchedule) {
        if (!currentSettings.accountRole.isAdmin && !currentSettings.isGroupAdmin) return
        scope.launch {
            val msgId = UUID.randomUUID().toString()
            seenMessageIds.add(msgId)
            val payload = JSONObject().apply {
                put("plt", pinnedLink.title.take(80))
                put("plu", pinnedLink.url.take(500))
                put("se", schedule.enabled)
                put("ss", schedule.startMin)
                put("se2", schedule.endMin)
                put("sd", schedule.daysMask)
                put("so", schedule.overrideMode.name)
            }.toString().toByteArray(StandardCharsets.UTF_8)
            val encrypted = VoiceCrypto.encrypt(payload, currentKeys.aesKey)
            val env = RelayEnvelope(
                msgId = msgId,
                type = PacketType.CHANNEL_CONFIG,
                senderId = currentSettings.nodeId,
                senderName = currentSettings.displayName.ifBlank { "Admin" },
                timestampMs = System.currentTimeMillis(),
                ttl = RelayEnvelope.DEFAULT_TTL,
                routeTrail = listOf(currentSettings.displayName.ifBlank { "Admin" }),
                encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
                hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
                nearbyCount = directEndpoints.size + lanPeers.size,
                isAdmin = true
            )
            transmitBytes(env.toJsonBytes())
        }
    }

    private fun handleChannelConfig(
        env: RelayEnvelope,
        plainBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        forwardPacketIfAllowed(env, fromInternet, fromEndpointId, isVoice = false)
        if (!env.isAdmin) return
        val obj = runCatching { JSONObject(String(plainBytes, StandardCharsets.UTF_8)) }.getOrNull() ?: return
        val rawUrl = obj.optString("plu", "")
        val validUrl = SafeUrlValidator.normalizeAndValidate(rawUrl) ?: ""
        val link = PinnedLink(
            title = if (validUrl.isEmpty()) "" else obj.optString("plt", "").take(80),
            url = validUrl,
            updatedAtMs = env.timestampMs
        )
        val schedule = OperatingSchedule(
            enabled = obj.optBoolean("se", false),
            startMin = obj.optInt("ss", 480).coerceIn(0, 1439),
            endMin = obj.optInt("se2", 1320).coerceIn(0, 1439),
            daysMask = obj.optInt("sd", OperatingSchedule.ALL_DAYS_MASK).coerceIn(0, 127),
            overrideMode = ScheduleOverride.fromRaw(obj.optString("so", "AUTO"))
        )
        onRemoteChannelConfig?.invoke(link, schedule)
        logger.log(LogCategory.SYSTEM, "Synced pinned link & schedule from Admin ${env.senderName}.")
    }

    private suspend fun handleVoice(
        env: RelayEnvelope,
        adpcmBytes: ByteArray,
        fromInternet: Boolean,
        fromEndpointId: String?
    ) {
        // Always relay first so intermediate phones forward private calls silently too!
        val (meshRelayed, inetRelayed) = forwardPacketIfAllowed(
            env = env,
            fromInternet = fromInternet,
            fromEndpointId = fromEndpointId,
            isVoice = true
        )

        if (meshRelayed > 0 || inetRelayed) {
            _snapshot.update { it.copy(relayedCount = it.relayedCount + 1) }
            val bridgeLabel = when {
                fromInternet && meshRelayed > 0 -> "Bridged Internet → $meshRelayed nearby"
                !fromInternet && inetRelayed -> "Bridged ${env.senderName} → Internet"
                else -> "Relayed hop to $meshRelayed nearby"
            }
            logger.log(LogCategory.RELAY, bridgeLabel)
            emitPulse(bridgeLabel, !fromInternet, meshRelayed > 0, fromInternet, inetRelayed)
        }

        // If private voice clip is for someone else, DO NOT play or save it locally
        if (env.isPrivate && env.recipientId != currentSettings.nodeId) return

        val hops = env.hops
        val routeText = buildRouteSummary(env, fromInternet)
        val decoded = ImaAdpcmCodec.decode(adpcmBytes)
        val waveform = ImaAdpcmCodec.computeWaveformBars(decoded, 28)

        val savedFile = saveClipBytes(env.msgId, adpcmBytes)
        val transportKind = when {
            fromInternet && env.routeTrail.size > 1 -> "BOTH"
            fromInternet -> "INTERNET"
            hops > 0 -> "RELAY"
            else -> "MESH"
        }

        clipDao.insert(
            VoiceClipEntity(
                id = env.msgId,
                senderName = env.senderName,
                isOutgoing = false,
                timestampMs = env.timestampMs,
                durationMs = env.durationMs,
                sampleRate = env.sampleRate,
                filePath = savedFile.absolutePath,
                routeSummary = if (env.isPrivate) "Private · $routeText" else routeText,
                hops = hops,
                transportKind = transportKind,
                waveformCsv = waveform.joinToString(",") { "%.2f".format(it) },
                peerId = if (env.isPrivate) env.senderId else ""
            )
        )
        pruneOldClips()

        _snapshot.update { it.copy(receivedCount = it.receivedCount + 1) }

        if (currentSettings.autoPlayIncoming) {
            WalkieForegroundService.showLiveSpeakerAlert(
                context = context,
                speakerName = env.senderName,
                isPrivate = env.isPrivate,
                routeLabel = routeText
            )
            audioManager.enqueuePlayback(
                PlaybackRequest(
                    clipId = env.msgId,
                    senderName = if (env.isPrivate) "${env.senderName} (Private)" else env.senderName,
                    adpcmBytes = adpcmBytes,
                    sampleRate = env.sampleRate,
                    playIncomingChime = true
                )
            )
            scope.launch {
                delay((env.durationMs + 900L).coerceIn(1800L, 17000L))
                if (!audioManager.isPlaying.value) {
                    WalkieForegroundService.clearLiveSpeakerAlert(context)
                }
            }
        }

        logger.log(LogCategory.AUDIO, "${if (env.isPrivate) "Private voice" else "Voice"} from ${env.senderName} ($routeText)")

        if (meshRelayed == 0 && !inetRelayed) {
            emitPulse("RX from ${env.senderName}", !fromInternet, false, fromInternet, false)
        }
    }

    private fun forwardPacketIfAllowed(
        env: RelayEnvelope,
        fromInternet: Boolean,
        fromEndpointId: String?,
        isVoice: Boolean
    ): Pair<Int, Boolean> {
        if (env.ttl <= 1) return 0 to false
        val me = currentSettings.displayName.ifBlank { "Bridge" }
        val updatedEnv = env.copy(
            ttl = env.ttl - 1,
            routeTrail = (env.routeTrail + me).takeLast(9)
        )
        val outBytes = updatedEnv.toJsonBytes()

        val meshCount = if (currentSettings.meshEnabled) {
            meshTransport.broadcast(outBytes, excludeEndpointId = fromEndpointId)
        } else 0

        val originLanIp = packetOriginLanIp[env.msgId]
        val lanCount = if (currentSettings.lanEnabled && originLanIp == null) {
            lanTransport.broadcast(outBytes)
        } else 0

        val inetForwarded = if (!fromInternet && currentSettings.internetEnabled) {
            internetTransport.publish(outBytes)
        } else false

        val totalOffline = meshCount + lanCount
        if (isVoice && (totalOffline > 0 || inetForwarded)) {
            logger.log(LogCategory.RELAY, "Auto-bridged ${env.senderName} (TTL ${updatedEnv.ttl}).")
        }
        return totalOffline to inetForwarded
    }

    private suspend fun sendPresenceBeat() {
        if (!started) return
        val msgId = UUID.randomUUID().toString()
        seenMessageIds.add(msgId)
        val hasLocPerm = locationTracker.hasLocationPermission()
        val gpsHardwareOn = isLocationEnabled()
        val sharingGps = currentSettings.shareLocation && hasLocPerm && gpsHardwareOn
        val fix = if (sharingGps) locationTracker.currentFix.value else null
        val autoStatus = computeAutoStatus()
        val meta = JSONObject().apply {
            put("name", currentSettings.displayName.ifBlank { "Phone" })
            put("role", currentSettings.role)
            put("st", autoStatus)
            put("inet", _snapshot.value.internetState == InternetState.ONLINE)
            put("nc", directEndpoints.size + lanPeers.size)
            put("adm", currentSettings.isGroupAdmin)
            put("gpsOn", sharingGps)
            put("locPerm", hasLocPerm)
            put("pwr", currentSettings.powerMode.name.take(3))
            if (fix != null) {
                put("lat", fix.latitude)
                put("lng", fix.longitude)
                put("acc", fix.accuracyMeters.toDouble())
                put("lts", fix.timestampMs)
                fix.altitudeMeters?.let { put("alt", it) }
                fix.speedMps?.let { put("spd", it.toDouble()) }
                fix.bearingDeg?.let { put("brg", it.toDouble()) }
                if (fix.satellitesUsed > 0) put("sats", fix.satellitesUsed)
                put("prov", fix.provider)
            }
        }.toString().toByteArray(StandardCharsets.UTF_8)

        val encrypted = VoiceCrypto.encrypt(meta, currentKeys.aesKey)
        val env = RelayEnvelope(
            msgId = msgId,
            type = PacketType.PRESENCE,
            senderId = currentSettings.nodeId,
            senderName = currentSettings.displayName.ifBlank { "Phone" },
            timestampMs = System.currentTimeMillis(),
            ttl = RelayEnvelope.DEFAULT_TTL,
            routeTrail = listOf(currentSettings.displayName.ifBlank { "Phone" }),
            encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
            nearbyCount = directEndpoints.size
        )
        transmitBytes(env.toJsonBytes())
    }

    private suspend fun sendProfileBroadcast() {
        if (!started) return
        val msgId = UUID.randomUUID().toString()
        seenMessageIds.add(msgId)
        val obj = JSONObject().apply {
            put("name", currentSettings.displayName.ifBlank { "Phone" })
            put("role", currentSettings.role)
            put("st", computeAutoStatus())
            put("ph", currentSettings.phoneNumber)
            put("av", currentSettings.avatarBase64)
            put("adm", currentSettings.isGroupAdmin)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        val encrypted = VoiceCrypto.encrypt(obj, currentKeys.aesKey)
        val env = RelayEnvelope(
            msgId = msgId,
            type = PacketType.PROFILE,
            senderId = currentSettings.nodeId,
            senderName = currentSettings.displayName.ifBlank { "Phone" },
            timestampMs = System.currentTimeMillis(),
            ttl = RelayEnvelope.DEFAULT_TTL,
            routeTrail = listOf(currentSettings.displayName.ifBlank { "Phone" }),
            encryptedPayloadB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            hasInternet = _snapshot.value.internetState == InternetState.ONLINE,
            nearbyCount = directEndpoints.size
        )
        transmitBytes(env.toJsonBytes())
    }

    private suspend fun loadCachedRoster() {
        try {
            val saved = teamDao.getAll()
            for (m in saved) {
                if (m.nodeId == currentSettings.nodeId) continue
                peerRegistry.seedOffline(
                    PeerInfo(
                        nodeId = m.nodeId,
                        displayName = m.displayName,
                        role = m.role,
                        statusNote = m.statusNote,
                        phoneNumber = m.phoneNumber,
                        avatarBase64 = m.avatarBase64,
                        lastSeenMs = m.lastSeenMs,
                        latitude = m.latitude,
                        longitude = m.longitude,
                        locationAccuracy = m.locationAccuracy,
                        locationUpdatedMs = m.locationUpdatedMs,
                        bridgeGatewayName = m.bridgeGatewayName,
                        isOnline = false
                    ),
                    myCanonicalId = currentSettings.nodeId
                )
            }
            recomputeDerivedState()
        } catch (_: Exception) {
        }
    }

    private suspend fun persistPeer(peer: PeerInfo) {
        try {
            teamDao.upsert(
                TeamMemberEntity(
                    nodeId = peer.nodeId,
                    displayName = peer.displayName,
                    role = peer.role,
                    statusNote = peer.statusNote,
                    phoneNumber = peer.phoneNumber,
                    avatarBase64 = peer.avatarBase64,
                    lastSeenMs = peer.lastSeenMs,
                    latitude = peer.latitude,
                    longitude = peer.longitude,
                    locationAccuracy = peer.locationAccuracy,
                    locationUpdatedMs = peer.locationUpdatedMs,
                    bridgeGatewayName = peer.bridgeGatewayName
                )
            )
        } catch (_: Exception) {
        }
    }

    private fun startLocationObserver() {
        locationObserveJob?.cancel()
        locationObserveJob = scope.launch {
            launch {
                locationTracker.currentFix.collect { fix ->
                    _snapshot.update { it.copy(myLocation = fix) }
                    if (fix != null && started && currentSettings.shareLocation) {
                        sendPresenceBeat()
                    }
                }
            }
            launch {
                locationTracker.gnssTelemetry.collect { gnss ->
                    _snapshot.update {
                        it.copy(
                            gnssSatellitesUsed = gnss.satellitesUsed,
                            gnssSatellitesInView = gnss.satellitesInView
                        )
                    }
                }
            }
            launch {
                locationTracker.locationTrail.collect { trail ->
                    _snapshot.update { it.copy(locationTrail = trail) }
                }
            }
            launch {
                locationTracker.headingDeg.collect { heading ->
                    _snapshot.update { it.copy(compassHeadingDeg = heading) }
                }
            }
        }
    }

    private fun applyLocationState() {
        val hasLocPerm = locationTracker.hasLocationPermission()
        locationTracker.setMode(currentSettings.gpsMode)
        _snapshot.update {
            it.copy(
                locationPermissionGranted = hasLocPerm,
                gpsMode = currentSettings.gpsMode
            )
        }
        if (scheduleActive && currentSettings.shareLocation && hasLocPerm) locationTracker.start() else locationTracker.stop()
    }

    fun requestFreshGpsFix(broadcastImmediately: Boolean = true, onDone: ((com.example.core.LocationFix?) -> Unit)? = null) {
        locationTracker.requestImmediateFix { fix ->
            if (fix != null && broadcastImmediately && started) {
                scope.launch { sendPresenceBeat() }
            }
            onDone?.invoke(fix)
        }
    }

    fun clearGpsTrail() {
        locationTracker.clearTrail()
    }

    fun currentChannelName(): String =
        VoiceCrypto.normalizeChannel(currentSettings.channelCode.ifBlank { "TEAM-1" })

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && started) {
                markExpiredPeersOffline()
                sendPresenceBeat()
                val mode = currentSettings.powerMode
                delay(Random.nextLong(mode.heartbeatMinMs, mode.heartbeatMaxMs))
            }
        }
    }

    private fun startProfileRefreshLoop() {
        profileJob?.cancel()
        profileJob = scope.launch {
            delay(4_000L)
            while (isActive && started) {
                sendProfileBroadcast()
                val mode = currentSettings.powerMode
                delay(Random.nextLong(mode.profileMinMs, mode.profileMaxMs))
            }
        }
    }

    private fun markExpiredPeersOffline() {
        recomputeDerivedState()
    }

    private fun applyTransports() {
        if (!scheduleActive) {
            internetTransport.stop()
            lanTransport.stop()
            meshTransport.stop()
            recomputeDerivedState()
            return
        }
        if (currentSettings.internetEnabled) {
            internetTransport.start(currentKeys.topicHash)
        } else {
            internetTransport.stop()
        }

        if (currentSettings.lanEnabled) {
            lanTransport.start(
                nodeId = currentSettings.nodeId,
                displayName = currentSettings.displayName.ifBlank { "Phone" },
                channelHash = currentKeys.topicHash.take(16)
            )
        } else {
            lanTransport.stop()
        }

        if (!currentSettings.meshEnabled) {
            meshTransport.stop()
        } else if (!hasNearbyPermissions()) {
            _snapshot.update {
                it.copy(
                    meshState = MeshState.NEEDS_PERMISSION,
                    meshStatusNote = "Tap to allow Bluetooth & Wi-Fi relay."
                )
            }
        } else if (!isBluetoothEnabled() && !isWifiEnabled()) {
            _snapshot.update {
                it.copy(
                    meshState = MeshState.NEEDS_RADIOS,
                    meshStatusNote = "Turn on Bluetooth or Wi-Fi for offline relay."
                )
            }
        } else {
            meshTransport.start(
                serviceId = currentKeys.serviceId,
                nodeId = currentSettings.nodeId,
                displayName = currentSettings.displayName.ifBlank { "Phone" },
                radioMode = currentSettings.meshRadioMode
            )
        }
        recomputeDerivedState()
    }

    private fun startAudioStateObserver() {
        callObserveJob?.cancel()
        callObserveJob = scope.launch {
            launch {
                audioManager.isInExternalCall.collect { inCall ->
                    _snapshot.update { it.copy(isInExternalCall = inCall) }
                    recomputeDerivedState()
                    if (started) sendPresenceBeat()
                }
            }
            launch {
                audioManager.isRecording.collect {
                    recomputeDerivedState()
                }
            }
            launch {
                audioManager.isPlaying.collect {
                    recomputeDerivedState()
                }
            }
        }
    }

    private fun refreshHardwareStatus() {
        val hasNet = hasActiveInternet()
        val btOn = isBluetoothEnabled()
        val wifiOn = isWifiEnabled()
        val locOn = isLocationEnabled()
        val permsOk = hasNearbyPermissions()
        val locPermOk = locationTracker.hasLocationPermission()
        val gmsOk = meshTransport.isPlayServicesAvailable()

        _snapshot.update {
            it.copy(
                hasDeviceInternet = hasNet,
                bluetoothOn = btOn,
                wifiOn = wifiOn,
                locationOn = locOn,
                permissionsGranted = permsOk,
                locationPermissionGranted = locPermOk,
                playServicesAvailable = gmsOk
            )
        }
        recomputeDerivedState()
    }

    private fun recomputeDerivedState() {
        val s = _snapshot.value
        val internetTimeoutMs = when (currentSettings.powerMode) {
            PowerMode.PERFORMANCE -> 60_000L
            PowerMode.BALANCED_ECO -> 95_000L
            PowerMode.ULTRA_SAVER -> 150_000L
        }
        val (directList, allList) = peerRegistry.materializeSnapshot(
            nowMs = System.currentTimeMillis(),
            internetTimeoutMs = internetTimeoutMs,
            myCanonicalId = currentSettings.nodeId
        )

        val bridgeActive = s.internetState == InternetState.ONLINE && directList.isNotEmpty()
        val activeGateway = if (s.internetState != InternetState.ONLINE) {
            directList.firstOrNull { it.peerHasInternet }?.displayName ?: ""
        } else ""

        val ruleText = when {
            bridgeActive && s.lanPeerCount > 0 ->
                "Bridging ${directList.size} offline phone${if (directList.size == 1) "" else "s"} via Hotspot LAN + Mesh ↔ Internet"
            bridgeActive -> "You are bridging ${directList.size} nearby offline phone${if (directList.size == 1) "" else "s"} ↔ Internet"
            activeGateway.isNotBlank() -> "No internet here · Reaching team through $activeGateway (Bridge)"
            s.lanState == LanState.CONNECTED -> {
                val sig = if (s.lanRssiDbm < 0) " (${s.lanRssiDbm} dBm)" else if (s.lanIsHotspotHost) " (Host)" else ""
                "High-Range Hotspot LAN active · ${s.lanPeerCount} phone${if (s.lanPeerCount == 1) "" else "s"}$sig"
            }
            s.internetState == InternetState.ONLINE && allList.any { it.isOnline && it.viaInternet } ->
                "Connected to remote team via encrypted Internet Bridge"
            directList.size >= 2 ->
                "Offline mesh relay active across ${directList.size} direct links (up to 7 hops)"
            directList.size == 1 ->
                "Direct offline link active · Voice, chat & photos ready"
            s.internetState == InternetState.ONLINE ->
                "Internet Bridge ready · Scanning nearby & Hotspot LAN"
            s.meshState == MeshState.SCANNING ->
                "Offline mode · Scanning nearby & Hotspot LAN automatically"
            else ->
                "Waiting for nearby radios, Hotspot LAN, or internet"
        }

        val issues = buildList {
            if (!s.permissionsGranted && currentSettings.meshEnabled) {
                add(
                    ReadinessIssue(
                        id = "perms",
                        title = "Allow radio permissions",
                        explanation = "Needed for mic talk, live map, and offline Bluetooth/Wi-Fi relay.",
                        actionLabel = "Grant",
                        actionType = ReadinessAction.REQUEST_PERMISSIONS
                    )
                )
            }
            if (s.permissionsGranted && currentSettings.meshEnabled && !s.bluetoothOn && s.playServicesAvailable) {
                add(
                    ReadinessIssue(
                        id = "bt",
                        title = "Bluetooth is off",
                        explanation = "Turn on Bluetooth to discover nearby offline phones automatically.",
                        actionLabel = "Turn On",
                        actionType = ReadinessAction.ENABLE_BLUETOOTH
                    )
                )
            }
            if (currentSettings.meshEnabled && !s.wifiOn && s.playServicesAvailable) {
                add(
                    ReadinessIssue(
                        id = "wifi",
                        title = "Wi-Fi radio is off",
                        explanation = "No router needed — Wi-Fi Direct speeds up photos & voice.",
                        actionLabel = "Settings",
                        actionType = ReadinessAction.ENABLE_WIFI
                    )
                )
            }
            if ((currentSettings.shareLocation || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) && !s.locationOn) {
                add(
                    ReadinessIssue(
                        id = "loc",
                        title = "Location is off",
                        explanation = "Turn on Location to share your live pin on the team map.",
                        actionLabel = "Enable",
                        actionType = ReadinessAction.ENABLE_LOCATION
                    )
                )
            }
        }

        _snapshot.update {
            it.copy(
                directMeshPeers = directList,
                allPeers = allList,
                isBridgeActive = bridgeActive,
                activeGatewayName = activeGateway,
                activeRoutingRule = if (scheduleActive) ruleText else scheduleReasonLabel,
                readinessIssues = if (scheduleActive) issues else emptyList(),
                autoStatusLabel = computeAutoStatus(),
                isGroupAdmin = currentSettings.accountRole.isAdmin || currentSettings.isGroupAdmin,
                accountRole = currentSettings.accountRole,
                pinnedLink = currentSettings.pinnedLink,
                schedule = currentSettings.operatingSchedule,
                scheduleActive = scheduleActive,
                scheduleReasonLabel = scheduleReasonLabel
            )
        }
    }

    private fun buildRouteSummary(env: RelayEnvelope, fromInternet: Boolean): String {
        return when {
            fromInternet && env.routeTrail.size > 1 ->
                "Bridged: ${env.routeTrail.joinToString(" → ")} → Net"
            fromInternet -> "Internet Bridge"
            env.hops > 0 ->
                "Relay (${env.hops + 1} hops): ${env.routeTrail.joinToString(" → ")}"
            else -> "Direct Nearby Mesh"
        }
    }

    private fun emitPulse(
        label: String,
        fromMesh: Boolean,
        toMesh: Boolean,
        fromInternet: Boolean,
        toInternet: Boolean
    ) {
        _snapshot.update {
            it.copy(
                lastPulse = LiveRoutePulse(
                    id = pulseCounter.getAndIncrement(),
                    label = label,
                    fromMesh = fromMesh,
                    toMesh = toMesh,
                    fromInternet = fromInternet,
                    toInternet = toInternet,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun saveClipBytes(id: String, adpcm: ByteArray): File {
        val file = File(clipsDir, "$id.adpcm")
        try {
            file.writeBytes(adpcm)
        } catch (_: Exception) {
        }
        return file
    }

    private fun savePhotoBytes(id: String, bytes: ByteArray): File {
        val file = File(photosDir, "$id.jpg")
        try {
            file.writeBytes(bytes)
        } catch (_: Exception) {
        }
        return file
    }

    private suspend fun pruneOldClips() {
        try {
            clipDao.pruneToLatest(60)
            val keepIds = clipDao.getAllIds().toSet()
            clipsDir.listFiles()?.forEach { file ->
                if (file.nameWithoutExtension !in keepIds) file.delete()
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun pruneOldPhotos() {
        try {
            chatDao.pruneToLatest(250)
            val keepIds = chatDao.getAllIds().toSet()
            photosDir.listFiles()?.forEach { file ->
                if (file.nameWithoutExtension !in keepIds) file.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun hasActiveInternet(): Boolean {
        return try {
            val active = connectivityManager.activeNetwork ?: return false
            val caps = connectivityManager.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    private fun isBluetoothEnabled(): Boolean {
        return try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter: BluetoothAdapter? = bm?.adapter
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isWifiEnabled(): Boolean {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.isWifiEnabled == true
        } catch (_: Exception) {
            false
        }
    }

    private fun isLocationEnabled(): Boolean {
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm?.isLocationEnabled == true
            } else {
                @Suppress("DEPRECATION")
                lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                    lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
            }
        } catch (_: Exception) {
            true
        }
    }

    private fun registerMonitors() {
        if (receiversRegistered) return
        try {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(req, networkCallback)
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
                addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(radioStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(radioStateReceiver, filter)
            }
            receiversRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterMonitors() {
        if (!receiversRegistered) return
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
            context.unregisterReceiver(radioStateReceiver)
        } catch (_: Exception) {
        }
        receiversRegistered = false
    }

    companion object {
        const val TEAM_THREAD_ID = "TEAM"
    }
}
