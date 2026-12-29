package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.RelayTalkApp
import com.example.audio.PlaybackRequest
import com.example.auth.signOutGoogle
import com.example.core.AccountRole
import com.example.core.AdminAction
import com.example.core.CrewPrivacyFilter
import com.example.core.GeoUtils
import com.example.core.GpsMode
import com.example.core.IncomingCallAlert
import com.example.core.LogCategory
import com.example.core.LogEntry
import com.example.core.MeshRadioMode
import com.example.core.OperatingSchedule
import com.example.core.PeerInfo
import com.example.core.PinnedLink
import com.example.core.PowerMode
import com.example.core.RadioSnapshot
import com.example.core.RemoteReleaseInfo
import com.example.core.SafeUrlValidator
import com.example.core.ScheduleOverride
import com.example.core.TalkMode
import com.example.core.UpdateCheckResult
import com.example.core.UpdateChecker
import com.example.core.VoiceCrypto
import com.example.data.AppSettings
import com.example.data.AvatarUtils
import com.example.data.ChannelMemberDoc
import com.example.data.ChatMessageEntity
import com.example.data.VoiceClipEntity
import com.example.network.SmartRelayEngine
import com.example.service.WalkieForegroundService
import com.example.ui.theme.ThemeMode
import com.example.widget.RelayWidgetUpdater
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

enum class AppTab {
    RADIO,
    MAP,
    TEAM,
    CHAT,
    SETUP
}

sealed interface AuthSessionState {
    data object Loading : AuthSessionState
    data class NeedsGoogleSignIn(val error: String? = null) : AuthSessionState
    data class NeedsRegistration(
        val uid: String,
        val email: String,
        val displayName: String,
        val isSubmitting: Boolean = false,
        val error: String? = null
    ) : AuthSessionState
    data class Ready(
        val uid: String,
        val email: String,
        val role: AccountRole,
        val channelId: String,
        val channelName: String,
        val inviteCode: String
    ) : AuthSessionState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as RelayTalkApp
    private val container = app.container
    private val settingsStore = container.settingsStore
    private val cloudRepo = container.cloudAccountRepository
    private val audioManager = container.audioManager
    private val relayEngine = container.relayEngine
    private val clipDao = container.database.voiceClipDao()
    private val chatDao = container.database.chatMessageDao()
    private val logger = container.logger
    private val crashGuard = container.crashGuard
    private val firebaseAuth: FirebaseAuth = Firebase.auth

    private val _authState = MutableStateFlow<AuthSessionState>(AuthSessionState.Loading)
    val authState: StateFlow<AuthSessionState> = _authState.asStateFlow()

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

    private val _channelMembers = MutableStateFlow<List<ChannelMemberDoc>>(emptyList())
    val channelMembers: StateFlow<List<ChannelMemberDoc>> = _channelMembers.asStateFlow()

    private val _lastCrash = MutableStateFlow<String?>(crashGuard.getLastCrash())
    val lastCrash: StateFlow<String?> = _lastCrash.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _needsMicPermissionPrompt = MutableStateFlow(false)
    val needsMicPermissionPrompt: StateFlow<Boolean> = _needsMicPermissionPrompt.asStateFlow()

    private val _allMandatoryPermissionsGranted = MutableStateFlow(relayEngine.hasAllMandatoryPermissions())
    val allMandatoryPermissionsGranted: StateFlow<Boolean> = _allMandatoryPermissionsGranted.asStateFlow()

    private val _showSendAlarmDialog = MutableStateFlow(false)
    val showSendAlarmDialog: StateFlow<Boolean> = _showSendAlarmDialog.asStateFlow()

    private val _alarmTargetPeer = MutableStateFlow<PeerInfo?>(null)
    val alarmTargetPeer: StateFlow<PeerInfo?> = _alarmTargetPeer.asStateFlow()

    private val _activePinnedLinkViewer = MutableStateFlow<PinnedLink?>(null)
    val activePinnedLinkViewer: StateFlow<PinnedLink?> = _activePinnedLinkViewer.asStateFlow()

