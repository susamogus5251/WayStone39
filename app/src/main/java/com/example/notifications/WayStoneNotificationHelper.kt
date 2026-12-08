package com.example.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.MainActivity
import com.example.R
import com.example.overlay.FloatingNavOverlayService
import com.example.ui.StopWithParcels
import com.example.update.GitHubUpdateManager

object WayStoneNotificationHelper {
    const val CHANNEL_ID = "waystone_persistent_status"
    const val NOTIFICATION_ID = 3901
    const val OVERLAY_CHANNEL_ID = "waystone_floating_overlay"
    const val OVERLAY_NOTIFICATION_ID = 3905
    const val UPDATE_CHANNEL_ID = "waystone_app_updates"
    const val UPDATE_NOTIFICATION_ID = 3903
    const val EXTRA_OPEN_SECTION = "extra_open_section"
    const val EXTRA_OPEN_UPDATE_DIALOG = "extra_open_update_dialog"
    const val SECTION_SCANNER = "SCANNER"
    const val SECTION_ROUTE = "ROUTE"
    const val ACTION_DISABLE_NOTIFICATION = "com.example.notifications.ACTION_DISABLE_NOTIFICATION"
    const val ACTION_STOP_OVERLAY = "com.example.overlay.ACTION_STOP_OVERLAY"

    private const val COLOR_DARK_BADGE = 0xFF3AD992.toInt()
    private const val COLOR_DARK_TEXT = 0xFFF2F6F4.toInt()
    private const val COLOR_DARK_SUBTEXT = 0xFFB0BCB7.toInt()
    private const val COLOR_DARK_ON_PRIMARY = 0xFF07291B.toInt()

