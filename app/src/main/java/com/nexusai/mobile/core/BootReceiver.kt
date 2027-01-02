package com.nexusai.mobile.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Re-arms saved offline reminders after device reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val now = System.currentTimeMillis()
        ReminderStore.list(context).filter { it.atMs > now }.forEach { item ->
            ReminderStore.armAlarm(context, item)
        }
    }
}