    private val _showPinnedLinkDialog = MutableStateFlow(false)
    val showPinnedLinkDialog: StateFlow<Boolean> = _showPinnedLinkDialog.asStateFlow()

    private val _isCheckingUpdates = MutableStateFlow(false)
    val isCheckingUpdates: StateFlow<Boolean> = _isCheckingUpdates.asStateFlow()

    private val _availableUpdate = MutableStateFlow<RemoteReleaseInfo?>(null)
    val availableUpdate: StateFlow<RemoteReleaseInfo?> = _availableUpdate.asStateFlow()

    private val _remoteAnnouncement = MutableStateFlow<Pair<String, String>?>(null)
    val remoteAnnouncement: StateFlow<Pair<String, String>?> = _remoteAnnouncement.asStateFlow()

    private val _updateStatusText = MutableStateFlow("")
    val updateStatusText: StateFlow<String> = _updateStatusText.asStateFlow()

    /**
     * Defense-in-depth: transforms raw engine snapshot through CrewPrivacyFilter so Crew
     * accounts never receive teammate coordinates, altitudes, speeds, or alarm pins.
     */
    val radioSnapshot: StateFlow<RadioSnapshot> = combine(
        relayEngine.snapshot,
        _settings
    ) { snap, s ->
        val filtered = CrewPrivacyFilter.apply(snap, s.accountRole)
        val schedStatus = s.operatingSchedule.evaluate()
        filtered.copy(
            accountRole = s.accountRole,
            isGroupAdmin = s.accountRole.isAdmin,
            pinnedLink = s.pinnedLink,
            schedule = s.operatingSchedule,
            scheduleActive = schedStatus.systemActive,
            scheduleReasonLabel = schedStatus.reasonLabel
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        CrewPrivacyFilter.apply(relayEngine.snapshot.value, AccountRole.CREW)
    )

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
    val isMicTesting: StateFlow<Boolean> = audioManager.isMicTesting
    val micTestLevel: StateFlow<Float> = audioManager.micTestLevel

    val recentClips: StateFlow<List<VoiceClipEntity>> = clipDao.observeRecentClips()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allChatMessages: StateFlow<List<ChatMessageEntity>> = chatDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var userAccountJob: Job? = null
    private var channelJob: Job? = null
    private var membershipJob: Job? = null
    private var membersListJob: Job? = null
    private var scheduleTickerJob: Job? = null
    private var engineStartedForUid: String? = null
    private var observedUid: String? = null
    private var observedChannelId: String? = null

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        val user = auth.currentUser
        if (user == null) {
            onSignedOutState()
        } else {
            onSignedInUser(user.uid, user.email.orEmpty(), user.displayName.orEmpty())
        }
    }

