package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.RelayTalkApp
import com.example.audio.PlaybackRequest
import com.example.core.AdminAction
import com.example.core.GeoUtils
import com.example.core.GpsMode
import com.example.core.IncomingCallAlert
import com.example.core.LogCategory
import com.example.core.LogEntry
import com.example.core.MeshRadioMode
import com.example.core.PeerInfo
import com.example.core.RadioSnapshot
import com.example.core.TalkMode
import com.example.core.VoiceCrypto
import com.example.data.AppSettings
import com.example.data.AvatarUtils
import com.example.data.ChatMessageEntity
import com.example.data.VoiceClipEntity
import com.example.network.SmartRelayEngine
import com.example.service.WalkieForegroundService
import com.example.ui.theme.ThemeMode
import com.example.widget.RelayWidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

enum class AppTab {
    RADIO,
    MAP,
    TEAM,
    CHAT,
    SETUP
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RelayTalkApp
    private val container = app.container
    private val settingsStore = container.settingsStore
    private val audioManager = container.audioManager
    private val relayEngine = container.relayEngine
    private val clipDao = container.database.voiceClipDao()
    private val chatDao = container.database.chatMessageDao()
    private val logger = container.logger
    private val crashGuard = container.crashGuard

    private val _activeTab = MutableStateFlow(AppTab.RADIO)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    private val _activePrivateCallPeerId = MutableStateFlow<String?>(null)
    val activePrivateCallPeerId: StateFlow<String?> = _activePrivateCallPeerId.asStateFlow()

    private val _activeChatThreadId = MutableStateFlow(SmartRelayEngine.TEAM_THREAD_ID)
    val activeChatThreadId: StateFlow<String> = _activeChatThreadId.asStateFlow()

    private val _focusedPeerId = MutableStateFlow<String?>(null)
    val focusedPeerId: StateFlow<String?> = _focusedPeerId.asStateFlow()

    private val _isVolumePttHeld = MutableStateFlow(false)
    val isVolumePttHeld: StateFlow<Boolean> = _isVolumePttHeld.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _lastCrash = MutableStateFlow<String?>(crashGuard.getLastCrash())
    val lastCrash: StateFlow<String?> = _lastCrash.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _needsMicPermissionPrompt = MutableStateFlow(false)
    val needsMicPermissionPrompt: StateFlow<Boolean> = _needsMicPermissionPrompt.asStateFlow()

    private val _allMandatoryPermissionsGranted = MutableStateFlow(relayEngine.hasAllMandatoryPermissions())
    val allMandatoryPermissionsGranted: StateFlow<Boolean> = _allMandatoryPermissionsGranted.asStateFlow()

    val radioSnapshot: StateFlow<RadioSnapshot> = relayEngine.snapshot
    val incomingCallAlert: StateFlow<IncomingCallAlert?> = relayEngine.incomingCallAlert
    val logs: StateFlow<List<LogEntry>> = logger.entries

    val isRecording: StateFlow<Boolean> = audioManager.isRecording
    val recordingElapsedMs: StateFlow<Long> = audioManager.recordingElapsedMs
    val liveAmplitude: StateFlow<Float> = audioManager.liveAmplitude
    val isPlaying: StateFlow<Boolean> = audioManager.isPlaying
    val isLiveReceiving: StateFlow<Boolean> = audioManager.isLiveReceiving
    val playingClipId: StateFlow<String?> = audioManager.playingClipId
    val playingSenderName: StateFlow<String?> = audioManager.playingSenderName
    val playingProgress: StateFlow<Float> = audioManager.playingProgress
    val lowVolumeWarning: StateFlow<Boolean> = audioManager.lowVolumeWarning

    val recentClips: StateFlow<List<VoiceClipEntity>> = clipDao.observeRecentClips()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allChatMessages: StateFlow<List<ChatMessageEntity>> = chatDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            val ensuredId = settingsStore.ensureNodeId()
            val initial = settingsStore.settingsFlow.first().copy(nodeId = ensuredId)
            _settings.value = initial
            relayEngine.start(initial)
            syncForegroundService(initial)

