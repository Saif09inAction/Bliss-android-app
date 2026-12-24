package com.laiza.worker.presentation.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.laiza.worker.domain.models.LunchLocation
import com.laiza.worker.domain.models.LunchRecord
import com.laiza.worker.domain.models.LunchRecordStatus
import com.laiza.worker.domain.models.LunchTimeCalculator
import com.laiza.worker.domain.models.LunchTimeDiff
import com.laiza.worker.presentation.components.M3EmptyState
import com.laiza.worker.presentation.components.PremiumCard
import com.laiza.worker.presentation.viewmodels.LunchViewModel
import kotlinx.coroutines.delay

@Composable
fun StaffLunchScreen(
    viewModel: LunchViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val records by viewModel.records.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val acting by viewModel.acting.collectAsState()
    val feedback by viewModel.feedback.collectAsState()

    var pendingAction by remember { mutableStateOf<String?>(null) }

    val activeRecord = remember(records) {
        records.firstOrNull { it.status == LunchRecordStatus.IN_PROGRESS && it.actualEndTime == null }
    }
    val today = remember { LunchTimeCalculator.todayIso() }
    val completedToday = remember(records, today) {
        records.any {
            it.lunchDate == today && (it.status == LunchRecordStatus.COMPLETED || it.actualEndTime != null)
        }
    }
    val completedTodayMinutes = remember(records, today) {
        records.filter { it.lunchDate == today && it.status == LunchRecordStatus.COMPLETED }
            .sumOf { it.totalDuration ?: LunchTimeCalculator.computeDurationMinutes(it.actualStartTime, it.actualEndTime) ?: 0 }
    }

    // Request permission non-blockingly — even if denied, lunch timestamp is saved with "Location unavailable"
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        when (pendingAction) {
            "START" -> viewModel.startLunch()
            "END" -> activeRecord?.let { viewModel.endLunch(it) }
        }
        pendingAction = null
    }

    fun triggerLunchAction(action: String) {
        val hasPerm = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (hasPerm) {
            if (action == "START") viewModel.startLunch()
            else activeRecord?.let { viewModel.endLunch(it) }
        } else {
            pendingAction = action
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeRecord?.id) {
        while (activeRecord != null) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val statusText = when {
        activeRecord != null -> "Currently on Lunch"
        completedToday -> "Completed"
        else -> "Not Started"
    }
    val statusColor = when {
        activeRecord != null -> Color(0xFFF59E0B)
        completedToday -> Color(0xFF10B981)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val grouped = remember(records) {
        records.groupBy { it.lunchDate }
            .entries
            .sortedByDescending { it.key }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Control & Schedule Card
        PremiumCard(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(
                width = 1.dp,
                color = if (activeRecord != null) Color(0xFFF59E0B).copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    color = statusColor.copy(alpha = 0.14f),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Restaurant,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "TODAY'S LUNCH STATUS",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                        }
                    }
                }

                // Assigned Schedule & Live Duration row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "ASSIGNED SCHEDULE",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = LunchTimeCalculator.formatScheduleRange(
                                    settings?.scheduledStartTime,
                                    settings?.scheduledEndTime
                                ),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = if (activeRecord != null) "LIVE DURATION" else "TODAY'S TOTAL",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = when {
                                    activeRecord != null -> LunchTimeCalculator.formatLiveElapsed(
                                        activeRecord.actualStartTime,
                                        nowMs
                                    )
                                    completedToday -> LunchTimeCalculator.formatDuration(
                                        completedTodayMinutes
                                    )
                                    else -> "—"
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (activeRecord != null) Color(0xFFD97706)
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Single clear action button (one lunch per day)
                when {
                    activeRecord != null -> {
                        Button(
                            onClick = { triggerLunchAction("END") },
                            enabled = !acting && !loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFD97706),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                Icons.Default.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (acting) "Ending Lunch…" else "End Lunch",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1
                            )
                        }
                    }

                    completedToday -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF10B981).copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF047857),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Lunch completed for today",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = Color(0xFF047857)
                                )
                            }
                        }
                    }

                    else -> {
                        Button(
                            onClick = { triggerLunchAction("START") },
                            enabled = !acting && !loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0D8F63),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (acting) "Starting Lunch…" else "Start Lunch",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1
                            )
                        }
                    }
                }

                feedback?.let { fb ->
                    val bg = when {
                        fb.isError -> Color(0xFFEF4444).copy(alpha = 0.1f)
                        fb.isWarning -> Color(0xFFF59E0B).copy(alpha = 0.14f)
                        else -> Color(0xFF10B981).copy(alpha = 0.12f)
                    }
                    val fg = when {
                        fb.isError -> Color(0xFFDC2626)
                        fb.isWarning -> Color(0xFFB45309)
                        else -> Color(0xFF047857)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = bg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = fb.message,
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        // Previous Lunch History
        Text(
            text = "Lunch History",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 2.dp)
        )

        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        } else if (grouped.isEmpty()) {
            PremiumCard(modifier = Modifier.fillMaxWidth()) {
                M3EmptyState(
                    title = "No Lunch Records Yet",
                    description = "Tap Start Lunch when your break begins.",
                    icon = Icons.Default.Schedule
                )
            }
        } else {
            grouped.forEach { (date, dayRecords) ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = LunchTimeCalculator.formatDateLong(date),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    dayRecords.forEach { rec ->
                        LunchHistoryCard(
                            record = rec,
                            nowMs = nowMs,
                            onOpenMap = { url ->
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (_: Exception) {
                                }
                            }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun LunchHistoryCard(
    record: LunchRecord,
    nowMs: Long,
    onOpenMap: (String) -> Unit
) {
    val isActive = record.status == LunchRecordStatus.IN_PROGRESS && record.actualEndTime == null
    val logoutDiff = LunchTimeCalculator.computeTimeDifference(
        record.actualStartTime,
        record.lunchDate,
        record.scheduledStartSnapshot
    )
    val loginDiff = if (isActive) null else LunchTimeCalculator.computeTimeDifference(
        record.actualEndTime,
        record.lunchDate,
        record.scheduledEndSnapshot
    )
    val durationMins = if (isActive) null else (
        record.totalDuration ?: LunchTimeCalculator.computeDurationMinutes(
            record.actualStartTime,
            record.actualEndTime
        )
    )

    PremiumCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Scheduled: ${
                        LunchTimeCalculator.formatScheduleRange(
                            record.scheduledStartSnapshot,
                            record.scheduledEndSnapshot
                        )
                    }",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = if (isActive) Color(0xFFF59E0B).copy(alpha = 0.15f)
                    else Color(0xFF10B981).copy(alpha = 0.12f)
                ) {
                    Text(
                        text = if (isActive) "Currently on Lunch" else "Completed",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isActive) Color(0xFFB45309) else Color(0xFF047857),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Logout row
            EventRow(
                label = "Logout (Start)",
                timeText = LunchTimeCalculator.formatTimestamp(record.actualStartTime),
                diff = logoutDiff,
                location = record.startLocation,
                pending = false,
                onOpenMap = onOpenMap
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            // Login row
            EventRow(
                label = "Login (End)",
                timeText = if (isActive) "Pending return…" else LunchTimeCalculator.formatTimestamp(record.actualEndTime),
                diff = loginDiff,
                location = record.endLocation,
                pending = isActive,
                onOpenMap = onOpenMap
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Total Lunch Duration",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (isActive) {
                        LunchTimeCalculator.formatLiveElapsed(record.actualStartTime, nowMs)
                    } else {
                        LunchTimeCalculator.formatDuration(durationMins)
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) Color(0xFFD97706) else Color(0xFF047857)
                )
            }
        }
    }
}

@Composable
private fun EventRow(
    label: String,
    timeText: String,
    diff: LunchTimeDiff?,
    location: LunchLocation?,
    pending: Boolean,
    onOpenMap: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = label,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = timeText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (pending) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface
                )
            }
            if (diff != null) {
                val (bg, fg) = when {
                    diff.isEarly -> Color(0xFF0284C7).copy(alpha = 0.1f) to Color(0xFF0369A1)
                    diff.isLate -> Color(0xFFF59E0B).copy(alpha = 0.14f) to Color(0xFFB45309)
                    else -> Color(0xFF10B981).copy(alpha = 0.12f) to Color(0xFF047857)
                }
                Surface(shape = RoundedCornerShape(100.dp), color = bg) {
                    Text(
                        text = diff.label,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = fg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        if (!pending) {
            val url = location?.mapsUrl()
            if (url != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onOpenMap(url) }
                ) {
                    Icon(
                        Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = Color(0xFF047857),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    val accText = location.accuracy?.let { " (±${it.toInt()}m)" } ?: ""
                    Text(
                        text = "View on Google Maps$accText",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF047857)
                    )
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.LocationOff,
                        contentDescription = null,
                        tint = Color(0xFFB45309),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Location unavailable${location?.note?.let { " · $it" } ?: ""}",
                        fontSize = 11.sp,
                        color = Color(0xFFB45309)
                    )
                }
            }
        }
    }
}
