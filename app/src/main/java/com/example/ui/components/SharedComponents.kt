package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.ConnectionBadge
import com.example.core.InternetState
import com.example.core.MeshState
import com.example.core.RadioSnapshot
import com.example.core.ReadinessIssue
import com.example.data.AvatarUtils
import com.example.ui.theme.RadioTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun UserAvatar(
    name: String,
    key: String,
    avatarBase64: String,
    size: Dp = 44.dp,
    borderColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(avatarBase64) { AvatarUtils.decodeBase64(avatarBase64) }
    val bgColor = remember(key) { Color(AvatarUtils.colorArgbForKey(key)) }
    val initials = remember(name) { AvatarUtils.initials(name) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .then(
                if (borderColor != null) Modifier.border(2.dp, borderColor, CircleShape)
                else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initials,
                style = if (size >= 56.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun ConnectionBadgePill(badge: ConnectionBadge, modifier: Modifier = Modifier) {
    val colors = RadioTheme.colors
    val (text, fg, bg) = when (badge) {
        ConnectionBadge.DIRECT_MESH -> Triple("DIRECT", colors.mesh, colors.meshSoft)
        ConnectionBadge.MESH_RELAY -> Triple("RELAY", colors.mesh, colors.meshSoft)
        ConnectionBadge.BRIDGED -> Triple("BRIDGED", colors.gateway, colors.gatewaySoft)
        ConnectionBadge.INTERNET -> Triple("INTERNET", colors.bridge, colors.bridgeSoft)
        ConnectionBadge.OFFLINE -> Triple(
            "OFFLINE",
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceVariant
        )
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    accent: Color,
    container: Color,
    icon: ImageVector,
    pulsing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "pill_pulse")
    val dotAlpha by infinite.animateFloat(
        initialValue = if (pulsing) 0.35f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_alpha"
    )

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(container)
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(100.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = dotAlpha))
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun LiveBridgeRibbon(
    snapshot: RadioSnapshot,
    unitName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    val meshActive = snapshot.directMeshCount > 0
    val meshScanning = snapshot.meshState == MeshState.SCANNING
    val netOnline = snapshot.internetState == InternetState.ONLINE
    val netConnecting = snapshot.internetState == InternetState.CONNECTING

    val meshColor = when {
        meshActive -> colors.mesh
        meshScanning -> colors.gateway
        else -> MaterialTheme.colorScheme.outline
    }
    val netColor = when {
        netOnline -> colors.bridge
        netConnecting -> colors.gateway
        else -> MaterialTheme.colorScheme.outline
    }
    val hubAccent = when {
        snapshot.isBridgeActive -> colors.gateway
        snapshot.activeGatewayName.isNotBlank() -> colors.mesh
        netOnline -> colors.bridge
        else -> MaterialTheme.colorScheme.outline
    }

    val infinite = rememberInfiniteTransition(label = "bridge_flow")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 28f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Restart
        ),
        label = "dash_phase"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("bridge_ribbon_card"),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = 1.dp,
            color = if (snapshot.isBridgeActive) colors.gateway.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RibbonNode(
                    icon = Icons.Rounded.Hub,
                    title = "${snapshot.directMeshCount} Nearby",
                    subtitle = when {
                        meshActive -> "Offline Mesh"
                        meshScanning -> "Scanning"
                        else -> "Paused"
                    },
                    accent = meshColor,
                    soft = if (meshActive) colors.meshSoft else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                )

                Canvas(
                    modifier = Modifier
                        .width(28.dp)
                        .height(14.dp)
                ) {
                    drawLine(
                        color = meshColor.copy(alpha = if (meshActive || meshScanning) 0.95f else 0.35f),
                        start = Offset(2f, size.height / 2f),
                        end = Offset(size.width - 2f, size.height / 2f),
                        strokeWidth = 2.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(9f, 7f),
                            if (meshActive || meshScanning) -phase else 0f
                        )
                    )
                }

                // Center Hub: YOU (labeled Bridge when forwarding offline <-> internet)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (snapshot.isBridgeActive) colors.gatewaySoft
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .border(1.5.dp, hubAccent, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneAndroid,
                            contentDescription = "Your phone",
                            tint = hubAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (snapshot.isBridgeActive) "BRIDGE" else unitName.take(8),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (snapshot.isBridgeActive) colors.gateway else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Canvas(
                    modifier = Modifier
                        .width(28.dp)
                        .height(14.dp)
                ) {
                    drawLine(
                        color = netColor.copy(alpha = if (netOnline || netConnecting) 0.95f else 0.35f),
                        start = Offset(2f, size.height / 2f),
                        end = Offset(size.width - 2f, size.height / 2f),
                        strokeWidth = 2.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(9f, 7f),
                            if (netOnline || netConnecting) -phase else 0f
                        )
                    )
                }

                RibbonNode(
                    icon = Icons.Rounded.Public,
                    title = if (netOnline) "${snapshot.remoteInternetCount} Remote" else "Internet",
                    subtitle = when (snapshot.internetState) {
                        InternetState.ONLINE -> "Bridge ON"
                        InternetState.CONNECTING -> "Linking"
                        InternetState.ERROR -> "Retrying"
                        InternetState.OFF -> "Offline"
                    },
                    accent = netColor,
                    soft = if (netOnline) colors.bridgeSoft else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = snapshot.activeRoutingRule,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RibbonNode(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    soft: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(soft)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CrashAlertBanner(
    crashReport: String,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("crash_alert_banner"),
        color = colors.faultSoft,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.fault.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = colors.fault, modifier = Modifier.size(20.dp))
                Text("Previous crash captured", style = MaterialTheme.typography.titleSmall, color = colors.fault)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = crashReport.lineSequence().take(4).joinToString("\n"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onCopy,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.fault),
                    modifier = Modifier.testTag("copy_crash_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Crash")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("dismiss_crash_button")) {
                    Text("Dismiss")
                }
            }
        }
    }
}

