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
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.core.MeshState
import com.example.core.RadioSnapshot
import com.example.core.ReadinessIssue
import com.example.data.AppSettings
import com.example.data.VoiceClipEntity
import com.example.ui.components.CrashAlertBanner
import com.example.ui.components.LiveBridgeRibbon
import com.example.ui.components.MiniWaveform
import com.example.ui.components.ReadinessIssueCard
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
    onPttCancel: () -> Unit,
    onReplayClip: (VoiceClipEntity) -> Unit,
    onStopPlayback: () -> Unit,
    onBoostVolume: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenTeam: () -> Unit,
    onOpenProfile: () -> Unit,
    onReadinessAction: (ReadinessIssue) -> Unit,
    onCopyCrash: () -> Unit,
    onDismissCrash: () -> Unit,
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.meshSoft)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "E2E · 7 HOPS",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.mesh
                            )
                        }
                    }
                }

                // Online count + profile chip
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .clickable(onClick = onOpenTeam)
                            .testTag("online_count_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                onClick = onOpenMap
            )

            // Actionable Readiness Banner
            val topIssue = snapshot.readinessIssues.firstOrNull()
            AnimatedVisibility(visible = topIssue != null) {
                if (topIssue != null) {
                    ReadinessIssueCard(issue = topIssue, onAction = { onReadinessAction(topIssue) })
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

            // Clean Hero Push-to-Talk Dial
            PushToTalkDial(
                isRecording = isRecording,
                recordingElapsedMs = recordingElapsedMs,
                liveAmplitude = liveAmplitude,
                isPlaying = isPlaying,
                isLiveReceiving = isLiveReceiving,
                playingSenderName = playingSenderName,
                hasAnyLink = snapshot.directMeshCount > 0 || snapshot.internetState == InternetState.ONLINE,
                onStart = onPttStart,
                onRelease = onPttRelease,
                onCancel = onPttCancel,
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
    isRecording: Boolean,
    recordingElapsedMs: Long,
    liveAmplitude: Float,
    isPlaying: Boolean,
    isLiveReceiving: Boolean,
    playingSenderName: String?,
    hasAnyLink: Boolean,
    onStart: () -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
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
            isRecording -> colors.transmit
            isPlaying -> colors.mesh
            hasAnyLink -> colors.bridge
            else -> MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(180),
        label = "ptt_fill"
    )
    val contentTint = when {
        isRecording || isPlaying || hasAnyLink -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    val ringColor = when {
        isRecording -> colors.transmit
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

                if (isRecording || isPlaying) {
                    val activeAccent = if (isRecording) colors.transmit else colors.mesh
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
                        detectTapGestures(
                            onPress = {
                                onStart()
                                val released = tryAwaitRelease()
                                if (released) onRelease() else onCancel()
                            }
                        )
                    },
                shape = CircleShape,
                color = fillColor,
                shadowElevation = if (isRecording) 8.dp else 4.dp,
                border = BorderStroke(
                    width = if (hasAnyLink || isRecording || isPlaying) 0.dp else 2.dp,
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
                                isRecording -> Icons.Rounded.GraphicEq
                                isPlaying -> Icons.AutoMirrored.Rounded.VolumeUp
                                else -> Icons.Rounded.Mic
                            },
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = when {
                                isRecording -> "LIVE\n${recordingElapsedMs / 1000L}.${(recordingElapsedMs % 1000L) / 100L}s"
                                isLiveReceiving -> "LIVE\nHEARING"
                                isPlaying -> "PLAYING"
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
                isRecording -> "Live streaming now · Teammates hear you instantly"
                isLiveReceiving -> "Live voice from ${playingSenderName ?: "teammate"}"
                isPlaying -> "Playing voice from ${playingSenderName ?: "teammate"}"
                hasAnyLink -> "Always-on live auto-play · Nearby & internet ready"
                else -> "Hold to talk live · Waiting for nearby or internet link"
            },
            style = MaterialTheme.typography.bodySmall,
            color = when {
                isRecording -> colors.transmit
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
