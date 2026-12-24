package com.laiza.worker.presentation.screens

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.laiza.worker.core.services.AlarmMonitorService
import com.laiza.worker.core.services.LunchAlarmService
import com.laiza.worker.core.theme.LaizaTheme
import kotlin.math.roundToInt

/**
 * Full-screen incoming-call style screen shown when the admin rings a staff device.
 * Pops over the lock screen and lets the staff "Slide to coming" to stop the alarm
 * and notify the admin panel.
 */
class AdminCallActivity : ComponentActivity() {

    private var listenerReg: ListenerRegistration? = null
    private var employeePhone: String = ""
    private var callerName: String = ""
    private var isTestPreview: Boolean = false

    companion object {
        const val EXTRA_PHONE = "extra_call_phone"
        const val EXTRA_CALLER = "extra_call_caller"
        const val EXTRA_IS_TEST = "extra_call_is_test"

        fun createIntent(
            context: Context,
            phone: String,
            caller: String,
            isTest: Boolean = false
        ): Intent {
            return Intent(context, AdminCallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
                putExtra(EXTRA_PHONE, phone)
                putExtra(EXTRA_CALLER, caller)
                putExtra(EXTRA_IS_TEST, isTest)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableShowOverLockScreen()

        isTestPreview = intent?.getBooleanExtra(EXTRA_IS_TEST, false) == true
        employeePhone = intent?.getStringExtra(EXTRA_PHONE)?.takeIf { it.isNotBlank() }
            ?: AlarmMonitorService.getSavedPhone(this).orEmpty()
        callerName = intent?.getStringExtra(EXTRA_CALLER).orEmpty()

        // Ensure alarm closes automatically if admin turns it off remotely
        if (!isTestPreview && employeePhone.isNotBlank()) {
            try {
                listenerReg = FirebaseFirestore.getInstance()
                    .collection("EmployeeLunchSettings")
                    .document(employeePhone)
                    .addSnapshotListener { snap, error ->
                        if (error != null) return@addSnapshotListener
                        val active = snap?.exists() == true && (snap.getBoolean("alarmActive") == true)
                        if (!active && !isFinishing) {
                            LunchAlarmService.stop(applicationContext)
                            finishAndRemoveTaskCompat()
                        }
                    }
            } catch (_: Throwable) {
                listenerReg = null
            }
        }

        setContent {
            LaizaTheme {
                IncomingAdminCallScreen(
                    callerName = callerName,
                    onSlideToComing = { handleSlideToComing() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newCaller = intent.getStringExtra(EXTRA_CALLER)
        if (!newCaller.isNullOrBlank()) {
            callerName = newCaller
        }
    }

    @Suppress("DEPRECATION")
    private fun enableShowOverLockScreen() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
                try {
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    km.requestDismissKeyguard(this, null)
                } catch (_: Exception) {
                }
            } else {
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                )
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Throwable) {
        }
    }

    private fun handleSlideToComing() {
        if (isTestPreview) {
            finishAndRemoveTaskCompat()
            return
        }

        // 1. Stop alarm audio & vibration immediately
        LunchAlarmService.stop(applicationContext)

        // 2. Acknowledge & turn off alarm in Firestore so admin panel updates instantly
        if (employeePhone.isNotBlank()) {
            try {
                val updates = hashMapOf<String, Any?>(
                    "alarmActive" to false,
                    "alarmTriggeredAt" to null,
                    "alarmTriggeredBy" to "",
                    "alarmAckStatus" to "COMING",
                    "alarmAckAt" to System.currentTimeMillis()
                )
                FirebaseFirestore.getInstance()
                    .collection("EmployeeLunchSettings")
                    .document(employeePhone)
                    .set(updates, SetOptions.merge())
            } catch (_: Exception) {
            }
        }

        // 3. Close incoming call screen
        finishAndRemoveTaskCompat()
    }

    private fun finishAndRemoveTaskCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                finishAndRemoveTask()
            } else {
                finish()
            }
        } catch (_: Exception) {
            finish()
        }
    }

    override fun onDestroy() {
        listenerReg?.remove()
        listenerReg = null
        super.onDestroy()
    }
}

