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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShareLocation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terrain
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.ConnectionBadge
import com.example.core.GeoUtils
import com.example.core.GpsMode
import com.example.core.PeerInfo
import com.example.core.RadioSnapshot
import com.example.data.AppSettings
import com.example.ui.components.ConnectionBadgePill
import com.example.ui.components.OfflineRadarView
import com.example.ui.components.UserAvatar
import com.example.ui.components.dialPhoneNumber
import com.example.ui.components.formatRelativeAge
import com.example.ui.theme.RadioTheme
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.io.File

private enum class MapViewMode {
    MAP,
    RADAR
}

@Composable
fun MapScreen(
    settings: AppSettings,
    snapshot: RadioSnapshot,
    focusedPeerId: String?,
    onConsumeFocus: () -> Unit,
    onOpenPrivateTalk: (PeerInfo) -> Unit,
    onOpenPrivateChat: (PeerInfo) -> Unit,
    onRefresh: () -> Unit,
    onRequestFreshFix: () -> Unit,
    onToggleGpsMode: (GpsMode) -> Unit,
    onShareMyGpsPin: () -> Unit,
    onClearTrail: () -> Unit,
    onCopyCoords: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onVisibilityChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = RadioTheme.colors
    var selectedPeer by remember { mutableStateOf<PeerInfo?>(null) }
    var viewMode by remember { mutableStateOf(MapViewMode.MAP) }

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

    LaunchedEffect(focusedPeerId, mapViewRef) {
        val id = focusedPeerId ?: return@LaunchedEffect
        val peer = snapshot.allPeers.firstOrNull { it.nodeId == id }
        if (peer != null && peer.hasLocation) {
            selectedPeer = peer
            if (viewMode == MapViewMode.MAP && mapViewRef != null) {
                mapViewRef?.controller?.animateTo(GeoPoint(peer.latitude!!, peer.longitude!!))
                mapViewRef?.controller?.setZoom(17.5)
            }
            onConsumeFocus()
        }
    }

    DisposableEffect(Unit) {
        onVisibilityChanged(true)
        onDispose {
            onVisibilityChanged(false)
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
            // Header + Map/Radar Mode Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("LIVE GPS & RADAR", style = MaterialTheme.typography.labelMedium, color = colors.bridge)
                    Text(
                        text = "${peersWithLocation.size + if (myLoc != null) 1 else 0} Pins Active",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Segmented Map / Radar switcher
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(modifier = Modifier.padding(3.dp)) {
                            ModeTogglePill(
                                icon = Icons.Rounded.Map,
                                label = "Map",
                                selected = viewMode == MapViewMode.MAP,
                                onClick = { viewMode = MapViewMode.MAP },
                                testTag = "map_mode_map_tab"
                            )
                            ModeTogglePill(
                                icon = Icons.Rounded.Radar,
                                label = "Radar",
                                selected = viewMode == MapViewMode.RADAR,
                                onClick = { viewMode = MapViewMode.RADAR },
                                testTag = "map_mode_radar_tab"
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .testTag("map_refresh_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh locations and radios")
                    }
                }
            }

            // Upgraded Live GPS Telemetry Bar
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
                            text = "Allow Location permission for live GPS, satellites, and offline compass bearing.",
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
            } else {
                GpsTelemetryCard(
                    snapshot = snapshot,
                    gpsMode = settings.gpsMode,
                    onToggleGpsMode = onToggleGpsMode,
                    onRequestFreshFix = onRequestFreshFix,
                    onShareMyGpsPin = onShareMyGpsPin,
                    onClearTrail = onClearTrail,
                    onCopyCoords = onCopyCoords
                )
            }

            // Main Visual: OSMDroid Interactive Map OR Offline Compass Radar
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(264.dp)
                    .testTag("live_osm_map_card"),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                if (viewMode == MapViewMode.RADAR) {
                    OfflineRadarView(
                        myLocation = myLoc,
                        headingDeg = snapshot.compassHeadingDeg,
                        peersWithLocation = peersWithLocation,
                        selectedPeerId = selectedPeer?.nodeId,
                        onSelectPeer = { selectedPeer = it }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                MapView(ctx).apply {
                                    setTileSource(TileSourceFactory.MAPNIK)
                                    setMultiTouchControls(true)
                                    controller.setZoom(if (myLoc != null || peersWithLocation.isNotEmpty()) 16.5 else 3.0)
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

                                // Accuracy radius circle around user
                                if (myLoc != null) {
                                    val accCircle = Polygon(map).apply {
                                        points = Polygon.pointsAsCircle(
                                            GeoPoint(myLoc.latitude, myLoc.longitude),
                                            myLoc.accuracyMeters.toDouble().coerceIn(3.0, 250.0)
                                        )
                                        fillPaint.color = AndroidColor.argb(38, 26, 115, 232)
                                        outlinePaint.color = AndroidColor.argb(130, 26, 115, 232)
                                        outlinePaint.strokeWidth = 2f
                                    }
                                    map.overlays.add(accCircle)
                                }

                                // Offline breadcrumb trail polyline
                                if (snapshot.locationTrail.size >= 2) {
                                    val trailLine = Polyline(map).apply {
                                        setPoints(snapshot.locationTrail.map { GeoPoint(it.latitude, it.longitude) })
                                        outlinePaint.color = AndroidColor.parseColor("#1A73E8")
                                        outlinePaint.strokeWidth = 6f
                                    }
                                    map.overlays.add(trailLine)
                                }

                                // Range link lines to online peers
                                if (myLoc != null) {
                                    val mePoint = GeoPoint(myLoc.latitude, myLoc.longitude)
                                    peersWithLocation.filter { it.isOnline }.forEach { peer ->
                                        val link = Polyline(map).apply {
                                            setPoints(listOf(mePoint, GeoPoint(peer.latitude!!, peer.longitude!!)))
                                            outlinePaint.color = when (peer.connectionBadge) {
                                                ConnectionBadge.DIRECT_MESH, ConnectionBadge.MESH_RELAY ->
                                                    AndroidColor.argb(140, 30, 142, 62)
                                                ConnectionBadge.BRIDGED ->
                                                    AndroidColor.argb(140, 227, 116, 0)
                                                else ->
                                                    AndroidColor.argb(90, 26, 115, 232)
                                            }
                                            outlinePaint.strokeWidth = 3f
                                        }
                                        map.overlays.add(link)
                                    }
                                }

                                // You pin
                                if (myLoc != null) {
                                    val meMarker = Marker(map).apply {
                                        position = GeoPoint(myLoc.latitude, myLoc.longitude)
                                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                        title = "${settings.displayName} (You)"
                                        snippet = "±${myLoc.accuracyMeters.toInt()}m · ${GeoUtils.formatSpeedKmh(myLoc.speedMps)}"
                                        icon = makePinDrawable(context, AndroidColor.parseColor("#1A73E8"))
                                    }
                                    map.overlays.add(meMarker)
                                }

                                // Teammate pins
                                peersWithLocation.forEach { peer ->
                                    val hex = when {
                                        peer.isGpsOffWhileOnline -> "#D97706"
                                        peer.connectionBadge == ConnectionBadge.DIRECT_MESH || peer.connectionBadge == ConnectionBadge.MESH_RELAY -> "#1E8E3E"
                                        peer.connectionBadge == ConnectionBadge.BRIDGED -> "#E37400"
                                        peer.connectionBadge == ConnectionBadge.INTERNET -> "#1A73E8"
                                        else -> "#5F6368"
                                    }
                                    val m = Marker(map).apply {
                                        position = GeoPoint(peer.latitude!!, peer.longitude!!)
                                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                        title = if (peer.isGpsOffWhileOnline) "${peer.displayName} (GPS OFF)" else peer.displayName
                                        val distText = if (myLoc != null) {
                                            val d = GeoUtils.distanceMeters(
                                                myLoc.latitude, myLoc.longitude,
                                                peer.latitude, peer.longitude
                                            )
                                            val b = GeoUtils.bearingDegrees(
                                                myLoc.latitude, myLoc.longitude,
                                                peer.latitude, peer.longitude
                                            )
                                            "${GeoUtils.formatDistance(d)} ${GeoUtils.cardinalDirection(b)} · "
                                        } else ""
                                        snippet = if (peer.isGpsOffWhileOnline) {
                                            "GPS OFF · Last known ${formatRelativeAge(peer.locationUpdatedMs ?: peer.lastSeenMs)}"
                                        } else {
                                            "${distText}${peer.statusNote}"
                                        }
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
                                    mapViewRef?.controller?.setZoom(17.0)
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

                        // Legend + trail indicator pill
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
                            MapLegendDot("Trail (${snapshot.locationTrail.size})", colors.bridge)
                        }
                    }
                }
            }

            // Selected Peer Quick Action Bar (with live bearing arrow & telemetry)
            val activeSelected = selectedPeer?.let { sel ->
                snapshot.allPeers.firstOrNull { it.nodeId == sel.nodeId } ?: sel
            }
            if (activeSelected != null) {
                val distBearing = if (myLoc != null && activeSelected.hasLocation) {
                    val d = GeoUtils.distanceMeters(
                        myLoc.latitude, myLoc.longitude,
                        activeSelected.latitude!!, activeSelected.longitude!!
                    )
                    val b = GeoUtils.bearingDegrees(
                        myLoc.latitude, myLoc.longitude,
                        activeSelected.latitude, activeSelected.longitude
                    )
                    Triple(d, b, GeoUtils.cardinalDirection(b))
                } else null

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
                                val detailText = buildString {
                                    if (distBearing != null) {
                                        append("${GeoUtils.formatDistance(distBearing.first)} · ${distBearing.third} ${distBearing.second.toInt()}°")
                                    } else {
                                        append(activeSelected.statusNote.ifBlank { "Available" })
                                    }
                                    activeSelected.altitudeMeters?.let { append(" · ${it.toInt()}m alt") }
                                    activeSelected.speedMps?.takeIf { it > 0.5f }?.let {
                                        append(" · ${GeoUtils.formatSpeedKmh(it)}")
                                    }
                                }
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.bridge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (distBearing != null) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(colors.bridgeSoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Navigation,
                                        contentDescription = "Bearing arrow to teammate",
                                        tint = colors.bridge,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .rotate((distBearing.second - snapshot.compassHeadingDeg).toFloat())
                                    )
                                }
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

            // Distance & Bearing List Header
            Text(
                text = "Distance & Bearing List (Nearest First)",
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
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Radar, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
                        Text("Waiting for teammate GPS fixes…", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Switch to Radar view anytime outdoors — it displays exact bearings and distance rings with zero internet or map tiles.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(peersWithLocation, key = { it.nodeId }) { peer ->
                        val distBearing = if (myLoc != null) {
                            val d = GeoUtils.distanceMeters(
                                myLoc.latitude, myLoc.longitude,
                                peer.latitude!!, peer.longitude!!
                            )
                            val b = GeoUtils.bearingDegrees(
                                myLoc.latitude, myLoc.longitude,
                                peer.latitude, peer.longitude
                            )
                            Triple(d, b, GeoUtils.cardinalDirection(b))
                        } else null
                        val isSelected = selectedPeer?.nodeId == peer.nodeId

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    selectedPeer = peer
                                    if (viewMode == MapViewMode.MAP) {
                                        mapViewRef?.controller?.animateTo(GeoPoint(peer.latitude!!, peer.longitude!!))
                                        mapViewRef?.controller?.setZoom(17.5)
                                    }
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
                                        if (peer.isGpsOffWhileOnline) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(Color(0xFFFFF4E5))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.gps_off_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFFB26A00)
                                                )
                                            }
                                        }
                                        ConnectionBadgePill(peer.connectionBadge)
                                    }
                                    val sub = if (peer.isGpsOffWhileOnline) {
                                        stringResource(
                                            R.string.gps_off_last_known,
                                            formatRelativeAge(peer.locationUpdatedMs ?: peer.lastSeenMs)
                                        )
                                    } else buildString {
                                        peer.locationAccuracy?.let { append("±${it.toInt()}m · ") }
                                        if (peer.satellitesUsed > 0) append("${peer.satellitesUsed} sats · ")
                                        append(formatRelativeAge(peer.locationUpdatedMs ?: peer.lastSeenMs))
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (peer.isGpsOffWhileOnline) Color(0xFFB26A00) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = distBearing?.let { GeoUtils.formatDistance(it.first) } ?: "GPS",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.bridge
                                    )
                                    if (distBearing != null) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Icon(
                                                imageVector = Icons.Rounded.Navigation,
                                                contentDescription = null,
                                                tint = colors.mesh,
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .rotate((distBearing.second - snapshot.compassHeadingDeg).toFloat())
                                            )
                                            Text(
                                                text = "${distBearing.third} ${distBearing.second.toInt()}°",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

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
private fun GpsTelemetryCard(
    snapshot: RadioSnapshot,
    gpsMode: GpsMode,
    onToggleGpsMode: (GpsMode) -> Unit,
    onRequestFreshFix: () -> Unit,
    onShareMyGpsPin: () -> Unit,
    onClearTrail: () -> Unit,
    onCopyCoords: (String) -> Unit
) {
    val colors = RadioTheme.colors
    val myLoc = snapshot.myLocation
    val quality = GeoUtils.gpsQualityLabel(myLoc?.accuracyMeters, snapshot.gnssSatellitesUsed)
    val qColor = when (quality) {
        "Strong", "Good" -> colors.mesh
        "Fair" -> colors.gateway
        else -> colors.warning
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gps_telemetry_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.GpsFixed, contentDescription = null, tint = qColor, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (myLoc != null) {
                            "$quality · ±${myLoc.accuracyMeters.toInt()}m (${myLoc.provider})"
                        } else {
                            "Searching satellites…"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = qColor
                    )
                    if (snapshot.gnssSatellitesInView > 0 || snapshot.gnssSatellitesUsed > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${snapshot.gnssSatellitesUsed}/${snapshot.gnssSatellitesInView} sats",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // High GPS / Balanced quick chip
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = if (gpsMode == GpsMode.HIGH_ACCURACY) colors.meshSoft else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable {
                            onToggleGpsMode(
                                if (gpsMode == GpsMode.HIGH_ACCURACY) GpsMode.BALANCED else GpsMode.HIGH_ACCURACY
                            )
                        }
                        .testTag("gps_mode_toggle")
                ) {
                    Text(
                        text = gpsMode.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (gpsMode == GpsMode.HIGH_ACCURACY) colors.mesh else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Speed / Altitude / Heading telemetry chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryMetric(
                    icon = Icons.Rounded.Speed,
                    value = GeoUtils.formatSpeedKmh(myLoc?.speedMps),
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetric(
                    icon = Icons.Rounded.Terrain,
                    value = myLoc?.altitudeMeters?.let { "${it.toInt()} m alt" } ?: "-- alt",
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetric(
                    icon = Icons.Rounded.Explore,
                    value = "${GeoUtils.cardinalDirection(snapshot.compassHeadingDeg.toDouble())} ${snapshot.compassHeadingDeg.toInt()}°",
                    modifier = Modifier.weight(1f)
                )
            }

            // Coordinates + quick action strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (myLoc != null) {
                    val coords = GeoUtils.formatCoordinates(myLoc.latitude, myLoc.longitude)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onCopyCoords(coords) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = coords,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            Icons.Rounded.ContentCopy,
                            contentDescription = "Copy GPS coordinates",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                IconButton(
                    onClick = onRequestFreshFix,
                    modifier = Modifier.testTag("gps_fresh_fix_button")
                ) {
                    Icon(Icons.Rounded.GpsFixed, contentDescription = "Lock fresh GPS fix", tint = colors.bridge, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = onShareMyGpsPin,
                    modifier = Modifier.testTag("gps_share_pin_button")
                ) {
                    Icon(Icons.Rounded.ShareLocation, contentDescription = "Share GPS pin to Team Chat", tint = colors.mesh, modifier = Modifier.size(18.dp))
                }
                if (snapshot.locationTrail.size > 1) {
                    IconButton(
                        onClick = onClearTrail,
                        modifier = Modifier.testTag("gps_clear_trail_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear GPS trail", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryMetric(
    icon: ImageVector,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ModeTogglePill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val colors = RadioTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (selected) colors.bridgeSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) colors.bridge else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.bridge else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MapLegendDot(label: String, color: Color) {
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
