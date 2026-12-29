package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.auth.findActivity
import com.example.auth.onGoogleSignInClicked
import com.example.core.AppLanguage
import com.example.core.BdPhoneValidator
import com.example.ui.theme.RadioTheme

@Composable
fun GoogleSignInScreen(
    languageCode: String,
    errorText: String?,
    onSelectLanguage: (String) -> Unit,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit
) {
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val credentialManager = remember(hostActivity, context) {
        CredentialManager.create(hostActivity ?: context)
    }
    val colors = RadioTheme.colors
    var isLoading by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colors.bridgeSoft.copy(alpha = 0.5f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(padding)
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = languageCode.equals(lang.code, ignoreCase = true),
                            onClick = { onSelectLanguage(lang.code) },
                            label = { Text(lang.nativeLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.bridgeSoft,
                                selectedLabelColor = colors.bridge
                            ),
                            modifier = Modifier.testTag("auth_lang_${lang.code}")
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(colors.bridge, colors.mesh))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radio,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (languageCode == "bn") "রিলেটক ২.১" else "RelayTalk 2.1",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (languageCode == "bn") {
                            "অ্যাডমিন ও ক্রু-র জন্য আলাদা কন্ট্রোল, লাইভ ভয়েস, অফলাইন মেশ ও শিডিউলড রেডিও।"
                        } else {
                            "Clean hybrid voice radio with verified Admin & Crew separation, offline mesh, and scheduled hours."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FeatureLine(
                            icon = Icons.Rounded.AdminPanelSettings,
                            tint = colors.gateway,
                            text = if (languageCode == "bn") "শুধু অ্যাডমিন অ্যালার্ম, লোকেশন ও লিংক নিয়ন্ত্রণ করবেন" else "Admins control alarms, map locations, pinned link & hours"
                        )
                        FeatureLine(
                            icon = Icons.Rounded.VerifiedUser,
                            tint = colors.mesh,
                            text = if (languageCode == "bn") "ক্রু সদস্যদের জন্য সহজ ও নিরাপদ রেডিও স্ক্রিন" else "Focused Crew interface with zero location clutter"
                        )
                        FeatureLine(
                            icon = Icons.Rounded.Phone,
                            tint = colors.bridge,
                            text = if (languageCode == "bn") "বাংলাদেশি মোবাইল নম্বর ও ইনভাইট কোড দিয়ে নিবন্ধন" else "Register with verified email, BD phone & invite or new channel"
                        )
                    }
                }

                if (!errorText.isNullOrBlank()) {
                    Surface(
                        color = colors.faultSoft,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, colors.fault.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fault,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        isLoading = true
                        onGoogleSignInClicked(
                            context = hostActivity ?: context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                isLoading = false
                                onAuthSuccess()
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                onAuthError(msg)
                            },
                            scope = scope,
                            onAuthCancelled = { isLoading = false }
                        )
                    },
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.bridge),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = if (languageCode == "bn") "Google দিয়ে সাইন ইন করুন" else "Sign in with Google",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AccountRegistrationScreen(
    email: String,
    initialName: String,
    languageCode: String,
    isSubmitting: Boolean,
    errorText: String?,
    onCreateChannel: (name: String, bdPhone: String, channelName: String, channelCode: String) -> Unit,
    onJoinWithInvite: (name: String, bdPhone: String, inviteCode: String) -> Unit,
    onSignOut: () -> Unit
) {
    val colors = RadioTheme.colors
    val isBn = languageCode == "bn"
    var modeCreate by remember { mutableStateOf(false) }
    var nameInput by remember(initialName) { mutableStateOf(initialName.take(40)) }
    var phoneInput by remember { mutableStateOf("") }
    var channelNameInput by remember { mutableStateOf("") }
    var channelCodeInput by remember { mutableStateOf("") }
    var inviteCodeInput by remember { mutableStateOf("") }

    val phoneValid = phoneInput.isEmpty() || BdPhoneValidator.isValid(phoneInput)
    val canSubmit = !isSubmitting &&
        nameInput.trim().isNotEmpty() &&
        BdPhoneValidator.isValid(phoneInput) &&
        if (modeCreate) channelNameInput.trim().isNotEmpty() else inviteCodeInput.trim().length >= 3

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (isBn) "অ্যাকাউন্ট সম্পন্ন করুন" else "Complete Account",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (isBn) {
                            "চ্যানেল তৈরি করে অ্যাডমিন হন, অথবা ইনভাইট কোড দিয়ে ক্রু হিসেবে যোগ দিন।"
                        } else {
                            "Create a channel as Admin, or enter an invite code to join as Crew."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Verified email pill
                Surface(
                    color = colors.meshSoft,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, colors.mesh.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Email, contentDescription = null, tint = colors.mesh, modifier = Modifier.size(18.dp))
                        Text(
                            text = email.ifBlank { "Google Account Verified" },
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.mesh
                        )
                    }
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(40) },
                    label = { Text(if (isBn) "পূর্ণ নাম" else "Full Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_name_input")
                )

                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it.take(16) },
                    label = { Text(if (isBn) "বাংলাদেশি মোবাইল নম্বর" else "Bangladeshi Phone Number") },
                    placeholder = { Text("017XXXXXXXX or +88017XXXXXXXX") },
                    leadingIcon = { Icon(Icons.Rounded.Phone, contentDescription = null) },
                    isError = !phoneValid,
                    supportingText = {
                        if (!phoneValid) {
                            Text(
                                if (isBn) "সঠিক বাংলাদেশি নম্বর দিন (013–019, ১১ ডিজিট)"
                                else "Use valid BD format: 013–019 (11 digits) or +8801..."
                            )
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_phone_input")
                )

                // Segmented Choice: Join (Crew) vs Create (Admin)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !modeCreate,
                        onClick = { modeCreate = false },
                        leadingIcon = { Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(if (isBn) "ইনভাইট (ক্রু)" else "Join Invite (Crew)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.bridgeSoft,
                            selectedLabelColor = colors.bridge
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reg_mode_join_chip")
                    )
                    FilterChip(
                        selected = modeCreate,
                        onClick = { modeCreate = true },
                        leadingIcon = { Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(if (isBn) "নতুন চ্যানেল (অ্যাডমিন)" else "New Channel (Admin)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.gatewaySoft,
                            selectedLabelColor = colors.gateway
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reg_mode_create_chip")
                    )
                }

                AnimatedContent(targetState = modeCreate, label = "reg_mode") { creating ->
                    if (creating) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = channelNameInput,
                                onValueChange = { channelNameInput = it.take(40) },
                                label = { Text(if (isBn) "চ্যানেল / কোম্পানির নাম" else "Channel / Company Name") },
                                placeholder = { Text("e.g. Dhaka Dispatch") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("reg_channel_name_input")
                            )
                            OutlinedTextField(
                                value = channelCodeInput,
                                onValueChange = { channelCodeInput = it.uppercase().take(18) },
                                label = { Text(if (isBn) "চ্যানেল কোড (ঐচ্ছিক)" else "Channel Code (optional)") },
                                placeholder = { Text("e.g. DHAKA1") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("reg_channel_code_input")
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = inviteCodeInput,
                            onValueChange = { inviteCodeInput = it.uppercase().take(24) },
                            label = { Text(if (isBn) "অ্যাডমিনের ইনভাইট কোড" else "Invitation Code") },
                            placeholder = { Text("RT-XXXXXXXX") },
                            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reg_invite_code_input")
                        )
                    }
                }

                if (!errorText.isNullOrBlank()) {
                    Surface(
                        color = colors.faultSoft,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, colors.fault.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fault,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (modeCreate) {
                            onCreateChannel(nameInput, phoneInput, channelNameInput, channelCodeInput)
                        } else {
                            onJoinWithInvite(nameInput, phoneInput, inviteCodeInput)
                        }
                    },
                    enabled = canSubmit,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (modeCreate) colors.gateway else colors.bridge
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("reg_submit_button")
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = when {
                                modeCreate && isBn -> "চ্যানেল তৈরি করুন"
                                modeCreate -> "Create Channel as Admin"
                                isBn -> "ক্রু হিসেবে যোগ দিন"
                                else -> "Join Channel as Crew"
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("reg_sign_out_button")
                    ) {
                        Text(if (isBn) "অন্য Google অ্যাকাউন্ট ব্যবহার করুন" else "Use a different Google account")
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
