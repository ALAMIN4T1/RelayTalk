package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.RelayTalkApp
import com.example.core.AdminAction
import com.example.core.GeoUtils
import com.example.core.PowerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object RelayWidgetContract {
    const val ACTION_TOGGLE_TALK = "com.example.widget.ACTION_TOGGLE_TALK"
    const val ACTION_REFRESH_GPS = "com.example.widget.ACTION_REFRESH_GPS"
    const val EXTRA_OPEN_TAB = "extra_open_tab"
    const val EXTRA_TRIGGER_ALARM = "extra_trigger_alarm"
}

class RelayRadioWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        RelayWidgetUpdater.updateAll(context)
    }
}

class RelayQuickPttWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        RelayWidgetUpdater.updateAll(context)
    }
}

class RelayWidgetActionReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? RelayTalkApp ?: return
        val container = app.container
        when (intent?.action) {
            RelayWidgetContract.ACTION_TOGGLE_TALK -> {
                val audio = container.audioManager
                val engine = container.relayEngine
                if (audio.isRecording.value) {
                    scope.launch {
                        val clip = audio.stopRecordingAndCollect()
                        if (clip != null) {
                            engine.saveOutgoingLiveClip(clip, recipientId = "", recipientName = "", viaVolumeButton = false)
                        }
                        RelayWidgetUpdater.updateAll(context)
                    }
                    return
                }
                val snap = engine.snapshot.value
                if (!audio.hasMicPermission() || audio.checkExternalCallActive() || snap.isTxBlockedByAdmin) {
                    openAppTab(context, "RADIO")
                    return
                }
                if (snap.isChannelBusyByOther && !snap.isGroupAdmin) {
                    audio.playChannelBusyTone()
                    RelayWidgetUpdater.updateAll(context)
                    return
                }
                if (snap.isChannelBusyByOther && snap.isGroupAdmin) {
                    engine.sendAdminCommand(AdminAction.RELEASE_FLOOR)
                }
                audio.startRecording(
                    onLiveChunk = { chunk ->
                        engine.sendLiveVoiceChunk(chunk, recipientId = "", recipientName = "")
                    },
                    onMaxDurationReached = { clip ->
                        if (clip != null) {
                            engine.saveOutgoingLiveClip(clip, recipientId = "", recipientName = "", viaVolumeButton = false)
                        }
                        RelayWidgetUpdater.updateAll(context)
                    },
                    onError = {
                        RelayWidgetUpdater.updateAll(context)
                    }
                )
                RelayWidgetUpdater.updateAll(context)
            }
            RelayWidgetContract.ACTION_REFRESH_GPS -> {
                container.relayEngine.requestFreshGpsFix(broadcastImmediately = true) {
                    RelayWidgetUpdater.updateAll(context)
                }
                RelayWidgetUpdater.updateAll(context)
            }
        }
    }

    private fun openAppTab(context: Context, tabName: String) {
        runCatching {
            val launch = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(RelayWidgetContract.EXTRA_OPEN_TAB, tabName)
            }
            context.startActivity(launch)
        }
    }
}

