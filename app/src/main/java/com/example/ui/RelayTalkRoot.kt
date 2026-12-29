package com.example.ui

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.example.R
import com.example.auth.attemptAutoSignIn
import com.example.auth.findActivity
import com.example.core.IncomingCallAlert
import com.example.core.LocaleManager
import com.example.core.PeerInfo
import com.example.core.ReadinessAction
import com.example.core.ReadinessIssue
import com.example.ui.components.AdminPinnedLinkDialog
import com.example.ui.components.AnnouncementBanner
import com.example.ui.components.InAppPinnedLinkViewer
import com.example.ui.components.SendAlarmDialog
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.components.UrgentAlarmOverlay
import com.example.ui.screens.AccountRegistrationScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.GoogleSignInScreen
import com.example.ui.screens.MapScreen
import com.example.ui.screens.PrivateTalkScreen
import com.example.ui.screens.RadioScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.screens.TeamScreen
import com.example.ui.theme.RadioTheme

private data class NavItem(
    val tab: AppTab,
    val labelRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector,
    val testTag: String
)

private val adminNavItems = listOf(
    NavItem(AppTab.RADIO, R.string.nav_radio, Icons.Rounded.Radio, Icons.Outlined.Radio, "nav_radio"),
    NavItem(AppTab.MAP, R.string.nav_map, Icons.Rounded.Map, Icons.Outlined.Map, "nav_map"),
    NavItem(AppTab.TEAM, R.string.nav_team, Icons.Rounded.Group, Icons.Outlined.Group, "nav_team"),
    NavItem(AppTab.CHAT, R.string.nav_chat, Icons.AutoMirrored.Rounded.Chat, Icons.AutoMirrored.Outlined.Chat, "nav_chat"),
    NavItem(AppTab.SETUP, R.string.nav_console, Icons.Rounded.AdminPanelSettings, Icons.Outlined.AdminPanelSettings, "nav_console")
)

private val crewNavItems = listOf(
    NavItem(AppTab.RADIO, R.string.nav_radio, Icons.Rounded.Radio, Icons.Outlined.Radio, "nav_radio"),
    NavItem(AppTab.CHAT, R.string.nav_chat, Icons.AutoMirrored.Rounded.Chat, Icons.AutoMirrored.Outlined.Chat, "nav_chat"),
    NavItem(AppTab.SETUP, R.string.nav_account, Icons.Rounded.Person, Icons.Outlined.Person, "nav_account")
)

