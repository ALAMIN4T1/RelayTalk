package com.example

import android.content.Context
import com.example.audio.VoiceAudioManager
import com.example.core.CrashGuard
import com.example.core.EventLogger
import com.example.data.CloudAccountRepository
import com.example.data.RelayTalkDatabase
import com.example.data.SettingsStore
import com.example.location.TeamLocationTracker
import com.example.network.SmartRelayEngine

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val crashGuard: CrashGuard by lazy { CrashGuard.get(appContext) }
    val logger: EventLogger by lazy { EventLogger() }
    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }
    val database: RelayTalkDatabase by lazy { RelayTalkDatabase.get(appContext) }
    val cloudAccountRepository: CloudAccountRepository by lazy { CloudAccountRepository(appContext) }
    val audioManager: VoiceAudioManager by lazy { VoiceAudioManager(appContext, logger) }
    val locationTracker: TeamLocationTracker by lazy { TeamLocationTracker(appContext, logger) }
    val relayEngine: SmartRelayEngine by lazy {
        SmartRelayEngine(
            context = appContext,
            audioManager = audioManager,
            locationTracker = locationTracker,
            clipDao = database.voiceClipDao(),
            teamDao = database.teamMemberDao(),
            chatDao = database.chatMessageDao(),
            logger = logger
        )
    }
}
