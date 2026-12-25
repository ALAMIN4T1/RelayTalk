package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.LogCategory
import com.example.core.LogEntry
import com.example.core.PeerInfo
import com.example.data.AvatarUtils
import com.example.data.ChatMessageEntity
import com.example.data.VoiceClipEntity
import com.example.network.SmartRelayEngine
import com.example.ui.components.CrashAlertBanner
import com.example.ui.components.MiniWaveform
import com.example.ui.components.TransportTag
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatDurationSec
import com.example.ui.components.formatTimeShort
import com.example.ui.theme.RadioTheme

@Composable
fun ChatScreen(
    peers: List<PeerInfo>,
    activeThreadId: String,
    allMessages: List<ChatMessageEntity>,
    clips: List<VoiceClipEntity>,
    logs: List<LogEntry>,
    lastCrash: String?,
    isPlaying: Boolean,
    playingClipId: String?,
    playingProgress: Float,
    onSelectThread: (String) -> Unit,
    onSendText: (text: String, threadId: String) -> Unit,
    onSendPhoto: (uri: Uri, caption: String, threadId: String) -> Unit,
    onClearThread: (String) -> Unit,
    onOpenPrivateTalk: (PeerInfo) -> Unit,
    onReplayClip: (VoiceClipEntity) -> Unit,
    onStopPlayback: () -> Unit,
    onDeleteClip: (VoiceClipEntity) -> Unit,
    onClearAllClips: () -> Unit,
    onCopyLogs: () -> Unit,
    onClearLogs: () -> Unit,
    onCopyCrash: () -> Unit,
    onDismissCrash: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    var section by remember { mutableIntStateOf(0) } // 0 = Messages, 1 = Voice Clips, 2 = Log
    var messageDraft by remember { mutableStateOf("") }
    var fullScreenPhotoPath by remember { mutableStateOf<String?>(null) }

    val threadMessages = remember(allMessages, activeThreadId) {
        allMessages.filter { it.threadId == activeThreadId }
    }
    val activePeer = remember(peers, activeThreadId) {
        if (activeThreadId == SmartRelayEngine.TEAM_THREAD_ID) null
        else peers.firstOrNull { it.nodeId == activeThreadId }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSendPhoto(uri, messageDraft.trim(), activeThreadId)
            messageDraft = ""
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(threadMessages.size, section, activeThreadId) {
        if (section == 0 && threadMessages.isNotEmpty()) {
            listState.animateScrollToItem(threadMessages.lastIndex)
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
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("OFFLINE & ONLINE COMMS", style = MaterialTheme.typography.labelMedium, color = colors.bridge)
                    Text(
                        text = when (section) {
                            0 -> if (activePeer != null) activePeer.displayName else "Team Chat"
                            1 -> "Voice Clips"
                            else -> "Activity Log"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row {
                    if (section == 0 && activePeer != null) {
                        IconButton(
                            onClick = { onOpenPrivateTalk(activePeer) },
                            modifier = Modifier.testTag("chat_header_private_talk")
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Private talk", tint = colors.mesh)
                        }
                    }
                    if (section == 0 && threadMessages.isNotEmpty()) {
                        IconButton(onClick = { onClearThread(activeThreadId) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear chat", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (section == 1 && clips.isNotEmpty()) {
                        IconButton(onClick = onClearAllClips) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear clips", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (section == 2) {
                        IconButton(onClick = onCopyLogs, modifier = Modifier.testTag("copy_logs_button")) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.cd_copy_logs))
                        }
                        IconButton(onClick = onClearLogs, modifier = Modifier.testTag("clear_logs_button")) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear logs", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Primary section chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = section == 0,
                    onClick = { section = 0 },
                    label = { Text("Chat & Photos") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.bridgeSoft,
                        selectedLabelColor = colors.bridge,
                        selectedLeadingIconColor = colors.bridge
                    ),
                    modifier = Modifier.testTag("section_chat")
                )
                FilterChip(
                    selected = section == 1,
                    onClick = { section = 1 },
                    label = { Text("Voice (${clips.size})") },
                    leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.meshSoft,
                        selectedLabelColor = colors.mesh,
                        selectedLeadingIconColor = colors.mesh
                    ),
                    modifier = Modifier.testTag("section_clips")
                )
                FilterChip(
                    selected = section == 2,
                    onClick = { section = 2 },
                    label = { Text("Log") },
                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.gatewaySoft,
                        selectedLabelColor = colors.gateway,
                        selectedLeadingIconColor = colors.gateway
                    ),
                    modifier = Modifier.testTag("section_log")
                )
            }

            if (lastCrash != null) {
                Spacer(Modifier.height(6.dp))
                CrashAlertBanner(crashReport = lastCrash, onCopy = onCopyCrash, onDismiss = onDismissCrash)
            }

            Spacer(Modifier.height(6.dp))

            when (section) {
                0 -> {
                    // Thread Switcher (Team Broadcast + Private 1-to-1 DMs)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = activeThreadId == SmartRelayEngine.TEAM_THREAD_ID,
                            onClick = { onSelectThread(SmartRelayEngine.TEAM_THREAD_ID) },
                            label = { Text("All Team") },
                            leadingIcon = { Icon(Icons.Rounded.Group, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("thread_team")
                        )
                        peers.forEach { peer ->
                            FilterChip(
                                selected = activeThreadId == peer.nodeId,
                                onClick = { onSelectThread(peer.nodeId) },
                                label = { Text(peer.displayName, maxLines = 1) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (peer.isOnline) colors.mesh else MaterialTheme.colorScheme.outline)
                                    )
                                },
                                modifier = Modifier.testTag("thread_${peer.nodeId}")
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Messages List
                    if (threadMessages.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.large,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Chat,
                                        contentDescription = null,
                                        tint = colors.bridge,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(
                                        text = if (activePeer != null) "Private chat with ${activePeer.displayName}" else "Team chat & photos",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Send texts and photos over nearby Bluetooth / Wi-Fi Direct even with no internet — or across the bridge to far teammates.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 6.dp)
                        ) {
                            items(threadMessages, key = { it.id }) { msg ->
                                ChatBubble(
                                    message = msg,
                                    onPhotoClick = { path -> fullScreenPhotoPath = path }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Message & Photo Composer Bar
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.testTag("chat_attach_photo_button")
                            ) {
                                Icon(
                                    Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = "Send photo",
                                    tint = colors.bridge
                                )
                            }
                            OutlinedTextField(
                                value = messageDraft,
                                onValueChange = { messageDraft = it.take(500) },
                                placeholder = {
                                    Text(
                                        if (activePeer != null) "Message ${activePeer.displayName}..."
                                        else "Message team (works offline)..."
                                    )
                                },
                                singleLine = false,
                                maxLines = 3,
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("chat_message_input")
                            )
                            IconButton(
                                onClick = {
                                    if (messageDraft.isNotBlank()) {
                                        onSendText(messageDraft, activeThreadId)
                                        messageDraft = ""
                                    }
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (messageDraft.isNotBlank()) colors.bridge else MaterialTheme.colorScheme.surfaceVariant)
                                    .testTag("chat_send_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send message",
                                    tint = if (messageDraft.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                1 -> {
                    if (clips.isEmpty()) {
                        EmptyChatCard(Icons.Rounded.GraphicEq, "No voice clips yet", "Hold Talk on Radio or inside a teammate's Private Talk screen.")
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(clips, key = { it.id }) { clip ->
                                val playing = isPlaying && playingClipId == clip.id
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = MaterialTheme.shapes.medium,
                                    border = BorderStroke(1.dp, if (playing) colors.mesh else MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        IconButton(
                                            onClick = { if (playing) onStopPlayback() else onReplayClip(clip) },
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (playing) colors.mesh else MaterialTheme.colorScheme.surfaceContainerHigh)
                                        ) {
                                            Icon(
                                                if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                                contentDescription = if (playing) "Stop" else "Play",
                                                tint = if (playing) Color.White else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = (if (clip.isOutgoing) "You" else clip.senderName) + if (clip.isPrivate) " · Private" else "",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                TransportTag(clip.transportKind)
                                                Text(formatDurationSec(clip.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            MiniWaveform(
                                                bars = clip.waveformBars(),
                                                progress = if (playing) playingProgress else 0f,
                                                activeColor = if (clip.isOutgoing) colors.bridge else colors.mesh,
                                                inactiveColor = MaterialTheme.colorScheme.outline,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Text(
                                                "${formatTimeShort(clip.timestampMs)} · ${clip.routeSummary}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { onDeleteClip(clip) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    if (logs.isEmpty()) {
                        EmptyChatCard(Icons.Rounded.Terminal, "No activity yet", "Radio links, relays, photo transfers, and errors appear here.")
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(logs, key = { it.id }) { entry ->
                                val (fg, bg) = when (entry.category) {
                                    LogCategory.MESH -> colors.mesh to colors.meshSoft
                                    LogCategory.INTERNET -> colors.bridge to colors.bridgeSoft
                                    LogCategory.RELAY -> colors.gateway to colors.gatewaySoft
                                    LogCategory.AUDIO -> colors.bridge to colors.bridgeSoft
                                    LogCategory.ERROR -> colors.fault to colors.faultSoft
                                    LogCategory.SYSTEM -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(entry.timeLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(bg)
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(entry.category.label, style = MaterialTheme.typography.labelSmall, color = fg)
                                    }
                                    Text(entry.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Full-screen photo preview dialog
    val viewPath = fullScreenPhotoPath
    if (viewPath != null) {
        val bitmap = remember(viewPath) { AvatarUtils.decodeFile(viewPath) }
        Dialog(
            onDismissRequest = { fullScreenPhotoPath = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .clickable { fullScreenPhotoPath = null }
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Shared photo preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    )
                }
                IconButton(
                    onClick = { fullScreenPhotoPath = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close photo", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessageEntity,
    onPhotoClick: (String) -> Unit
) {
    val colors = RadioTheme.colors
    val photoBitmap = remember(message.photoPath) { AvatarUtils.decodeFile(message.photoPath) }
    val alignment = if (message.isOutgoing) Alignment.End else Alignment.Start
    val bubbleColor = if (message.isOutgoing) colors.bridge else MaterialTheme.colorScheme.surface
    val textColor = if (message.isOutgoing) Color.White else MaterialTheme.colorScheme.onSurface
    val metaColor = if (message.isOutgoing) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        if (!message.isOutgoing) {
            Text(
                text = message.senderName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
            )
        }
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.isOutgoing) 18.dp else 4.dp,
                bottomEnd = if (message.isOutgoing) 4.dp else 18.dp
            ),
            border = if (message.isOutgoing) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (photoBitmap != null) {
                    Image(
                        bitmap = photoBitmap.asImageBitmap(),
                        contentDescription = "Shared photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPhotoClick(message.photoPath) }
                    )
                }
                if (message.text.isNotBlank()) {
                    Text(text = message.text, style = MaterialTheme.typography.bodyLarge, color = textColor)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${formatTimeShort(message.timestampMs)} · ${message.routeSummary}",
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyChatCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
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
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(34.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