object RelayWidgetUpdater {
    fun updateAll(context: Context) {
        runCatching {
            val app = context.applicationContext as? RelayTalkApp
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val snap = app?.container?.relayEngine?.snapshot?.value
            val isRecording = app?.container?.audioManager?.isRecording?.value == true

            val prefsChannel = app?.container?.relayEngine?.currentChannelName() ?: "TEAM-1"
            val onlineCount = snap?.totalOnlinePeers ?: 0
            val busyByOther = (snap?.isChannelBusyByOther == true) && !isRecording
            val canOverride = busyByOther && (snap?.isGroupAdmin == true)
            val blockedByAdmin = snap?.isTxBlockedByAdmin == true
            val blockedByCall = snap?.isInExternalCall == true
            val hasActiveAlarm = snap?.activeAlarm != null
            val myLoc = snap?.myLocation
            val gpsOff = snap != null && (!snap.locationOn || !snap.locationPermissionGranted)
            val pwrShort = when (snap?.powerMode ?: PowerMode.BALANCED_ECO) {
                PowerMode.PERFORMANCE -> "MAX"
                PowerMode.BALANCED_ECO -> "ECO"
                PowerMode.ULTRA_SAVER -> "SAVE"
            }

            val titleText = when {
                hasActiveAlarm -> "URGENT ALARM!"
                isRecording -> "LIVE · Transmitting"
                blockedByCall -> "Muted · Phone Call"
                blockedByAdmin -> "Muted by Admin"
                busyByOther -> "${snap?.activeSpeakerName?.ifBlank { "Member" }} speaking"
                onlineCount > 0 -> "$onlineCount online · Ready"
                else -> "Ready · Equal Mesh"
            }

            val gpsText = buildString {
                append("$onlineCount/20 peers")
                when {
                    gpsOff -> append(" · GPS OFF")
                    myLoc != null -> {
                        val quality = GeoUtils.gpsQualityLabel(myLoc.accuracyMeters, myLoc.satellitesUsed)
                        append(" · GPS ±${myLoc.accuracyMeters.toInt()}m ($quality)")
                        if (snap.gnssSatellitesUsed > 0) append(" · ${snap.gnssSatellitesUsed}s")
                    }
                    else -> append(" · GPS standby")
                }
            }

            val pttCircleRes = when {
                hasActiveAlarm || isRecording -> R.drawable.widget_ptt_circle_red
                canOverride || busyByOther || blockedByAdmin || blockedByCall -> R.drawable.widget_ptt_circle_amber
                else -> R.drawable.widget_ptt_circle_blue
            }
            val pttIconRes = if (isRecording) R.drawable.ic_widget_stop else R.drawable.ic_widget_mic
            val statusPillBg = when {
                hasActiveAlarm || isRecording -> R.drawable.widget_bg_pill_red
                onlineCount > 0 && !busyByOther && !blockedByAdmin -> R.drawable.widget_bg_pill_green
                else -> R.drawable.widget_bg_pill_blue
            }
            val statusPillText = when {
                hasActiveAlarm -> "OPEN ALERT"
                isRecording -> "TAP TO STOP"
                canOverride -> "OVERRIDE"
                blockedByCall -> "IN CALL"
                blockedByAdmin -> "MUTED"
                busyByOther -> "BUSY"
                else -> "TAP TO TALK"
            }
            val statusPillInk = ContextCompat.getColor(
                context,
                when {
                    hasActiveAlarm || isRecording -> R.color.widget_pill_red_ink
                    onlineCount > 0 && !busyByOther && !blockedByAdmin -> R.color.widget_pill_green_ink
                    else -> R.color.widget_pill_blue_ink
                }
            )

            val toggleTalkIntent = PendingIntent.getBroadcast(
                context,
                9101,
                Intent(context, RelayWidgetActionReceiver::class.java).apply {
                    action = RelayWidgetContract.ACTION_TOGGLE_TALK
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val refreshGpsIntent = PendingIntent.getBroadcast(
                context,
                9102,
                Intent(context, RelayWidgetActionReceiver::class.java).apply {
                    action = RelayWidgetContract.ACTION_REFRESH_GPS
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarmIntent = openTabPending(context, "RADIO", 9206, triggerAlarm = true)

            val radioIds = appWidgetManager.getAppWidgetIds(
                ComponentName(context, RelayRadioWidgetProvider::class.java)
            )
            radioIds.forEach { id ->
                val views = RemoteViews(context.packageName, R.layout.widget_relay_radio).apply {
                    setTextViewText(R.id.widget_channel_label, "RELAYTALK · $prefsChannel · $pwrShort")
                    setTextViewText(R.id.widget_status_title, titleText)
                    setTextViewText(R.id.widget_gps_line, gpsText)
                    setInt(R.id.widget_ptt_button, "setBackgroundResource", pttCircleRes)
                    setImageViewResource(R.id.widget_ptt_icon, pttIconRes)

                    setOnClickPendingIntent(R.id.widget_header_area, openTabPending(context, "RADIO", 9201))
                    setOnClickPendingIntent(R.id.widget_ptt_button, toggleTalkIntent)
                    setOnClickPendingIntent(R.id.widget_btn_map, openTabPending(context, "MAP", 9202))
                    setOnClickPendingIntent(R.id.widget_btn_team, openTabPending(context, "TEAM", 9203))
                    setOnClickPendingIntent(R.id.widget_btn_chat, openTabPending(context, "CHAT", 9204))
                    setOnClickPendingIntent(R.id.widget_btn_alarm, alarmIntent)
                    setOnClickPendingIntent(R.id.widget_btn_gps, refreshGpsIntent)
                }
                appWidgetManager.updateAppWidget(id, views)
            }

            val pttIds = appWidgetManager.getAppWidgetIds(
                ComponentName(context, RelayQuickPttWidgetProvider::class.java)
            )
            pttIds.forEach { id ->
                val views = RemoteViews(context.packageName, R.layout.widget_quick_ptt).apply {
                    setTextViewText(R.id.quick_widget_channel, "$prefsChannel · $onlineCount · $pwrShort")
                    setInt(R.id.quick_widget_ptt_btn, "setBackgroundResource", pttCircleRes)
                    setImageViewResource(R.id.quick_widget_ptt_icon, pttIconRes)
                    setTextViewText(R.id.quick_widget_status, statusPillText)
                    setInt(R.id.quick_widget_status, "setBackgroundResource", statusPillBg)
                    setTextColor(R.id.quick_widget_status, statusPillInk)

                    setOnClickPendingIntent(R.id.quick_widget_root, openTabPending(context, "RADIO", 9205))
                    setOnClickPendingIntent(R.id.quick_widget_ptt_btn, toggleTalkIntent)
                }
                appWidgetManager.updateAppWidget(id, views)
            }
        }
    }

    private fun openTabPending(
        context: Context,
        tabName: String,
        reqCode: Int,
        triggerAlarm: Boolean = false
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(RelayWidgetContract.EXTRA_OPEN_TAB, tabName)
            if (triggerAlarm) putExtra(RelayWidgetContract.EXTRA_TRIGGER_ALARM, true)
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
