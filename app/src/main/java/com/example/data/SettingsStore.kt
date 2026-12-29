package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.AccountRole
import com.example.core.AppLanguage
import com.example.core.GpsMode
import com.example.core.MeshRadioMode
import com.example.core.OperatingSchedule
import com.example.core.PinnedLink
import com.example.core.PowerMode
import com.example.core.ScheduleOverride
import com.example.core.TalkMode
import com.example.core.VoiceCrypto
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.relayDataStore: DataStore<Preferences> by preferencesDataStore(name = "relaytalk_prefs")

data class AppSettings(
    val nodeId: String = "rt-init",
    val displayName: String = "Unit 1",
    val role: String = "",
    val statusNote: String = "Available",
    val phoneNumber: String = "",
    val avatarBase64: String = "",
    val channelCode: String = "TEAM-1",
    val passphrase: String = "relay2026",
    val internetEnabled: Boolean = true,
    val meshEnabled: Boolean = true,
    val lanEnabled: Boolean = true,
    val shareLocation: Boolean = true,
    val volumePttEnabled: Boolean = true,
    val rogerBeep: Boolean = true,
    val keepScreenOn: Boolean = true,
    val pocketRelayMode: Boolean = true,
    val autoPlayIncoming: Boolean = true,
    val talkMode: TalkMode = TalkMode.HOLD,
    val meshRadioMode: MeshRadioMode = MeshRadioMode.CLUSTER,
    val isGroupAdmin: Boolean = false,
    val adminPin: String = "1234",
    val gpsMode: GpsMode = GpsMode.BALANCED,
    val powerMode: PowerMode = PowerMode.BALANCED_ECO,
    val languageCode: String = AppLanguage.ENGLISH.code,
    val micGain: Float = 1.3f,
    val noiseSuppressionEnabled: Boolean = true,
    val echoCancellationEnabled: Boolean = true,
    val speakerphoneMode: Boolean = true,
    val alarmVolumePercent: Int = 100,
    val voiceVolumePercent: Int = 85,
    val updateManifestUrl: String = "",
    val dismissedAnnouncementId: String = "",
    val lastUpdateCheckMs: Long = 0L,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accountUid: String = "",
    val accountEmail: String = "",
    val accountRole: AccountRole = AccountRole.CREW,
    val activeChannelId: String = "",
    val activeChannelName: String = "",
    val inviteCode: String = "",
    val pinnedLinkTitle: String = "",
    val pinnedLinkUrl: String = "",
    val scheduleEnabled: Boolean = false,
    val scheduleStartMin: Int = 8 * 60,
    val scheduleEndMin: Int = 22 * 60,
    val scheduleDaysMask: Int = OperatingSchedule.ALL_DAYS_MASK,
    val scheduleOverride: ScheduleOverride = ScheduleOverride.AUTO
) {
    val pinnedLink: PinnedLink get() = PinnedLink(title = pinnedLinkTitle, url = pinnedLinkUrl)
    val operatingSchedule: OperatingSchedule
        get() = OperatingSchedule(
            enabled = scheduleEnabled,
            startMin = scheduleStartMin,
            endMin = scheduleEndMin,
            daysMask = scheduleDaysMask,
            overrideMode = scheduleOverride
        )
}

class SettingsStore(private val context: Context) {

