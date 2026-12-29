package com.example.ui.components

import android.annotation.SuppressLint
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.OperatingSchedule
import com.example.core.PinnedLink
import com.example.core.SafeUrlValidator
import com.example.core.ScheduleOverride
import com.example.ui.theme.RadioTheme
import java.net.URI

@Composable
fun PinnedLinkBanner(
    link: PinnedLink,
    isAdmin: Boolean,
    onOpenInApp: (PinnedLink) -> Unit,
    onEditLink: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    if (!link.isPresent && !isAdmin) return

    Surface(
        color = if (link.isPresent) colors.bridgeSoft.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            1.dp,
            if (link.isPresent) colors.bridge.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable {
                if (link.isPresent) onOpenInApp(link) else onEditLink?.invoke()
            }
            .testTag("pinned_link_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (link.isPresent) Icons.Rounded.PushPin else Icons.Rounded.Link,
                contentDescription = null,
                tint = colors.bridge,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (link.isPresent) link.title.ifBlank { "Pinned Link" } else "Pin a shared link for your team",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = if (link.isPresent) {
                    runCatching { URI(link.url).host ?: link.url }.getOrDefault(link.url)
                } else {
                    "Tap to add a link that opens inside the app"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.bridge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isAdmin && onEditLink != null) {
                IconButton(
                    onClick = onEditLink,
                    modifier = Modifier.testTag("edit_pinned_link_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit pinned link",
                        tint = colors.bridge,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppPinnedLinkViewer(
    link: PinnedLink,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val colors = RadioTheme.colors
    var currentUrl by remember(link.url) { mutableStateOf(link.url) }
    var progress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val safeStartUrl = remember(link.url) { SafeUrlValidator.normalizeAndValidate(link.url).orEmpty() }
    val isHttps = currentUrl.lowercase().startsWith("https://")

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("webview_close_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close link")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = link.title.ifBlank { "Shared Link" },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isHttps) {
                                    Icon(
                                        Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = colors.mesh,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = runCatching { URI(currentUrl).host ?: currentUrl }.getOrDefault(currentUrl),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = { webViewRef?.reload() },
                            modifier = Modifier.testTag("webview_reload_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reload page")
                        }
                        IconButton(
                            onClick = {
                                if (SafeUrlValidator.isValidHttpUrl(currentUrl)) {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                                    }
                                }
                            },
                            modifier = Modifier.testTag("webview_open_external_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open in browser")
                        }
                    }
                    if (progress in 1..99) {
                        LinearProgressIndicator(
                            progress = { progress / 100f },
                            color = colors.bridge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                        )
                    }
                }
            }
        }
    ) { padding ->
        if (safeStartUrl.isBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("Invalid or unsupported link.", color = colors.fault)
            }
        } else {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val nextUrl = request?.url?.toString().orEmpty()
                                return !SafeUrlValidator.isValidHttpUrl(nextUrl)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                if (!url.isNullOrBlank() && SafeUrlValidator.isValidHttpUrl(url)) {
                                    currentUrl = url
                                }
                            }
                        }
                        loadUrl(safeStartUrl)
                        webViewRef = this
                    }
                }
            )
        }
    }
}

