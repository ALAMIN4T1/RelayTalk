package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.VoiceAudioManager
import com.example.core.InternetState
import com.example.core.LanState
import com.example.core.MeshState
import com.example.core.RadioSnapshot
import com.example.core.ReadinessIssue
import com.example.core.TalkMode
import com.example.data.AppSettings
import com.example.data.VoiceClipEntity
import com.example.network.LocalLanMeshTransport
import com.example.ui.components.CrashAlertBanner
import com.example.ui.components.LiveBridgeRibbon
import androidx.compose.material.icons.rounded.Campaign
import com.example.core.PowerMode
import com.example.core.PinnedLink
import com.example.ui.components.MiniWaveform
import com.example.ui.components.PinnedLinkBanner
import com.example.ui.components.ReadinessIssueCard
import com.example.ui.components.ScheduleStatusBanner
import com.example.ui.components.StatusPill
import com.example.ui.components.TransportTag
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatDurationSec
import com.example.ui.components.formatTimeShort
import com.example.ui.components.internetBadgeIcon
import com.example.ui.theme.RadioTheme

@Composable
fun RadioScreen(
    settings: AppSettings,
    snapshot: RadioSnapshot,
    isAdmin: Boolean = false,
    isRecording: Boolean,
    isVolumePttHeld: Boolean,
    recordingElapsedMs: Long,
    liveAmplitude: Float,
    isPlaying: Boolean,
    isLiveReceiving: Boolean,
    playingClipId: String?,
    playingSenderName: String?,
    playingProgress: Float,
    lowVolumeWarning: Boolean,
    lastClip: VoiceClipEntity?,
    lastCrash: String?,
    onPttStart: () -> Unit,
    onPttRelease: () -> Unit,
    onToggleLatch: () -> Unit,
    onSelectTalkMode: (TalkMode) -> Unit,
    onReplayClip: (VoiceClipEntity) -> Unit,
    onStopPlayback: () -> Unit,
    onBoostVolume: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenTeam: () -> Unit,
    onOpenProfile: () -> Unit,
    onReadinessAction: (ReadinessIssue) -> Unit,
    onCopyCrash: () -> Unit,
    onDismissCrash: () -> Unit,
    onSendUrgentAlarm: () -> Unit = {},
    onOpenPinnedLink: (PinnedLink) -> Unit = {},
    onEditPinnedLink: () -> Unit = {},
    onOverrideScheduleOn: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    val scroll = rememberScrollState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 620.dp)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Clean Google-style Header with Profile Avatar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "RELAYTALK",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.bridge,
                        letterSpacing = 1.6.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = settings.channelCode,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val modeTag = when (snapshot.powerMode) {
                            PowerMode.PERFORMANCE -> "MAX"
                            PowerMode.BALANCED_ECO -> "ECO"
                            PowerMode.ULTRA_SAVER -> "SAVE"
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.meshSoft)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "v2.1 · $modeTag",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.mesh
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isAdmin) colors.gatewaySoft else colors.bridgeSoft)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (isAdmin) "ADMIN" else "CREW",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isAdmin) colors.gateway else colors.bridge
                            )
                        }
                    }
                }

                // Alarm shortcut (Admin only) + Online count + profile chip
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isAdmin) {
                        Surface(
                            color = Color(0xFFD93025).copy(alpha = 0.12f),
                            shape = RoundedCornerShape(100.dp),
                            border = BorderStroke(1.dp, Color(0xFFD93025).copy(alpha = 0.4f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .clickable(onClick = onSendUrgentAlarm)
                                .testTag("radio_send_alarm_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = stringResource(R.string.alarm_send_title),
                                    tint = Color(0xFFD93025),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.alarm_button),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFD93025),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .then(if (isAdmin) Modifier.clickable(onClick = onOpenTeam) else Modifier)
                            .testTag("online_count_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (snapshot.totalOnlinePeers > 0) colors.mesh
                                        else MaterialTheme.colorScheme.outline
                                    )
                            )
                            Text(
                                text = "${snapshot.totalOnlinePeers}/20",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenProfile)
                            .testTag("header_profile_avatar")
                    ) {
                        UserAvatar(
                            name = settings.displayName,
                            key = settings.nodeId,
                            avatarBase64 = settings.avatarBase64,
                            size = 40.dp,
                            borderColor = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            // Schedule Off-Duty Banner & Admin Pinned Shared Link
            ScheduleStatusBanner(
                scheduleActive = snapshot.scheduleActive,
                reasonLabel = snapshot.scheduleReasonLabel,
                isAdmin = isAdmin,
                onOverrideToggle = onOverrideScheduleOn
            )

            PinnedLinkBanner(
                link = snapshot.pinnedLink,
                isAdmin = isAdmin,
                onOpenInApp = onOpenPinnedLink,
                onEditLink = if (isAdmin) onEditPinnedLink else null
            )

            // Dual Transport Status Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val (netLabel, netAccent, netSoft, netPulse) = when (snapshot.internetState) {
                    InternetState.ONLINE -> StatusQuad(
                        stringResource(R.string.status_internet_on), colors.bridge, colors.bridgeSoft, false
                    )
                    InternetState.CONNECTING -> StatusQuad(
                        stringResource(R.string.status_internet_connecting), colors.gateway, colors.gatewaySoft, true
                    )
                    InternetState.ERROR -> StatusQuad("Net Retry", colors.fault, colors.faultSoft, true)
                    InternetState.OFF -> StatusQuad(
                        stringResource(R.string.status_internet_off),
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        MaterialTheme.colorScheme.surfaceVariant,
                        false
                    )
                }
                StatusPill(
                    label = netLabel,
                    accent = netAccent,
                    container = netSoft,
                    icon = internetBadgeIcon(snapshot.internetState),
                    pulsing = netPulse,
                    modifier = Modifier.weight(1f)
                )

                val (meshLabel, meshAccent, meshSoft, meshPulse) = when (snapshot.meshState) {
                    MeshState.CONNECTED -> StatusQuad(
                        "Mesh · ${snapshot.directMeshCount}", colors.mesh, colors.meshSoft, false
                    )
                    MeshState.SCANNING -> StatusQuad("Mesh Radar", colors.gateway, colors.gatewaySoft, true)
                    MeshState.NEEDS_PERMISSION -> StatusQuad("Needs Perms", colors.fault, colors.faultSoft, false)
                    MeshState.NEEDS_RADIOS -> StatusQuad("Radios Off", colors.warning, colors.warningSoft, false)
                    MeshState.UNAVAILABLE -> StatusQuad(
                        "Mesh N/A", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant, false
                    )
                    MeshState.OFF -> StatusQuad(
                        "Mesh Off", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant, false
                    )
                }
                StatusPill(
                    label = meshLabel,
                    accent = meshAccent,
                    container = meshSoft,
                    icon = Icons.Rounded.Hub,
                    pulsing = meshPulse,
                    modifier = Modifier.weight(1f)
                )
            }

            // High-Range Offline Hotspot / Wi-Fi LAN Strip
            if (settings.lanEnabled) {
                val lanConnected = snapshot.lanState == LanState.CONNECTED
                val lanListening = snapshot.lanState == LanState.LISTENING
                val lanAccent = when {
                    lanConnected -> colors.mesh
                    lanListening -> colors.bridge
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val lanBg = when {
                    lanConnected -> colors.meshSoft
                    lanListening -> colors.bridgeSoft.copy(alpha = 0.65f)
                    else -> MaterialTheme.colorScheme.surface
                }
                val sigQuality = LocalLanMeshTransport.signalLabel(snapshot.lanRssiDbm)
                val lanText = when {
                    lanConnected && snapshot.lanIsHotspotHost ->
                        "Hotspot Host · ${snapshot.lanPeerCount} phone${if (snapshot.lanPeerCount == 1) "" else "s"} linked (Wi-Fi LAN)"
                    lanConnected && snapshot.lanRssiDbm < 0 ->
                        "Wi-Fi LAN · ${snapshot.lanPeerCount} phone${if (snapshot.lanPeerCount == 1) "" else "s"} · ${snapshot.lanRssiDbm} dBm ($sigQuality)"
                    lanConnected ->
                        "Wi-Fi LAN · ${snapshot.lanPeerCount} phone${if (snapshot.lanPeerCount == 1) "" else "s"} linked"
                    lanListening && snapshot.lanIsHotspotHost ->
                        "Hotspot Host ready (${snapshot.lanMyIp}) · Waiting for phones"
                    lanListening && snapshot.lanRssiDbm < 0 ->
                        "Wi-Fi LAN ready · ${snapshot.lanRssiDbm} dBm ($sigQuality)"
                    lanListening ->
                        "Wi-Fi LAN ready · Scanning ${snapshot.lanMyIp}"
                    else ->
                        "Equal Peer Mesh active · Auto Wi-Fi LAN ready (no hotspot needed)"
                }
                Surface(
                    color = lanBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (lanConnected || lanListening) lanAccent.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenProfile)
                        .testTag("radio_lan_status_strip")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (snapshot.lanIsHotspotHost) Icons.Rounded.WifiTethering else Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = lanAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = lanText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (lanConnected || lanListening) lanAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Crash Alert if previous launch crashed
            AnimatedVisibility(visible = lastCrash != null) {
                if (lastCrash != null) {
                    CrashAlertBanner(
                        crashReport = lastCrash,
                        onCopy = onCopyCrash,
                        onDismiss = onDismissCrash
                    )
                }
            }

            // Live 3-node Bridge Ribbon (#3 Offline <-> #1 Bridge <-> #2 Internet)
            LiveBridgeRibbon(
                snapshot = snapshot,
                unitName = settings.displayName,
                onClick = { if (isAdmin) onOpenMap() }
            )

            // Actionable Readiness Banner
            val topIssue = snapshot.readinessIssues.firstOrNull()
            AnimatedVisibility(visible = topIssue != null) {
                if (topIssue != null) {
                    ReadinessIssueCard(issue = topIssue, onAction = { onReadinessAction(topIssue) })
                }
            }

            // External Call Auto-Mute Banner (Cellular / WhatsApp / VoIP)
            AnimatedVisibility(visible = snapshot.isInExternalCall) {
                Surface(
                    color = colors.faultSoft,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, colors.fault.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("in_call_muted_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Call, contentDescription = null, tint = colors.fault, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Phone or WhatsApp call active — RelayTalk audio is muted until your call ends.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fault
                        )
                    }
                }
            }

            // Admin Mute / Priority Banner
            AnimatedVisibility(visible = snapshot.isTxBlockedByAdmin || snapshot.activeSpeakerIsAdmin) {
                Surface(
                    color = colors.gatewaySoft,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, colors.gateway.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_status_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.gateway, modifier = Modifier.size(18.dp))
                        Text(
                            text = when {
                                snapshot.isChannelMutedByAdmin -> "Channel quieted by Group Admin — listening only"
                                snapshot.isMutedByAdmin -> "Your mic is muted by Group Admin"
                                snapshot.activeSpeakerIsAdmin -> "Admin priority live: ${snapshot.activeSpeakerName}"
                                else -> snapshot.adminNotice
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.gateway
                        )
                    }
                }
            }

            // Low volume nudge
            AnimatedVisibility(visible = lowVolumeWarning) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.VolumeDown, contentDescription = null, tint = colors.gateway, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Media volume is low — raise it so you hear teammates clearly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onBoostVolume,
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.bridge),
                            modifier = Modifier.testTag("boost_volume_button")
                        ) {
                            Text("Raise")
                        }
                    }
                }
            }

            // Hardware Volume Button & Always-On Auto-Play Indicators
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (settings.volumePttEnabled) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(
                                if (isVolumePttHeld) colors.transmitSoft
                                else MaterialTheme.colorScheme.surface
                            )
                            .border(
                                1.dp,
                                if (isVolumePttHeld) colors.transmit else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(100.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isVolumePttHeld) colors.transmit else colors.bridge)
                        )
                        Text(
                            text = if (isVolumePttHeld) "VOL TX LIVE" else "VOL PTT READY",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isVolumePttHeld) colors.transmit else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (settings.autoPlayIncoming) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (isLiveReceiving) colors.meshSoft else MaterialTheme.colorScheme.surface)
                            .border(
                                1.dp,
                                if (isLiveReceiving) colors.mesh else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(100.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.mesh)
                        )
                        Text(
                            text = if (isLiveReceiving) "LIVE AUTO-PLAY" else "AUTO-PLAY ON",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.mesh
                        )
                    }
                }
            }

            // Automatic Status + Talk Mode Controls Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Automatic read-only availability status pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(100.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("auto_status_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    snapshot.isInExternalCall -> colors.fault
                                    isRecording -> colors.transmit
                                    snapshot.totalOnlinePeers > 0 || snapshot.internetState == InternetState.ONLINE -> colors.mesh
                                    else -> colors.gateway
                                }
                            )
                    )
                    Text(
                        text = snapshot.autoStatusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                // Quick Hold vs Tap-Latch Mode Toggle
                val isLatch = settings.talkMode == TalkMode.LATCH
                Surface(
                    color = if (isLatch) colors.bridgeSoft else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, if (isLatch) colors.bridge else MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable {
                            onSelectTalkMode(if (isLatch) TalkMode.HOLD else TalkMode.LATCH)
                        }
                        .testTag("talk_mode_toggle_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isLatch) Icons.Rounded.TouchApp else Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = if (isLatch) colors.bridge else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isLatch) "TAP LATCH" else "HOLD MODE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLatch) colors.bridge else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Clean Hero Push-to-Talk Dial
            PushToTalkDial(
                talkMode = settings.talkMode,
                isRecording = isRecording,
                recordingElapsedMs = recordingElapsedMs,
                liveAmplitude = liveAmplitude,
                isPlaying = isPlaying,
                isLiveReceiving = isLiveReceiving,
                playingSenderName = playingSenderName,
                isInExternalCall = snapshot.isInExternalCall,
                isTxBlockedByAdmin = snapshot.isTxBlockedByAdmin,
                isGroupAdmin = snapshot.isGroupAdmin,
                channelBusyByName = if (snapshot.isChannelBusyByOther && !isRecording) {
                    snapshot.activeSpeakerName.ifBlank { "Teammate" }
                } else "",
                hasAnyLink = snapshot.hasOfflineLink || snapshot.internetState == InternetState.ONLINE,
                onStart = onPttStart,
                onRelease = onPttRelease,
                onToggleLatch = onToggleLatch,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            // Quick Replay Last Clip Card
            if (lastClip != null) {
                val clipIsPlaying = isPlaying && playingClipId == lastClip.id
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onReplayClip(lastClip) }
                        .testTag("last_clip_card"),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(
                        1.dp,
                        if (clipIsPlaying) colors.mesh else MaterialTheme.colorScheme.outline
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IconButton(
                            onClick = { if (clipIsPlaying) onStopPlayback() else onReplayClip(lastClip) },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (clipIsPlaying) colors.meshSoft
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .testTag("last_clip_play_button")
                        ) {
                            Icon(
                                imageVector = if (clipIsPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = if (clipIsPlaying) {
                                    stringResource(R.string.cd_stop_playback)
                                } else {
                                    stringResource(R.string.cd_replay_clip)
                                },
                                tint = if (clipIsPlaying) colors.mesh else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (lastClip.isOutgoing) "Last sent · You" else lastClip.senderName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                TransportTag(lastClip.transportKind)
                            }
                            MiniWaveform(
                                bars = lastClip.waveformBars(),
                                progress = if (clipIsPlaying) playingProgress else 0f,
                                activeColor = colors.mesh,
                                inactiveColor = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${formatTimeShort(lastClip.timestampMs)} · ${formatDurationSec(lastClip.durationMs)} · ${lastClip.routeSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Telemetry Counters Strip
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    MetricItem("TX SENT", "${snapshot.sentCount}", colors.bridge)
                    MetricItem("RX HEARD", "${snapshot.receivedCount}", colors.mesh)
                    MetricItem("BRIDGED", "${snapshot.relayedCount}", colors.gateway)
                }
            }
        }
    }
}

@Composable
private fun PushToTalkDial(
    talkMode: TalkMode,
    isRecording: Boolean,
    recordingElapsedMs: Long,
    liveAmplitude: Float,
    isPlaying: Boolean,
    isLiveReceiving: Boolean,
    playingSenderName: String?,
    isInExternalCall: Boolean,
    isTxBlockedByAdmin: Boolean,
    isGroupAdmin: Boolean,
    channelBusyByName: String,
    hasAnyLink: Boolean,
    onStart: () -> Unit,
    onRelease: () -> Unit,
    onToggleLatch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    val isLatch = talkMode == TalkMode.LATCH
    val isBusyLocked = channelBusyByName.isNotBlank() && !isRecording && !isGroupAdmin
    val canAdminOverride = channelBusyByName.isNotBlank() && !isRecording && isGroupAdmin
    val isLockedOut = isInExternalCall || isTxBlockedByAdmin
    val currentTalkMode by rememberUpdatedState(talkMode)
    val currentOnStart by rememberUpdatedState(onStart)
    val currentOnRelease by rememberUpdatedState(onRelease)
    val currentOnToggleLatch by rememberUpdatedState(onToggleLatch)

    val infinite = rememberInfiniteTransition(label = "ptt_radar")
    val radarScale by infinite.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_scale"
    )
    val radarAlpha by infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_alpha"
    )

    val buttonScale by animateFloatAsState(
        targetValue = if (isRecording) 0.94f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "ptt_scale"
    )
    val fillColor by animateColorAsState(
        targetValue = when {
            isLockedOut -> MaterialTheme.colorScheme.surfaceVariant
            isRecording -> colors.transmit
            canAdminOverride -> colors.transmit
            isBusyLocked -> colors.gateway
            isPlaying -> colors.mesh
            hasAnyLink -> colors.bridge
            else -> MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(180),
        label = "ptt_fill"
    )
    val contentTint = when {
        isLockedOut -> MaterialTheme.colorScheme.onSurfaceVariant
        isRecording || canAdminOverride || isBusyLocked || isPlaying || hasAnyLink -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    val ringColor = when {
        isLockedOut -> MaterialTheme.colorScheme.outline
        isRecording || canAdminOverride -> colors.transmit
        isBusyLocked -> colors.gateway
        isPlaying -> colors.mesh
        hasAnyLink -> colors.bridge.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outline
    }
    val progress = (recordingElapsedMs.toFloat() / VoiceAudioManager.MAX_DURATION_MS.toFloat()).coerceIn(0f, 1f)
    val pttCd = stringResource(R.string.cd_ptt_button)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(226.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseR = size.minDimension * 0.38f

                if (!isInExternalCall && (isRecording || isPlaying || isBusyLocked)) {
                    val activeAccent = when {
                        isRecording -> colors.transmit
                        isBusyLocked -> colors.gateway
                        else -> colors.mesh
                    }
                    val boost = if (isRecording) liveAmplitude * 24.dp.toPx() else 8.dp.toPx()
                    drawCircle(
                        color = activeAccent.copy(alpha = 0.16f),
                        radius = baseR + 12.dp.toPx() + boost,
                        center = center
                    )
                    drawCircle(
                        color = activeAccent.copy(alpha = radarAlpha),
                        radius = baseR * radarScale,
                        center = center,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }

                drawCircle(
                    color = ringColor.copy(alpha = 0.35f),
                    radius = baseR + 12.dp.toPx(),
                    center = center,
                    style = Stroke(width = 5.dp.toPx())
                )

                if (isRecording) {
                    val arcR = baseR + 12.dp.toPx()
                    drawArc(
                        color = colors.transmit,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        topLeft = Offset(center.x - arcR, center.y - arcR),
                        size = Size(arcR * 2f, arcR * 2f),
                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .size(164.dp)
                    .scale(buttonScale)
                    .semantics { contentDescription = pttCd }
                    .testTag("ptt_hold_button")
                    .pointerInput(Unit) {
                        // Raw pointer tracking avoids touch-slop cancellation when a thumb shifts slightly.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (currentTalkMode == TalkMode.LATCH) {
                                // Wait for finger lift, then toggle TX on/off
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val tracked = event.changes.firstOrNull { it.id == down.id }
                                    if (tracked == null || !tracked.pressed) break
                                }
                                currentOnToggleLatch()
                            } else {
                                currentOnStart()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val tracked = event.changes.firstOrNull { it.id == down.id }
                                    if (tracked == null || !tracked.pressed) break
                                }
                                currentOnRelease()
                            }
                        }
                    },
                shape = CircleShape,
                color = fillColor,
                shadowElevation = if (isRecording) 8.dp else 4.dp,
                border = BorderStroke(
                    width = if (hasAnyLink || isRecording || isPlaying || isBusyLocked) 0.dp else 2.dp,
                    color = MaterialTheme.colorScheme.outline
                )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isInExternalCall -> Icons.Rounded.Call
                                isTxBlockedByAdmin -> Icons.Rounded.Lock
                                isRecording -> Icons.Rounded.GraphicEq
                                canAdminOverride -> Icons.Rounded.Mic
                                isBusyLocked -> Icons.Rounded.Lock
                                isPlaying -> Icons.AutoMirrored.Rounded.VolumeUp
                                isLatch -> Icons.Rounded.TouchApp
                                else -> Icons.Rounded.Mic
                            },
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = when {
                                isInExternalCall -> "MUTED\nIN CALL"
                                isTxBlockedByAdmin -> "MUTED\nBY ADMIN"
                                isRecording && isLatch -> "TAP STOP\n${recordingElapsedMs / 1000L}.${(recordingElapsedMs % 1000L) / 100L}s"
                                isRecording -> "LIVE\n${recordingElapsedMs / 1000L}.${(recordingElapsedMs % 1000L) / 100L}s"
                                canAdminOverride -> "ADMIN\nOVERRIDE"
                                isBusyLocked -> "WAIT\nBUSY"
                                isLiveReceiving -> "LIVE\nHEARING"
                                isPlaying -> "PLAYING"
                                isLatch -> "TAP TO\nTALK"
                                else -> "HOLD TO\nTALK"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, lineHeight = 18.sp),
                            color = contentTint,
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Text(
            text = when {
                isInExternalCall -> "Audio paused during cellular or WhatsApp call"
                isTxBlockedByAdmin -> "Group Admin muted transmit — you still hear everything live"
                isRecording && isLatch -> "Locked live — tap button or press remote/volume to stop"
                isRecording -> "Live streaming now · Slide thumb freely while holding"
                canAdminOverride -> "Tap/hold to interrupt $channelBusyByName with Admin priority"
                isBusyLocked -> "Channel locked — $channelBusyByName is speaking"
                isLiveReceiving -> "Live voice from ${playingSenderName ?: "teammate"}"
                isPlaying -> "Playing voice from ${playingSenderName ?: "teammate"}"
                isLatch -> "One tap or remote press locks mic ON until pressed again"
                hasAnyLink -> "Equal Peer Mesh · Every phone relays automatically"
                else -> "Waiting for nearby peers or internet · Auto-play ready"
            },
            style = MaterialTheme.typography.bodySmall,
            color = when {
                isInExternalCall -> colors.fault
                isTxBlockedByAdmin -> colors.gateway
                isRecording || canAdminOverride -> colors.transmit
                isBusyLocked -> colors.gateway
                isPlaying -> colors.mesh
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun MetricItem(label: String, value: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.titleLarge, color = accent)
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class StatusQuad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
