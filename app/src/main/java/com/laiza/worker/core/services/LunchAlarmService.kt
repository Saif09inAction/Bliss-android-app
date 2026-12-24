package com.laiza.worker.core.services

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.laiza.worker.presentation.screens.AdminCallActivity

/**
 * Rings continuously (alarm audio + vibration) until stopped by the admin
 * turning off the alarm toggle in Firestore.
 */
class LunchAlarmService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isRinging = false
    private var currentPhone: String = ""
    private var currentCaller: String = ""

    companion object {
        const val ACTION_START = "com.laiza.worker.action.START_LUNCH_ALARM"
        const val ACTION_STOP = "com.laiza.worker.action.STOP_LUNCH_ALARM"
        const val ACTION_COMING = "com.laiza.worker.action.ADMIN_CALL_COMING"
        const val EXTRA_PHONE = "extra_alarm_phone"
        const val EXTRA_CALLER = "extra_alarm_caller"
        private const val CHANNEL_ID = "lunch_alarm_call_v2"
        private const val NOTIFICATION_ID = 9001

        @Volatile
        var isCurrentlyRinging: Boolean = false
            private set

        @Volatile
        private var ringingPhone: String = ""

        fun start(context: Context, phone: String = "", caller: String = "") {
            if (isCurrentlyRinging && ringingPhone == phone) return
            try {
                val intent = Intent(context, LunchAlarmService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_PHONE, phone)
                    putExtra(EXTRA_CALLER, caller)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Throwable) {
                // Avoid crash if background start is restricted by OS
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, LunchAlarmService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (_: Exception) {
                try {
                    context.stopService(Intent(context, LunchAlarmService::class.java))
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAlarmAndSelf()
                return START_NOT_STICKY
            }
            ACTION_COMING -> {
                val phone = intent.getStringExtra(EXTRA_PHONE)?.takeIf { it.isNotBlank() }
                    ?: currentPhone.ifBlank { AlarmMonitorService.getSavedPhone(applicationContext).orEmpty() }
                if (phone.isNotBlank()) {
                    try {
                        FirebaseFirestore.getInstance()
                            .collection("EmployeeLunchSettings")
                            .document(phone)
                            .set(
                                hashMapOf<String, Any?>(
                                    "alarmActive" to false,
                                    "alarmTriggeredAt" to null,
                                    "alarmTriggeredBy" to "",
                                    "alarmAckStatus" to "COMING",
                                    "alarmAckAt" to System.currentTimeMillis()
                                ),
                                SetOptions.merge()
                            )
                    } catch (_: Exception) {
                    }
                }
                stopAlarmAndSelf()
                return START_NOT_STICKY
            }
            else -> {
                currentPhone = intent?.getStringExtra(EXTRA_PHONE)?.takeIf { it.isNotBlank() }
                    ?: AlarmMonitorService.getSavedPhone(applicationContext).orEmpty()
                currentCaller = intent?.getStringExtra(EXTRA_CALLER).orEmpty()
                val foregroundStarted = startForegroundWithNotification()
                if (!foregroundStarted) {
                    // Android 14/15 may block FGS start from restricted background state.
                    // Notification + call screen were already attempted; stop cleanly to
                    // avoid ForegroundServiceDidNotStartInTimeException crash loop.
                    launchCallScreen()
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!isRinging) {
                    startRinging()
                }
                launchCallScreen()
                return START_NOT_STICKY
            }
        }
    }

    private fun launchCallScreen() {
        try {
            val callIntent = AdminCallActivity.createIntent(applicationContext, currentPhone, currentCaller)
            startActivity(callIntent)
        } catch (_: Exception) {
            // If Android blocks direct background startActivity, fullScreenIntent notification handles it
        }
    }

    private fun createCallPendingIntent(callIntent: Intent): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            try {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                return PendingIntent.getActivity(this, 0, callIntent, flags, options.toBundle())
            } catch (_: Throwable) {
                // Fallback to standard PendingIntent if OS rejects options bundle
            }
        }
        return PendingIntent.getActivity(this, 0, callIntent, flags)
    }

    private fun startForegroundWithNotification(): Boolean {
        createChannelIfNeeded()
        val callIntent = AdminCallActivity.createIntent(this, currentPhone, currentCaller)
        val pendingIntent = createCallPendingIntent(callIntent)

        val comingIntent = Intent(this, LunchAlarmService::class.java).apply {
            action = ACTION_COMING
            putExtra(EXTRA_PHONE, currentPhone)
        }
        val comingPendingIntent = PendingIntent.getService(
            this,
            3,
            comingIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (currentCaller.isNotBlank()) {
            "$currentCaller calling — come to cabin"
        } else {
            "Admin calling — come to cabin"
        }

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Admin Calling")
            .setContentText(contentText)
            .setSubText("Bliss Bombay")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(pendingIntent, true)
            .addAction(
                android.R.drawable.ic_menu_send,
                "I'm Coming",
                comingPendingIntent
            )
            .build()

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: Throwable) {
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, notification)
            } catch (_: Throwable) {
            }
            false
        }
    }

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Admin Call Alarm",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Rings when admin calls you to cabin."
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(null, null) // Audio is looped via MediaPlayer on ALARM stream
                    enableVibration(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun startRinging() {
        isRinging = true
        isCurrentlyRinging = true
        ringingPhone = currentPhone

        // Keep CPU awake so alarm continues ringing while screen is off
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "LaizaWorker::LunchAlarmWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L) // Safety cap: 30 minutes
            }
        } catch (_: Exception) {
        }

        // Loop default alarm sound (fallback to ringtone, then notification)
        try {
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            if (alarmUri != null) {
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(this@LunchAlarmService, alarmUri)
                    isLooping = true
                    prepare()
                    start()
                }
            }
        } catch (_: Exception) {
        }

        // Continuous repeating vibration pattern
        try {
            val pattern = longArrayOf(0, 800, 400, 800, 400)
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseAlarmResources() {
        isRinging = false
        isCurrentlyRinging = false
        ringingPhone = ""
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }

        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        } finally {
            vibrator = null
        }

        try {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
        }
    }

    private fun stopAlarmAndSelf() {
        releaseAlarmResources()
        stopSelf()
    }

    override fun onDestroy() {
        releaseAlarmResources()
        super.onDestroy()
    }
}
