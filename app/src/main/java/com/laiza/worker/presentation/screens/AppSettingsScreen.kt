package com.laiza.worker.presentation.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.laiza.worker.presentation.components.PremiumCard

private data class PermissionStatusSnapshot(
    val overlay: Boolean,
    val fullScreenAlert: Boolean,
    val notifications: Boolean,
    val batteryUnrestricted: Boolean,
    val locationPermission: Boolean,
    val gpsEnabled: Boolean,
    val camera: Boolean,
    val media: Boolean
) {
    val enabledCount: Int
        get() = listOf(
            overlay,
            fullScreenAlert,
            notifications,
            batteryUnrestricted,
            locationPermission,
            camera,
            media
        ).count { it }

    val totalCount: Int = 7
}

private fun readPermissionSnapshot(context: Context): PermissionStatusSnapshot {
    val overlay = Settings.canDrawOverlays(context)

    val fullScreenAlert = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.canUseFullScreenIntent()
    } else {
        true
    }

    val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
    } else {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryUnrestricted = pm.isIgnoringBatteryOptimizations(context.packageName)

    val locationPermission =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    val gpsEnabled =
        lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
            lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true

    val camera = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED

    val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    return PermissionStatusSnapshot(
        overlay = overlay,
        fullScreenAlert = fullScreenAlert,
        notifications = notifications,
        batteryUnrestricted = batteryUnrestricted,
        locationPermission = locationPermission,
        gpsEnabled = gpsEnabled,
        camera = camera,
        media = media
    )
}

private fun openAppDetailsSettings(context: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

private fun openOverlaySettings(context: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

private fun openFullScreenIntentSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:${context.packageName}")
            )
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
    openAppDetailsSettings(context)
}

private fun openNotificationSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

