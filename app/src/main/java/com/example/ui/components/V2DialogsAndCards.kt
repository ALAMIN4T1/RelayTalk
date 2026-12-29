package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AlarmAlert
import com.example.core.AppLanguage
import com.example.core.PeerInfo
import com.example.core.PowerMode
import com.example.core.RemoteReleaseInfo
import com.example.data.AppSettings
import com.example.ui.theme.RadioTheme
import java.util.Locale

@Composable
fun UrgentAlarmOverlay(
    alarm: AlarmAlert,
    onAcknowledge: () -> Unit,
    onSilence: () -> Unit,
    onViewPin: (() -> Unit)? = null
) {
    val pulse by rememberInfiniteTransition(label = "alarm_pulse").animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(520),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alarm_scale"
    )
    val alertRed = Color(0xFFD93025)
    val deepRed = Color(0xFF7A1410)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD90E1116))
            .padding(20.dp)
            .testTag("urgent_alarm_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(2.dp, alertRed),
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .scale(pulse)
                        .clip(CircleShape)
                        .background(alertRed),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = stringResource(R.string.alarm_incoming_badge),
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = alertRed.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(R.string.alarm_incoming_badge),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = alertRed,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Text(
                    text = alarm.senderName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = alarm.message,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = alarm.routeSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (alarm.acknowledgedBy.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.alarm_ack_count, alarm.acknowledgedBy.size) +
                            " (${alarm.acknowledgedBy.joinToString(", ")})",
                        style = MaterialTheme.typography.labelSmall,
                        color = RadioTheme.colors.mesh,
                        textAlign = TextAlign.Center
                    )
                }

                Button(
                    onClick = onAcknowledge,
                    colors = ButtonDefaults.buttonColors(containerColor = alertRed),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("alarm_acknowledge_button")
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.alarm_acknowledge),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onSilence,
                        border = BorderStroke(1.dp, deepRed.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("alarm_silence_button")
                    ) {
                        Icon(Icons.Rounded.NotificationsOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.alarm_silence), maxLines = 1)
                    }
                    if (onViewPin != null) {
                        OutlinedButton(
                            onClick = onViewPin,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("alarm_view_pin_button")
                        ) {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.alarm_view_pin), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SendAlarmDialog(
    targetPeer: PeerInfo?,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var message by remember { mutableStateOf("") }
    val titleText = if (targetPeer != null) {
        "${stringResource(R.string.alarm_send_title)} · ${targetPeer.displayName}"
    } else {
        stringResource(R.string.alarm_send_title)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Campaign,
                contentDescription = null,
                tint = Color(0xFFD93025)
            )
        },
        title = { Text(titleText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.alarm_send_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = message,
                    onValueChange = { if (it.length <= 140) message = it },
                    placeholder = { Text(stringResource(R.string.alarm_message_placeholder)) },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alarm_message_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSend(message) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD93025)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("alarm_send_confirm_button")
            ) {
                Text(stringResource(R.string.alarm_send_action), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.alarm_cancel))
            }
        }
    )
}

@Composable
fun AnnouncementBanner(
    text: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.bridgeSoft,
        border = BorderStroke(1.dp, colors.bridge.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("remote_announcement_banner")
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.Campaign, contentDescription = null, tint = colors.bridge)
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.dismiss))
            }
        }
    }
}

@Composable
fun UpdateAvailableBanner(
    release: RemoteReleaseInfo,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.meshSoft,
        border = BorderStroke(1.dp, colors.mesh.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("update_available_banner")
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = colors.mesh)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.update_available_title, release.versionName),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                if (release.changelog.isNotBlank()) {
                    Text(
                        text = release.changelog,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Button(
                onClick = onDownload,
                colors = ButtonDefaults.buttonColors(containerColor = colors.mesh),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.update_download_btn), color = Color.White, maxLines = 1)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.dismiss))
            }
        }
    }
}

