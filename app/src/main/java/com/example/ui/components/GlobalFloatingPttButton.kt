package com.example.ui.components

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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.RadioSnapshot
import com.example.core.TalkMode
import com.example.ui.AppTab
import com.example.ui.theme.RadioTheme
import kotlin.math.roundToInt

/**
 * Always-visible, draggable global floating action button that stays pinned over every screen
 * in RelayTalk so users can push-to-talk, share a live GPS pin, or jump tabs instantly.
 */
@Composable
fun GlobalFloatingPttOverlay(
    snapshot: RadioSnapshot,
    activeTab: AppTab,
    isRecording: Boolean,
    liveAmplitude: Float,
    talkMode: TalkMode,
    inPrivateCall: Boolean,
    onPttStart: () -> Unit,
    onPttRelease: () -> Unit,
    onToggleLatch: () -> Unit,
    onShareGpsPin: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenRadio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    val density = LocalDensity.current
    var expanded by remember { mutableStateOf(false) }

    val latestTalkMode by rememberUpdatedState(talkMode)
    val latestOnStart by rememberUpdatedState(onPttStart)
    val latestOnRelease by rememberUpdatedState(onPttRelease)
    val latestOnToggle by rememberUpdatedState(onToggleLatch)

    // Keep state in normalized fractions so window resizes / foldables keep the FAB on-screen
    var dockRight by remember { mutableStateOf(true) }
    var yFraction by remember { mutableFloatStateOf(0.84f) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }

    val blockedByCall = snapshot.isInExternalCall
    val blockedByAdmin = snapshot.isTxBlockedByAdmin
    val busyByOther = snapshot.isChannelBusyByOther && !isRecording
    val canAdminOverride = busyByOther && snapshot.isGroupAdmin

    val fabColor by animateColorAsState(
        targetValue = when {
            isRecording -> colors.transmit
            blockedByCall -> MaterialTheme.colorScheme.surfaceContainerHighest
            blockedByAdmin -> colors.fault
            canAdminOverride -> colors.gateway
            busyByOther -> colors.warning
            else -> colors.bridge
        },
        label = "global_fab_color"
    )

    val fabContentColor = if (blockedByCall && !isRecording) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color.White
    }

    val infinite = rememberInfiniteTransition(label = "global_fab_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "global_fab_ring"
    )
    val ampScale by animateFloatAsState(
        targetValue = if (isRecording) (1f + liveAmplitude * 0.34f).coerceAtMost(1.38f) else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "global_fab_amp"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val marginPx = with(density) { 14.dp.toPx() }
        val fabSizePx = with(density) { 60.dp.toPx() }
        val topMinPx = with(density) { 72.dp.toPx() }
        val bottomMaxPx = (constraints.maxHeight - fabSizePx - with(density) { 18.dp.toPx() }).coerceAtLeast(topMinPx)
        val leftX = marginPx
        val rightX = (constraints.maxWidth - fabSizePx - marginPx).coerceAtLeast(marginPx)

        val baseX = if (dockRight) rightX else leftX
        val baseY = (topMinPx + (bottomMaxPx - topMinPx) * yFraction).coerceIn(topMinPx, bottomMaxPx)

        val currentX = (baseX + dragOffsetX).coerceIn(leftX, rightX)
        val currentY = (baseY + dragOffsetY).coerceIn(topMinPx, bottomMaxPx)

        // Expanded scrim tap-to-close only when quick menu is open
        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = null,
                        indication = null
                    ) { expanded = false }
            )
        }

        val horizontalAlign = if (dockRight) Alignment.End else Alignment.Start
        val columnWidthPx = with(density) { 180.dp.toPx() }
        val anchorX = if (dockRight) {
            (currentX + fabSizePx - columnWidthPx).roundToInt()
        } else {
            currentX.roundToInt()
        }
        // Position menu upward from the FAB anchor
        val menuHeightPx = with(density) { if (expanded) 286.dp.toPx() else 120.dp.toPx() }
        val topOffsetY = (currentY + fabSizePx - menuHeightPx).coerceAtLeast(with(density) { 8.dp.toPx() }).roundToInt()

        Column(
            modifier = Modifier
                .offset { IntOffset(anchorX, topOffsetY) }
                .size(width = 180.dp, height = if (expanded) 286.dp else 120.dp),
            horizontalAlignment = horizontalAlign,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)
        ) {
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.85f),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f)
            ) {
                Column(
                    horizontalAlignment = horizontalAlign,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlobalFabActionChip(
                        icon = Icons.Rounded.MyLocation,
                        label = "Share GPS",
                        accent = colors.mesh,
                        onClick = {
                            expanded = false
                            onShareGpsPin()
                        },
                        testTag = "global_fab_share_gps"
                    )
                    if (activeTab != AppTab.MAP || inPrivateCall) {
                        GlobalFabActionChip(
                            icon = Icons.Rounded.Map,
                            label = "Live Map",
                            accent = colors.bridge,
                            onClick = {
                                expanded = false
                                onOpenMap()
                            },
                            testTag = "global_fab_open_map"
                        )
                    }
                    if (activeTab != AppTab.RADIO || inPrivateCall) {
                        GlobalFabActionChip(
                            icon = Icons.Rounded.Radio,
                            label = "Radio",
                            accent = colors.gateway,
                            onClick = {
                                expanded = false
                                onOpenRadio()
                            },
                            testTag = "global_fab_open_radio"
                        )
                    }
                }
            }

            // Mini quick-menu / drag handle pill (48dp touch target)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .size(48.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = {
                                isDragging = true
                                expanded = false
                            },
                            onDragEnd = {
                                isDragging = false
                                val finalX = (baseX + dragOffsetX).coerceIn(leftX, rightX)
                                val finalY = (baseY + dragOffsetY).coerceIn(topMinPx, bottomMaxPx)
                                dockRight = finalX >= (leftX + rightX) / 2f
                                yFraction = if (bottomMaxPx > topMinPx) {
                                    ((finalY - topMinPx) / (bottomMaxPx - topMinPx)).coerceIn(0f, 1f)
                                } else 0.8f
                                dragOffsetX = 0f
                                dragOffsetY = 0f
                            },
                            onDragCancel = {
                                isDragging = false
                                dragOffsetX = 0f
                                dragOffsetY = 0f
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            dragOffsetX += dragAmount.x
                            dragOffsetY += dragAmount.y
                        }
                    }
                    .clip(CircleShape)
                    .clickable { expanded = !expanded }
                    .testTag("global_fab_menu_toggle")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.Close else Icons.Rounded.Add,
                        contentDescription = if (expanded) "Close quick actions" else "Open quick actions or drag to reposition",
                        tint = if (expanded) colors.bridge else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Primary Persistent Floating PTT Button (60dp)
            Box(
                modifier = Modifier.size(60.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .scale(pulse * (0.94f + (ampScale - 1f) * 0.45f))
                            .clip(CircleShape)
                            .background(colors.transmit.copy(alpha = 0.24f))
                    )
                }

                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .scale(if (isDragging) 1.06f else if (isRecording) 1.04f else 1f)
                        .shadow(elevation = if (isRecording) 10.dp else 6.dp, shape = CircleShape)
                        .clip(CircleShape)
                        .background(fabColor)
                        .border(
                            width = 2.dp,
                            color = Color.White.copy(alpha = if (isRecording) 0.9f else 0.45f),
                            shape = CircleShape
                        )
                        .semantics {
                            contentDescription = when {
                                isRecording -> "Stop live talking"
                                blockedByCall -> "Muted during external call"
                                blockedByAdmin -> "Muted by Group Admin"
                                talkMode == TalkMode.LATCH -> "Tap to talk live"
                                else -> "Hold to talk live"
                            }
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                if (latestTalkMode == TalkMode.LATCH) {
                                    // Wait for finger up then toggle
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.changes.none { it.pressed }) break
                                    }
                                    latestOnToggle()
                                } else {
                                    // Drift-proof hold: stays active even if thumb moves slightly
                                    latestOnStart()
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.changes.none { it.pressed }) break
                                    }
                                    latestOnRelease()
                                }
                            }
                        }
                        .testTag("global_ptt_fab"),
                    contentAlignment = Alignment.Center
                ) {
                    val icon = when {
                        isRecording -> Icons.Rounded.Stop
                        blockedByCall -> Icons.Rounded.PhoneDisabled
                        blockedByAdmin -> Icons.Rounded.Lock
                        busyByOther && !canAdminOverride -> Icons.Rounded.MicOff
                        else -> Icons.Rounded.Mic
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = fabContentColor,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = when {
                                isRecording -> "LIVE"
                                canAdminOverride -> "OVR"
                                blockedByCall -> "CALL"
                                blockedByAdmin -> "LOCK"
                                busyByOther -> "BUSY"
                                talkMode == TalkMode.LATCH -> "TAP"
                                else -> "PTT"
                            },
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = fabContentColor,
                            letterSpacing = 0.6.sp,
                            lineHeight = 9.sp
                        )
                    }
                }

                // Online peer count badge when idle
                if (!isRecording && snapshot.totalOnlinePeers > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = (-2).dp)
                            .clip(CircleShape)
                            .background(colors.mesh)
                            .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = snapshot.totalOnlinePeers.toString(),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            lineHeight = 10.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalFabActionChip(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(100.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}
