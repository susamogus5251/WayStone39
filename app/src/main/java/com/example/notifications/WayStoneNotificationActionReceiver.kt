package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WayStoneNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WayStoneNotificationHelper.ACTION_DISABLE_NOTIFICATION) return

        // Hide notification immediately for responsive feedback
        WayStoneNotificationHelper.cancelNotification(context)

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                PreferencesRepository(appContext).setPersistentNotificationEnabled(false)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
