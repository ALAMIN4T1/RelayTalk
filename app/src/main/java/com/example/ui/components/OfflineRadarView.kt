package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.ConnectionBadge
import com.example.core.GeoUtils
import com.example.core.LocationFix
import com.example.core.PeerInfo
import com.example.ui.theme.RadioTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 100% offline tactical compass radar displaying teammates by real GPS distance & bearing
 * relative to the phone's live heading sensor. Works without map tiles or internet.
 */
@Composable
fun OfflineRadarView(
    myLocation: LocationFix?,
    headingDeg: Float,
    peersWithLocation: List<PeerInfo>,
    selectedPeerId: String?,
    onSelectPeer: (PeerInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    val density = LocalDensity.current

    val maxDistMeters = remember(myLocation, peersWithLocation) {
        if (myLocation == null || peersWithLocation.isEmpty()) {
            100.0
        } else {
            val farthest = peersWithLocation.maxOfOrNull { peer ->
                GeoUtils.distanceMeters(
                    myLocation.latitude, myLocation.longitude,
                    peer.latitude!!, peer.longitude!!
                )
            } ?: 100.0
            when {
                farthest <= 45.0 -> 50.0
                farthest <= 90.0 -> 100.0
                farthest <= 220.0 -> 250.0
                farthest <= 450.0 -> 500.0
                farthest <= 900.0 -> 1000.0
                else -> (farthest * 1.15).coerceAtLeast(1500.0)
            }
        }
    }

    val ringColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val coneColor = colors.bridge.copy(alpha = 0.14f)
    val crossColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    val surfaceBg = MaterialTheme.colorScheme.surface

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(surfaceBg)
            .testTag("offline_radar_view")
    ) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val centerX = wPx / 2f
        val centerY = hPx / 2f
        val radiusPx = (min(wPx, hPx) / 2f) - with(density) { 28.dp.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subtle concentric rings (1/3, 2/3, full)
            listOf(0.33f, 0.66f, 1f).forEach { frac ->
                drawCircle(
                    color = ringColor,
                    radius = radiusPx * frac,
                    center = Offset(centerX, centerY),
                    style = Stroke(
                        width = if (frac == 1f) 1.5.dp.toPx() else 1.dp.toPx(),
                        pathEffect = if (frac < 1f) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null
                    )
                )
            }

            // Crosshair axes
            drawLine(
                color = crossColor,
                start = Offset(centerX - radiusPx, centerY),
                end = Offset(centerX + radiusPx, centerY),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = crossColor,
                start = Offset(centerX, centerY - radiusPx),
                end = Offset(centerX, centerY + radiusPx),
                strokeWidth = 1.dp.toPx()
            )

            // Forward phone heading cone (always points straight up = phone facing direction)
            drawArc(
                color = coneColor,
                startAngle = -112.5f,
                sweepAngle = 45f,
                useCenter = true,
                topLeft = Offset(centerX - radiusPx, centerY - radiusPx),
                size = Size(radiusPx * 2f, radiusPx * 2f)
            )

            // Target bearing line to selected peer
            val sel = peersWithLocation.firstOrNull { it.nodeId == selectedPeerId }
            if (sel != null && myLocation != null) {
                val dist = GeoUtils.distanceMeters(
                    myLocation.latitude, myLocation.longitude,
                    sel.latitude!!, sel.longitude!!
                )
                val absBearing = GeoUtils.bearingDegrees(
                    myLocation.latitude, myLocation.longitude,
                    sel.latitude, sel.longitude
                )
                val relRad = ((absBearing - headingDeg - 90.0) * PI / 180.0)
                val r = ((dist / maxDistMeters).coerceIn(0.08, 0.96) * radiusPx).toFloat()
                val tx = centerX + (r * cos(relRad)).toFloat()
                val ty = centerY + (r * sin(relRad)).toFloat()
                drawLine(
                    color = colors.gateway,
                    start = Offset(centerX, centerY),
                    end = Offset(tx, ty),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                )
            }

            // Center "You" beacon dot
            drawCircle(
                color = colors.bridge.copy(alpha = 0.22f),
                radius = 14.dp.toPx(),
                center = Offset(centerX, centerY)
            )
            drawCircle(
                color = colors.bridge,
                radius = 7.dp.toPx(),
                center = Offset(centerX, centerY)
            )
            drawCircle(
                color = Color.White,
                radius = 2.5.dp.toPx(),
                center = Offset(centerX, centerY)
            )
        }

        // Cardinal markers rotated relative to phone heading
        listOf("N" to 0.0, "E" to 90.0, "S" to 180.0, "W" to 270.0).forEach { (label, deg) ->
            val relRad = ((deg - headingDeg - 90.0) * PI / 180.0)
            val labelR = radiusPx + with(density) { 14.dp.toPx() }
            val lx = centerX + (labelR * cos(relRad)).toFloat() - with(density) { 8.dp.toPx() }
            val ly = centerY + (labelR * sin(relRad)).toFloat() - with(density) { 9.dp.toPx() }
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (label == "N") FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (label == "N") colors.transmit else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.offset { IntOffset(lx.roundToInt(), ly.roundToInt()) }
            )
        }

        // Range label badge (top-right)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = "Scale: ${GeoUtils.formatDistance(maxDistMeters)} · ${GeoUtils.cardinalDirection(headingDeg.toDouble())} ${headingDeg.toInt()}°",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // Tappable teammate blips
        if (myLocation != null) {
            val blipSizePx = with(density) { 36.dp.toPx() }
            peersWithLocation.forEach { peer ->
                val dist = GeoUtils.distanceMeters(
                    myLocation.latitude, myLocation.longitude,
                    peer.latitude!!, peer.longitude!!
                )
                val absBearing = GeoUtils.bearingDegrees(
                    myLocation.latitude, myLocation.longitude,
                    peer.latitude, peer.longitude
                )
                val relRad = ((absBearing - headingDeg - 90.0) * PI / 180.0)
                val r = ((dist / maxDistMeters).coerceIn(0.14, 0.94) * radiusPx).toFloat()
                val px = centerX + (r * cos(relRad)).toFloat() - blipSizePx / 2f
                val py = centerY + (r * sin(relRad)).toFloat() - blipSizePx / 2f
                val isSelected = peer.nodeId == selectedPeerId

                val blipColor = when {
                    peer.isGpsOffWhileOnline -> Color(0xFFD97706)
                    peer.connectionBadge == ConnectionBadge.DIRECT_MESH || peer.connectionBadge == ConnectionBadge.MESH_RELAY -> colors.mesh
                    peer.connectionBadge == ConnectionBadge.BRIDGED -> colors.gateway
                    peer.connectionBadge == ConnectionBadge.INTERNET -> colors.bridge
                    else -> MaterialTheme.colorScheme.outline
                }

                Box(
                    modifier = Modifier
                        .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onSelectPeer(peer) }
                        .testTag("radar_blip_${peer.nodeId}"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 34.dp else 28.dp)
                            .clip(CircleShape)
                            .background(if (peer.isGpsOffWhileOnline) blipColor.copy(alpha = 0.65f) else blipColor)
                            .border(
                                width = if (isSelected || peer.isGpsOffWhileOnline) 2.5.dp else 1.5.dp,
                                color = if (isSelected) colors.gateway else if (peer.isGpsOffWhileOnline) Color(0xFFFEF3C7) else Color.White,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (peer.isGpsOffWhileOnline) "!" else peer.displayName.take(2).uppercase(),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(colors.warningSoft)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Acquiring GPS lock for compass bearing…",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.warning
                )
            }
        }
    }
}