    private const val COLOR_LIGHT_BADGE = 0xFF0E9462.toInt()
    private const val COLOR_LIGHT_TEXT = 0xFF151E1B.toInt()
    private const val COLOR_LIGHT_SUBTEXT = 0xFF51635D.toInt()
    private const val COLOR_LIGHT_ON_PRIMARY = 0xFFFFFFFF.toInt()

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notif_channel_desc)
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun ensureOverlayChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(OVERLAY_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    OVERLAY_CHANNEL_ID,
                    context.getString(R.string.overlay_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.overlay_channel_desc)
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun buildOverlayForegroundNotification(
        context: Context,
        activeAddress: String,
        pendingCount: Int
    ): Notification {
        ensureOverlayChannel(context)
        val openRoutePendingIntent = buildMainActivityPendingIntent(
            context = context,
            requestCode = OVERLAY_NOTIFICATION_ID,
            section = SECTION_ROUTE
        )
        val stopIntent = Intent(context, FloatingNavOverlayService::class.java).apply {
            action = ACTION_STOP_OVERLAY
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            OVERLAY_NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (pendingCount > 0) {
            "Widget Maps attivo ($pendingCount fermate)"
        } else {
            "Widget Maps attivo"
        }
        val body = activeAddress.ifBlank { "Tocca per aprire il giro su WayStone39" }

        return NotificationCompat.Builder(context, OVERLAY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ws_notif_stone)
            .setColor(COLOR_LIGHT_BADGE)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openRoutePendingIntent)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, context.getString(R.string.overlay_close_cd), stopPendingIntent)
            .build()
    }

    fun cancelNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    fun syncNotification(
        context: Context,
        enabled: Boolean,
        isDarkMode: Boolean,
        isNavigating: Boolean,
        activeStop: StopWithParcels?,
        pendingCount: Int
    ) {
        if (!enabled || !hasNotificationPermission(context)) {
            cancelNotification(context)
            return
        }

        ensureChannel(context)

        val openScannerPendingIntent = buildMainActivityPendingIntent(
            context = context,
            requestCode = 101,
            section = SECTION_SCANNER
        )
        val openRoutePendingIntent = buildMainActivityPendingIntent(
            context = context,
            requestCode = 102,
            section = SECTION_ROUTE
        )
        val disablePendingIntent = PendingIntent.getBroadcast(
            context,
            103,
            Intent(context, WayStoneNotificationActionReceiver::class.java).apply {
                action = ACTION_DISABLE_NOTIFICATION
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val inActiveRoute = isNavigating && activeStop != null
        val badgeText: String
        val titleText: String
        val subtitleText: String
        val primaryButtonText: String
        val primaryPendingIntent: PendingIntent
        val contentPendingIntent: PendingIntent

        if (isNavigating && activeStop != null) {
            badgeText = if (pendingCount > 0) {
                "IN GIRO • FERMATA ATTIVA ($pendingCount rimaste)"
            } else {
                "IN GIRO • FERMATA SELEZIONATA"
            }
            titleText = activeStop.stop.address.ifBlank { "Fermata senza indirizzo" }
            val trunkNote = if (activeStop.trunkCount > 0) " • ${activeStop.trunkCount} nel baule" else ""
            subtitleText = "Pacchi: ${activeStop.pacchiCount} • Raccomandate: ${activeStop.raccomandateCount}$trunkNote"
            primaryButtonText = "Apri fermata"
            primaryPendingIntent = openRoutePendingIntent
            contentPendingIntent = openRoutePendingIntent
        } else {
            badgeText = "FUORI GIRO • WAYSTONE39"
            titleText = "Scansiona altri pacchi"
            subtitleText = if (pendingCount > 0) {
                "$pendingCount fermate pronte • Apri lo scanner rapido"
            } else {
                "Scorciatoia rapida scanner CODE39 ed etichette"
            }
            primaryButtonText = "Scansiona pacchi"
            primaryPendingIntent = openScannerPendingIntent
            contentPendingIntent = openScannerPendingIntent
        }

        val cardBgRes = if (isDarkMode) R.drawable.bg_notif_waystone_dark else R.drawable.bg_notif_waystone_light
        val primaryBgRes = if (isDarkMode) R.drawable.bg_notif_primary_dark else R.drawable.bg_notif_primary_light
        val secondaryBgRes = if (isDarkMode) R.drawable.bg_notif_secondary_dark else R.drawable.bg_notif_secondary_light
        val badgeColor = if (isDarkMode) COLOR_DARK_BADGE else COLOR_LIGHT_BADGE
        val mainTextColor = if (isDarkMode) COLOR_DARK_TEXT else COLOR_LIGHT_TEXT
        val subTextColor = if (isDarkMode) COLOR_DARK_SUBTEXT else COLOR_LIGHT_SUBTEXT
        val onPrimaryColor = if (isDarkMode) COLOR_DARK_ON_PRIMARY else COLOR_LIGHT_ON_PRIMARY

        val collapsedViews = RemoteViews(context.packageName, R.layout.notification_waystone_collapsed).apply {
            setInt(R.id.notif_root, "setBackgroundResource", cardBgRes)
            setTextViewText(R.id.notif_badge, badgeText)
            setTextColor(R.id.notif_badge, badgeColor)
            setTextViewText(R.id.notif_title, titleText)
            setTextColor(R.id.notif_title, mainTextColor)

            if (!inActiveRoute) {
                setViewVisibility(R.id.notif_action_primary_compact, View.VISIBLE)
                setTextViewText(R.id.notif_action_primary_compact, "Scansiona")
                setInt(R.id.notif_action_primary_compact, "setBackgroundResource", primaryBgRes)
                setTextColor(R.id.notif_action_primary_compact, onPrimaryColor)
                setOnClickPendingIntent(R.id.notif_action_primary_compact, openScannerPendingIntent)
            } else {
                setViewVisibility(R.id.notif_action_primary_compact, View.GONE)
            }

            setInt(R.id.notif_disable_btn, "setBackgroundResource", secondaryBgRes)
            setTextColor(R.id.notif_disable_btn, mainTextColor)
            setOnClickPendingIntent(R.id.notif_disable_btn, disablePendingIntent)
        }

        val expandedViews = RemoteViews(context.packageName, R.layout.notification_waystone_expanded).apply {
            setInt(R.id.notif_root, "setBackgroundResource", cardBgRes)
            setTextViewText(R.id.notif_badge, badgeText)
            setTextColor(R.id.notif_badge, badgeColor)
            setTextViewText(R.id.notif_title, titleText)
            setTextColor(R.id.notif_title, mainTextColor)
            setTextViewText(R.id.notif_subtitle, subtitleText)
            setTextColor(R.id.notif_subtitle, subTextColor)

            setTextViewText(R.id.notif_primary_btn, primaryButtonText)
            setInt(R.id.notif_primary_btn, "setBackgroundResource", primaryBgRes)
            setTextColor(R.id.notif_primary_btn, onPrimaryColor)
            setOnClickPendingIntent(R.id.notif_primary_btn, primaryPendingIntent)

            setInt(R.id.notif_disable_btn, "setBackgroundResource", secondaryBgRes)
            setTextColor(R.id.notif_disable_btn, mainTextColor)
            setOnClickPendingIntent(R.id.notif_disable_btn, disablePendingIntent)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ws_notif_stone)
            .setColor(badgeColor)
            .setContentTitle(badgeText)
            .setContentText(titleText)
            .setContentIntent(contentPendingIntent)
            .setCustomContentView(collapsedViews)
            .setCustomBigContentView(expandedViews)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission may have been revoked externally
        }
    }

    private fun buildMainActivityPendingIntent(
        context: Context,
        requestCode: Int,
        section: String
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_SECTION, section)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun showUpdateAvailableNotification(
        context: Context,
        versionLabel: String,
        releaseUrl: String
    ) {
        if (!hasNotificationPermission(context)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    UPDATE_CHANNEL_ID,
                    context.getString(R.string.update_notif_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(R.string.update_notif_channel_desc)
                }
                manager.createNotificationChannel(channel)
            }
        }

        val targetUrl = releaseUrl.ifBlank { GitHubUpdateManager.RELEASES_PAGE_URL }
        val openInAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        val openInAppPendingIntent = PendingIntent.getActivity(
            context,
            3904,
            openInAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openReleaseIntent = Intent(Intent.ACTION_VIEW, targetUrl.toUri()).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val openReleasePendingIntent = PendingIntent.getActivity(
            context,
            3906,
            openReleaseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanVersion = versionLabel.trim().ifBlank { "nuova versione" }
        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ws_notif_stone)
            .setContentTitle("Aggiornamento WayStone39 disponibile")
            .setContentText("Nuova release GitHub ($cleanVersion). Tocca per scaricare e aggiornare.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Nuova release GitHub ($cleanVersion) pronta. Tocca per scaricare e installare l'aggiornamento direttamente in WayStone39 senza perdere dati."
                )
            )
            .setContentIntent(openInAppPendingIntent)
            .addAction(0, "Scarica e installa", openInAppPendingIntent)
            .addAction(0, "Apri GitHub", openReleasePendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission may have been revoked externally
        }
    }
}
