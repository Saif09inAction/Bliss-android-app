package com.laiza.worker.core.services

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restarts AlarmMonitorService after a device reboot if a staff user is logged in.
 */
class AlarmBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val savedPhone = AlarmMonitorService.getSavedPhone(context)
            if (!savedPhone.isNullOrBlank()) {
                AlarmMonitorService.start(context, savedPhone)
            }
        }
    }
}
