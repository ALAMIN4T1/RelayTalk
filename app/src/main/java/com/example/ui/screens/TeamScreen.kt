package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

private enum class RosterFilter(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    DIRECT("Direct"),
    BRIDGED("Bridged"),
    INTERNET("Internet"),
    OFFLINE("Offline")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamScreen(
    settings: AppSettings,
    snapshot: RadioSnapshot,
    onLocatePeer: (PeerInfo) -> Unit,
    onOpenPrivateTalk: (PeerInfo) -> Unit,
    onOpenPrivateChat: (PeerInfo) -> Unit,
    onSendAlarmToPeer: (PeerInfo) -> Unit = {},
    onAdminToggleMutePeer: (PeerInfo) -> Unit,
    onEditMyProfile: () -> Unit,
    onCopyInviteCode: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = RadioTheme.colors
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(RosterFilter.ALL) }
    var selectedPeer by remember { mutableStateOf<PeerInfo?>(null) }

    val myLoc = snapshot.myLocation
    val filteredPeers = remember(snapshot.allPeers, searchQuery, filter) {
        snapshot.allPeers.filter { peer ->
            val matchesFilter = when (filter) {
                RosterFilter.ALL -> true
                RosterFilter.ONLINE -> peer.isOnline
                RosterFilter.DIRECT -> peer.isOnline && peer.isDirectMesh
                RosterFilter.BRIDGED -> peer.isOnline && peer.connectionBadge == ConnectionBadge.BRIDGED
                RosterFilter.INTERNET -> peer.isOnline && peer.viaInternet
                RosterFilter.OFFLINE -> !peer.isOnline
            }
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                peer.displayName.lowercase().contains(q) ||
                peer.role.lowercase().contains(q) ||
                peer.statusNote.lowercase().contains(q)
            matchesFilter && matchesQuery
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
                .widthIn(max = 760.dp)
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
                    Text("TEAM DIRECTORY", style = MaterialTheme.typography.labelMedium, color = colors.mesh)
                    Text(
                        text = "${snapshot.totalOnlinePeers} Online · ${snapshot.allPeers.size} Total",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                OutlinedButton(
                    onClick = onEditMyProfile,
                    modifier = Modifier.testTag("team_edit_profile_button")
                ) {
                    Text("Console")
                }
            }

            if (settings.inviteCode.isNotBlank()) {
                Surface(
                    color = colors.gatewaySoft.copy(alpha = 0.7f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, colors.gateway.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("team_invite_code_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Crew Invite Code",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.gateway
                            )
                            Text(
                                text = settings.inviteCode,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        OutlinedButton(
                            onClick = onCopyInviteCode,
                            modifier = Modifier.testTag("team_copy_invite_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.cd_copy_invite), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy")
                        }
                    }
                }
            }

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search name, role, or status...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(100.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("team_search_input")
            )

            // Filter Chips Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RosterFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.bridgeSoft,
                            selectedLabelColor = colors.bridge
                        ),
                        modifier = Modifier.testTag("roster_filter_${f.name.lowercase()}")
                    )
                }
            }

            // Self card pinned at top
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onEditMyProfile)
                    .testTag("team_my_card"),
                color = colors.bridgeSoft.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, colors.bridge.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    UserAvatar(
                        name = settings.displayName,
                        key = settings.nodeId,
                        avatarBase64 = settings.avatarBase64,
                        size = 44.dp,
                        borderColor = colors.bridge
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${settings.displayName} (You)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val roleText = settings.role.ifBlank { "Tap to add your role & phone" }
                        Text(
                            text = "$roleText · ${snapshot.autoStatusLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (snapshot.isBridgeActive) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.gatewaySoft)
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text("BRIDGE", style = MaterialTheme.typography.labelSmall, color = colors.gateway)
                        }
                    }
                }
            }

            if (filteredPeers.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Group, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                        Text(
                            text = if (snapshot.allPeers.isEmpty()) "No teammates connected yet" else "No matches for this filter",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Share your invite code from Setup so up to 20 phones join channel ${settings.channelCode}. Offline teammates appear automatically through any nearby bridge phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(filteredPeers, key = { it.nodeId }) { peer ->
                        val distLabel = if (myLoc != null && peer.hasLocation) {
                            GeoUtils.formatDistance(
                                GeoUtils.distanceMeters(
                                    myLoc.latitude, myLoc.longitude,
                                    peer.latitude!!, peer.longitude!!
                                )
                            )
                        } else null

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { selectedPeer = peer }
                                .testTag("team_member_${peer.nodeId}"),
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                                    size = 44.dp
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                                        if (peer.isAdmin) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(colors.gatewaySoft)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text("ADMIN", style = MaterialTheme.typography.labelSmall, color = colors.gateway)
                                            }
                                        }
                                        if (peer.nodeId in snapshot.mutedNodeIds) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(colors.faultSoft)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text("MUTED", style = MaterialTheme.typography.labelSmall, color = colors.fault)
                                            }
                                        }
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
                                                    color = Color(0xFFB26A00)
                                                )
                                            }
                                        }
                                        ConnectionBadgePill(peer.connectionBadge)
                                    }
                                    val desc = buildString {
                                        if (peer.role.isNotBlank()) append("${peer.role} · ")
                                        append(peer.statusNote.ifBlank { "Available" })
                                    }
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val route = buildString {
                                        if (peer.bridgeGatewayName.isNotBlank() && !peer.peerHasInternet) {
                                            append("via ${peer.bridgeGatewayName} (Bridge) · ")
                                        }
                                        if (distLabel != null) append("$distLabel · ")
                                        append(formatRelativeAge(peer.lastSeenMs))
                                    }
                                    Text(
                                        text = route,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.bridge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onOpenPrivateTalk(peer) },
                                        modifier = Modifier.testTag("team_talk_${peer.nodeId}")
                                    ) {
                                        Icon(
                                            Icons.Rounded.Mic,
                                            contentDescription = stringResource(R.string.cd_private_talk),
                                            tint = colors.mesh
                                        )
                                    }
                                    IconButton(
                                        onClick = { onOpenPrivateChat(peer) },
                                        modifier = Modifier.testTag("team_chat_${peer.nodeId}")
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

    // Teammate Profile Detail Sheet
    val peer = selectedPeer
    if (peer != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedPeer = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    UserAvatar(
                        name = peer.displayName,
                        key = peer.nodeId,
                        avatarBase64 = peer.avatarBase64,
                        size = 64.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(peer.displayName, style = MaterialTheme.typography.headlineMedium)
                        Text(
                            peer.role.ifBlank { "Team Member" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        ConnectionBadgePill(peer.connectionBadge)
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ProfileDetailRow("Automatic Status", peer.statusNote.ifBlank { "Online" })
                ProfileDetailRow("Last Seen", formatRelativeAge(peer.lastSeenMs))
                ProfileDetailRow(
                    "Connection Path",
                    when {
                        peer.isDirectMesh -> "Direct Nearby Mesh (1 hop)"
                        peer.bridgeGatewayName.isNotBlank() && !peer.peerHasInternet ->
                            "Bridged through ${peer.bridgeGatewayName} → Internet"
                        peer.viaInternet -> "Encrypted Internet Bridge"
                        peer.viaMesh -> "Multi-hop Mesh (${peer.hopsAway} hops)"
                        else -> "Offline (cached profile)"
                    }
                )
                if (peer.phoneNumber.isNotBlank()) {
                    ProfileDetailRow("Phone", peer.phoneNumber)
                }
                if (peer.hasLocation) {
                    val dist = if (myLoc != null) {
                        GeoUtils.formatDistance(
                            GeoUtils.distanceMeters(myLoc.latitude, myLoc.longitude, peer.latitude!!, peer.longitude!!)
                        ) + " away"
                    } else "Shared"
                    ProfileDetailRow(
                        "Location",
                        "$dist (${String.format("%.4f", peer.latitude)}, ${String.format("%.4f", peer.longitude)})"
                    )
                }

                // Primary private actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            selectedPeer = null
                            onOpenPrivateTalk(peer)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.mesh),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sheet_private_talk_button")
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Private Talk", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            selectedPeer = null
                            onOpenPrivateChat(peer)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.bridge),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sheet_private_chat_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chat / Photo", maxLines = 1)
                    }
                }

                // Quick Private Urgent Alarm button
                OutlinedButton(
                    onClick = {
                        selectedPeer = null
                        onSendAlarmToPeer(peer)
                    },
                    border = BorderStroke(1.dp, Color(0xFFD93025).copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sheet_send_alarm_button")
                ) {
                    Icon(Icons.Rounded.Campaign, contentDescription = null, tint = Color(0xFFD93025), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.alarm_send_title), color = Color(0xFFD93025))
                }

                // Group Admin Moderation Control
                if (snapshot.isGroupAdmin && !peer.isAdmin) {
                    val isMuted = peer.nodeId in snapshot.mutedNodeIds
                    OutlinedButton(
                        onClick = {
                            onAdminToggleMutePeer(peer)
                            selectedPeer = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sheet_admin_mute_button")
                    ) {
                        Text(if (isMuted) "Unmute ${peer.displayName}" else "Admin Mute ${peer.displayName}")
                    }
                }

                // Secondary location & SIM call actions
                if (peer.hasLocation || peer.phoneNumber.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (peer.hasLocation) {
                            OutlinedButton(
                                onClick = {
                                    selectedPeer = null
                                    onLocatePeer(peer)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sheet_locate_button")
                            ) {
                                Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Show on Map", maxLines = 1)
                            }
                        }
                        if (peer.phoneNumber.isNotBlank()) {
                            OutlinedButton(
                                onClick = { dialPhoneNumber(context, peer.phoneNumber) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sheet_dial_button")
                            ) {
                                Icon(Icons.Rounded.Phone, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("SIM Call", maxLines = 1)
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
private fun ProfileDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