@Composable
private fun IncomingAdminCallScreen(
    callerName: String,
    onSlideToComing: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "call_pulse")
    val ring1Scale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring1"
    )
    val ring1Alpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring1_alpha"
    )
    val ring2Scale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, delayMillis = 350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring2"
    )
    val ring2Alpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, delayMillis = 350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring2_alpha"
    )
    val iconScale by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "icon_bounce"
    )

    val emerald = Color(0xFF1ECB8F)
    val emeraldDeep = Color(0xFF0D8F63)
    val alertRed = Color(0xFFE85D4C)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0C1A14),
                        Color(0xFF06110D),
                        Color(0xFF030806)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        // Top App Identity Badge
        Column(
            modifier = Modifier.align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, emerald.copy(alpha = 0.35f), RoundedCornerShape(100.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(alertRed)
                )
                Text(
                    text = "BLISS BOMBAY",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.5.sp
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "INCOMING ADMIN CALL",
                color = emerald.copy(alpha = 0.9f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
        }

        // Center Pulsing Avatar & Message
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(200.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .scale(ring1Scale)
                        .alpha(ring1Alpha)
                        .clip(CircleShape)
                        .background(alertRed)
                )
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .scale(ring2Scale)
                        .alpha(ring2Alpha)
                        .clip(CircleShape)
                        .background(emerald)
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(120.dp)
                        .scale(iconScale)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(alertRed, Color(0xFFB91C1C))
                            )
                        )
                        .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(52.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Admin Calling",
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Come to cabin",
                color = emerald,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            if (callerName.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Called by $callerName",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Bottom Slide-to-Coming Control
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SlideToComingTrack(
                emerald = emerald,
                emeraldDeep = emeraldDeep,
                onConfirmed = onSlideToComing
            )
            Text(
                text = "Slide right to stop alarm & notify admin",
                color = Color.White.copy(alpha = 0.45f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SlideToComingTrack(
    emerald: Color,
    emeraldDeep: Color,
    onConfirmed: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val trackHeight = 68.dp
    val thumbSize = 56.dp
    val paddingPx = with(density) { 6.dp.toPx() }
    val thumbSizePx = with(density) { thumbSize.toPx() }

    var confirmed by remember { mutableStateOf(false) }
    var rawDragX by remember { mutableFloatStateOf(0f) }

    val animatedX by animateFloatAsState(
        targetValue = rawDragX,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "slider_x"
    )

    val shimmer = rememberInfiniteTransition(label = "shimmer")
    val arrowAlpha by shimmer.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "arrow_alpha"
    )

    DisposableEffect(Unit) {
        onDispose { }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(trackHeight)
            .clip(RoundedCornerShape(100.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.5.dp, emerald.copy(alpha = 0.4f), RoundedCornerShape(100.dp))
    ) {
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val maxDragPx = (maxWidthPx - thumbSizePx - paddingPx * 2).coerceAtLeast(1f)
        val progress = (animatedX / maxDragPx).coerceIn(0f, 1f)

        // Fill progress bar
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            emeraldDeep.copy(alpha = 0.35f + progress * 0.45f),
                            emerald.copy(alpha = 0.1f + progress * 0.4f)
                        )
                    )
                )
        )

        // Center Label
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(start = 40.dp)
                .alpha(1f - progress * 0.85f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (confirmed) "Coming!" else "Slide to coming",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp
            )
            if (!confirmed) {
                Spacer(modifier = Modifier.size(6.dp))
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = emerald.copy(alpha = arrowAlpha),
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Draggable Thumb
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(6.dp)
                .offset { IntOffset(animatedX.roundToInt(), 0) }
                .size(thumbSize)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(emerald, emeraldDeep)
                    )
                )
                .pointerInput(maxDragPx, confirmed) {
                    if (confirmed) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (rawDragX >= maxDragPx * 0.78f) {
                                rawDragX = maxDragPx
                                confirmed = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onConfirmed()
                            } else {
                                rawDragX = 0f
                            }
                        },
                        onDragCancel = {
                            if (!confirmed) rawDragX = 0f
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            if (!confirmed) {
                                rawDragX = (rawDragX + dragAmount).coerceIn(0f, maxDragPx)
                            }
                        }
                    )
                }
        ) {
            Icon(
                imageVector = if (confirmed) Icons.Default.Check else Icons.Default.ChevronRight,
                contentDescription = "Slide to coming",
                tint = Color(0xFF04140E),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}