    private object Keys {
        val NODE_ID = stringPreferencesKey("node_id")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val ROLE = stringPreferencesKey("profile_role")
        val STATUS_NOTE = stringPreferencesKey("profile_status")
        val PHONE_NUMBER = stringPreferencesKey("profile_phone")
        val AVATAR_B64 = stringPreferencesKey("profile_avatar_b64")
        val CHANNEL_CODE = stringPreferencesKey("channel_code")
        val PASSPHRASE = stringPreferencesKey("passphrase")
        val INTERNET_ENABLED = booleanPreferencesKey("internet_enabled")
        val MESH_ENABLED = booleanPreferencesKey("mesh_enabled")
        val LAN_ENABLED = booleanPreferencesKey("lan_enabled")
        val SHARE_LOCATION = booleanPreferencesKey("share_location")
        val VOLUME_PTT = booleanPreferencesKey("volume_ptt_enabled")
        val ROGER_BEEP = booleanPreferencesKey("roger_beep")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val POCKET_RELAY = booleanPreferencesKey("pocket_relay_mode")
        val AUTO_PLAY_INCOMING = booleanPreferencesKey("auto_play_incoming_voice")
        val TALK_MODE = stringPreferencesKey("talk_mode")
        val MESH_RADIO_MODE = stringPreferencesKey("mesh_radio_mode")
        val IS_GROUP_ADMIN = booleanPreferencesKey("is_group_admin")
        val ADMIN_PIN = stringPreferencesKey("admin_pin")
        val GPS_MODE = stringPreferencesKey("gps_mode")
        val POWER_MODE = stringPreferencesKey("power_mode")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val MIC_GAIN = floatPreferencesKey("mic_gain")
        val NOISE_SUPPRESSION = booleanPreferencesKey("noise_suppression")
        val ECHO_CANCELLATION = booleanPreferencesKey("echo_cancellation")
        val SPEAKERPHONE_MODE = booleanPreferencesKey("speakerphone_mode")
        val ALARM_VOL_PCT = intPreferencesKey("alarm_vol_pct")
        val VOICE_VOL_PCT = intPreferencesKey("voice_vol_pct")
        val UPDATE_MANIFEST_URL = stringPreferencesKey("update_manifest_url")
        val DISMISSED_ANN_ID = stringPreferencesKey("dismissed_announcement_id")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCOUNT_UID = stringPreferencesKey("account_uid")
        val ACCOUNT_EMAIL = stringPreferencesKey("account_email")
        val ACCOUNT_ROLE = stringPreferencesKey("account_role")
        val ACTIVE_CHANNEL_ID = stringPreferencesKey("active_channel_id")
        val ACTIVE_CHANNEL_NAME = stringPreferencesKey("active_channel_name")
        val INVITE_CODE = stringPreferencesKey("invite_code")
        val PINNED_LINK_TITLE = stringPreferencesKey("pinned_link_title")
        val PINNED_LINK_URL = stringPreferencesKey("pinned_link_url")
        val SCHEDULE_ENABLED = booleanPreferencesKey("schedule_enabled")
        val SCHEDULE_START_MIN = intPreferencesKey("schedule_start_min")
        val SCHEDULE_END_MIN = intPreferencesKey("schedule_end_min")
        val SCHEDULE_DAYS_MASK = intPreferencesKey("schedule_days_mask")
        val SCHEDULE_OVERRIDE = stringPreferencesKey("schedule_override")
    }

    val settingsFlow: Flow<AppSettings> = context.relayDataStore.data.map { prefs ->
        val savedId = prefs[Keys.NODE_ID]
        val deviceHint = (Build.MODEL ?: "Phone").take(14).trim()
        AppSettings(
            nodeId = savedId ?: "",
            displayName = prefs[Keys.DISPLAY_NAME] ?: deviceHint.ifBlank { "Unit 1" },
            role = prefs[Keys.ROLE] ?: "",
            statusNote = prefs[Keys.STATUS_NOTE] ?: "Available",
            phoneNumber = prefs[Keys.PHONE_NUMBER] ?: "",
            avatarBase64 = prefs[Keys.AVATAR_B64] ?: "",
            channelCode = prefs[Keys.CHANNEL_CODE] ?: "TEAM-1",
            passphrase = prefs[Keys.PASSPHRASE] ?: "relay2026",
            internetEnabled = prefs[Keys.INTERNET_ENABLED] ?: true,
            meshEnabled = prefs[Keys.MESH_ENABLED] ?: true,
            lanEnabled = prefs[Keys.LAN_ENABLED] ?: true,
            shareLocation = prefs[Keys.SHARE_LOCATION] ?: true,
            volumePttEnabled = prefs[Keys.VOLUME_PTT] ?: true,
            rogerBeep = prefs[Keys.ROGER_BEEP] ?: true,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            pocketRelayMode = prefs[Keys.POCKET_RELAY] ?: true,
            autoPlayIncoming = prefs[Keys.AUTO_PLAY_INCOMING] ?: true,
            talkMode = runCatching {
                TalkMode.valueOf(prefs[Keys.TALK_MODE] ?: TalkMode.HOLD.name)
            }.getOrDefault(TalkMode.HOLD),
            meshRadioMode = runCatching {
                MeshRadioMode.valueOf(prefs[Keys.MESH_RADIO_MODE] ?: MeshRadioMode.CLUSTER.name)
            }.getOrDefault(MeshRadioMode.CLUSTER),
            isGroupAdmin = prefs[Keys.IS_GROUP_ADMIN] ?: false,
            adminPin = prefs[Keys.ADMIN_PIN] ?: "1234",
            gpsMode = runCatching {
                GpsMode.valueOf(prefs[Keys.GPS_MODE] ?: GpsMode.BALANCED.name)
            }.getOrDefault(GpsMode.BALANCED),
            powerMode = runCatching {
                PowerMode.valueOf(prefs[Keys.POWER_MODE] ?: PowerMode.BALANCED_ECO.name)
            }.getOrDefault(PowerMode.BALANCED_ECO),
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: AppLanguage.ENGLISH.code,
            micGain = (prefs[Keys.MIC_GAIN] ?: 1.3f).coerceIn(0.5f, 3.0f),
            noiseSuppressionEnabled = prefs[Keys.NOISE_SUPPRESSION] ?: true,
            echoCancellationEnabled = prefs[Keys.ECHO_CANCELLATION] ?: true,
            speakerphoneMode = prefs[Keys.SPEAKERPHONE_MODE] ?: true,
            alarmVolumePercent = (prefs[Keys.ALARM_VOL_PCT] ?: 100).coerceIn(20, 100),
            voiceVolumePercent = (prefs[Keys.VOICE_VOL_PCT] ?: 85).coerceIn(10, 100),
            updateManifestUrl = prefs[Keys.UPDATE_MANIFEST_URL] ?: "",
            dismissedAnnouncementId = prefs[Keys.DISMISSED_ANN_ID] ?: "",
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
            accountUid = prefs[Keys.ACCOUNT_UID] ?: "",
            accountEmail = prefs[Keys.ACCOUNT_EMAIL] ?: "",
            accountRole = AccountRole.fromRaw(prefs[Keys.ACCOUNT_ROLE]),
            activeChannelId = prefs[Keys.ACTIVE_CHANNEL_ID] ?: "",
            activeChannelName = prefs[Keys.ACTIVE_CHANNEL_NAME] ?: "",
            inviteCode = prefs[Keys.INVITE_CODE] ?: "",
            pinnedLinkTitle = prefs[Keys.PINNED_LINK_TITLE] ?: "",
            pinnedLinkUrl = prefs[Keys.PINNED_LINK_URL] ?: "",
            scheduleEnabled = prefs[Keys.SCHEDULE_ENABLED] ?: false,
            scheduleStartMin = (prefs[Keys.SCHEDULE_START_MIN] ?: (8 * 60)).coerceIn(0, 1439),
            scheduleEndMin = (prefs[Keys.SCHEDULE_END_MIN] ?: (22 * 60)).coerceIn(0, 1439),
            scheduleDaysMask = (prefs[Keys.SCHEDULE_DAYS_MASK] ?: OperatingSchedule.ALL_DAYS_MASK).coerceIn(0, 127),
            scheduleOverride = ScheduleOverride.fromRaw(prefs[Keys.SCHEDULE_OVERRIDE])
        )
    }

