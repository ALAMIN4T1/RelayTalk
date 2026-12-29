package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.LanState
import com.example.core.MeshRadioMode
import com.example.core.RadioSnapshot
import com.example.core.TalkMode
import com.example.data.AppSettings
import com.example.network.LocalLanMeshTransport
import com.example.ui.components.UserAvatar
import com.example.ui.theme.RadioTheme
import com.example.ui.theme.ThemeMode

@Composable
fun SetupScreen(
    settings: AppSettings,
    snapshot: RadioSnapshot,
    autoStatusLabel: String,
    onSaveProfile: (name: String, role: String, statusNote: String, phone: String) -> Unit,
    onPickProfilePhoto: (Uri) -> Unit,
    onClearProfilePhoto: () -> Unit,
    onSaveChannel: (channelCode: String, passphrase: String) -> Unit,
    onCopyInviteCode: () -> Unit,
    onApplyInviteCode: (String) -> Boolean,
    onToggleInternet: (Boolean) -> Unit,
    onToggleMesh: (Boolean) -> Unit,
    onToggleLan: (Boolean) -> Unit,
    onOpenHotspotSettings: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onToggleShareLocation: (Boolean) -> Unit,
    onToggleVolumePtt: (Boolean) -> Unit,
    onToggleRogerBeep: (Boolean) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onTogglePocketRelay: (Boolean) -> Unit,
    onToggleAutoPlay: (Boolean) -> Unit,
    onSelectTalkMode: (TalkMode) -> Unit,
    onSelectMeshRadioMode: (MeshRadioMode) -> Unit,
    onUnlockAdmin: (String) -> Boolean,
    onLockAdmin: () -> Unit,
    onUpdateAdminPin: (String) -> Unit,
    onAdminToggleMuteAll: () -> Unit,
    onAdminReleaseFloor: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    val scroll = rememberScrollState()

    var nameInput by remember(settings.nodeId) { mutableStateOf(settings.displayName) }
    var roleInput by remember(settings.nodeId) { mutableStateOf(settings.role) }
    var phoneInput by remember(settings.nodeId) { mutableStateOf(settings.phoneNumber) }

    var channelInput by remember(settings.nodeId) { mutableStateOf(settings.channelCode) }
    var passInput by remember(settings.nodeId) { mutableStateOf(settings.passphrase) }
    var inviteInput by remember { mutableStateOf("") }
    var inviteError by remember { mutableStateOf(false) }
    var showPass by remember { mutableStateOf(false) }
    var adminPinInput by remember { mutableStateOf("") }
    var newAdminPinInput by remember { mutableStateOf("") }
    var adminPinError by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickProfilePhoto(uri)
    }

    LaunchedEffect(settings.channelCode, settings.passphrase) {
        channelInput = settings.channelCode
        passInput = settings.passphrase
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
                .widthIn(max = 700.dp)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Column {
                Text("PROFILE & SETTINGS", style = MaterialTheme.typography.labelMedium, color = colors.bridge)
                Text("Setup", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
            }

            // My Team Profile Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Person, contentDescription = null, tint = colors.bridge, modifier = Modifier.size(18.dp))
                        Text("My Team Profile", style = MaterialTheme.typography.titleMedium)
                    }

                    // Avatar Picker Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("pick_profile_photo_button")
                        ) {
                            UserAvatar(
                                name = nameInput.ifBlank { settings.displayName },
                                key = settings.nodeId,
                                avatarBase64 = settings.avatarBase64,
                                size = 64.dp,
                                borderColor = colors.bridge
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(colors.bridge),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.CameraAlt,
                                    contentDescription = stringResource(R.string.cd_pick_photo),
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Profile Photo", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Tap to pick a photo (auto-shrunk to ~2 KB so it works over offline mesh).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (settings.avatarBase64.isNotBlank()) {
                                TextButton(
                                    onClick = onClearProfilePhoto,
                                    modifier = Modifier.testTag("remove_photo_button")
                                ) {
                                    Text("Remove photo")
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it.take(24) },
                        label = { Text("Display Name") },
                        placeholder = { Text("e.g. Ali Rahman") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unit_name_input")
                    )

                    OutlinedTextField(
                        value = roleInput,
                        onValueChange = { roleInput = it.take(30) },
                        label = { Text("Role / Department") },
                        placeholder = { Text("e.g. Floor Supervisor, Delivery, Security") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_role_input")
                    )

                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it.take(20) },
                        label = { Text("Contact Phone Number (optional)") },
                        placeholder = { Text("e.g. +1 555 0100") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_phone_input")
                    )

                    // Read-only automatic status (determined by the app)
                    Surface(
                        color = colors.meshSoft.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, colors.mesh.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auto_status_readonly_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Automatic Status: $autoStatusLabel",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.mesh
                            )
                            Text(
                                text = "Set automatically from live activity (In a Call, Talking Live, Listening, Online · Bridge/Mesh/Net, or Away).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Button(
                        onClick = { onSaveProfile(nameInput, roleInput, autoStatusLabel, phoneInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.bridge),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_profile_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save & Share Profile")
                    }
                }
            }

            // Team Channel & E2E Encryption Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.mesh, modifier = Modifier.size(18.dp))
                        Text("Team Channel & Encryption", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "All ~20 phones using the same Channel and Secret Passphrase automatically link, share GPS pins, and relay voice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = channelInput,
                        onValueChange = { channelInput = it.uppercase().take(18) },
                        label = { Text("Team Channel Code") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("channel_code_input")
                    )

                    OutlinedTextField(
                        value = passInput,
                        onValueChange = { passInput = it },
                        label = { Text("Secret Passphrase") },
                        singleLine = true,
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(
                                onClick = { showPass = !showPass },
                                modifier = Modifier.testTag("toggle_passphrase_button")
                            ) {
                                Icon(
                                    imageVector = if (showPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_passphrase)
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("passphrase_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSaveChannel(channelInput, passInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.mesh),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_team_button")
                        ) {
                            Text("Update Channel")
                        }
                        OutlinedButton(
                            onClick = onCopyInviteCode,
                            modifier = Modifier.testTag("copy_invite_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.cd_copy_invite), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Invite")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = inviteInput,
                            onValueChange = {
                                inviteInput = it
                                inviteError = false
                            },
                            label = { Text("Paste Invite Code (RT1-...)") },
                            isError = inviteError,
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("invite_code_input")
                        )
                        OutlinedButton(
                            onClick = {
                                val ok = onApplyInviteCode(inviteInput)
                                if (ok) {
                                    inviteInput = ""
                                    inviteError = false
                                } else inviteError = true
                            },
                            modifier = Modifier.testTag("join_invite_button")
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Join")
                        }
                    }
                    if (inviteError) {
                        Text(
                            text = "Invalid invite code. Paste the full RT1-... text from another phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fault
                        )
                    }
                }
            }

            // Group Admin Controls Card (Works over Equal Peer Mesh — Zero Server / Zero Hub Needed)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("group_admin_card"),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(
                    1.dp,
                    if (snapshot.isGroupAdmin) colors.gateway
                    else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (snapshot.isGroupAdmin) colors.gateway else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (snapshot.isGroupAdmin) "Group Admin Active" else "Group Admin Control",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (snapshot.isGroupAdmin) colors.gateway else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "Every phone relays equally with no central hub, while the Group Admin retains priority override (interrupt speakers), remote mute/unmute, and quiet-channel control.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!snapshot.isGroupAdmin) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = adminPinInput,
                                onValueChange = {
                                    adminPinInput = it.take(16)
                                    adminPinError = false
                                },
                                label = { Text("Admin PIN (default: 1234)") },
                                isError = adminPinError,
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("admin_pin_input")
                            )
                            Button(
                                onClick = {
                                    val ok = onUnlockAdmin(adminPinInput)
                                    if (ok) {
                                        adminPinInput = ""
                                        adminPinError = false
                                    } else {
                                        adminPinError = true
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.gateway),
                                modifier = Modifier.testTag("unlock_admin_button")
                            ) {
                                Text("Unlock")
                            }
                        }
                        if (adminPinError) {
                            Text(
                                text = "Incorrect Admin PIN.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.fault
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onAdminToggleMuteAll,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (snapshot.isChannelMutedByAdmin) colors.mesh else colors.fault
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("admin_mute_all_button")
                            ) {
                                Text(if (snapshot.isChannelMutedByAdmin) "Unlock Channel" else "Quiet All")
                            }
                            OutlinedButton(
                                onClick = onAdminReleaseFloor,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("admin_reset_floor_button")
                            ) {
                                Text("Reset Floor")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newAdminPinInput,
                                onValueChange = { newAdminPinInput = it.take(16) },
                                label = { Text("Change Admin PIN") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("new_admin_pin_input")
                            )
                            OutlinedButton(
                                onClick = {
                                    onUpdateAdminPin(newAdminPinInput)
                                    newAdminPinInput = ""
                                },
                                modifier = Modifier.testTag("save_admin_pin_button")
                            ) {
                                Text("Set PIN")
                            }
                        }

                        TextButton(
                            onClick = onLockAdmin,
                            modifier = Modifier.testTag("lock_admin_button")
                        ) {
                            Text("Exit Admin Mode (Return to Equal Peer)")
                        }
                    }
                }
            }

            // Optional Wi-Fi LAN Range Booster Card (Auto-active if on same Wi-Fi — Hotspot optional)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hotspot_lan_card"),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(
                    1.dp,
                    if (snapshot.lanState == LanState.CONNECTED) colors.mesh
                    else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (snapshot.lanIsHotspotHost) Icons.Rounded.WifiTethering else Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = if (snapshot.lanState == LanState.CONNECTED) colors.mesh else colors.bridge,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto Wi-Fi LAN Booster (Optional Hotspot)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Works automatically on shared Wi-Fi — no manual hub setup required",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.lanEnabled,
                            onCheckedChange = onToggleLan,
                            modifier = Modifier.testTag("toggle_lan")
                        )
                    }

                    // Live status & RSSI signal strength readout
                    Surface(
                        color = if (snapshot.lanState == LanState.CONNECTED) colors.meshSoft.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = snapshot.lanStatusNote,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (snapshot.lanState == LanState.CONNECTED) colors.mesh
                                else MaterialTheme.colorScheme.onSurface
                            )
                            if (snapshot.lanMyIp.isNotBlank()) {
                                val role = if (snapshot.lanIsHotspotHost) "Hotspot Host (Hub Relay ON)" else "Wi-Fi Client"
                                Text(
                                    text = "$role · IP ${snapshot.lanMyIp}${if (snapshot.lanGatewayIp.isNotBlank()) " · GW ${snapshot.lanGatewayIp}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (snapshot.lanRssiDbm < 0) {
                                val normalized = ((snapshot.lanRssiDbm + 95f) / 55f).coerceIn(0.05f, 1f)
                                val label = LocalLanMeshTransport.signalLabel(snapshot.lanRssiDbm)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Live Signal Meter: ${snapshot.lanRssiDbm} dBm ($label)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (snapshot.lanRssiDbm >= -76) colors.mesh else colors.gateway
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { normalized },
                                    color = when {
                                        snapshot.lanRssiDbm >= -67 -> colors.mesh
                                        snapshot.lanRssiDbm >= -78 -> colors.gateway
                                        else -> colors.fault
                                    },
                                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenHotspotSettings,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.bridge),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_hotspot_settings_button")
                        ) {
                            Icon(Icons.Rounded.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hotspot", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenWifiSettings,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_wifi_settings_button")
                        ) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Wi-Fi", maxLines = 1)
                        }
                    }

                    GuideStep("1", "Phone #1: Turn ON Mobile Hotspot (Mobile Data can stay OFF — zero internet needed).")
                    GuideStep("2", "Phones #2–#7: Connect to that Hotspot (or to an external Wi-Fi router / ESP32 AP with external antenna).")
                    GuideStep("3", "RelayTalk automatically relays voice, live floor lock, chat, photos & GPS over Wi-Fi LAN — even if the hotspot isolates clients.")
                }
            }

            // Hardware Controls, Location & Radios Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Controls, Location & Radios", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))

                    Text("Talk Button & Remote Mode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = settings.talkMode == TalkMode.HOLD,
                            onClick = { onSelectTalkMode(TalkMode.HOLD) },
                            label = { Text("Hold to Talk") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.bridgeSoft,
                                selectedLabelColor = colors.bridge
                            ),
                            modifier = Modifier.testTag("talk_mode_hold_chip")
                        )
                        FilterChip(
                            selected = settings.talkMode == TalkMode.LATCH,
                            onClick = { onSelectTalkMode(TalkMode.LATCH) },
                            label = { Text("Tap / Remote Latch") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.bridgeSoft,
                                selectedLabelColor = colors.bridge
                            ),
                            modifier = Modifier.testTag("talk_mode_latch_chip")
                        )
                    }
                    Text(
                        text = "Latch mode lets one tap (or Bluetooth headset/remote press) keep the mic locked ON until pressed again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(8.dp))

                    Text("Offline Radio Topology", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = settings.meshRadioMode == MeshRadioMode.CLUSTER,
                            onClick = { onSelectMeshRadioMode(MeshRadioMode.CLUSTER) },
                            label = { Text("Multi-Hop Mesh") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.meshSoft,
                                selectedLabelColor = colors.mesh
                            ),
                            modifier = Modifier.testTag("radio_mode_cluster_chip")
                        )
                        FilterChip(
                            selected = settings.meshRadioMode == MeshRadioMode.STAR,
                            onClick = { onSelectMeshRadioMode(MeshRadioMode.STAR) },
                            label = { Text("Hub Star Range") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.meshSoft,
                                selectedLabelColor = colors.mesh
                            ),
                            modifier = Modifier.testTag("radio_mode_star_chip")
                        )
                    }
                    Text(
                        text = "Hub Star uses Wi-Fi Direct around 1 central phone (best range for up to 7 phones). Multi-Hop Mesh links chain-to-chain across larger groups.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SettingToggleRow(
                        icon = Icons.Rounded.Mic,
                        title = "Volume Button Push-to-Talk",
                        subtitle = "Hold (or tap in Latch mode) Volume Up/Down inside the app",
                        checked = settings.volumePttEnabled,
                        onCheckedChange = onToggleVolumePtt,
                        testTag = "toggle_volume_ptt"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingToggleRow(
                        icon = Icons.Rounded.LocationOn,
                        title = "Share My Live Location",
                        subtitle = "Sends GPS pin to team map (even offline phones via bridge)",
                        checked = settings.shareLocation,
                        onCheckedChange = onToggleShareLocation,
                        testTag = "toggle_share_location"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingToggleRow(
                        icon = Icons.Rounded.Hub,
                        title = "Nearby Offline Mesh",
                        subtitle = "Bluetooth + Wi-Fi Direct auto-relay up to 7 hops",
                        checked = settings.meshEnabled,
                        onCheckedChange = onToggleMesh,
                        testTag = "toggle_mesh"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingToggleRow(
                        icon = Icons.Rounded.Public,
                        title = "Encrypted Internet Bridge",
                        subtitle = "Automatically bridges offline phones to distant teammates",
                        checked = settings.internetEnabled,
                        onCheckedChange = onToggleInternet,
                        testTag = "toggle_internet"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingToggleRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Auto-Play Live Voice",
                        subtitle = "Play incoming voice automatically out loud, even when inactive",
                        checked = settings.autoPlayIncoming,
                        onCheckedChange = onToggleAutoPlay,
                        testTag = "toggle_auto_play"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingToggleRow(
                        icon = Icons.Rounded.BatterySaver,
                        title = "Always-On Live Receiver",
                        subtitle = "Keep listening & relaying when phone is locked or in another app",
                        checked = settings.pocketRelayMode,
                        onCheckedChange = onTogglePocketRelay,
                        testTag = "toggle_pocket_relay"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingToggleRow(
                        icon = Icons.Rounded.Smartphone,
                        title = "Keep Screen On",
                        subtitle = "Best for counter or relay phones on shift",
                        checked = settings.keepScreenOn,
                        onCheckedChange = onToggleKeepScreenOn,
                        testTag = "toggle_screen_on"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingToggleRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Walkie-Talkie Chirp",
                        subtitle = "Subtle beep when starting, sending, and hearing voice",
                        checked = settings.rogerBeep,
                        onCheckedChange = onToggleRogerBeep,
                        testTag = "toggle_roger_beep"
                    )
                }
            }

            // Theme Picker (Default Follow System)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ThemeMode.SYSTEM to "Follow Phone",
                            ThemeMode.LIGHT to "Clean Light",
                            ThemeMode.DARK to "Dark"
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onSelectTheme(mode) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.bridgeSoft,
                                    selectedLabelColor = colors.bridge
                                ),
                                modifier = Modifier.testTag("theme_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // Clear #1 -> #2 -> #3 Bridge Guide
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.bridgeSoft,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, colors.bridge.copy(alpha = 0.25f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "How Your #1 · #2 · #3 Bridge Works",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.bridge
                    )
                    GuideStep("1", "Install RelayTalk on all phones (~20 supported) and tap Copy Invite → Join so every phone matches.")
                    GuideStep("2", "Phone #1 (You, Internet ON) acts as the automatic BRIDGE between nearby offline Phone #3 (2–4 m away, no internet) and far Phone #2 (Internet ON).")
                    GuideStep("3", "When #3 holds Volume Up/Down to talk, voice goes #3 → #1 → Internet → #2 automatically. Same for GPS pins and replies in reverse.")
                    Text(
                        text = "Uses free public TLS MQTT test brokers (EMQX / HiveMQ) with AES-256 end-to-end encryption.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Honest Range, Radio & Phone Settings Guide
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Offline Range & Phone Settings Tips",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    GuideStep("1", "Battery → Set RelayTalk to Unrestricted so Android keeps background live voice and relay active when the screen is off.")
                    GuideStep("2", "Keep Wi-Fi, Bluetooth, and Location ON on every phone. No router is needed — Wi-Fi Direct gives far better range than Bluetooth alone.")
                    GuideStep("3", "Developer Options (optional): Disable \"Wi-Fi scan throttling\" so nearby phones reconnect faster after moving apart.")
                    GuideStep("4", "Real-world limits: Smartphones do not contain VHF/UHF/LoRa walkie-talkie radios, and Android blocks raising Wi-Fi/Bluetooth power past hardware limits. Walls, floors, and bodies often shrink offline range to 3–10 m on Bluetooth; try Hub Star Range mode outdoors or bridge through any phone with mobile data.")
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(testTag))
    }
}

@Composable
private fun GuideStep(number: String, text: String) {
    val colors = RadioTheme.colors
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.bridge.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(number, style = MaterialTheme.typography.labelMedium, color = colors.bridge)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}
