package com.example.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.RelayTalkApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps RelayTalk always listening in real time — even when the user switches apps,
 * locks the screen, or puts the phone in a pocket — so incoming live voice plays automatically
 * and middle phones continue relaying for everyone.
 */
class WalkieForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseLocks()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP_AUDIO -> {
                (application as? RelayTalkApp)?.container?.audioManager?.stopPlayback()
                clearLiveSpeakerAlert(this)
                return START_STICKY
            }
        }

        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?: "Always-on live voice & relay active"
        val channelName = intent?.getStringExtra(EXTRA_CHANNEL) ?: "TEAM-1"
        val holdContinuousLocks = intent?.getBooleanExtra(EXTRA_CONTINUOUS_LOCKS, false) ?: false
        val notification = buildServiceNotification(channelName, statusText)

        startForegroundSafely(notification)
        if (holdContinuousLocks) {
            acquireLocks()
        } else {
            // Eco / Ultra Saver: let CPU sleep cleanly between packets; VoiceAudioManager acquires short locks on TX/RX/Alarm
            releaseLocks()
        }
        ensureEngineRunning()

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        try {
            val restartIntent = Intent(applicationContext, WalkieForegroundService::class.java).apply {
                setPackage(packageName)
            }
            val pendingFlags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            val restartPending = PendingIntent.getService(applicationContext, 4209, restartIntent, pendingFlags)
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alarmManager?.set(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 2_000L,
                restartPending
            )
        } catch (_: Exception) {
            // Best-effort restart when swiped away; OS still enforces Force Stop
        }
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun ensureEngineRunning() {
        val app = application as? RelayTalkApp ?: return
        scope.launch {
            try {
                val ensuredId = app.container.settingsStore.ensureNodeId()
                val settings = app.container.settingsStore.settingsFlow.first().copy(nodeId = ensuredId)
                app.container.relayEngine.start(settings)
            } catch (_: Exception) {
            }
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // Gracefully prevent ForegroundServiceStartNotAllowedException crashes
            stopSelf()
        }
    }

    private fun acquireLocks() {
        try {
            if (wakeLock?.isHeld != true) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "RelayTalk::AlwaysOnWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60 * 1000L) // Safe 12-hour cap
                }
            }
        } catch (_: Exception) {
        }

        try {
            if (wifiLock?.isHeld != true) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(lockMode, "RelayTalk::LiveWifiLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null

        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
        wifiLock = null
    }

    private fun buildServiceNotification(channelName: String, statusText: String): Notification {
        val openPending = buildOpenAppPendingIntent(this, 0)
        val stopIntent = Intent(this, WalkieForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("${getString(R.string.notification_title)} · $channelName")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.notification_stop), stopPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val SERVICE_CHANNEL_ID = "relaytalk_active_radio"
        private const val ALERT_CHANNEL_ID = "relaytalk_live_voice"
        private const val NOTIFICATION_ID = 4201
        private const val LIVE_ALERT_NOTIFICATION_ID = 4202
        private const val MESSAGE_NOTIFICATION_ID = 4203
        private const val URGENT_ALARM_NOTIFICATION_ID = 4204
        private const val ACTION_STOP = "com.example.action.STOP_RELAY_SERVICE"
        private const val ACTION_STOP_AUDIO = "com.example.action.STOP_LIVE_AUDIO"
        private const val EXTRA_CHANNEL = "extra_channel"
        private const val EXTRA_STATUS_TEXT = "extra_status"
        private const val EXTRA_CONTINUOUS_LOCKS = "extra_continuous_locks"

        fun ensureNotificationChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return

            if (manager.getNotificationChannel(SERVICE_CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    SERVICE_CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notification_channel_desc)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(ch)
            }

            if (manager.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
                val alertCh = NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "Live Voice & Team Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Shows who is talking live right now and incoming call or message alerts."
                    // Silent channel sound because live voice audio itself plays automatically
                    setSound(null, null)
                    enableVibration(true)
                    setShowBadge(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                manager.createNotificationChannel(alertCh)
            }
        }

        private fun buildOpenAppPendingIntent(context: Context, requestCode: Int): PendingIntent {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun start(context: Context, channel: String, statusText: String, holdContinuousLocks: Boolean = false) {
            try {
                val intent = Intent(context, WalkieForegroundService::class.java).apply {
                    putExtra(EXTRA_CHANNEL, channel)
                    putExtra(EXTRA_STATUS_TEXT, statusText)
                    putExtra(EXTRA_CONTINUOUS_LOCKS, holdContinuousLocks)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Safe no-op if OS blocks FGS start
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, WalkieForegroundService::class.java)
                context.stopService(intent)
            } catch (_: Exception) {
            }
        }

        fun showLiveSpeakerAlert(context: Context, speakerName: String, isPrivate: Boolean, routeLabel: String) {
            try {
                ensureNotificationChannels(context)
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                val stopAudioIntent = Intent(context, WalkieForegroundService::class.java).apply {
                    action = ACTION_STOP_AUDIO
                }
                val stopAudioPending = PendingIntent.getService(
                    context,
                    2,
                    stopAudioIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val title = if (isPrivate) "Live Private Voice: $speakerName" else "Live Voice: $speakerName"
                val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText("Playing automatically · $routeLabel")
                    .setOngoing(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setContentIntent(buildOpenAppPendingIntent(context, 10))
                    .addAction(0, "Stop Audio", stopAudioPending)
                    .build()
                manager.notify(LIVE_ALERT_NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }

        fun clearLiveSpeakerAlert(context: Context) {
            try {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                manager.cancel(LIVE_ALERT_NOTIFICATION_ID)
            } catch (_: Exception) {
            }
        }

        fun showIncomingMessageAlert(context: Context, title: String, body: String) {
            try {
                ensureNotificationChannels(context)
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setContentIntent(buildOpenAppPendingIntent(context, 11))
                    .build()
                manager.notify(MESSAGE_NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }

        fun showUrgentAlarmNotification(context: Context, senderName: String, message: String) {
            try {
                ensureNotificationChannels(context)
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("URGENT ALARM · $senderName")
                    .setContentText(message.ifBlank { "Immediate attention required — tap to acknowledge" })
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setContentIntent(buildOpenAppPendingIntent(context, 12))
                    .build()
                manager.notify(URGENT_ALARM_NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }

        fun clearUrgentAlarmNotification(context: Context) {
            try {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                manager.cancel(URGENT_ALARM_NOTIFICATION_ID)
            } catch (_: Exception) {
            }
        }
    }
}