    suspend fun ensureNodeId(): String {
        var result = ""
        context.relayDataStore.edit { prefs ->
            val existing = prefs[Keys.NODE_ID]
            if (existing.isNullOrBlank()) {
                val created = UUID.randomUUID().toString().replace("-", "").take(10)
                prefs[Keys.NODE_ID] = created
                result = created
            } else {
                result = existing
            }
        }
        return result
    }

    suspend fun updateProfile(
        displayName: String,
        role: String,
        statusNote: String,
        phoneNumber: String
    ) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = displayName.trim().take(24).ifBlank { "Phone" }
            prefs[Keys.ROLE] = role.trim().take(30)
            prefs[Keys.STATUS_NOTE] = statusNote.trim().take(40).ifBlank { "Available" }
            prefs[Keys.PHONE_NUMBER] = phoneNumber.trim().take(20)
        }
    }

    suspend fun updateAvatar(base64: String) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.AVATAR_B64] = base64
        }
    }

    suspend fun updateChannel(channelCode: String, passphrase: String) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.CHANNEL_CODE] = VoiceCrypto.normalizeChannel(channelCode)
            prefs[Keys.PASSPHRASE] = passphrase.trim().ifBlank { "relay2026" }
        }
    }

    suspend fun setInternetEnabled(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.INTERNET_ENABLED] = enabled }
    }

    suspend fun setMeshEnabled(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.MESH_ENABLED] = enabled }
    }

    suspend fun setLanEnabled(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.LAN_ENABLED] = enabled }
    }

    suspend fun setShareLocation(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.SHARE_LOCATION] = enabled }
    }

    suspend fun setVolumePttEnabled(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.VOLUME_PTT] = enabled }
    }

    suspend fun setRogerBeep(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.ROGER_BEEP] = enabled }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setPocketRelayMode(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.POCKET_RELAY] = enabled }
    }

    suspend fun setAutoPlayIncoming(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.AUTO_PLAY_INCOMING] = enabled }
    }

    suspend fun setTalkMode(mode: TalkMode) {
        context.relayDataStore.edit { it[Keys.TALK_MODE] = mode.name }
    }

    suspend fun setMeshRadioMode(mode: MeshRadioMode) {
        context.relayDataStore.edit { it[Keys.MESH_RADIO_MODE] = mode.name }
    }

    suspend fun setGroupAdmin(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.IS_GROUP_ADMIN] = enabled }
    }

    suspend fun setAdminPin(pin: String) {
        context.relayDataStore.edit {
            it[Keys.ADMIN_PIN] = pin.trim().take(16).ifBlank { "1234" }
        }
    }

    suspend fun setGpsMode(mode: GpsMode) {
        context.relayDataStore.edit { it[Keys.GPS_MODE] = mode.name }
    }

    suspend fun setPowerMode(mode: PowerMode) {
        context.relayDataStore.edit { it[Keys.POWER_MODE] = mode.name }
    }

    suspend fun setLanguageCode(code: String) {
        context.relayDataStore.edit { it[Keys.LANGUAGE_CODE] = AppLanguage.fromCode(code).code }
    }

    suspend fun setMicGain(gain: Float) {
        context.relayDataStore.edit { it[Keys.MIC_GAIN] = gain.coerceIn(0.5f, 3.0f) }
    }

    suspend fun setNoiseSuppression(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.NOISE_SUPPRESSION] = enabled }
    }

    suspend fun setEchoCancellation(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.ECHO_CANCELLATION] = enabled }
    }

    suspend fun setSpeakerphoneMode(enabled: Boolean) {
        context.relayDataStore.edit { it[Keys.SPEAKERPHONE_MODE] = enabled }
    }

    suspend fun setAlarmVolumePercent(percent: Int) {
        context.relayDataStore.edit { it[Keys.ALARM_VOL_PCT] = percent.coerceIn(20, 100) }
    }

    suspend fun setVoiceVolumePercent(percent: Int) {
        context.relayDataStore.edit { it[Keys.VOICE_VOL_PCT] = percent.coerceIn(10, 100) }
    }

    suspend fun setUpdateManifestUrl(url: String) {
        context.relayDataStore.edit { it[Keys.UPDATE_MANIFEST_URL] = url.trim() }
    }

    suspend fun setDismissedAnnouncementId(id: String) {
        context.relayDataStore.edit { it[Keys.DISMISSED_ANN_ID] = id }
    }

    suspend fun setLastUpdateCheckMs(ts: Long) {
        context.relayDataStore.edit { it[Keys.LAST_UPDATE_CHECK_MS] = ts }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.relayDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun saveCloudSession(
        uid: String,
        email: String,
        displayName: String,
        phoneE164: String,
        role: AccountRole,
        channelId: String,
        channelCode: String,
        channelName: String,
        passphrase: String,
        inviteCode: String
    ) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.ACCOUNT_UID] = uid
            prefs[Keys.ACCOUNT_EMAIL] = email
            prefs[Keys.NODE_ID] = uid
            prefs[Keys.DISPLAY_NAME] = displayName.trim().take(40).ifBlank { "Member" }
            prefs[Keys.PHONE_NUMBER] = phoneE164
            prefs[Keys.ACCOUNT_ROLE] = role.name
            prefs[Keys.IS_GROUP_ADMIN] = role.isAdmin
            prefs[Keys.ACTIVE_CHANNEL_ID] = channelId
            prefs[Keys.CHANNEL_CODE] = VoiceCrypto.normalizeChannel(channelCode)
            prefs[Keys.ACTIVE_CHANNEL_NAME] = channelName.trim().take(40)
            prefs[Keys.PASSPHRASE] = passphrase.trim().ifBlank { "relay2026" }
            prefs[Keys.INVITE_CODE] = inviteCode.trim()
        }
    }

    suspend fun clearCloudSession() {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.ACCOUNT_UID] = ""
            prefs[Keys.ACCOUNT_EMAIL] = ""
            prefs[Keys.ACCOUNT_ROLE] = AccountRole.CREW.name
            prefs[Keys.IS_GROUP_ADMIN] = false
            prefs[Keys.ACTIVE_CHANNEL_ID] = ""
            prefs[Keys.ACTIVE_CHANNEL_NAME] = ""
            prefs[Keys.INVITE_CODE] = ""
            prefs[Keys.PINNED_LINK_TITLE] = ""
            prefs[Keys.PINNED_LINK_URL] = ""
            prefs[Keys.SCHEDULE_ENABLED] = false
            prefs[Keys.SCHEDULE_OVERRIDE] = ScheduleOverride.AUTO.name
        }
    }

    suspend fun savePinnedLink(title: String, url: String) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.PINNED_LINK_TITLE] = title.trim().take(80)
            prefs[Keys.PINNED_LINK_URL] = url.trim().take(500)
        }
    }

    suspend fun saveOperatingSchedule(schedule: OperatingSchedule) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.SCHEDULE_ENABLED] = schedule.enabled
            prefs[Keys.SCHEDULE_START_MIN] = schedule.startMin.coerceIn(0, 1439)
            prefs[Keys.SCHEDULE_END_MIN] = schedule.endMin.coerceIn(0, 1439)
            prefs[Keys.SCHEDULE_DAYS_MASK] = schedule.daysMask.coerceIn(0, 127)
            prefs[Keys.SCHEDULE_OVERRIDE] = schedule.overrideMode.name
        }
    }
}