@SuppressLint("BatteryLife")
private fun openBatterySettings(context: Context, alreadyUnrestricted: Boolean) {
    if (!alreadyUnrestricted) {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            )
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
    try {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

private fun openLocationSourceSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

@Composable
fun AppSettingsScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var snapshot by remember { mutableStateOf(readPermissionSnapshot(context)) }

    fun refresh() {
        snapshot = readPermissionSnapshot(context)
    }

    // Re-check all permissions whenever user comes back from Android system settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        refresh()
        if (!granted) openNotificationSettings(context)
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        refresh()
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (!granted) openAppDetailsSettings(context)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        refresh()
        if (!granted) openAppDetailsSettings(context)
    }

    val mediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        refresh()
        if (!granted) openAppDetailsSettings(context)
    }

    val allReady = snapshot.enabledCount == snapshot.totalCount

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Summary Card
        PremiumCard(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(
                width = 1.dp,
                color = if (allReady) Color(0xFF10B981).copy(alpha = 0.4f)
                else Color(0xFFF59E0B).copy(alpha = 0.45f)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .background(
                                color = if (allReady) Color(0xFF10B981).copy(alpha = 0.14f)
                                else Color(0xFFF59E0B).copy(alpha = 0.14f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (allReady) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (allReady) Color(0xFF047857) else Color(0xFFD97706),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "${snapshot.enabledCount} / ${snapshot.totalCount} Permissions Enabled",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (allReady) "All call pop-up & app permissions are ready."
                            else "Enable missing items below for reliable calling pop-ups.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Section: Call Pop-up & Alarm Permissions
        SectionLabel("Call Pop-up & Alarm")

        PermissionRowCard(
            icon = Icons.Default.Layers,
            title = "Display Over Other Apps",
            description = "Required on newer Android so the Admin Calling pop-up appears even when the app is closed.",
            enabled = snapshot.overlay,
            actionLabel = if (snapshot.overlay) "Manage" else "Enable",
            onAction = { openOverlaySettings(context) }
        )

        PermissionRowCard(
            icon = Icons.Default.NotificationsActive,
            title = "Full-Screen Alerts",
            description = "Allows the Admin Calling screen to wake and pop over the lock screen.",
            enabled = snapshot.fullScreenAlert,
            actionLabel = if (snapshot.fullScreenAlert) "Manage" else "Enable",
            onAction = { openFullScreenIntentSettings(context) }
        )

        PermissionRowCard(
            icon = Icons.Default.Notifications,
            title = "Notifications",
            description = "Required for ringing alerts and incoming admin call banners.",
            enabled = snapshot.notifications,
            actionLabel = if (snapshot.notifications) "Manage" else "Enable",
            onAction = {
                if (!snapshot.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openNotificationSettings(context)
                }
            }
        )

        PermissionRowCard(
            icon = Icons.Default.BatteryChargingFull,
            title = "Unrestricted Battery",
            description = "Keeps the alarm listener running in the background when the app is closed.",
            enabled = snapshot.batteryUnrestricted,
            actionLabel = if (snapshot.batteryUnrestricted) "Manage" else "Allow",
            onAction = { openBatterySettings(context, snapshot.batteryUnrestricted) }
        )

        // Test Calling Pop-up Button
        OutlinedButton(
            onClick = {
                context.startActivity(
                    AdminCallActivity.createIntent(
                        context = context,
                        phone = "",
                        caller = "Test Preview",
                        isTest = true
                    )
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFF0D8F63).copy(alpha = 0.5f))
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = Color(0xFF0D8F63),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Preview Calling Pop-up",
                color = Color(0xFF0D8F63),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }

        // Section: Core App Permissions
        SectionLabel("App Permissions")

        PermissionRowCard(
            icon = Icons.Default.LocationOn,
            title = "Location (GPS)",
            description = if (snapshot.locationPermission && !snapshot.gpsEnabled) {
                "Permission granted, but device GPS is turned OFF."
            } else {
                "Used for attendance check-in/out and lunch start/end location."
            },
            enabled = snapshot.locationPermission && snapshot.gpsEnabled,
            actionLabel = when {
                !snapshot.locationPermission -> "Enable"
                !snapshot.gpsEnabled -> "Turn On GPS"
                else -> "Manage"
            },
            onAction = {
                when {
                    !snapshot.locationPermission -> {
                        locationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                    !snapshot.gpsEnabled -> openLocationSourceSettings(context)
                    else -> openAppDetailsSettings(context)
                }
            }
        )

        PermissionRowCard(
            icon = Icons.Default.CameraAlt,
            title = "Camera",
            description = "Required to capture selfies during attendance punch-in.",
            enabled = snapshot.camera,
            actionLabel = if (snapshot.camera) "Manage" else "Enable",
            onAction = {
                if (!snapshot.camera) {
                    cameraLauncher.launch(Manifest.permission.CAMERA)
                } else {
                    openAppDetailsSettings(context)
                }
            }
        )

        PermissionRowCard(
            icon = Icons.Default.PhotoLibrary,
            title = "Photos & Media",
            description = "Used for uploading profile photos and saving receipts.",
            enabled = snapshot.media,
            actionLabel = if (snapshot.media) "Manage" else "Enable",
            onAction = {
                if (!snapshot.media) {
                    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Manifest.permission.READ_MEDIA_IMAGES
                    } else {
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    }
                    mediaLauncher.launch(perm)
                } else {
                    openAppDetailsSettings(context)
                }
            }
        )

        // Direct App Info Shortcut
        Button(
            onClick = { openAppDetailsSettings(context) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Open Android App Info",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun PermissionRowCard(
    icon: ImageVector,
    title: String,
    description: String,
    enabled: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val accent = if (enabled) Color(0xFF047857) else Color(0xFFD97706)
    val badgeBg = if (enabled) Color(0xFF10B981).copy(alpha = 0.12f) else Color(0xFFF59E0B).copy(alpha = 0.14f)

    PremiumCard(
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) Color(0xFF10B981).copy(alpha = 0.25f)
            else Color(0xFFF59E0B).copy(alpha = 0.35f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(badgeBg, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = badgeBg
                        ) {
                            Text(
                                text = if (enabled) "Enabled" else "Required",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (enabled) {
                    OutlinedButton(
                        onClick = onAction,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(text = actionLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = onAction,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF0D8F63),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(text = actionLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Text(
                text = description,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }
    }
}
