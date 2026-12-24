package com.laiza.worker.core.services

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.laiza.worker.MainActivity

/**
 * Lightweight background foreground service that keeps a live Firestore listener
 * on EmployeeLunchSettings/{phone} even when the app is closed or swiped away,
 * so admin call alarms ring immediately until the admin turns them off.
 */
class AlarmMonitorService : Service() {

    private var listenerRegistration: ListenerRegistration? = null
    private var activePhone: String? = null
    private var lastAlarmActive: Boolean = false

    companion object {
        const val ACTION_START = "com.laiza.worker.action.START_ALARM_MONITOR"
        const val ACTION_STOP = "com.laiza.worker.action.STOP_ALARM_MONITOR"
        const val EXTRA_PHONE = "extra_employee_phone"

        private const val PREFS_NAME = "alarm_monitor_prefs"
        private const val KEY_PHONE = "employee_phone"
        private const val CHANNEL_ID = "admin_call_monitor_channel"
        private const val NOTIFICATION_ID = 9002

        fun getSavedPhone(context: Context): String? {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PHONE, null)
                ?.takeIf { it.isNotBlank() }
        }

        fun start(context: Context, phone: String) {
            if (phone.isBlank()) return
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PHONE, phone)
                .apply()

            try {
                val intent = Intent(context, AlarmMonitorService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_PHONE, phone)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PHONE)
                .apply()

            LunchAlarmService.stop(context)
            try {
                val intent = Intent(context, AlarmMonitorService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (_: Exception) {
                try {
                    context.stopService(Intent(context, AlarmMonitorService::class.java))
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            cleanupListener()
            LunchAlarmService.stop(applicationContext)
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val phone = intent?.getStringExtra(EXTRA_PHONE)?.takeIf { it.isNotBlank() }
            ?: getSavedPhone(applicationContext)

        if (phone.isNullOrBlank()) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startMonitorForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        attachListenerIfNeeded(phone)
        return START_STICKY
    }

    private fun attachListenerIfNeeded(phone: String) {
        if (activePhone == phone && listenerRegistration != null) return
        cleanupListener()
        activePhone = phone

        try {
            listenerRegistration = FirebaseFirestore.getInstance()
                .collection("EmployeeLunchSettings")
                .document(phone)
                .addSnapshotListener { snap, error ->
                    if (error != null) return@addSnapshotListener
                    val shouldRing = snap?.exists() == true && (snap.getBoolean("alarmActive") == true)
                    val caller = snap?.getString("alarmTriggeredBy").orEmpty()
                    if (shouldRing && !lastAlarmActive) {
                        lastAlarmActive = true
                        LunchAlarmService.start(applicationContext, phone, caller)
                    } else if (!shouldRing && lastAlarmActive) {
                        lastAlarmActive = false
                        LunchAlarmService.stop(applicationContext)
                    }
                }
        } catch (_: Throwable) {
            listenerRegistration = null
            activePhone = null
        }
    }

    private fun startMonitorForeground(): Boolean {
        createChannelIfNeeded()
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            1,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Bliss Active")
            .setContentText("Ready to receive admin alerts")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Admin Alert Listener",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Keeps alerts active when the app is closed."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Re-ensure service restarts on older Android versions where background service restart is allowed.
        // On Android 12+ (API 31+), START_STICKY manages allowed restarts without triggering FGS restrictions.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val phone = getSavedPhone(applicationContext)
            if (!phone.isNullOrBlank()) {
                try {
                    val restartIntent = Intent(applicationContext, AlarmMonitorService::class.java).apply {
                        action = ACTION_START
                        putExtra(EXTRA_PHONE, phone)
                    }
                    val pi = PendingIntent.getService(
                        applicationContext,
                        2,
                        restartIntent,
                        PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                    am.set(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + 1500L,
                        pi
                    )
                } catch (_: Exception) {
                }
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun cleanupListener() {
        listenerRegistration?.remove()
        listenerRegistration = null
        activePhone = null
    }

    private fun stopForegroundCompat() {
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

    override fun onDestroy() {
        cleanupListener()
        super.onDestroy()
    }
}
