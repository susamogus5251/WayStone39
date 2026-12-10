package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.PreferencesRepository
import com.example.navigation.TandemNavCommand
import com.example.navigation.WayStoneOverlayCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WayStoneNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WayStoneNotificationHelper.ACTION_DISABLE_NOTIFICATION -> {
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
            WayStoneNotificationHelper.ACTION_NAV_PREV -> {
                WayStoneOverlayCoordinator.dispatchTandemNavCommand(TandemNavCommand.PREV)
            }
            WayStoneNotificationHelper.ACTION_NAV_DONE -> {
                WayStoneOverlayCoordinator.dispatchTandemNavCommand(TandemNavCommand.DONE)
            }
            WayStoneNotificationHelper.ACTION_NAV_NEXT -> {
                WayStoneOverlayCoordinator.dispatchTandemNavCommand(TandemNavCommand.NEXT)
            }
        }
    }
}
