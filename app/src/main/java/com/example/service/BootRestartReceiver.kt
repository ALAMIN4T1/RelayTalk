package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.RelayTalkApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Restarts the RelayTalk foreground listener automatically after device reboot
 * or app update whenever always-on listening is enabled.
 */
class BootRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val app = context.applicationContext as? RelayTalkApp ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = app.container.settingsStore.settingsFlow.first()
                if (settings.pocketRelayMode) {
                    WalkieForegroundService.start(
                        context = app,
                        channel = settings.channelCode,
                        statusText = "Always-on live voice & relay active"
                    )
                }
            } catch (_: Exception) {
                // Safe ignore if Android blocks background start on restricted OS builds
            } finally {
                pendingResult.finish()
            }
        }
    }
}
