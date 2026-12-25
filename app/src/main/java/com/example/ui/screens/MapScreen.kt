package com.example.ui.screens

import android.graphics.Color as AndroidColor
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.ConnectionBadge
import com.example.core.GeoUtils
import com.example.core.PeerInfo
import com.example.core.RadioSnapshot
import com.example.data.AppSettings
import com.example.ui.components.ConnectionBadgePill
import com.example.ui.components.UserAvatar
import com.example.ui.components.dialPhoneNumber
import com.example.ui.components.formatRelativeAge
import com.example.ui.theme.RadioTheme
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

@Composable
fun MapScreen(
    settings: AppSettings,
    snapshot: RadioSnapshot,
    focusedPeerId: String?,
    onConsumeFocus: () -> Unit,
    onOpenPrivateTalk: (PeerInfo) -> Unit,
    onOpenPrivateChat: (PeerInfo) -> Unit,
    onRefresh: () -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = RadioTheme.colors
    var selectedPeer by remember { mutableStateOf<PeerInfo?>(null) }

    // Configure OSMDroid cache path & user agent once safely
    remember {
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = context.packageName
        val baseDir = File(context.filesDir, "osmdroid").apply { mkdirs() }
        val tileDir = File(baseDir, "tiles").apply { mkdirs() }
        cfg.osmdroidBasePath = baseDir
        cfg.osmdroidTileCache = tileDir
        true
    }

    val myLoc = snapshot.myLocation
    val peersWithLocation = remember(snapshot.allPeers, myLoc) {
        snapshot.allPeers
            .filter { it.hasLocation }
            .sortedBy { peer ->
                if (myLoc != null) {
                    GeoUtils.distanceMeters(
                        myLoc.latitude, myLoc.longitude,
                        peer.latitude!!, peer.longitude!!
                    )
                } else {
                    Double.MAX_VALUE
                }
            }
    }

    var mapViewRef by remember { mutableStateOf<MapView?>(null) }

    // Handle external "Locate on Map" jump from Team screen
    LaunchedEffect(focusedPeerId, mapViewRef) {
        val id = focusedPeerId ?: return@LaunchedEffect
        val peer = snapshot.allPeers.firstOrNull { it.nodeId == id }
        if (peer != null && peer.hasLocation && mapViewRef != null) {
            selectedPeer = peer
            mapViewRef?.controller?.animateTo(GeoPoint(peer.latitude!!, peer.longitude!!))
            mapViewRef?.controller?.setZoom(17.0)
            onConsumeFocus()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            mapViewRef?.onDetach()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("LIVE LOCATIONS", style = MaterialTheme.typography.labelMedium, color = colors.bridge)
                    Text(
                        text = "${peersWithLocation.size + if (myLoc != null) 1 else 0} Pins Active",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .testTag("map_refresh_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh locations")
                }
            }

            // Real-world OSMDroid Interactive Map Card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .testTag("live_osm_map_card"),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            MapView(ctx).apply {
                                setTileSource(TileSourceFactory.MAPNIK)
                                setMultiTouchControls(true)
                                controller.setZoom(if (myLoc != null || peersWithLocation.isNotEmpty()) 16.0 else 3.0)
                                val start = when {
                                    myLoc != null -> GeoPoint(myLoc.latitude, myLoc.longitude)
                                    peersWithLocation.isNotEmpty() -> GeoPoint(
                                        peersWithLocation.first().latitude!!,
                                        peersWithLocation.first().longitude!!
                                    )
                                    else -> GeoPoint(23.8103, 90.4125)
                                }
                                controller.setCenter(start)
                                mapViewRef = this
                            }
                        },
                        update = { map ->
                            map.overlays.clear()

                            // Add You pin
                            if (myLoc != null) {
                                val meMarker = Marker(map).apply {
                                    position = GeoPoint(myLoc.latitude, myLoc.longitude)
                                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                    title = "${settings.displayName} (You)"
                                    snippet = settings.statusNote
                                    icon = makePinDrawable(context, AndroidColor.parseColor("#1A73E8"))
                                }
                                map.overlays.add(meMarker)
                            }

                            // Add Teammate pins (even offline #3 relayed via #1!)
                            peersWithLocation.forEach { peer ->
                                val hex = when (peer.connectionBadge) {
                                    ConnectionBadge.DIRECT_MESH, ConnectionBadge.MESH_RELAY -> "#1E8E3E"
                                    ConnectionBadge.BRIDGED -> "#E37400"
                                    ConnectionBadge.INTERNET -> "#1A73E8"
                                    ConnectionBadge.OFFLINE -> "#5F6368"
                                }
                                val m = Marker(map).apply {
                                    position = GeoPoint(peer.latitude!!, peer.longitude!!)
                                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                    title = peer.displayName
                                    val distText = if (myLoc != null) {
                                        GeoUtils.formatDistance(
                                            GeoUtils.distanceMeters(
                                                myLoc.latitude, myLoc.longitude,
                                                peer.latitude, peer.longitude
                                            )
                                        ) + " away · "
                                    } else ""
                                    snippet = "${distText}${peer.statusNote}"
                                    icon = makePinDrawable(context, AndroidColor.parseColor(hex))
                                    setOnMarkerClickListener { marker, _ ->
                                        selectedPeer = peer
                                        marker.showInfoWindow()
                                        true
                                    }
                                }
                                map.overlays.add(m)
                            }
                            map.invalidate()
                        }
                    )

                    // Recenter FAB
                    FloatingActionButton(
                        onClick = {
                            val target = when {
                                myLoc != null -> GeoPoint(myLoc.latitude, myLoc.longitude)
                                peersWithLocation.isNotEmpty() -> GeoPoint(
                                    peersWithLocation.first().latitude!!,
                                    peersWithLocation.first().longitude!!
                                )
                                else -> null
                            }
                            if (target != null) {
                                mapViewRef?.controller?.animateTo(target)
                                mapViewRef?.controller?.setZoom(16.5)
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = colors.bridge,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .size(48.dp)
                            .testTag("recenter_map_fab")
                    ) {
                        Icon(
                            Icons.Rounded.MyLocation,
                            contentDescription = stringResource(R.string.cd_recenter_map)
                        )
                    }

                    // Legend overlay pill
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MapLegendDot("Mesh", colors.mesh)
                        MapLegendDot("Bridge", colors.gateway)
                        MapLegendDot("Net", colors.bridge)
                    }
                }
            }

            // Permission / GPS status bar
            if (!snapshot.locationPermissionGranted) {
                Surface(
                    color = colors.warningSoft,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.LocationOff, contentDescription = null, tint = colors.warning)
                        Text(
                            text = "Allow Location permission to pin yourself & compute distances.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = onRequestPermissions,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.bridge),
                            modifier = Modifier.testTag("grant_location_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            } else if (myLoc != null) {
                Text(
                    text = "Your GPS: ${String.format("%.5f", myLoc.latitude)}, ${String.format("%.5f", myLoc.longitude)} · ±${myLoc.accuracyMeters.toInt()} m",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Selected Peer Quick Action Bar (Private Talk, Chat/Photo, SIM Call)
            val activeSelected = selectedPeer?.let { sel ->
                snapshot.allPeers.firstOrNull { it.nodeId == sel.nodeId } ?: sel
            }
            if (activeSelected != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, colors.bridge.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("map_selected_peer_bar")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            UserAvatar(
                                name = activeSelected.displayName,
                                key = activeSelected.nodeId,
                                avatarBase64 = activeSelected.avatarBase64,
                                size = 36.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeSelected.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeSelected.statusNote.ifBlank { "Available" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { selectedPeer = null }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close selection")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onOpenPrivateTalk(activeSelected) },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.meshSoft,
                                    contentColor = colors.mesh
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("map_selected_talk_button")
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Talk", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = { onOpenPrivateChat(activeSelected) },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.bridgeSoft,
                                    contentColor = colors.bridge
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("map_selected_chat_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Chat", maxLines = 1)
                            }
                            if (activeSelected.phoneNumber.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = { dialPhoneNumber(context, activeSelected.phoneNumber) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("map_selected_call_button")
                                ) {
                                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("SIM", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Distance List Header
            Text(
                text = "Distance List (Nearest First)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            if (peersWithLocation.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(30.dp))
                        Text("Waiting for teammate locations...", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Even offline phones (#3) share their GPS pin through your internet phone (#1) so far teammates (#2) can see them on this map.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(peersWithLocation, key = { it.nodeId }) { peer ->
                        val distLabel = if (myLoc != null) {
                            GeoUtils.formatDistance(
                                GeoUtils.distanceMeters(
                                    myLoc.latitude, myLoc.longitude,
                                    peer.latitude!!, peer.longitude!!
                                )
                            )
                        } else "GPS"
                        val isSelected = selectedPeer?.nodeId == peer.nodeId

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    selectedPeer = peer
                                    mapViewRef?.controller?.animateTo(GeoPoint(peer.latitude!!, peer.longitude!!))
                                    mapViewRef?.controller?.setZoom(17.0)
                                }
                                .testTag("distance_row_${peer.nodeId}"),
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) colors.bridge else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                UserAvatar(
                                    name = peer.displayName,
                                    key = peer.nodeId,
                                    avatarBase64 = peer.avatarBase64,
                                    size = 40.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = peer.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        ConnectionBadgePill(peer.connectionBadge)
                                    }
                                    val sub = buildString {
                                        if (peer.role.isNotBlank()) append("${peer.role} · ")
                                        if (peer.bridgeGatewayName.isNotBlank() && !peer.peerHasInternet) {
                                            append("via ${peer.bridgeGatewayName} · ")
                                        }
                                        append(formatRelativeAge(peer.locationUpdatedMs ?: peer.lastSeenMs))
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Text(
                                    text = distLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.bridge
                                )

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onOpenPrivateTalk(peer) },
                                        modifier = Modifier.testTag("map_talk_${peer.nodeId}")
                                    ) {
                                        Icon(
                                            Icons.Rounded.Mic,
                                            contentDescription = stringResource(R.string.cd_private_talk),
                                            tint = colors.mesh
                                        )
                                    }
                                    IconButton(
                                        onClick = { onOpenPrivateChat(peer) },
                                        modifier = Modifier.testTag("map_chat_${peer.nodeId}")
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.Chat,
                                            contentDescription = stringResource(R.string.cd_private_chat),
                                            tint = colors.bridge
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
}

@Composable
private fun MapLegendDot(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun makePinDrawable(context: android.content.Context, fillColor: Int): GradientDrawable {
    val density = context.resources.displayMetrics.density
    val sizePx = (22 * density).toInt()
    val strokePx = (3 * density).toInt()
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fillColor)
        setSize(sizePx, sizePx)
        setStroke(strokePx, AndroidColor.WHITE)
    }
}
