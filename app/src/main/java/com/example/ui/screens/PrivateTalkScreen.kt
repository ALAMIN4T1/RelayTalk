package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.VoiceAudioManager
import com.example.core.GeoUtils
import com.example.core.LocationFix
import com.example.core.PeerInfo
import com.example.core.TalkMode
import com.example.data.VoiceClipEntity
import com.example.ui.components.ConnectionBadgePill
import com.example.ui.components.MiniWaveform
import com.example.ui.components.UserAvatar
import com.example.ui.components.dialPhoneNumber
import com.example.ui.components.formatDurationSec
import com.example.ui.components.formatTimeShort
import com.example.ui.theme.RadioTheme

@Composable
fun PrivateTalkScreen(
    peer: PeerInfo,
    myLocation: LocationFix?,
    privateClips: List<VoiceClipEntity>,
    isAdmin: Boolean = false,
    isRecording: Boolean,
    isVolumePttHeld: Boolean,
    volumePttEnabled: Boolean,
    talkMode: TalkMode,
    isInExternalCall: Boolean,
    channelBusyByName: String,
    recordingElapsedMs: Long,
    liveAmplitude: Float,
    isPlaying: Boolean,
    isLiveReceiving: Boolean,
    playingClipId: String?,
    playingProgress: Float,
    onBack: () -> Unit,
    onPttStart: () -> Unit,
    onPttRelease: () -> Unit,
    onToggleLatch: () -> Unit,
    onSelectTalkMode: (TalkMode) -> Unit,
    onRingPeer: () -> Unit,
    onOpenChat: () -> Unit,
    onLocatePeer: () -> Unit,
    onReplayClip: (VoiceClipEntity) -> Unit,
    onStopPlayback: () -> Unit,
    onSendAlarm: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val colors = RadioTheme.colors
    val infinite = rememberInfiniteTransition(label = "private_ptt_pulse")
    val radarScale by infinite.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "private_radar_scale"
    )
    val radarAlpha by infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "private_radar_alpha"
    )

    val isLatch = talkMode == TalkMode.LATCH
    val isBusyLocked = channelBusyByName.isNotBlank() && !isRecording
    val currentTalkMode by rememberUpdatedState(talkMode)
    val currentOnStart by rememberUpdatedState(onPttStart)
    val currentOnRelease by rememberUpdatedState(onPttRelease)
    val currentOnToggleLatch by rememberUpdatedState(onToggleLatch)

    val buttonScale by animateFloatAsState(
        targetValue = if (isRecording) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "private_scale"
    )
    val fillColor by animateColorAsState(
        targetValue = when {
            isInExternalCall -> MaterialTheme.colorScheme.surfaceVariant
            isRecording -> colors.transmit
            isBusyLocked -> colors.gateway
            isPlaying -> colors.mesh
            else -> colors.bridge
        },
        animationSpec = tween(180),
        label = "private_fill"
    )
    val buttonContentTint = if (isInExternalCall) MaterialTheme.colorScheme.onSurfaceVariant else Color.White
    val progress = (recordingElapsedMs.toFloat() / VoiceAudioManager.MAX_DURATION_MS.toFloat()).coerceIn(0f, 1f)

    val distText = if (isAdmin && myLocation != null && peer.hasLocation) {
        GeoUtils.formatDistance(
            GeoUtils.distanceMeters(myLocation.latitude, myLocation.longitude, peer.latitude!!, peer.longitude!!)
        ) + " away"
    } else null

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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("private_call_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.mesh, modifier = Modifier.size(14.dp))
                        Text("PRIVATE DIRECT TALK", style = MaterialTheme.typography.labelMedium, color = colors.mesh)
                    }
                    Text(
                        text = "Only ${peer.displayName} hears this",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (peer.isGpsOffWhileOnline) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFFFF4E5))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "GPS OFF",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB26A00)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                ConnectionBadgePill(peer.connectionBadge)
                if (isAdmin) {
                    IconButton(
                        onClick = onSendAlarm,
                        modifier = Modifier.testTag("private_alarm_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Campaign,
                            contentDescription = "Send Urgent Alarm",
                            tint = Color(0xFFD93025)
                        )
                    }
                }
            }

            // Target Teammate Identity Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp, horizontal = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    UserAvatar(
                        name = peer.displayName,
                        key = peer.nodeId,
                        avatarBase64 = peer.avatarBase64,
                        size = 72.dp,
                        borderColor = if (peer.isOnline) colors.mesh else MaterialTheme.colorScheme.outline
                    )
                    Text(
                        text = peer.displayName,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildString {
                        if (peer.role.isNotBlank()) append("${peer.role} · ")
                        append(peer.statusNote.ifBlank { "Available" })
                        if (distText != null) append(" · $distText")
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    val pathNote = when {
                        peer.isDirectMesh -> "Connected directly nearby (no internet needed)"
                        peer.bridgeGatewayName.isNotBlank() && !peer.peerHasInternet ->
                            "Relayed privately via ${peer.bridgeGatewayName} (Bridge)"
                        peer.viaInternet -> "Connected via encrypted Internet Bridge"
                        else -> "Nearby phones relay silently until delivered"
                    }
                    Text(
                        text = pathNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.bridge,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Quick Action Row: Ring, Chat, Map, Phone Call
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRingPeer,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.gatewaySoft,
                        contentColor = colors.gateway
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("private_ring_button")
                ) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ring", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onOpenChat,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.bridgeSoft,
                        contentColor = colors.bridge
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("private_chat_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chat", maxLines = 1)
                }
                if (isAdmin && peer.hasLocation) {
                    FilledTonalButton(
                        onClick = onLocatePeer,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("private_map_button")
                    ) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Map", maxLines = 1)
                    }
                }
                if (peer.phoneNumber.isNotBlank()) {
                    FilledTonalButton(
                        onClick = { dialPhoneNumber(context, peer.phoneNumber) },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.meshSoft,
                            contentColor = colors.mesh
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("private_dial_button")
                    ) {
                        Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("SIM", maxLines = 1)
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (isLatch) colors.bridgeSoft else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, if (isLatch) colors.bridge else MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable { onSelectTalkMode(if (isLatch) TalkMode.HOLD else TalkMode.LATCH) }
                        .testTag("private_talk_mode_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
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
                            text = if (isLatch) "TAP LATCH MODE" else "HOLD MODE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLatch) colors.bridge else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (volumePttEnabled) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (isVolumePttHeld) colors.transmitSoft else MaterialTheme.colorScheme.surface)
                            .border(
                                1.dp,
                                if (isVolumePttHeld) colors.transmit else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(100.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isVolumePttHeld) "VOL TX" else if (isLatch) "VOL / REMOTE TAP" else "VOL HOLD",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isVolumePttHeld) colors.transmit else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Big Private PTT Button
            Box(
                modifier = Modifier.size(206.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseR = size.minDimension * 0.37f
                    if (!isInExternalCall && (isRecording || isPlaying || isBusyLocked)) {
                        val accent = when {
                            isRecording -> colors.transmit
                            isBusyLocked -> colors.gateway
                            else -> colors.mesh
                        }
                        val boost = if (isRecording) liveAmplitude * 20.dp.toPx() else 8.dp.toPx()
                        drawCircle(accent.copy(alpha = 0.16f), baseR + 12.dp.toPx() + boost, center)
                        drawCircle(accent.copy(alpha = radarAlpha), baseR * radarScale, center, style = Stroke(2.5.dp.toPx()))
                    }
                    drawCircle(fillColor.copy(alpha = 0.3f), baseR + 12.dp.toPx(), center, style = Stroke(4.dp.toPx()))
                    if (isRecording) {
                        val arcR = baseR + 12.dp.toPx()
                        drawArc(
                            color = colors.transmit,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = Offset(center.x - arcR, center.y - arcR),
                            size = Size(arcR * 2f, arcR * 2f),
                            style = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .size(148.dp)
                        .scale(buttonScale)
                        .testTag("private_ptt_hold_button")
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (currentTalkMode == TalkMode.LATCH) {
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
                    shadowElevation = 5.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    isInExternalCall -> Icons.Rounded.Call
                                    isRecording -> Icons.Rounded.GraphicEq
                                    isBusyLocked -> Icons.Rounded.Lock
                                    isPlaying -> Icons.AutoMirrored.Rounded.VolumeUp
                                    isLatch -> Icons.Rounded.TouchApp
                                    else -> Icons.Rounded.Mic
                                },
                                contentDescription = "Private talk button",
                                tint = buttonContentTint,
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = when {
                                    isInExternalCall -> "MUTED\nIN CALL"
                                    isRecording && isLatch -> "TAP STOP\n${recordingElapsedMs / 1000L}.${(recordingElapsedMs % 1000L) / 100L}s"
                                    isRecording -> "LIVE\n${recordingElapsedMs / 1000L}.${(recordingElapsedMs % 1000L) / 100L}s"
                                    isBusyLocked -> "WAIT\nBUSY"
                                    isLiveReceiving -> "LIVE\nHEARING"
                                    isPlaying -> "PLAYING"
                                    isLatch -> "TAP TO\nTALK"
                                    else -> "HOLD TO\nTALK"
                                },
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 16.sp),
                                color = buttonContentTint,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            if (isInExternalCall || isBusyLocked) {
                Text(
                    text = if (isInExternalCall) {
                        "Muted while phone or WhatsApp call is active"
                    } else {
                        "Channel locked — $channelBusyByName is speaking"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isInExternalCall) colors.fault else colors.gateway,
                    textAlign = TextAlign.Center
                )
            }

            // Recent Private Voice Clips
            Text(
                text = "Private Voice History (${privateClips.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(privateClips, key = { it.id }) { clip ->
                    val playing = isPlaying && playingClipId == clip.id
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, if (playing) colors.mesh else MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { if (playing) onStopPlayback() else onReplayClip(clip) },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (playing) colors.meshSoft else MaterialTheme.colorScheme.surfaceContainerHigh)
                            ) {
                                Icon(
                                    imageVector = if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playing) "Stop" else "Play",
                                    tint = if (playing) colors.mesh else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "${if (clip.isOutgoing) "You" else clip.senderName} · ${formatDurationSec(clip.durationMs)} · ${formatTimeShort(clip.timestampMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                MiniWaveform(
                                    bars = clip.waveformBars(),
                                    progress = if (playing) playingProgress else 0f,
                                    activeColor = if (clip.isOutgoing) colors.bridge else colors.mesh,
                                    inactiveColor = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