    init {
        relayEngine.onRemoteChannelConfig = { remoteLink, remoteSchedule ->
            viewModelScope.launch {
                if (remoteLink.isPresent) {
                    settingsStore.savePinnedLink(remoteLink.title, remoteLink.url)
                }
                settingsStore.saveOperatingSchedule(remoteSchedule)
                evaluateAndApplySchedule(_settings.value.operatingSchedule)
            }
        }

        viewModelScope.launch {
            val ensuredId = settingsStore.ensureNodeId()
            val initial = settingsStore.settingsFlow.first().copy(nodeId = ensuredId)
            _settings.value = initial

            // Attach Firebase Auth listener once initial local settings are loaded.
            firebaseAuth.addAuthStateListener(authStateListener)

            settingsStore.settingsFlow.collect { updated ->
                val resolved = if (updated.nodeId.isBlank()) updated.copy(nodeId = ensuredId) else updated
                _settings.value = resolved
                enforceRoleNavigationGuard(resolved.accountRole)
                evaluateAndApplySchedule(resolved.operatingSchedule)
                if (engineStartedForUid != null && _authState.value is AuthSessionState.Ready) {
                    relayEngine.applySettings(resolved)
                    syncForegroundService(resolved)
                }
                RelayWidgetUpdater.updateAll(app)
            }
        }

        scheduleTickerJob = viewModelScope.launch {
            while (isActive) {
                evaluateAndApplySchedule(_settings.value.operatingSchedule)
                delay(30_000L)
            }
        }

        viewModelScope.launch {
            var lastKey = ""
            radioSnapshot.collect { snap ->
                val key = "${snap.totalOnlinePeers}|${snap.activeSpeakerId}|${snap.isInExternalCall}|${snap.isTxBlockedByAdmin}|${snap.locationOn}|${snap.powerMode}|${snap.activeAlarm?.id}|${snap.scheduleActive}|${snap.gnssSatellitesUsed}"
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

    private fun isAdmin(): Boolean = _settings.value.accountRole.isAdmin

    private fun enforceRoleNavigationGuard(role: AccountRole) {
        if (!role.isAdmin && (_activeTab.value == AppTab.MAP || _activeTab.value == AppTab.TEAM)) {
            _activeTab.value = AppTab.RADIO
            _focusedPeerId.value = null
            _showSendAlarmDialog.value = false
            _showPinnedLinkDialog.value = false
        }
    }

    private fun evaluateAndApplySchedule(schedule: OperatingSchedule) {
        val status = schedule.evaluate()
        relayEngine.setScheduleActive(status.systemActive, status.reasonLabel)
    }

    private fun cancelCloudJobs() {
        userAccountJob?.cancel()
        channelJob?.cancel()
        membershipJob?.cancel()
        membersListJob?.cancel()
        userAccountJob = null
        channelJob = null
        membershipJob = null
        membersListJob = null
        observedUid = null
        observedChannelId = null
        _channelMembers.value = emptyList()
    }

    private fun onSignedOutState() {
        cancelCloudJobs()
        engineStartedForUid = null
        relayEngine.stop()
        relayEngine.resetPeerCache()
        WalkieForegroundService.stop(app)
        _activePrivateCallPeerId.value = null
        _activePinnedLinkViewer.value = null
        _showPinnedLinkDialog.value = false
        _showSendAlarmDialog.value = false
        _authState.value = AuthSessionState.NeedsGoogleSignIn()
    }

    private fun onSignedInUser(uid: String, email: String, displayName: String) {
        if (observedUid == uid && userAccountJob?.isActive == true) return
        cancelCloudJobs()
        observedUid = uid

        // Immediately show progress so the user never sees a frozen Sign-In screen after picking an account.
        if (_authState.value !is AuthSessionState.Ready && _authState.value !is AuthSessionState.NeedsRegistration) {
            _authState.value = AuthSessionState.Loading
        }

        val fallbackJob = viewModelScope.launch {
            delay(10_000L)
            if (_authState.value is AuthSessionState.Loading && observedUid == uid) {
                val cached = _settings.value
                if (cached.accountUid == uid && cached.activeChannelId.isNotBlank()) {
                    startEngineForReadyAccount(uid, cached)
                    _authState.value = AuthSessionState.Ready(
                        uid = uid,
                        email = cached.accountEmail.ifBlank { email },
                        role = cached.accountRole,
                        channelId = cached.activeChannelId,
                        channelName = cached.activeChannelName,
                        inviteCode = cached.inviteCode
                    )
                } else {
                    _authState.value = AuthSessionState.NeedsRegistration(
                        uid = uid,
                        email = email,
                        displayName = displayName,
                        error = "Connected with Google, but cloud account check timed out. Complete registration or check your internet."
                    )
                }
            }
        }

        userAccountJob = viewModelScope.launch {
            try {
                cloudRepo.observeUserAccount(uid).collect { account ->
                    fallbackJob.cancel()
                    if (firebaseAuth.currentUser?.uid != uid) return@collect
                    if (account == null || account.activeChannelId.isBlank()) {
                        engineStartedForUid = null
                        relayEngine.stop()
                        relayEngine.resetPeerCache()
                        WalkieForegroundService.stop(app)
                        val prevError = (_authState.value as? AuthSessionState.NeedsRegistration)?.error
                        _authState.value = AuthSessionState.NeedsRegistration(
                            uid = uid,
                            email = email,
                            displayName = account?.displayName?.ifBlank { displayName } ?: displayName,
                            error = prevError
                        )
                    } else {
                        val role = AccountRole.fromRaw(account.role)
                        val channelId = account.activeChannelId
                        if (observedChannelId != channelId || channelJob?.isActive != true) {
                            attachChannelListeners(
                                uid = uid,
                                email = email,
                                displayName = account.displayName.ifBlank { displayName },
                                phoneE164 = account.phoneE164,
                                fallbackRole = role,
                                channelId = channelId
                            )
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                fallbackJob.cancel()
                Log.w("MainViewModel", "User account stream error: ${e.message}")
                val cached = _settings.value
                if (cached.accountUid == uid && cached.activeChannelId.isNotBlank()) {
                    startEngineForReadyAccount(uid, cached)
                    _authState.value = AuthSessionState.Ready(
                        uid = uid,
                        email = cached.accountEmail.ifBlank { email },
                        role = cached.accountRole,
                        channelId = cached.activeChannelId,
                        channelName = cached.activeChannelName,
                        inviteCode = cached.inviteCode
                    )
                } else {
                    _authState.value = AuthSessionState.NeedsRegistration(
                        uid = uid,
                        email = email,
                        displayName = displayName,
                        error = e.localizedMessage ?: "Unable to verify cloud account. Check your connection."
                    )
                }
            } finally {
                fallbackJob.cancel()
            }
        }
    }

    private fun attachChannelListeners(
        uid: String,
        email: String,
        displayName: String,
        phoneE164: String,
        fallbackRole: AccountRole,
        channelId: String
    ) {
        channelJob?.cancel()
        membershipJob?.cancel()
        membersListJob?.cancel()
        observedChannelId = channelId

        var effectiveRole = fallbackRole

        membershipJob = viewModelScope.launch {
            try {
                cloudRepo.observeMyMembership(channelId, uid).collect { member ->
                    if (member != null) {
                        effectiveRole = AccountRole.fromRaw(member.role)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "Membership listener error: ${e.message}")
            }
        }

        membersListJob = viewModelScope.launch {
            try {
                cloudRepo.observeChannelMembers(channelId, uid).collect { members ->
                    _channelMembers.value = members
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "Members list listener error: ${e.message}")
            }
        }

        channelJob = viewModelScope.launch {
            try {
                cloudRepo.observeChannel(channelId, uid).collect { channel ->
                    if (firebaseAuth.currentUser?.uid != uid) return@collect
                    if (channel == null) return@collect
                    val role = effectiveRole
                    settingsStore.saveCloudSession(
                        uid = uid,
                        email = email,
                        displayName = displayName,
                        phoneE164 = phoneE164,
                        role = role,
                        channelId = channelId,
                        channelCode = channel.channelCode,
                        channelName = channel.channelName,
                        passphrase = channel.channelPassphrase,
                        inviteCode = if (role.isAdmin) channel.inviteCode else ""
                    )
                    settingsStore.savePinnedLink(channel.pinnedLinkTitle, channel.pinnedLinkUrl)
                    val schedule = OperatingSchedule(
                        enabled = channel.scheduleEnabled,
                        startMin = channel.scheduleStartMin.toInt().coerceIn(0, 1439),
                        endMin = channel.scheduleEndMin.toInt().coerceIn(0, 1439),
                        daysMask = channel.scheduleDaysMask.toInt().coerceIn(0, 127),
                        overrideMode = ScheduleOverride.fromRaw(channel.scheduleOverride)
                    )
                    settingsStore.saveOperatingSchedule(schedule)
                    evaluateAndApplySchedule(schedule)

                    val fresh = settingsStore.settingsFlow.first()
                    startEngineForReadyAccount(uid, fresh)
                    _authState.value = AuthSessionState.Ready(
                        uid = uid,
                        email = email,
                        role = role,
                        channelId = channelId,
                        channelName = channel.channelName,
                        inviteCode = if (role.isAdmin) channel.inviteCode else ""
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "Channel listener error: ${e.message}")
            }
        }
    }

    private fun startEngineForReadyAccount(uid: String, resolved: AppSettings) {
        if (engineStartedForUid == uid) {
            relayEngine.applySettings(resolved)
            syncForegroundService(resolved)
            return
        }
        engineStartedForUid = uid
        relayEngine.resetPeerCache()
        relayEngine.start(resolved)
        evaluateAndApplySchedule(resolved.operatingSchedule)
        syncForegroundService(resolved)
    }

    fun onGoogleAuthSuccess() {
        val user = firebaseAuth.currentUser ?: return
        onSignedInUser(user.uid, user.email.orEmpty(), user.displayName.orEmpty())
    }

    fun onGoogleAuthError(message: String) {
        _authState.value = AuthSessionState.NeedsGoogleSignIn(error = message)
    }

    fun registerCreateChannel(
        displayName: String,
        bdPhone: String,
        channelName: String,
        channelCode: String
    ) {
        val current = _authState.value as? AuthSessionState.NeedsRegistration ?: return
        _authState.value = current.copy(isSubmitting = true, error = null)
        viewModelScope.launch {
            val result = cloudRepo.createChannelAsAdmin(
                displayName = displayName,
                rawBdPhone = bdPhone,
                channelName = channelName,
                channelCodeRaw = channelCode
            )
            result.onSuccess { res ->
                settingsStore.saveCloudSession(
                    uid = current.uid,
                    email = current.email,
                    displayName = res.displayName,
                    phoneE164 = res.phoneE164,
                    role = res.role,
                    channelId = res.channelId,
                    channelCode = res.channelCode,
                    channelName = res.channelName,
                    passphrase = res.passphrase,
                    inviteCode = res.inviteCode
                )
                _toastMessage.value = "Channel ${res.channelCode} created"
            }.onFailure { err ->
                _authState.value = current.copy(
                    isSubmitting = false,
                    error = err.localizedMessage ?: "Failed to create channel."
                )
            }
        }
    }

    fun registerJoinWithInvite(
        displayName: String,
        bdPhone: String,
        inviteCode: String
    ) {
        val current = _authState.value as? AuthSessionState.NeedsRegistration ?: return
        _authState.value = current.copy(isSubmitting = true, error = null)
        viewModelScope.launch {
            val result = cloudRepo.joinChannelWithInvite(
                displayName = displayName,
                rawBdPhone = bdPhone,
                rawInviteCode = inviteCode
            )
            result.onSuccess { res ->
                settingsStore.saveCloudSession(
                    uid = current.uid,
                    email = current.email,
                    displayName = res.displayName,
                    phoneE164 = res.phoneE164,
                    role = res.role,
                    channelId = res.channelId,
                    channelCode = res.channelCode,
                    channelName = res.channelName,
                    passphrase = res.passphrase,
                    inviteCode = ""
                )
                _toastMessage.value = "Joined ${res.channelName} as Crew"
            }.onFailure { err ->
                _authState.value = current.copy(
                    isSubmitting = false,
                    error = err.localizedMessage ?: "Could not join channel with that invite code."
                )
            }
        }
    }

    fun updateCloudProfile(displayName: String, bdPhone: String) {
        viewModelScope.launch {
            val s = _settings.value
            val result = cloudRepo.updateMyProfile(s.activeChannelId, displayName, bdPhone)
            result.onSuccess { phoneE164 ->
                settingsStore.updateProfile(displayName.trim(), s.role, relayEngine.computeAutoStatus(), phoneE164)
                _toastMessage.value = "Account updated"
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Could not update account"
            }
        }
    }

    fun signOutAccount(context: Context) {
        val credentialManager = CredentialManager.create(context)
        cancelCloudJobs()
        engineStartedForUid = null
        relayEngine.stop()
        relayEngine.resetPeerCache()
        WalkieForegroundService.stop(app)
        viewModelScope.launch {
            settingsStore.clearCloudSession()
        }
        signOutGoogle(credentialManager = credentialManager, scope = viewModelScope) {
            _authState.value = AuthSessionState.NeedsGoogleSignIn()
        }
    }

    // ---- Pinned Shared Link & Scheduled Operating Hours ----
    fun openPinnedLinkViewer(link: PinnedLink) {
        if (!link.isPresent) return
        _activePinnedLinkViewer.value = link
    }

    fun closePinnedLinkViewer() {
        _activePinnedLinkViewer.value = null
    }

    fun showPinnedLinkDialog() {
        if (!isAdmin()) {
            _toastMessage.value = "Only Channel Admins can edit the pinned link"
            return
        }
        _showPinnedLinkDialog.value = true
    }

    fun dismissPinnedLinkDialog() {
        _showPinnedLinkDialog.value = false
    }

    fun updatePinnedLink(title: String, rawUrl: String) {
        if (!isAdmin()) return
        val normalized = SafeUrlValidator.normalizeAndValidate(rawUrl)
        if (normalized == null) {
            _toastMessage.value = "Enter a valid http:// or https:// website URL"
            return
        }
        _showPinnedLinkDialog.value = false
        viewModelScope.launch {
            val channelId = _settings.value.activeChannelId
            if (channelId.isNotBlank()) {
                val res = cloudRepo.updatePinnedLink(channelId, title, normalized)
                if (res.isFailure) {
                    _toastMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Could not save pinned link"
                    return@launch
                }
            }
            val cleanTitle = if (normalized.isEmpty()) "" else title.trim().take(80).ifBlank { "Shared Link" }
            settingsStore.savePinnedLink(cleanTitle, normalized)
            relayEngine.broadcastChannelConfig(
                pinnedLink = PinnedLink(cleanTitle, normalized, System.currentTimeMillis()),
                schedule = _settings.value.operatingSchedule
            )
            _toastMessage.value = if (normalized.isEmpty()) "Pinned link removed" else "Pinned link updated for everyone"
        }
    }

    fun removePinnedLink() {
        updatePinnedLink("", "")
    }

    fun updateOperatingSchedule(schedule: OperatingSchedule) {
        if (!isAdmin()) {
            _toastMessage.value = "Only Channel Admins can change scheduled hours"
            return
        }
        viewModelScope.launch {
            val channelId = _settings.value.activeChannelId
            if (channelId.isNotBlank()) {
                val res = cloudRepo.updateSchedule(channelId, schedule)
                if (res.isFailure) {
                    _toastMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Could not update schedule"
                    return@launch
                }
            }
            settingsStore.saveOperatingSchedule(schedule)
            evaluateAndApplySchedule(schedule)
            relayEngine.broadcastChannelConfig(
                pinnedLink = _settings.value.pinnedLink,
                schedule = schedule
            )
            _toastMessage.value = schedule.evaluate().reasonLabel
        }
    }

    fun overrideScheduleOn() {
        if (!isAdmin()) return
        val current = _settings.value.operatingSchedule
        val nextMode = if (current.overrideMode == ScheduleOverride.FORCE_ON) ScheduleOverride.AUTO else ScheduleOverride.FORCE_ON
        updateOperatingSchedule(current.copy(overrideMode = nextMode))
    }

    fun selectTab(tab: AppTab) {
        if (!isAdmin() && (tab == AppTab.MAP || tab == AppTab.TEAM)) {
            _activeTab.value = AppTab.RADIO
            return
        }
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
        if (!isAdmin()) {
            _toastMessage.value = "Location map is restricted to Channel Admins"
            return
        }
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
        val snap = radioSnapshot.value
        if (!snap.scheduleActive && !isAdmin()) {
            _toastMessage.value = "System is currently off duty (${snap.scheduleReasonLabel})"
            return
        }
        if (audioManager.checkExternalCallActive()) {
            _toastMessage.value = "Muted — phone or WhatsApp call is active"
            return
        }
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
        if (!isAdmin()) return
        viewModelScope.launch {
            settingsStore.updateChannel(channelCode, passphrase)
            _toastMessage.value = "Channel updated & reconnecting"
        }
    }

    fun generateInviteCode(): String {
        val s = _settings.value
        return s.inviteCode.ifBlank { VoiceCrypto.encodeInviteCode(s.channelCode, s.passphrase) }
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
        return isAdmin()
    }

    fun lockAdmin() {
        // Role is authoritative via verified Firestore channel membership.
    }

    fun updateAdminPin(newPin: String) {
        val clean = newPin.trim()
        if (clean.length < 4) {
            _toastMessage.value = "Admin PIN must be at least 4 digits/characters"
            return
        }
        viewModelScope.launch {
            settingsStore.setAdminPin(clean)
            _toastMessage.value = "Admin PIN updated"
        }
    }

    fun adminToggleMutePeer(peer: PeerInfo) {
        if (!isAdmin()) {
            _toastMessage.value = "Only Channel Admins can mute members"
            return
        }
        val currentlyMuted = peer.nodeId in radioSnapshot.value.mutedNodeIds
        val action = if (currentlyMuted) AdminAction.UNMUTE_USER else AdminAction.MUTE_USER
        relayEngine.sendAdminCommand(action, targetNodeId = peer.nodeId, targetName = peer.displayName)
        val channelId = _settings.value.activeChannelId
        if (channelId.isNotBlank()) {
            viewModelScope.launch {
                cloudRepo.updateMemberMuted(channelId, peer.nodeId, !currentlyMuted)
            }
        }
        _toastMessage.value = if (currentlyMuted) {
            "Unmuted ${peer.displayName}"
        } else {
            "Muted ${peer.displayName}'s mic"
        }
    }

    fun adminToggleMuteAll() {
        if (!isAdmin()) return
        val quiet = radioSnapshot.value.isChannelMutedByAdmin
        relayEngine.sendAdminCommand(if (quiet) AdminAction.UNMUTE_ALL else AdminAction.MUTE_ALL)
        _toastMessage.value = if (quiet) "Channel unlocked for everyone" else "Channel quieted (Admin only)"
    }

    fun adminReleaseFloor() {
        if (!isAdmin()) return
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

    // ---- Urgent Alarm (Admin-only trigger) ----
    fun openSendAlarmDialog(targetPeer: PeerInfo? = null) {
        if (!isAdmin()) {
            _toastMessage.value = "Only Channel Admins can trigger urgent alarms"
            return
        }
        _alarmTargetPeer.value = targetPeer
        _showSendAlarmDialog.value = true
    }

    fun dismissSendAlarmDialog() {
        _showSendAlarmDialog.value = false
        _alarmTargetPeer.value = null
    }

    fun sendUrgentAlarm(message: String, targetPeer: PeerInfo? = null) {
        if (!isAdmin()) {
            _toastMessage.value = "Only Channel Admins can trigger urgent alarms"
            return
        }
        _showSendAlarmDialog.value = false
        _alarmTargetPeer.value = null
        relayEngine.sendUrgentAlarm(
            message = message,
            recipientId = targetPeer?.nodeId.orEmpty(),
            recipientName = targetPeer?.displayName.orEmpty()
        )
        val label = targetPeer?.displayName ?: "team"
        _toastMessage.value = "Urgent alarm sounded for $label"
    }

    fun acknowledgeActiveAlarm() {
        relayEngine.acknowledgeActiveAlarm()
        _toastMessage.value = "Alarm acknowledged"
    }

    fun silenceActiveAlarm() {
        relayEngine.silenceActiveAlarm()
    }

    fun setMapVisible(visible: Boolean) {
        relayEngine.setMapVisible(visible && isAdmin())
    }

    // ---- Power, Language, Sound & Mic Studio ----
    fun setPowerMode(mode: PowerMode) {
        viewModelScope.launch {
            settingsStore.setPowerMode(mode)
            _toastMessage.value = "Power mode: ${mode.label}"
        }
    }

    fun setLanguageCode(code: String) {
        viewModelScope.launch {
            settingsStore.setLanguageCode(code)
        }
    }

    fun setMicGain(gain: Float) {
        viewModelScope.launch { settingsStore.setMicGain(gain.coerceIn(0.5f, 3.0f)) }
    }

    fun setNoiseSuppression(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setNoiseSuppression(enabled) }
    }

    fun setEchoCancellation(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setEchoCancellation(enabled) }
    }

    fun setSpeakerphoneMode(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setSpeakerphoneMode(enabled) }
    }

    fun setVoiceVolumePercent(percent: Int) {
        audioManager.applyVoiceVolumePercent(percent)
        viewModelScope.launch { settingsStore.setVoiceVolumePercent(percent) }
    }

    fun setAlarmVolumePercent(percent: Int) {
        audioManager.applyAlarmVolumePercent(percent)
        viewModelScope.launch { settingsStore.setAlarmVolumePercent(percent) }
    }

    fun toggleMicTest() {
        if (audioManager.isMicTesting.value) {
            audioManager.stopMicTest()
        } else {
            if (!audioManager.hasMicPermission()) {
                _needsMicPermissionPrompt.value = true
                return
            }
            audioManager.startMicTest()
        }
    }

    // ---- Remote Update Checker ----
    fun currentAppVersion(): Pair<Int, String> {
        return try {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            val code = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
            code to (info.versionName ?: "2.1")
        } catch (_: Exception) {
            210 to "2.1"
        }
    }

    fun saveUpdateManifestUrl(url: String) {
        viewModelScope.launch { settingsStore.setUpdateManifestUrl(url.trim()) }
    }

    fun checkForUpdates(urlOverride: String? = null) {
        val targetUrl = (urlOverride ?: _settings.value.updateManifestUrl).trim()
        if (targetUrl.isBlank()) {
            _updateStatusText.value = "Enter your GitHub Releases or update.json URL first"
            return
        }
        viewModelScope.launch {
            settingsStore.setUpdateManifestUrl(targetUrl)
            _isCheckingUpdates.value = true
            _updateStatusText.value = ""
            val (code, name) = currentAppVersion()
            when (val res = UpdateChecker.check(targetUrl, code, name)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _availableUpdate.value = res.release
                    _updateStatusText.value = "Update v${res.release.versionName} available"
                    maybeShowAnnouncement(res.release)
                }
                is UpdateCheckResult.UpToDate -> {
                    _availableUpdate.value = null
                    _updateStatusText.value = "Up to date (v${res.currentVersion})"
                    res.release?.let { maybeShowAnnouncement(it) }
                }
                is UpdateCheckResult.Error -> {
                    _updateStatusText.value = res.message
                }
            }
            settingsStore.setLastUpdateCheckMs(System.currentTimeMillis())
            _isCheckingUpdates.value = false
        }
    }

    private fun maybeShowAnnouncement(release: RemoteReleaseInfo) {
        val annId = release.announcementId.trim()
        val annText = release.announcementText.trim()
        if (annText.isNotBlank() && annId != _settings.value.dismissedAnnouncementId) {
            _remoteAnnouncement.value = annId to annText
        }
    }

    fun dismissAnnouncement() {
        val annId = _remoteAnnouncement.value?.first.orEmpty()
        _remoteAnnouncement.value = null
        if (annId.isNotBlank()) {
            viewModelScope.launch { settingsStore.setDismissedAnnouncementId(annId) }
        }
    }

    fun dismissUpdateBanner() {
        _availableUpdate.value = null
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
            appendLine("=== RelayTalk 2.1 Diagnostics ===")
            appendLine("Unit: ${s.displayName} | AccountRole: ${s.accountRole} (${s.nodeId})")
            appendLine("Channel: ${s.channelCode} | ScheduleActive: ${snap.scheduleActive} (${snap.scheduleReasonLabel})")
            appendLine("Internet: ${snap.internetState} (${snap.internetBrokerLabel})")
            appendLine("Nearby Mesh: ${snap.meshState} (${snap.directMeshCount} direct)")
            appendLine("Online (deduped): ${snap.totalOnlinePeers} | Cached: ${snap.allPeers.size}")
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
        if (settings.pocketRelayMode && _authState.value is AuthSessionState.Ready) {
            WalkieForegroundService.start(
                context = app,
                channel = settings.channelCode,
                statusText = radioSnapshot.value.activeRoutingRule,
                holdContinuousLocks = (settings.powerMode == PowerMode.PERFORMANCE && radioSnapshot.value.scheduleActive)
            )
        } else {
            WalkieForegroundService.stop(app)
        }
    }

    override fun onCleared() {
        super.onCleared()
        firebaseAuth.removeAuthStateListener(authStateListener)
        scheduleTickerJob?.cancel()
        cancelCloudJobs()
        if (!_settings.value.pocketRelayMode) {
            relayEngine.stop()
            audioManager.stopPlayback()
        }
    }
}
