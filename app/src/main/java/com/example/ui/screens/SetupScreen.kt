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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AppLanguage
import com.example.core.BdPhoneValidator
import com.example.core.LanState
import com.example.core.MeshRadioMode
import com.example.core.OperatingSchedule
import com.example.core.PowerMode
import com.example.core.RadioSnapshot
import com.example.core.RemoteReleaseInfo
import com.example.core.TalkMode
import com.example.data.AppSettings
import com.example.network.LocalLanMeshTransport
import com.example.ui.components.BatteryKeepAliveCard
import com.example.ui.components.CollapsibleSectionCard
import com.example.ui.components.OperatingScheduleCard
import com.example.ui.components.SoundMicStudioCard
import com.example.ui.components.UpdatesAndLanguageCard
import com.example.ui.components.UserAvatar
import com.example.ui.theme.RadioTheme
import com.example.ui.theme.ThemeMode

@Composable
fun SetupScreen(
    settings: AppSettings,
    snapshot: RadioSnapshot,
    isAdmin: Boolean = false,
    autoStatusLabel: String,
    onSaveProfile: (name: String, role: String, statusNote: String, phone: String) -> Unit,
    onUpdateCloudProfile: (name: String, bdPhone: String) -> Unit = { _, _ -> },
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
    onAdminToggleMuteAll: () -> Unit,
    onAdminReleaseFloor: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    currentVersionName: String = "2.1",
    isCheckingUpdates: Boolean = false,
    updateStatusText: String = "",
    availableUpdate: RemoteReleaseInfo? = null,
    isMicTesting: Boolean = false,
    micTestLevel: Float = 0f,
    onSelectPowerMode: (PowerMode) -> Unit = {},
    onSelectLanguage: (String) -> Unit = {},
    onCheckUpdates: (String) -> Unit = {},
    onVoiceVolumeChange: (Int) -> Unit = {},
    onAlarmVolumeChange: (Int) -> Unit = {},
    onMicGainChange: (Float) -> Unit = {},
    onToggleNoiseSuppression: (Boolean) -> Unit = {},
    onToggleEchoCancellation: (Boolean) -> Unit = {},
    onToggleSpeakerphone: (Boolean) -> Unit = {},
    onToggleMicTest: () -> Unit = {},
    onEditPinnedLink: () -> Unit = {},
    onUpdateSchedule: (OperatingSchedule) -> Unit = {},
    onSignOut: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    val scroll = rememberScrollState()

    var nameInput by remember(settings.accountUid, settings.displayName) { mutableStateOf(settings.displayName) }
    var phoneInput by remember(settings.accountUid, settings.phoneNumber) { mutableStateOf(settings.phoneNumber) }
    val phoneValid = phoneInput.isEmpty() || BdPhoneValidator.isValid(phoneInput)

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickProfilePhoto(uri)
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "RELAYTALK 2.1",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isAdmin) colors.gateway else colors.bridge
                    )
                    Text(
                        text = stringResource(if (isAdmin) R.string.nav_console else R.string.nav_account),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isAdmin) colors.gatewaySoft else colors.bridgeSoft)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isAdmin) "ADMIN" else "CREW",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isAdmin) colors.gateway else colors.bridge
                    )
                }
            }

            // Account & Profile Card (Minimal, verified email + BD phone)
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
                                size = 56.dp,
                                borderColor = if (isAdmin) colors.gateway else colors.bridge
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(colors.bridge),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.CameraAlt,
                                    contentDescription = stringResource(R.string.cd_pick_photo),
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = settings.activeChannelName.ifBlank { settings.channelCode },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Email, contentDescription = null, tint = colors.mesh, modifier = Modifier.size(13.dp))
                                Text(
                                    text = settings.accountEmail.ifBlank { "Verified Google Account" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.mesh,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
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
                        onValueChange = { nameInput = it.take(40) },
                        label = { Text("Full Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unit_name_input")
                    )

                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it.take(16) },
                        label = { Text("Bangladeshi Phone Number") },
                        placeholder = { Text("017XXXXXXXX or +88017XXXXXXXX") },
                        isError = !phoneValid,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        supportingText = {
                            if (!phoneValid) Text("Use valid BD format (013–019, 11 digits).")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_phone_input")
                    )

                    Button(
                        onClick = {
                            val normalized = BdPhoneValidator.normalizeToE164(phoneInput)
                            if (normalized != null) {
                                onUpdateCloudProfile(nameInput.trim(), normalized)
                            } else {
                                onSaveProfile(nameInput.trim(), settings.role, autoStatusLabel, phoneInput.trim())
                            }
                        },
                        enabled = nameInput.trim().isNotEmpty() && phoneValid,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isAdmin) colors.gateway else colors.bridge
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_profile_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Account")
                    }
                }
            }

            // Admin-Only Channel Management Controls (clean, top-level)
            if (isAdmin) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_channel_card"),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, colors.gateway.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, tint = colors.gateway, modifier = Modifier.size(20.dp))
                            Text("Channel Control", style = MaterialTheme.typography.titleMedium)
                        }

                        // Invite code row
                        Surface(
                            color = colors.gatewaySoft.copy(alpha = 0.65f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Crew Invite Code (${settings.channelCode})", style = MaterialTheme.typography.labelSmall, color = colors.gateway)
                                    Text(
                                        text = settings.inviteCode.ifBlank { settings.channelCode },
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                OutlinedButton(
                                    onClick = onCopyInviteCode,
                                    modifier = Modifier.testTag("copy_invite_button")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.cd_copy_invite), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy")
                                }
                            }
                        }

                        // Pinned Link row
                        Surface(
                            color = colors.bridgeSoft.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable(onClick = onEditPinnedLink)
                                .testTag("console_pinned_link_row")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = null, tint = colors.bridge, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (snapshot.pinnedLink.isPresent) snapshot.pinnedLink.title else "Add Pinned Link",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (snapshot.pinnedLink.isPresent) snapshot.pinnedLink.url else "Opens inside app for all Crew",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.bridge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text("Edit", style = MaterialTheme.typography.labelLarge, color = colors.bridge)
                            }
                        }

                        // Quick Floor Control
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
                    }
                }

                // Scheduled On/Off Timeframe (Admin only)
                OperatingScheduleCard(
                    schedule = settings.operatingSchedule,
                    reasonLabel = snapshot.scheduleReasonLabel,
                    onSaveSchedule = onUpdateSchedule
                )
            }

            // Quick Language & Appearance Card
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
                    Text(stringResource(R.string.language_label), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.languageCode.equals(lang.code, ignoreCase = true),
                                onClick = { onSelectLanguage(lang.code) },
                                label = { Text(lang.nativeLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.bridgeSoft,
                                    selectedLabelColor = colors.bridge
                                ),
                                modifier = Modifier.testTag("setup_lang_${lang.code}")
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Appearance", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ThemeMode.SYSTEM to "System",
                            ThemeMode.LIGHT to "Light",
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

            // Collapsible: Sound & Mic Studio
            CollapsibleSectionCard(
                icon = Icons.Rounded.GraphicEq,
                tint = colors.bridge,
                title = stringResource(R.string.studio_title),
                subtitle = "Voice ${settings.voiceVolumePercent}% · Alarm ${settings.alarmVolumePercent}% · Mic ${String.format("%.1fx", settings.micGain)}",
                testTag = "section_sound_studio"
            ) {
                SoundMicStudioCard(
                    settings = settings,
                    isMicTesting = isMicTesting,
                    micTestLevel = micTestLevel,
                    onVoiceVolumeChange = onVoiceVolumeChange,
                    onAlarmVolumeChange = onAlarmVolumeChange,
                    onMicGainChange = onMicGainChange,
                    onToggleNoiseSuppression = onToggleNoiseSuppression,
                    onToggleEchoCancellation = onToggleEchoCancellation,
                    onToggleSpeakerphone = onToggleSpeakerphone,
                    onToggleMicTest = onToggleMicTest
                )
            }

            // Collapsible: Battery & Updates
            CollapsibleSectionCard(
                icon = Icons.Rounded.BatterySaver,
                tint = colors.mesh,
                title = "Battery & App Updates",
                subtitle = "${settings.powerMode.label} · v$currentVersionName",
                testTag = "section_battery_updates"
            ) {
                BatteryKeepAliveCard(
                    settings = settings,
                    onSelectPowerMode = onSelectPowerMode
                )
                UpdatesAndLanguageCard(
                    settings = settings,
                    currentVersionName = currentVersionName,
                    isChecking = isCheckingUpdates,
                    statusText = updateStatusText,
                    availableUpdate = availableUpdate,
                    onSelectLanguage = onSelectLanguage,
                    onCheckUpdates = onCheckUpdates
                )
            }

            // Collapsible: Radio Preferences (Clean & compact for Crew, full options for Admin)
            CollapsibleSectionCard(
                icon = Icons.Rounded.Tune,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                title = if (isAdmin) "Advanced Radio & Wi-Fi LAN" else "More Settings",
                subtitle = if (isAdmin) "Mesh, Wi-Fi LAN booster, talk mode & background receiver" else "Talk mode, volume PTT & background receiver",
                testTag = "section_more_settings"
            ) {
                Text("Talk Button Mode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                        label = { Text("Tap Latch") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.bridgeSoft,
                            selectedLabelColor = colors.bridge
                        ),
                        modifier = Modifier.testTag("talk_mode_latch_chip")
                    )
                }

                SettingToggleRow(
                    icon = Icons.Rounded.Mic,
                    title = "Volume Button Push-to-Talk",
                    subtitle = "Hold Volume Up/Down to talk",
                    checked = settings.volumePttEnabled,
                    onCheckedChange = onToggleVolumePtt,
                    testTag = "toggle_volume_ptt"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingToggleRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Auto-Play Live Voice",
                    subtitle = "Play incoming voice out loud automatically",
                    checked = settings.autoPlayIncoming,
                    onCheckedChange = onToggleAutoPlay,
                    testTag = "toggle_auto_play"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingToggleRow(
                    icon = Icons.Rounded.BatterySaver,
                    title = "Always-On Live Receiver",
                    subtitle = "Keep listening when locked or in another app",
                    checked = settings.pocketRelayMode,
                    onCheckedChange = onTogglePocketRelay,
                    testTag = "toggle_pocket_relay"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingToggleRow(
                    icon = Icons.Rounded.Smartphone,
                    title = "Keep Screen On",
                    subtitle = "Prevent sleep while on shift",
                    checked = settings.keepScreenOn,
                    onCheckedChange = onToggleKeepScreenOn,
                    testTag = "toggle_screen_on"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingToggleRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Walkie-Talkie Chirp",
                    subtitle = "Beep when starting and ending talk",
                    checked = settings.rogerBeep,
                    onCheckedChange = onToggleRogerBeep,
                    testTag = "toggle_roger_beep"
                )

                if (isAdmin) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Offline Radio Topology", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                    SettingToggleRow(
                        icon = Icons.Rounded.WifiTethering,
                        title = "Auto Wi-Fi LAN Booster",
                        subtitle = snapshot.lanStatusNote,
                        checked = settings.lanEnabled,
                        onCheckedChange = onToggleLan,
                        testTag = "toggle_lan"
                    )
                    if (snapshot.lanRssiDbm < 0) {
                        val normalized = ((snapshot.lanRssiDbm + 95f) / 55f).coerceIn(0.05f, 1f)
                        Text(
                            text = "Signal: ${snapshot.lanRssiDbm} dBm (${LocalLanMeshTransport.signalLabel(snapshot.lanRssiDbm)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.mesh
                        )
                        LinearProgressIndicator(
                            progress = { normalized },
                            color = colors.mesh,
                            trackColor = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenHotspotSettings,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_hotspot_settings_button")
                        ) {
                            Icon(Icons.Rounded.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Hotspot")
                        }
                        OutlinedButton(
                            onClick = onOpenWifiSettings,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_wifi_settings_button")
                        ) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Wi-Fi")
                        }
                    }
                    SettingToggleRow(
                        icon = Icons.Rounded.LocationOn,
                        title = "Share My Live Location",
                        subtitle = "Send GPS pin to Admin map",
                        checked = settings.shareLocation,
                        onCheckedChange = onToggleShareLocation,
                        testTag = "toggle_share_location"
                    )
                    SettingToggleRow(
                        icon = Icons.Rounded.Hub,
                        title = "Nearby Offline Mesh",
                        subtitle = "Bluetooth + Wi-Fi Direct auto-relay",
                        checked = settings.meshEnabled,
                        onCheckedChange = onToggleMesh,
                        testTag = "toggle_mesh"
                    )
                    SettingToggleRow(
                        icon = Icons.Rounded.Public,
                        title = "Encrypted Internet Bridge",
                        subtitle = "Bridge offline phones to distant teammates",
                        checked = settings.internetEnabled,
                        onCheckedChange = onToggleInternet,
                        testTag = "toggle_internet"
                    )
                    Text(
                        text = stringResource(R.string.range_physics_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Sign Out button
            OutlinedButton(
                onClick = onSignOut,
                border = BorderStroke(1.dp, colors.fault.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = colors.fault, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign Out", color = colors.fault)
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
            .padding(vertical = 8.dp),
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