@Composable
fun RelayTalkRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    val colors = RadioTheme.colors
    val scope = rememberCoroutineScope()

    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val activePrivateCallPeerId by viewModel.activePrivateCallPeerId.collectAsStateWithLifecycle()
    val activeChatThreadId by viewModel.activeChatThreadId.collectAsStateWithLifecycle()
    val incomingCallAlert by viewModel.incomingCallAlert.collectAsStateWithLifecycle()
    val focusedPeerId by viewModel.focusedPeerId.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snapshot by viewModel.radioSnapshot.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    val isVolumePttHeld by viewModel.isVolumePttHeld.collectAsStateWithLifecycle()
    val recordingElapsedMs by viewModel.recordingElapsedMs.collectAsStateWithLifecycle()
    val liveAmplitude by viewModel.liveAmplitude.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val isLiveReceiving by viewModel.isLiveReceiving.collectAsStateWithLifecycle()
    val playingClipId by viewModel.playingClipId.collectAsStateWithLifecycle()
    val playingSenderName by viewModel.playingSenderName.collectAsStateWithLifecycle()
    val playingProgress by viewModel.playingProgress.collectAsStateWithLifecycle()
    val lowVolumeWarning by viewModel.lowVolumeWarning.collectAsStateWithLifecycle()
    val recentClips by viewModel.recentClips.collectAsStateWithLifecycle()
    val allChatMessages by viewModel.allChatMessages.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val lastCrash by viewModel.lastCrash.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val needsMicPrompt by viewModel.needsMicPermissionPrompt.collectAsStateWithLifecycle()
    val allMandatoryPermissionsGranted by viewModel.allMandatoryPermissionsGranted.collectAsStateWithLifecycle()
    val showSendAlarmDialog by viewModel.showSendAlarmDialog.collectAsStateWithLifecycle()
    val alarmTargetPeer by viewModel.alarmTargetPeer.collectAsStateWithLifecycle()
    val activePinnedLinkViewer by viewModel.activePinnedLinkViewer.collectAsStateWithLifecycle()
    val showPinnedLinkDialog by viewModel.showPinnedLinkDialog.collectAsStateWithLifecycle()
    val isCheckingUpdates by viewModel.isCheckingUpdates.collectAsStateWithLifecycle()
    val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
    val remoteAnnouncement by viewModel.remoteAnnouncement.collectAsStateWithLifecycle()
    val updateStatusText by viewModel.updateStatusText.collectAsStateWithLifecycle()
    val isMicTesting by viewModel.isMicTesting.collectAsStateWithLifecycle()
    val micTestLevel by viewModel.micTestLevel.collectAsStateWithLifecycle()

    // Preserve Activity/Lifecycle owners across LocaleManager ContextWrapper switch.
    val baseConfiguration = LocalConfiguration.current
    val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current
    val onBackPressedDispatcherOwner = LocalOnBackPressedDispatcherOwner.current
    val viewModelStoreOwner = LocalViewModelStoreOwner.current
    val localizedConfig = remember(settings.languageCode, baseConfiguration) {
        LocaleManager.buildConfiguration(context, settings.languageCode)
    }
    val localizedContext = remember(context, settings.languageCode, baseConfiguration) {
        LocaleManager.wrapContext(context, settings.languageCode)
    }

    val providedValues = buildList {
        add(LocalContext provides localizedContext)
        add(LocalConfiguration provides localizedConfig)
        if (activityResultRegistryOwner != null) {
            add(LocalActivityResultRegistryOwner provides activityResultRegistryOwner)
        }
        if (onBackPressedDispatcherOwner != null) {
            add(LocalOnBackPressedDispatcherOwner provides onBackPressedDispatcherOwner)
        }
        if (viewModelStoreOwner != null) {
            add(LocalViewModelStoreOwner provides viewModelStoreOwner)
        }
    }.toTypedArray()

    // Attempt silent Credential Manager sign-in once when landing unauthenticated.
    val hostActivity = remember(context) { context.findActivity() }
    val credentialManager = remember(hostActivity, context) {
        CredentialManager.create(hostActivity ?: context)
    }
    LaunchedEffect(Unit) {
        if (authState is AuthSessionState.NeedsGoogleSignIn) {
            attemptAutoSignIn(
                context = hostActivity ?: context,
                credentialManager = credentialManager,
                onAuthSuccess = viewModel::onGoogleAuthSuccess,
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onPermissionsResult()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionsResult()
    }

    LaunchedEffect(authState is AuthSessionState.Ready) {
        if (authState is AuthSessionState.Ready) {
            permissionLauncher.launch(viewModel.requiredPermissions())
        }
    }

    LaunchedEffect(needsMicPrompt) {
        if (needsMicPrompt) {
            permissionLauncher.launch(viewModel.requiredPermissions())
            viewModel.consumeMicPermissionPrompt()
        }
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeToast()
    }

    DisposableEffect(settings.keepScreenOn, activity) {
        if (settings.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    CompositionLocalProvider(*providedValues) {
        key(settings.languageCode) {
            when (val auth = authState) {
                AuthSessionState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.bridge)
                    }
                }

                is AuthSessionState.NeedsGoogleSignIn -> {
                    GoogleSignInScreen(
                        languageCode = settings.languageCode,
                        errorText = auth.error,
                        onSelectLanguage = viewModel::setLanguageCode,
                        onAuthSuccess = viewModel::onGoogleAuthSuccess,
                        onAuthError = viewModel::onGoogleAuthError
                    )
                }

                is AuthSessionState.NeedsRegistration -> {
                    AccountRegistrationScreen(
                        email = auth.email,
                        initialName = auth.displayName,
                        languageCode = settings.languageCode,
                        isSubmitting = auth.isSubmitting,
                        errorText = auth.error,
                        onCreateChannel = viewModel::registerCreateChannel,
                        onJoinWithInvite = viewModel::registerJoinWithInvite,
                        onSignOut = { viewModel.signOutAccount(context) }
                    )
                }

                is AuthSessionState.Ready -> {
                    key(auth.uid) {
                        if (!allMandatoryPermissionsGranted) {
                            MandatoryPermissionsGate(
                                onGrantPermissions = { permissionLauncher.launch(viewModel.requiredPermissions()) },
                                onOpenAppSettings = {
                                    runCatching {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        )
                                        context.startActivity(intent)
                                    }
                                }
                            )
                        } else {
                            val isAdmin = auth.role.isAdmin
                            val navItems = if (isAdmin) adminNavItems else crewNavItems
                            val inPrivateCall = activePrivateCallPeerId != null
                            val activePrivatePeer = remember(activePrivateCallPeerId, snapshot.allPeers, incomingCallAlert) {
                                val targetId = activePrivateCallPeerId ?: return@remember null
                                snapshot.allPeers.firstOrNull { it.nodeId == targetId } ?: PeerInfo(
                                    nodeId = targetId,
                                    displayName = incomingCallAlert?.takeIf { it.callerId == targetId }?.callerName ?: "Teammate",
                                    statusNote = "Connecting...",
                                    lastSeenMs = System.currentTimeMillis(),
                                    isOnline = true
                                )
                            }

                            val handleReadinessAction: (ReadinessIssue) -> Unit = { issue ->
                                when (issue.actionType) {
                                    ReadinessAction.REQUEST_PERMISSIONS -> permissionLauncher.launch(viewModel.requiredPermissions())
                                    ReadinessAction.ENABLE_BLUETOOTH -> {
                                        runCatching {
                                            context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                        }.onFailure {
                                            runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                        }
                                    }
                                    ReadinessAction.ENABLE_WIFI -> runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                                    ReadinessAction.ENABLE_LOCATION -> runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                                }
                            }

                            BackHandler(
                                enabled = activePinnedLinkViewer == null && activePrivateCallPeerId == null && activeTab != AppTab.RADIO
                            ) {
                                viewModel.selectTab(AppTab.RADIO)
                            }

                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val useRail = maxWidth >= 600.dp

                                Scaffold(
                                    contentWindowInsets = WindowInsets.safeDrawing,
                                    containerColor = MaterialTheme.colorScheme.background,
                                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                                    bottomBar = {
                                        if (!useRail && !inPrivateCall && activePinnedLinkViewer == null) {
                                            NavigationBar(
                                                containerColor = MaterialTheme.colorScheme.surface,
                                                tonalElevation = 1.dp
                                            ) {
                                                navItems.forEach { item ->
                                                    val selected = activeTab == item.tab
                                                    val label = stringResource(item.labelRes)
                                                    NavigationBarItem(
                                                        selected = selected,
                                                        onClick = { viewModel.selectTab(item.tab) },
                                                        icon = {
                                                            Icon(
                                                                imageVector = if (selected) item.activeIcon else item.inactiveIcon,
                                                                contentDescription = label
                                                            )
                                                        },
                                                        label = { Text(label, maxLines = 1) },
                                                        colors = NavigationBarItemDefaults.colors(
                                                            selectedIconColor = if (isAdmin) colors.gateway else colors.bridge,
                                                            selectedTextColor = if (isAdmin) colors.gateway else colors.bridge,
                                                            indicatorColor = if (isAdmin) colors.gatewaySoft else colors.bridgeSoft,
                                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                        ),
                                                        modifier = Modifier.testTag(item.testTag)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                ) { innerPadding ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(innerPadding)
                                    ) {
                                        if (useRail && !inPrivateCall && activePinnedLinkViewer == null) {
                                            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                                                navItems.forEach { item ->
                                                    val selected = activeTab == item.tab
                                                    val label = stringResource(item.labelRes)
                                                    NavigationRailItem(
                                                        selected = selected,
                                                        onClick = { viewModel.selectTab(item.tab) },
                                                        icon = {
                                                            Icon(
                                                                imageVector = if (selected) item.activeIcon else item.inactiveIcon,
                                                                contentDescription = label
                                                            )
                                                        },
                                                        label = { Text(label, maxLines = 1) },
                                                        colors = NavigationRailItemDefaults.colors(
                                                            selectedIconColor = if (isAdmin) colors.gateway else colors.bridge,
                                                            selectedTextColor = if (isAdmin) colors.gateway else colors.bridge,
                                                            indicatorColor = if (isAdmin) colors.gatewaySoft else colors.bridgeSoft
                                                        ),
                                                        modifier = Modifier.testTag(item.testTag)
                                                    )
                                                }
                                            }
                                        }

                                        Box(modifier = Modifier.weight(1f)) {
                                            if (activePrivatePeer != null) {
                                                val privateClips = remember(recentClips, activePrivatePeer.nodeId) {
                                                    recentClips.filter { it.peerId == activePrivatePeer.nodeId }
                                                }
                                                PrivateTalkScreen(
                                                    peer = activePrivatePeer,
                                                    myLocation = snapshot.myLocation,
                                                    privateClips = privateClips,
                                                    isAdmin = isAdmin,
                                                    isRecording = isRecording,
                                                    isVolumePttHeld = isVolumePttHeld,
                                                    volumePttEnabled = settings.volumePttEnabled,
                                                    talkMode = settings.talkMode,
                                                    isInExternalCall = snapshot.isInExternalCall,
                                                    channelBusyByName = if (snapshot.isChannelBusyByOther && !isRecording) {
                                                        snapshot.activeSpeakerName.ifBlank { "Teammate" }
                                                    } else "",
                                                    recordingElapsedMs = recordingElapsedMs,
                                                    liveAmplitude = liveAmplitude,
                                                    isPlaying = isPlaying,
                                                    isLiveReceiving = isLiveReceiving,
                                                    playingClipId = playingClipId,
                                                    playingProgress = playingProgress,
                                                    onBack = viewModel::closePrivateTalk,
                                                    onPttStart = { viewModel.onPttPressStart(viaVolumeButton = false) },
                                                    onPttRelease = { viewModel.onPttRelease(viaVolumeButton = false) },
                                                    onToggleLatch = { viewModel.onRemoteToggleTalk(viaVolumeButton = false) },
                                                    onSelectTalkMode = viewModel::setTalkMode,
                                                    onRingPeer = { viewModel.ringPeer(activePrivatePeer) },
                                                    onOpenChat = { viewModel.openPrivateChat(activePrivatePeer) },
                                                    onLocatePeer = { viewModel.locateMemberOnMap(activePrivatePeer) },
                                                    onReplayClip = viewModel::replayClip,
                                                    onStopPlayback = viewModel::stopPlayback,
                                                    onSendAlarm = { viewModel.openSendAlarmDialog(activePrivatePeer) }
                                                )
                                            } else {
                                                val effectiveTab = if (!isAdmin && (activeTab == AppTab.MAP || activeTab == AppTab.TEAM)) {
                                                    AppTab.RADIO
                                                } else {
                                                    activeTab
                                                }
                                                AnimatedContent(
                                                    targetState = effectiveTab,
                                                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                                                    label = "tab_switch"
                                                ) { tab ->
                                                    when (tab) {
                                                        AppTab.RADIO -> RadioScreen(
                                                            settings = settings,
                                                            snapshot = snapshot,
                                                            isAdmin = isAdmin,
                                                            isRecording = isRecording,
                                                            isVolumePttHeld = isVolumePttHeld,
                                                            recordingElapsedMs = recordingElapsedMs,
                                                            liveAmplitude = liveAmplitude,
                                                            isPlaying = isPlaying,
                                                            isLiveReceiving = isLiveReceiving,
                                                            playingClipId = playingClipId,
                                                            playingSenderName = playingSenderName,
                                                            playingProgress = playingProgress,
                                                            lowVolumeWarning = lowVolumeWarning,
                                                            lastClip = recentClips.firstOrNull { !it.isPrivate } ?: recentClips.firstOrNull(),
                                                            lastCrash = lastCrash,
                                                            onPttStart = { viewModel.onPttPressStart(viaVolumeButton = false) },
                                                            onPttRelease = { viewModel.onPttRelease(viaVolumeButton = false) },
                                                            onToggleLatch = { viewModel.onRemoteToggleTalk(viaVolumeButton = false) },
                                                            onSelectTalkMode = viewModel::setTalkMode,
                                                            onReplayClip = viewModel::replayClip,
                                                            onStopPlayback = viewModel::stopPlayback,
                                                            onBoostVolume = viewModel::boostVolume,
                                                            onOpenMap = { if (isAdmin) viewModel.selectTab(AppTab.MAP) },
                                                            onOpenTeam = { if (isAdmin) viewModel.selectTab(AppTab.TEAM) },
                                                            onOpenProfile = { viewModel.selectTab(AppTab.SETUP) },
                                                            onReadinessAction = handleReadinessAction,
                                                            onCopyCrash = {
                                                                lastCrash?.let {
                                                                    viewModel.copyToClipboard("RelayTalk Crash", it, "Crash report copied")
                                                                }
                                                            },
                                                            onDismissCrash = viewModel::dismissCrash,
                                                            onSendUrgentAlarm = { viewModel.openSendAlarmDialog(null) },
                                                            onOpenPinnedLink = viewModel::openPinnedLinkViewer,
                                                            onEditPinnedLink = viewModel::showPinnedLinkDialog,
                                                            onOverrideScheduleOn = viewModel::overrideScheduleOn
                                                        )

                                                        AppTab.MAP -> if (isAdmin) {
                                                            MapScreen(
                                                                settings = settings,
                                                                snapshot = snapshot,
                                                                focusedPeerId = focusedPeerId,
                                                                onConsumeFocus = viewModel::consumeFocusedPeer,
                                                                onOpenPrivateTalk = viewModel::openPrivateTalk,
                                                                onOpenPrivateChat = viewModel::openPrivateChat,
                                                                onRefresh = viewModel::refreshRadios,
                                                                onRequestFreshFix = viewModel::requestFreshGpsFix,
                                                                onToggleGpsMode = viewModel::setGpsMode,
                                                                onShareMyGpsPin = { viewModel.shareMyGpsPin() },
                                                                onClearTrail = viewModel::clearGpsTrail,
                                                                onCopyCoords = { coords ->
                                                                    viewModel.copyToClipboard("RelayTalk GPS", coords, "Coordinates copied")
                                                                },
                                                                onRequestPermissions = { permissionLauncher.launch(viewModel.requiredPermissions()) },
                                                                onVisibilityChanged = viewModel::setMapVisible
                                                            )
                                                        }

                                                        AppTab.TEAM -> if (isAdmin) {
                                                            TeamScreen(
                                                                settings = settings,
                                                                snapshot = snapshot,
                                                                onLocatePeer = viewModel::locateMemberOnMap,
                                                                onOpenPrivateTalk = viewModel::openPrivateTalk,
                                                                onOpenPrivateChat = viewModel::openPrivateChat,
                                                                onSendAlarmToPeer = { peer -> viewModel.openSendAlarmDialog(peer) },
                                                                onAdminToggleMutePeer = viewModel::adminToggleMutePeer,
                                                                onEditMyProfile = { viewModel.selectTab(AppTab.SETUP) },
                                                                onCopyInviteCode = {
                                                                    val code = viewModel.generateInviteCode()
                                                                    viewModel.copyToClipboard("RelayTalk Invite", code, "Invite code copied")
                                                                }
                                                            )
                                                        }

                                                        AppTab.CHAT -> ChatScreen(
                                                            peers = snapshot.allPeers,
                                                            activeThreadId = activeChatThreadId,
                                                            allMessages = allChatMessages,
                                                            clips = recentClips,
                                                            logs = logs,
                                                            lastCrash = lastCrash,
                                                            isPlaying = isPlaying,
                                                            playingClipId = playingClipId,
                                                            playingProgress = playingProgress,
                                                            onSelectThread = viewModel::selectChatThread,
                                                            onSendText = viewModel::sendChatText,
                                                            onSendPhoto = viewModel::sendChatPhoto,
                                                            onClearThread = viewModel::clearChatThread,
                                                            onOpenPrivateTalk = viewModel::openPrivateTalk,
                                                            onReplayClip = viewModel::replayClip,
                                                            onStopPlayback = viewModel::stopPlayback,
                                                            onDeleteClip = viewModel::deleteClip,
                                                            onClearAllClips = viewModel::clearAllClips,
                                                            onCopyLogs = {
                                                                viewModel.copyToClipboard(
                                                                    "RelayTalk Diagnostics",
                                                                    viewModel.exportLogs(),
                                                                    "Logs copied to clipboard"
                                                                )
                                                            },
                                                            onClearLogs = viewModel::clearLogs,
                                                            onCopyCrash = {
                                                                lastCrash?.let {
                                                                    viewModel.copyToClipboard("RelayTalk Crash", it, "Crash report copied")
                                                                }
                                                            },
                                                            onDismissCrash = viewModel::dismissCrash
                                                        )

                                                        AppTab.SETUP -> SetupScreen(
                                                            settings = settings,
                                                            snapshot = snapshot,
                                                            isAdmin = isAdmin,
                                                            autoStatusLabel = snapshot.autoStatusLabel,
                                                            onSaveProfile = viewModel::saveProfile,
                                                            onUpdateCloudProfile = viewModel::updateCloudProfile,
                                                            onPickProfilePhoto = viewModel::updateProfilePhoto,
                                                            onClearProfilePhoto = viewModel::clearProfilePhoto,
                                                            onSaveChannel = viewModel::saveChannel,
                                                            onCopyInviteCode = {
                                                                val code = viewModel.generateInviteCode()
                                                                viewModel.copyToClipboard("RelayTalk Invite", code, "Invite code copied")
                                                            },
                                                            onApplyInviteCode = viewModel::applyInviteCode,
                                                            onToggleInternet = viewModel::setInternetEnabled,
                                                            onToggleMesh = viewModel::setMeshEnabled,
                                                            onToggleLan = viewModel::setLanEnabled,
                                                            onOpenHotspotSettings = {
                                                                runCatching {
                                                                    val intent = Intent(Intent.ACTION_MAIN).apply {
                                                                        setClassName("com.android.settings", "com.android.settings.TetherSettings")
                                                                    }
                                                                    context.startActivity(intent)
                                                                }.onFailure {
                                                                    runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                                                                }
                                                            },
                                                            onOpenWifiSettings = {
                                                                runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                                                            },
                                                            onToggleShareLocation = viewModel::setShareLocation,
                                                            onToggleVolumePtt = viewModel::setVolumePttEnabled,
                                                            onToggleRogerBeep = viewModel::setRogerBeep,
                                                            onToggleKeepScreenOn = viewModel::setKeepScreenOn,
                                                            onTogglePocketRelay = viewModel::setPocketRelayMode,
                                                            onToggleAutoPlay = viewModel::setAutoPlayIncoming,
                                                            onSelectTalkMode = viewModel::setTalkMode,
                                                            onSelectMeshRadioMode = viewModel::setMeshRadioMode,
                                                            onAdminToggleMuteAll = viewModel::adminToggleMuteAll,
                                                            onAdminReleaseFloor = viewModel::adminReleaseFloor,
                                                            onSelectTheme = viewModel::setThemeMode,
                                                            currentVersionName = viewModel.currentAppVersion().second,
                                                            isCheckingUpdates = isCheckingUpdates,
                                                            updateStatusText = updateStatusText,
                                                            availableUpdate = availableUpdate,
                                                            isMicTesting = isMicTesting,
                                                            micTestLevel = micTestLevel,
                                                            onSelectPowerMode = viewModel::setPowerMode,
                                                            onSelectLanguage = viewModel::setLanguageCode,
                                                            onCheckUpdates = viewModel::checkForUpdates,
                                                            onVoiceVolumeChange = viewModel::setVoiceVolumePercent,
                                                            onAlarmVolumeChange = viewModel::setAlarmVolumePercent,
                                                            onMicGainChange = viewModel::setMicGain,
                                                            onToggleNoiseSuppression = viewModel::setNoiseSuppression,
                                                            onToggleEchoCancellation = viewModel::setEchoCancellation,
                                                            onToggleSpeakerphone = viewModel::setSpeakerphoneMode,
                                                            onToggleMicTest = viewModel::toggleMicTest,
                                                            onEditPinnedLink = viewModel::showPinnedLinkDialog,
                                                            onUpdateSchedule = viewModel::updateOperatingSchedule,
                                                            onSignOut = { viewModel.signOutAccount(context) }
                                                        )
                                                    }
                                                }
                                            }

                                            // Top Announcement / Update / Incoming Call Banners
                                            Column(
                                                modifier = Modifier
                                                    .align(Alignment.TopCenter)
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                val ann = remoteAnnouncement
                                                AnimatedVisibility(
                                                    visible = ann != null && !inPrivateCall && activePinnedLinkViewer == null,
                                                    enter = slideInVertically { -it } + fadeIn(),
                                                    exit = slideOutVertically { -it } + fadeOut()
                                                ) {
                                                    if (ann != null) {
                                                        AnnouncementBanner(
                                                            text = ann.second,
                                                            onDismiss = viewModel::dismissAnnouncement
                                                        )
                                                    }
                                                }
                                                val upd = availableUpdate
                                                AnimatedVisibility(
                                                    visible = upd != null && !inPrivateCall && activePinnedLinkViewer == null && upd.downloadUrl.isNotBlank(),
                                                    enter = slideInVertically { -it } + fadeIn(),
                                                    exit = slideOutVertically { -it } + fadeOut()
                                                ) {
                                                    if (upd != null) {
                                                        UpdateAvailableBanner(
                                                            release = upd,
                                                            onDownload = {
                                                                runCatching {
                                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(upd.downloadUrl)))
                                                                }
                                                            },
                                                            onDismiss = viewModel::dismissUpdateBanner
                                                        )
                                                    }
                                                }
                                                AnimatedVisibility(
                                                    visible = incomingCallAlert != null && !inPrivateCall && activePinnedLinkViewer == null,
                                                    enter = slideInVertically { -it } + fadeIn(),
                                                    exit = slideOutVertically { -it } + fadeOut()
                                                ) {
                                                    val alert = incomingCallAlert
                                                    if (alert != null) {
                                                        IncomingCallBanner(
                                                            alert = alert,
                                                            onAnswer = { viewModel.answerIncomingCall(alert) },
                                                            onDismiss = viewModel::dismissIncomingCall
                                                        )
                                                    }
                                                }
                                            }

                                            // NOTE: Floating microphone button intentionally removed in v2.1 per user request.

                                            // Full-screen Urgent Dispatch Alarm Overlay (View Pin restricted to Admins only)
                                            val activeAlarm = snapshot.activeAlarm
                                            if (activeAlarm != null) {
                                                val alarmPeer = snapshot.allPeers.firstOrNull { it.nodeId == activeAlarm.senderId }
                                                UrgentAlarmOverlay(
                                                    alarm = activeAlarm,
                                                    onAcknowledge = viewModel::acknowledgeActiveAlarm,
                                                    onSilence = viewModel::silenceActiveAlarm,
                                                    onViewPin = if (isAdmin && alarmPeer?.hasLocation == true) {
                                                        {
                                                            viewModel.silenceActiveAlarm()
                                                            viewModel.locateMemberOnMap(alarmPeer)
                                                        }
                                                    } else null
                                                )
                                            }

                                            if (isAdmin && showSendAlarmDialog) {
                                                SendAlarmDialog(
                                                    targetPeer = alarmTargetPeer,
                                                    onSend = { msg -> viewModel.sendUrgentAlarm(msg, alarmTargetPeer) },
                                                    onDismiss = viewModel::dismissSendAlarmDialog
                                                )
                                            }

                                            if (isAdmin && showPinnedLinkDialog) {
                                                AdminPinnedLinkDialog(
                                                    initial = snapshot.pinnedLink,
                                                    onSave = viewModel::updatePinnedLink,
                                                    onRemove = viewModel::removePinnedLink,
                                                    onDismiss = viewModel::dismissPinnedLinkDialog
                                                )
                                            }
                                        }
                                    }
                                }

                                val openLink = activePinnedLinkViewer
                                if (openLink != null) {
                                    InAppPinnedLinkViewer(
                                        link = openLink,
                                        onClose = viewModel::closePinnedLinkViewer
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IncomingCallBanner(
    alert: IncomingCallAlert,
    onAnswer: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = RadioTheme.colors
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        shadowElevation = 6.dp,
        border = BorderStroke(1.5.dp, colors.mesh),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("incoming_call_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.meshSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = colors.mesh,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${alert.callerName} is ringing you",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Private Talk · ${alert.routeSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mesh,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onAnswer,
                colors = ButtonDefaults.buttonColors(containerColor = colors.mesh),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("incoming_call_answer_button")
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text("Answer", maxLines = 1)
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("incoming_call_dismiss_button")
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss call")
            }
        }
    }
}

@Composable
private fun MandatoryPermissionsGate(
    onGrantPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val colors = RadioTheme.colors
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mandatory_permissions_gate")
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(colors.bridgeSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = colors.bridge,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "Required Permissions Needed",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "RelayTalk requires Microphone, Location, and Nearby Bluetooth / Wi-Fi permissions to work as a live walkie-talkie and relay team audio. Please allow all permissions to continue.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onGrantPermissions,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.bridge),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gate_grant_permissions_button")
                    ) {
                        Text("Allow All Permissions")
                    }
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gate_open_settings_button")
                    ) {
                        Text("Open App Settings")
                    }
                }
            }
        }
    }
}