@Composable
fun UpdatesAndLanguageCard(
    settings: AppSettings,
    currentVersionName: String,
    isChecking: Boolean,
    statusText: String,
    availableUpdate: RemoteReleaseInfo?,
    onSelectLanguage: (String) -> Unit,
    onCheckUpdates: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = RadioTheme.colors
    var urlInput by remember(settings.updateManifestUrl) { mutableStateOf(settings.updateManifestUrl) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("updates_language_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = colors.bridge)
                Text(
                    text = stringResource(R.string.updates_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.language_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                AppLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = settings.languageCode == lang.code,
                        onClick = { onSelectLanguage(lang.code) },
                        label = { Text(lang.nativeLabel) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("lang_chip_${lang.code}")
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = stringResource(R.string.update_current_version, currentVersionName),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text(stringResource(R.string.update_url_label)) },
                placeholder = { Text(stringResource(R.string.update_url_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("update_manifest_url_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { onCheckUpdates(urlInput) },
                    enabled = !isChecking,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.bridge),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("check_updates_button")
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.update_checking), color = Color.White)
                    } else {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.update_check_btn), color = Color.White)
                    }
                }
                if (statusText.isNotBlank()) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (availableUpdate != null && availableUpdate.downloadUrl.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.meshSoft,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.update_available_title, availableUpdate.versionName),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.mesh
                        )
                        if (availableUpdate.changelog.isNotBlank()) {
                            Text(
                                text = availableUpdate.changelog,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(availableUpdate.downloadUrl)))
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.mesh),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.update_download_btn), color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SoundMicStudioCard(
    settings: AppSettings,
    isMicTesting: Boolean,
    micTestLevel: Float,
    onVoiceVolumeChange: (Int) -> Unit,
    onAlarmVolumeChange: (Int) -> Unit,
    onMicGainChange: (Float) -> Unit,
    onToggleNoiseSuppression: (Boolean) -> Unit,
    onToggleEchoCancellation: (Boolean) -> Unit,
    onToggleSpeakerphone: (Boolean) -> Unit,
    onToggleMicTest: () -> Unit
) {
    val context = LocalContext.current
    val colors = RadioTheme.colors
    var voiceVol by remember(settings.voiceVolumePercent) { mutableStateOf(settings.voiceVolumePercent.toFloat()) }
    var alarmVol by remember(settings.alarmVolumePercent) { mutableStateOf(settings.alarmVolumePercent.toFloat()) }
    var micGain by remember(settings.micGain) { mutableStateOf(settings.micGain) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sound_mic_studio_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = colors.bridge)
                Column {
                    Text(
                        text = stringResource(R.string.studio_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.studio_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Voice volume
            StudioSliderRow(
                label = stringResource(R.string.studio_voice_volume),
                valueLabel = "${voiceVol.toInt()}%",
                value = voiceVol,
                range = 10f..100f,
                onValueChange = { voiceVol = it },
                onValueChangeFinished = { onVoiceVolumeChange(voiceVol.toInt()) }
            )

            // Alarm volume
            StudioSliderRow(
                label = stringResource(R.string.studio_alarm_volume),
                valueLabel = "${alarmVol.toInt()}%",
                value = alarmVol,
                range = 20f..100f,
                onValueChange = { alarmVol = it },
                onValueChangeFinished = { onAlarmVolumeChange(alarmVol.toInt()) }
            )

            // Mic Gain DSP
            StudioSliderRow(
                label = stringResource(R.string.studio_mic_gain),
                valueLabel = String.format(Locale.US, "%.1f×", micGain),
                value = micGain,
                range = 0.5f..3.0f,
                onValueChange = { micGain = it },
                onValueChangeFinished = { onMicGainChange(micGain) }
            )

            // Live Mic Test meter
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleMicTest,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("studio_mic_test_button")
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isMicTesting) stringResource(R.string.studio_stop_test)
                        else stringResource(R.string.studio_test_mic)
                    )
                }
                LinearProgressIndicator(
                    progress = { if (isMicTesting) micTestLevel.coerceIn(0f, 1f) else 0f },
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(100.dp)),
                    color = if (micTestLevel > 0.85f) Color(0xFFD93025) else colors.mesh,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            StudioToggleRow(
                title = stringResource(R.string.studio_noise_suppression),
                checked = settings.noiseSuppressionEnabled,
                onCheckedChange = onToggleNoiseSuppression
            )
            StudioToggleRow(
                title = stringResource(R.string.studio_echo_cancel),
                checked = settings.echoCancellationEnabled,
                onCheckedChange = onToggleEchoCancellation
            )
            StudioToggleRow(
                title = stringResource(R.string.studio_speaker_mode),
                checked = settings.speakerphoneMode,
                onCheckedChange = onToggleSpeakerphone
            )

            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.studio_dnd_guide))
            }
        }
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = RadioTheme.colors.bridge)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            onValueChangeFinished = onValueChangeFinished
        )
    }
}

@Composable
private fun StudioToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun BatteryKeepAliveCard(
    settings: AppSettings,
    onSelectPowerMode: (PowerMode) -> Unit
) {
    val context = LocalContext.current
    val colors = RadioTheme.colors
    val isIgnoringBattery = remember {
        runCatching {
            val pm = context.getSystemService(PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
    }
    var showOemTips by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("battery_keep_alive_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.BatterySaver, contentDescription = null, tint = colors.mesh)
                Column {
                    Text(
                        text = stringResource(R.string.battery_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.battery_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val modes = listOf(
                    PowerMode.PERFORMANCE to stringResource(R.string.power_performance),
                    PowerMode.BALANCED_ECO to stringResource(R.string.power_balanced),
                    PowerMode.ULTRA_SAVER to stringResource(R.string.power_ultra)
                )
                modes.forEach { (mode, label) ->
                    FilterChip(
                        selected = settings.powerMode == mode,
                        onClick = { onSelectPowerMode(mode) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("power_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isIgnoringBattery) colors.meshSoft else Color(0xFFFFF4E5),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !isIgnoringBattery) {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                )
                            } else {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (isIgnoringBattery) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (isIgnoringBattery) colors.mesh else Color(0xFFB26A00)
                    )
                    Text(
                        text = if (isIgnoringBattery) stringResource(R.string.battery_unrestricted)
                        else stringResource(R.string.battery_optimized),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isIgnoringBattery) colors.mesh else Color(0xFF7A4A00),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.battery_open_settings))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { showOemTips = !showOemTips },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.oem_tips_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (showOemTips) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null
                )
            }
            AnimatedVisibility(visible = showOemTips) {
                Text(
                    text = stringResource(R.string.oem_tips_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
