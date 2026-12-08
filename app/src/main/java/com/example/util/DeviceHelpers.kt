package com.example.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.net.toUri
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class UserCoordinates(
    val latitude: Double,
    val longitude: Double
)

object DeviceHelpers {
    private const val FRESH_LOCATION_AGE_MS = 45_000L

    @SuppressLint("MissingPermission")
    suspend fun getCurrentCoordinates(context: Context): UserCoordinates? {
        return try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            suspendCancellableCoroutine { cont ->
                val cts = CancellationTokenSource()
                cont.invokeOnCancellation {
                    try {
                        cts.cancel()
                    } catch (_: Exception) {
                    }
                }

                fun safeResume(coords: UserCoordinates?) {
                    if (cont.isActive) {
                        cont.resume(coords)
                    }
                }

                fun fetchBalancedOrHigh() {
                    try {
                        val request = CurrentLocationRequest.Builder()
                            .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                            .setMaxUpdateAgeMillis(FRESH_LOCATION_AGE_MS)
                            .setDurationMillis(6_000L)
                            .build()
                        client.getCurrentLocation(request, cts.token)
                            .addOnSuccessListener { loc ->
                                if (loc != null) {
                                    safeResume(UserCoordinates(loc.latitude, loc.longitude))
                                } else {
                                    val highReq = CurrentLocationRequest.Builder()
                                        .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                                        .setDurationMillis(5_000L)
                                        .build()
                                    client.getCurrentLocation(highReq, cts.token)
                                        .addOnSuccessListener { highLoc ->
                                            safeResume(highLoc?.let { UserCoordinates(it.latitude, it.longitude) })
                                        }
                                        .addOnFailureListener { safeResume(null) }
                                }
                            }
                            .addOnFailureListener { safeResume(null) }
                    } catch (_: Exception) {
                        safeResume(null)
                    }
                }

                try {
                    client.lastLocation
                        .addOnSuccessListener { last ->
                            val now = System.currentTimeMillis()
                            if (last != null && (now - last.time) in 0..FRESH_LOCATION_AGE_MS) {
                                safeResume(UserCoordinates(last.latitude, last.longitude))
                            } else {
                                fetchBalancedOrHigh()
                            }
                        }
                        .addOnFailureListener {
                            fetchBalancedOrHigh()
                        }
                } catch (_: Exception) {
                    safeResume(null)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun hasOverlayPermission(context: Context): Boolean {
        return android.provider.Settings.canDrawOverlays(context)
    }

    fun buildOverlayPermissionIntent(context: Context): Intent {
        return Intent(
            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:${context.packageName}".toUri()
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openOverlayPermissionSettings(context: Context): Boolean {
        return try {
            context.startActivity(buildOverlayPermissionIntent(context))
            true
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            } catch (_: Exception) {
                Toast.makeText(
                    context,
                    "Apri Impostazioni > App > WayStone39 > Mostra sopra altre app.",
                    Toast.LENGTH_LONG
                ).show()
                false
            }
        }
    }

    fun isMapsAutoConfirmAccessibilityEnabled(context: Context): Boolean {
        val serviceFull = "${context.packageName}/com.example.navigation.MapsExitConfirmAccessibilityService"
        val serviceShort = "${context.packageName}/.navigation.MapsExitConfirmAccessibilityService"
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
        val activeFromManager = try {
            am?.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { info ->
                    val id = info.id.orEmpty()
                    id == serviceFull || id == serviceShort
                } == true
        } catch (_: Exception) {
            false
        }
        if (activeFromManager) return true

        val enabledSetting = try {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
        } catch (_: Exception) {
            ""
        }
        return enabledSetting.split(':').any { entry ->
            val trimmed = entry.trim()
            trimmed == serviceFull || trimmed == serviceShort
        }
    }

    fun openAccessibilitySettings(context: Context): Boolean {
        return try {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            Toast.makeText(
                context,
                "Attiva 'WayStone39 - Cambio meta Maps' in Accessibilità.",
                Toast.LENGTH_LONG
            ).show()
            true
        } catch (_: Exception) {
            Toast.makeText(
                context,
                "Apri Impostazioni > Accessibilità > WayStone39 - Cambio meta Maps.",
                Toast.LENGTH_LONG
            ).show()
            false
        }
    }

    fun buildGoogleMapsNavigationUri(
        latitude: Double?,
        longitude: Double?,
        address: String,
        navigationMode: Boolean
    ): Uri {
        val cleanAddress = address.trim()
        return if (latitude != null && longitude != null) {
            if (navigationMode) {
                "google.navigation:q=$latitude,$longitude&mode=d".toUri()
            } else {
                "geo:$latitude,$longitude?q=$latitude,$longitude(${Uri.encode(cleanAddress)})".toUri()
            }
        } else {
            if (navigationMode) {
                "google.navigation:q=${Uri.encode(cleanAddress)}&mode=d".toUri()
            } else {
                "geo:0,0?q=${Uri.encode(cleanAddress)}".toUri()
            }
        }
    }

    fun buildGoogleMapsIntent(
        latitude: Double?,
        longitude: Double?,
        address: String,
        navigationMode: Boolean = false
    ): Intent {
        val uri = buildGoogleMapsNavigationUri(
            latitude = latitude,
            longitude = longitude,
            address = address,
            navigationMode = navigationMode
        )
        return Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.apps.maps")
            val flags = if (navigationMode) {
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            } else {
                Intent.FLAG_ACTIVITY_NEW_TASK
            }
            addFlags(flags)
        }
    }

    fun openInGoogleMaps(
        context: Context,
        latitude: Double?,
        longitude: Double?,
        address: String,
        navigationMode: Boolean = false
    ) {
        val mapsIntent = buildGoogleMapsIntent(
            latitude = latitude,
            longitude = longitude,
            address = address,
            navigationMode = navigationMode
        )
        try {
            context.startActivity(mapsIntent)
        } catch (_: Exception) {
            val webUrl = if (latitude != null && longitude != null) {
                if (navigationMode) {
                    "https://www.google.com/maps/dir/?api=1&destination=$latitude,$longitude&travelmode=driving"
                } else {
                    "https://www.google.com/maps/search/?api=1&query=$latitude,$longitude"
                }
            } else {
                if (navigationMode) {
                    "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(address.trim())}&travelmode=driving"
                } else {
                    "https://www.google.com/maps/search/?api=1&query=${Uri.encode(address.trim())}"
                }
            }
            val fallbackIntent = Intent(Intent.ACTION_VIEW, webUrl.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(fallbackIntent)
            } catch (_: Exception) {
                Toast.makeText(context, "Nessuna app mappe disponibile.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun openMultiStopRouteInGoogleMaps(
        context: Context,
        waypoints: List<Pair<Double, Double>>,
        destinationAddressFallback: String = ""
    ) {
        if (waypoints.isEmpty() && destinationAddressFallback.isBlank()) {
            Toast.makeText(context, "Nessuna fermata valida da aprire su Google Maps.", Toast.LENGTH_SHORT).show()
            return
        }
        val url = if (waypoints.size == 1) {
            val (lat, lng) = waypoints.first()
            "https://www.google.com/maps/dir/?api=1&destination=$lat,$lng&travelmode=driving"
        } else if (waypoints.size >= 2) {
            val limited = waypoints.take(10)
            val dest = limited.last()
            val intermediate = limited.dropLast(1)
            val waypointParam = intermediate.joinToString("|") { "${it.first},${it.second}" }
            "https://www.google.com/maps/dir/?api=1&destination=${dest.first},${dest.second}&waypoints=${Uri.encode(waypointParam)}&travelmode=driving"
        } else {
            "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destinationAddressFallback)}&travelmode=driving"
        }
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            openUrl(context, url)
        }
    }

    fun openUrl(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Impossibile aprire il link.", Toast.LENGTH_SHORT).show()
        }
    }

    fun openGmailFeedback(context: Context, email: String = "waystone39mailbox@gmail.com") {
        val mailtoUri = "mailto:$email?subject=${Uri.encode("WayStone39 - Info e suggerimenti")}".toUri()
        val gmailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            setPackage("com.google.android.gm")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(gmailIntent)
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                val chooser = Intent.createChooser(fallback, "Invia email a $email").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            } catch (_: Exception) {
                Toast.makeText(context, "Nessuna app email trovata.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun dialPhoneNumber(context: Context, phone: String) {
        val clean = phone.filter { it.isDigit() || it == '+' }
        if (clean.isBlank()) return
        val intent = Intent(Intent.ACTION_DIAL, "tel:$clean".toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Impossibile avviare la chiamata.", Toast.LENGTH_SHORT).show()
        }
    }
}