@Composable
fun AdminPinnedLinkDialog(
    initial: PinnedLink,
    onSave: (title: String, url: String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(initial.title) }
    var url by remember { mutableStateOf(initial.url) }
    val normalized = SafeUrlValidator.normalizeAndValidate(url)
    val isValid = url.isBlank() || normalized != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pinned Shared Link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Pin one website or portal link at the top of Radio. Every Crew and Admin can open it inside the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Link Title") },
                    placeholder = { Text("e.g. Live Order Sheet") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_link_title_input")
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it.take(500) },
                    label = { Text("Website URL (https://)") },
                    placeholder = { Text("https://example.com") },
                    isError = !isValid,
                    supportingText = {
                        if (!isValid) Text("Enter a valid http:// or https:// website URL.")
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_link_url_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, normalized.orEmpty()) },
                enabled = isValid && url.isNotBlank(),
                modifier = Modifier.testTag("admin_link_save_button")
            ) {
                Text("Pin Link")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initial.isPresent) {
                    TextButton(
                        onClick = onRemove,
                        modifier = Modifier.testTag("admin_link_remove_button")
                    ) {
                        Text("Remove", color = RadioTheme.colors.fault)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
fun ScheduleStatusBanner(
    scheduleActive: Boolean,
    reasonLabel: String,
    isAdmin: Boolean,
    onOverrideToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = RadioTheme.colors
    if (scheduleActive) return

    Surface(
        color = colors.gatewaySoft,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.gateway.copy(alpha = 0.5f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("schedule_off_duty_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = colors.gateway, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = reasonLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Radios & GPS are auto-paused to save battery.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isAdmin) {
                OutlinedButton(
                    onClick = onOverrideToggle,
                    modifier = Modifier.testTag("schedule_override_on_button")
                ) {
                    Text("Turn ON")
                }
            }
        }
    }
}

@Composable
fun OperatingScheduleCard(
    schedule: OperatingSchedule,
    reasonLabel: String,
    onSaveSchedule: (OperatingSchedule) -> Unit
) {
    val context = LocalContext.current
    val colors = RadioTheme.colors
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    CollapsibleSectionCard(
        icon = Icons.Rounded.Schedule,
        tint = colors.gateway,
        title = "Auto On/Off Schedule",
        subtitle = reasonLabel,
        initiallyExpanded = false,
        testTag = "schedule_section_card"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Enable scheduled hours", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Auto-pauses all radios outside shift hours (supports overnight shifts).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = schedule.enabled,
                onCheckedChange = { onSaveSchedule(schedule.copy(enabled = it)) },
                modifier = Modifier.testTag("schedule_enable_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            onSaveSchedule(schedule.copy(startMin = hour * 60 + minute))
                        },
                        schedule.startMin / 60,
                        schedule.startMin % 60,
                        false
                    ).show()
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("schedule_start_time_button")
            ) {
                Text("Start: ${OperatingSchedule.formatMinutes(schedule.startMin)}", maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            onSaveSchedule(schedule.copy(endMin = hour * 60 + minute))
                        },
                        schedule.endMin / 60,
                        schedule.endMin % 60,
                        false
                    ).show()
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("schedule_end_time_button")
            ) {
                Text("End: ${OperatingSchedule.formatMinutes(schedule.endMin)}", maxLines = 1)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            days.forEachIndexed { idx, label ->
                val bit = 1 shl idx
                val selected = (schedule.daysMask and bit) != 0
                FilterChip(
                    selected = selected,
                    onClick = {
                        val nextMask = if (selected) schedule.daysMask and bit.inv() else schedule.daysMask or bit
                        onSaveSchedule(schedule.copy(daysMask = nextMask))
                    },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.gatewaySoft,
                        selectedLabelColor = colors.gateway
                    )
                )
            }
        }

        Text("Manual Override", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                ScheduleOverride.AUTO to "Auto",
                ScheduleOverride.FORCE_ON to "Force ON",
                ScheduleOverride.FORCE_OFF to "Force OFF"
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = schedule.overrideMode == mode,
                    onClick = { onSaveSchedule(schedule.copy(overrideMode = mode)) },
                    label = { Text(label, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = when (mode) {
                            ScheduleOverride.FORCE_OFF -> colors.faultSoft
                            ScheduleOverride.FORCE_ON -> colors.meshSoft
                            ScheduleOverride.AUTO -> colors.bridgeSoft
                        },
                        selectedLabelColor = when (mode) {
                            ScheduleOverride.FORCE_OFF -> colors.fault
                            ScheduleOverride.FORCE_ON -> colors.mesh
                            ScheduleOverride.AUTO -> colors.bridge
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("schedule_override_${mode.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
fun CollapsibleSectionCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    initiallyExpanded: Boolean = false,
    testTag: String = "",
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
            }
        }
    }
}