            settingsStore.settingsFlow.collect { updated ->
                val resolved = if (updated.nodeId.isBlank()) updated.copy(nodeId = ensuredId) else updated
                _settings.value = resolved
                relayEngine.applySettings(resolved)
                syncForegroundService(resolved)
                RelayWidgetUpdater.updateAll(app)
            }
        }
        viewModelScope.launch {
            var lastKey = ""
            radioSnapshot.collect { snap ->
                val key = "${snap.totalOnlinePeers}|${snap.activeSpeakerId}|${snap.isInExternalCall}|${snap.isTxBlockedByAdmin}|${snap.myLocation?.accuracyMeters?.toInt()}|${snap.gnssSatellitesUsed}"
                if (key != lastKey) {
                    lastKey = key
                    RelayWidgetUpdater.updateAll(app)
                }
            }
        }
        viewModelScope.launch {
            isRecording.collect {
                RelayWidgetUpdater.updateAll(app)
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _activePrivateCallPeerId.value = null
        _activeTab.value = tab
    }

    fun openPrivateTalk(peer: PeerInfo) {
        relayEngine.dismissIncomingCallAlert()
        _activePrivateCallPeerId.value = peer.nodeId
    }

    fun answerIncomingCall(alert: IncomingCallAlert) {
        relayEngine.dismissIncomingCallAlert()
        _activePrivateCallPeerId.value = alert.callerId
    }

    fun dismissIncomingCall() {
        relayEngine.dismissIncomingCallAlert()
    }

    fun closePrivateTalk() {
        _activePrivateCallPeerId.value = null
    }

    fun openPrivateChat(peer: PeerInfo) {
        _activePrivateCallPeerId.value = null
        _activeChatThreadId.value = peer.nodeId
        _activeTab.value = AppTab.CHAT
    }

    fun openTeamChat() {
        _activeChatThreadId.value = SmartRelayEngine.TEAM_THREAD_ID
        _activeTab.value = AppTab.CHAT
    }

    fun selectChatThread(threadId: String) {
        _activeChatThreadId.value = threadId
    }

    fun ringPeer(peer: PeerInfo) {
        relayEngine.sendCallPing(peer.nodeId, peer.displayName)
        _toastMessage.value = "Ringing ${peer.displayName}..."
    }

    fun sendChatText(text: String, threadId: String) {
        val recipientId = if (threadId == SmartRelayEngine.TEAM_THREAD_ID) "" else threadId
        relayEngine.sendChatMessage(text, recipientId)
    }

    fun sendChatPhoto(uri: Uri, caption: String, threadId: String) {
        val recipientId = if (threadId == SmartRelayEngine.TEAM_THREAD_ID) "" else threadId
        viewModelScope.launch(Dispatchers.IO) {
            val bytes = AvatarUtils.uriToChatPhotoBytes(app, uri)
            if (bytes != null) {
                relayEngine.sendPhotoMessage(bytes, caption, recipientId)
                _toastMessage.value = "Sending photo (${bytes.size / 1024} KB)..."
            } else {
                _toastMessage.value = "Could not load selected photo"
            }
        }
    }

    fun clearChatThread(threadId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            chatDao.clearThread(threadId)
            _toastMessage.value = "Conversation cleared"
        }
    }

    fun locateMemberOnMap(peer: PeerInfo) {
        _activePrivateCallPeerId.value = null
        _focusedPeerId.value = peer.nodeId
        _activeTab.value = AppTab.MAP
    }

    fun consumeFocusedPeer() {
        _focusedPeerId.value = null
    }

    fun isVolumePttEnabled(): Boolean = _settings.value.volumePttEnabled

    fun isLatchMode(): Boolean = _settings.value.talkMode == TalkMode.LATCH

    fun requiredPermissions(): Array<String> = relayEngine.requiredRuntimePermissions()

    fun hasAllMandatoryPermissions(): Boolean = relayEngine.hasAllMandatoryPermissions()

    fun onPermissionsResult() {
        _needsMicPermissionPrompt.value = false
        _allMandatoryPermissionsGranted.value = relayEngine.hasAllMandatoryPermissions()
        relayEngine.refreshReadinessAndRestart()
        audioManager.refreshVolumeState()
    }

    fun consumeMicPermissionPrompt() {
        _needsMicPermissionPrompt.value = false
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    private fun currentTargetPeer(): Pair<String, String> {
        val targetId = _activePrivateCallPeerId.value ?: return "" to ""
        val name = radioSnapshot.value.allPeers.firstOrNull { it.nodeId == targetId }?.displayName ?: "Teammate"
        return targetId to name
    }

    fun onRemoteToggleTalk(viaVolumeButton: Boolean = false) {
        if (isRecording.value) {
            onPttRelease(viaVolumeButton = viaVolumeButton)
        } else {
            onPttPressStart(viaVolumeButton = viaVolumeButton)
        }
    }

    fun onPttPressStart(viaVolumeButton: Boolean = false) {
        if (isRecording.value) return
        if (audioManager.checkExternalCallActive()) {
            _toastMessage.value = "Muted — phone or WhatsApp call is active"
            return
        }
        val snap = radioSnapshot.value
        if (snap.isTxBlockedByAdmin) {
            audioManager.playChannelBusyTone()
            _toastMessage.value = if (snap.isChannelMutedByAdmin) {
                "Channel is quieted by Group Admin"
            } else {
                "Your mic is muted by Group Admin"
            }
            return
        }
        if (snap.isChannelBusyByOther && !snap.isGroupAdmin) {
            audioManager.playChannelBusyTone()
            val speaker = snap.activeSpeakerName.ifBlank { "teammate" }
            _toastMessage.value = "Channel busy — wait until $speaker finishes"
            return
        }
        if (snap.isChannelBusyByOther && snap.isGroupAdmin) {
            // Group Admin priority override interrupts any active non-admin speaker
            relayEngine.sendAdminCommand(AdminAction.RELEASE_FLOOR)
        }
        if (!audioManager.hasMicPermission()) {
            _needsMicPermissionPrompt.value = true
            _toastMessage.value = "Please allow microphone permission to talk."
            return
        }
        val (targetId, targetName) = currentTargetPeer()
        _isVolumePttHeld.value = viaVolumeButton
        audioManager.startRecording(
            onLiveChunk = { chunk ->
                relayEngine.sendLiveVoiceChunk(chunk, targetId, targetName)
            },
            onMaxDurationReached = { clip ->
                _isVolumePttHeld.value = false
                if (clip != null) {
                    relayEngine.saveOutgoingLiveClip(clip, targetId, targetName, viaVolumeButton)
                    _toastMessage.value = if (targetId.isNotBlank()) "Sent private live voice" else "Sent 15s live voice"
                }
            },
            onError = { message ->
                _isVolumePttHeld.value = false
                _toastMessage.value = message
            }
        )
    }

    fun onPttRelease(viaVolumeButton: Boolean = false) {
        if (!isRecording.value) {
            _isVolumePttHeld.value = false
            return
        }
        val wasVol = viaVolumeButton || _isVolumePttHeld.value
        val (targetId, targetName) = currentTargetPeer()
        _isVolumePttHeld.value = false
        viewModelScope.launch {
            val clip = audioManager.stopRecordingAndCollect()
            if (clip != null) {
                relayEngine.saveOutgoingLiveClip(clip, targetId, targetName, wasVol)
            } else {
                _toastMessage.value = "Hold a little longer to talk live"
            }
        }
    }

    fun onPttCancel() {
        _isVolumePttHeld.value = false
        audioManager.cancelRecording()
        _toastMessage.value = "Cancelled"
    }

    fun replayClip(clip: VoiceClipEntity) {
        if (playingClipId.value == clip.id && isPlaying.value) {
            audioManager.stopPlayback()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(clip.filePath)
            if (!file.exists()) {
                _toastMessage.value = "Voice clip file is no longer available."
                return@launch
            }
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@launch
            audioManager.enqueuePlayback(
                PlaybackRequest(
                    clipId = clip.id,
                    senderName = clip.senderName,
                    adpcmBytes = bytes,
                    sampleRate = clip.sampleRate,
                    playIncomingChime = false
                )
            )
        }
    }

    fun stopPlayback() {
        audioManager.stopPlayback()
    }

    fun deleteClip(clip: VoiceClipEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { File(clip.filePath).delete() }
            clipDao.deleteById(clip.id)
        }
    }

    fun clearAllClips() {
        viewModelScope.launch(Dispatchers.IO) {
            recentClips.value.forEach { runCatching { File(it.filePath).delete() } }
            clipDao.clearAll()
            _toastMessage.value = "Cleared voice history"
        }
    }

    fun boostVolume() {
        audioManager.boostVolume()
        _toastMessage.value = "Media volume turned up"
    }

    fun refreshRadios() {
        relayEngine.refreshReadinessAndRestart()
        audioManager.refreshVolumeState()
    }

    fun saveProfile(displayName: String, role: String, @Suppress("UNUSED_PARAMETER") statusNote: String, phoneNumber: String) {
        viewModelScope.launch {
            settingsStore.updateProfile(displayName, role, relayEngine.computeAutoStatus(), phoneNumber)
            _toastMessage.value = "Profile saved & shared with team"
        }
    }

    fun updateProfilePhoto(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val b64 = AvatarUtils.uriToCompactBase64(app, uri)
            if (b64 != null) {
                settingsStore.updateAvatar(b64)
                _toastMessage.value = "Profile photo updated"
            } else {
                _toastMessage.value = "Could not load selected photo"
            }
        }
    }

    fun clearProfilePhoto() {
        viewModelScope.launch {
            settingsStore.updateAvatar("")
            _toastMessage.value = "Profile photo removed"
        }
    }

    fun saveChannel(channelCode: String, passphrase: String) {
        viewModelScope.launch {
            settingsStore.updateChannel(channelCode, passphrase)
            _toastMessage.value = "Channel updated & reconnecting"
        }
    }

    fun generateInviteCode(): String {
        val s = _settings.value
        return VoiceCrypto.encodeInviteCode(s.channelCode, s.passphrase)
    }

    fun applyInviteCode(rawCode: String): Boolean {
        val parsed = VoiceCrypto.decodeInviteCode(rawCode) ?: return false
        val (channel, pass) = parsed
        viewModelScope.launch {
            settingsStore.updateChannel(channel, pass)
            _toastMessage.value = "Joined channel $channel"
        }
        return true
    }

    fun setInternetEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setInternetEnabled(enabled) }
    }

    fun setMeshEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setMeshEnabled(enabled) }
    }

    fun setLanEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setLanEnabled(enabled)
            _toastMessage.value = if (enabled) {
                "High-Range Hotspot / Wi-Fi LAN ON"
            } else {
                "Hotspot / Wi-Fi LAN OFF"
            }
        }
    }

    fun setShareLocation(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setShareLocation(enabled) }
    }

    fun setVolumePttEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setVolumePttEnabled(enabled)
            _toastMessage.value = if (enabled) "Hold Volume Up or Down to talk" else "Volume buttons restored"
        }
    }

    fun setRogerBeep(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setRogerBeep(enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setKeepScreenOn(enabled) }
    }

    fun setPocketRelayMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setPocketRelayMode(enabled)
            _toastMessage.value = if (enabled) "Always-on live receiver enabled" else "Background receiver paused"
        }
    }

    fun setAutoPlayIncoming(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setAutoPlayIncoming(enabled)
            _toastMessage.value = if (enabled) "Incoming voice will play automatically" else "Auto-play paused"
        }
    }

    fun setTalkMode(mode: TalkMode) {
        viewModelScope.launch {
            settingsStore.setTalkMode(mode)
            _toastMessage.value = if (mode == TalkMode.LATCH) {
                "Tap / single-press remote mode ON"
            } else {
                "Hold-to-Talk mode ON"
            }
        }
    }

    fun setMeshRadioMode(mode: MeshRadioMode) {
        viewModelScope.launch {
            settingsStore.setMeshRadioMode(mode)
            _toastMessage.value = if (mode == MeshRadioMode.STAR) {
                "Switched to Hub Star Range (Wi-Fi Direct focus)"
            } else {
                "Equal Peer Mesh active (no central hub)"
            }
        }
    }

    fun unlockAdmin(enteredPin: String): Boolean {
        val clean = enteredPin.trim()
        val expected = _settings.value.adminPin.trim().ifBlank { "1234" }
        if (clean != expected) {
            _toastMessage.value = "Incorrect Admin PIN"
            return false
        }
        viewModelScope.launch {
            settingsStore.setGroupAdmin(true)
            _toastMessage.value = "Group Admin unlocked — Priority override active"
        }
        return true
    }

    fun lockAdmin() {
        viewModelScope.launch {
            settingsStore.setGroupAdmin(false)
            _toastMessage.value = "Switched back to equal peer member"
        }
    }

    fun updateAdminPin(newPin: String) {
        val clean = newPin.trim()
        if (clean.length < 4) {
            _toastMessage.value = "Admin PIN must be at least 4 digits/characters"
            return
        }
        viewModelScope.launch {
            settingsStore.setAdminPin(clean)
            _toastMessage.value = "Admin PIN updated (use same PIN on admin device)"
        }
    }

    fun adminToggleMutePeer(peer: PeerInfo) {
        val currentlyMuted = peer.nodeId in radioSnapshot.value.mutedNodeIds
        val action = if (currentlyMuted) AdminAction.UNMUTE_USER else AdminAction.MUTE_USER
        relayEngine.sendAdminCommand(action, targetNodeId = peer.nodeId, targetName = peer.displayName)
        _toastMessage.value = if (currentlyMuted) {
            "Unmuted ${peer.displayName}"
        } else {
            "Muted ${peer.displayName}'s mic"
        }
    }

    fun adminToggleMuteAll() {
        val quiet = radioSnapshot.value.isChannelMutedByAdmin
        relayEngine.sendAdminCommand(if (quiet) AdminAction.UNMUTE_ALL else AdminAction.MUTE_ALL)
        _toastMessage.value = if (quiet) "Channel unlocked for everyone" else "Channel quieted (Admin only)"
    }

    fun adminReleaseFloor() {
        relayEngine.sendAdminCommand(AdminAction.RELEASE_FLOOR)
        _toastMessage.value = "Floor reset for all phones"
    }

    fun setGpsMode(mode: GpsMode) {
        viewModelScope.launch {
            settingsStore.setGpsMode(mode)
            _toastMessage.value = if (mode == GpsMode.HIGH_ACCURACY) {
                "High GPS enabled (3s · direct GNSS)"
            } else {
                "Balanced GPS enabled (saves battery)"
            }
        }
    }

    fun requestFreshGpsFix() {
        relayEngine.requestFreshGpsFix(broadcastImmediately = true) { fix ->
            _toastMessage.value = if (fix != null) {
                "GPS locked (±${fix.accuracyMeters.toInt()} m) & shared"
            } else {
                "Still searching for GPS satellites…"
            }
            RelayWidgetUpdater.updateAll(app)
        }
    }

    fun clearGpsTrail() {
        relayEngine.clearGpsTrail()
        _toastMessage.value = "Breadcrumb trail cleared"
    }

    fun shareMyGpsPin(threadId: String = SmartRelayEngine.TEAM_THREAD_ID) {
        val fix = radioSnapshot.value.myLocation
        if (fix == null) {
            _toastMessage.value = "Acquiring GPS fix — try again in a moment"
            relayEngine.requestFreshGpsFix(broadcastImmediately = true)
            return
        }
        val coords = GeoUtils.formatCoordinates(fix.latitude, fix.longitude)
        val altText = fix.altitudeMeters?.let { " · Alt ${it.toInt()}m" } ?: ""
        val satsText = if (radioSnapshot.value.gnssSatellitesUsed > 0) " · ${radioSnapshot.value.gnssSatellitesUsed} sats" else ""
        val message = "GPS Pin: $coords (±${fix.accuracyMeters.toInt()}m$altText$satsText)\nhttps://maps.google.com/?q=${fix.latitude},${fix.longitude}"
        val recipientId = if (threadId == SmartRelayEngine.TEAM_THREAD_ID) "" else threadId
        relayEngine.sendChatMessage(message, recipientId)
        _toastMessage.value = "GPS pin shared with ${if (recipientId.isBlank()) "team" else "teammate"}"
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsStore.setThemeMode(mode) }
    }

    fun copyToClipboard(label: String, text: String, confirmation: String) {
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        _toastMessage.value = confirmation
    }

    fun exportLogs(): String {
        val s = _settings.value
        val snap = radioSnapshot.value
        return buildString {
            appendLine("=== RelayTalk Diagnostics ===")
            appendLine("Unit: ${s.displayName} | Role: ${s.role} (${s.nodeId})")
            appendLine("Channel: ${s.channelCode}")
            appendLine("Internet: ${snap.internetState} (${snap.internetBrokerLabel})")
            appendLine("Nearby Mesh: ${snap.meshState} (${snap.directMeshCount} direct)")
            appendLine("Online: ${snap.totalOnlinePeers} | Cached: ${snap.allPeers.size}")
            appendLine("BT: ${snap.bluetoothOn} | Wi-Fi: ${snap.wifiOn} | Loc: ${snap.locationOn}")
            appendLine("Relayed: ${snap.relayedCount} | TX: ${snap.sentCount} | RX: ${snap.receivedCount}")
            appendLine("---")
            append(logger.exportText())
        }
    }

    fun clearLogs() {
        logger.clear()
        logger.log(LogCategory.SYSTEM, "Log cleared.")
    }

    fun dismissCrash() {
        crashGuard.clearLastCrash()
        _lastCrash.value = null
    }

    private fun syncForegroundService(settings: AppSettings) {
        if (settings.pocketRelayMode) {
            WalkieForegroundService.start(
                context = app,
                channel = settings.channelCode,
                statusText = radioSnapshot.value.activeRoutingRule
            )
        } else {
            WalkieForegroundService.stop(app)
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (!_settings.value.pocketRelayMode) {
            relayEngine.stop()
            audioManager.stopPlayback()
        }
    }
}
