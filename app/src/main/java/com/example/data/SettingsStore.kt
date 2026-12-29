package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.GpsMode
import com.example.core.MeshRadioMode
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
    val gpsMode: GpsMode = GpsMode.HIGH_ACCURACY,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
)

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
        val THEME_MODE = stringPreferencesKey("theme_mode")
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
                GpsMode.valueOf(prefs[Keys.GPS_MODE] ?: GpsMode.HIGH_ACCURACY.name)
            }.getOrDefault(GpsMode.HIGH_ACCURACY),
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM)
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

    suspend fun setThemeMode(mode: ThemeMode) {
        context.relayDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }
}