@Composable
fun ReadinessIssueCard(
    issue: ReadinessIssue,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("readiness_issue_${issue.id}"),
        color = colors.warningSoft,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = colors.warning, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(issue.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    issue.explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onAction,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.warning),
                modifier = Modifier.testTag("readiness_action_${issue.id}")
            ) {
                Text(issue.actionLabel, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun MiniWaveform(
    bars: List<Float>,
    progress: Float = 0f,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.height(24.dp)) {
        if (bars.isEmpty()) return@Canvas
        val count = bars.size
        val gap = 3.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val centerY = size.height / 2f
        for (i in 0 until count) {
            val frac = i.toFloat() / count.toFloat()
            val amp = bars[i].coerceIn(0.14f, 1f)
            val h = (size.height * amp).coerceAtLeast(4f)
            val x = i * (barWidth + gap)
            drawRoundRect(
                color = if (progress > 0f && frac <= progress) activeColor else inactiveColor,
                topLeft = Offset(x, centerY - h / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun internetBadgeIcon(state: InternetState): ImageVector = when (state) {
    InternetState.ONLINE -> Icons.Rounded.CloudDone
    InternetState.CONNECTING -> Icons.Rounded.CloudSync
    InternetState.ERROR, InternetState.OFF -> Icons.Rounded.CloudOff
}

@Composable
fun TransportTag(kind: String, modifier: Modifier = Modifier) {
    val colors = RadioTheme.colors
    val (label, fg, bg) = when (kind) {
        "MESH" -> Triple("MESH", colors.mesh, colors.meshSoft)
        "RELAY" -> Triple("RELAY", colors.gateway, colors.gatewaySoft)
        "INTERNET" -> Triple("INTERNET", colors.bridge, colors.bridgeSoft)
        "BOTH" -> Triple("BRIDGED", colors.gateway, colors.gatewaySoft)
        else -> Triple("LOCAL", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = fg)
    }
}

fun formatDurationSec(durationMs: Long): String {
    val totalTenths = (durationMs / 100L).coerceAtLeast(1L)
    return "${totalTenths / 10L}.${totalTenths % 10L}s"
}

fun formatTimeShort(timestampMs: Long): String {
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
}

fun formatRelativeAge(timestampMs: Long): String {
    if (timestampMs <= 0L) return "never"
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 10 -> "just now"
        diffSec < 60 -> "${diffSec}s ago"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        diffSec < 86400 -> "${diffSec / 3600}h ago"
        else -> "${diffSec / 86400}d ago"
    }
}

fun dialPhoneNumber(context: Context, phone: String) {
    val cleaned = phone.trim()
    if (cleaned.isEmpty()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned")))
    }
}
