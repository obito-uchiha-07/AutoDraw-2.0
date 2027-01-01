package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obito.autodraw.overlay.VyroxFloatingService

@Composable
fun FloatingLauncherControls(modifier: Modifier = Modifier, compact: Boolean = false) {
    val context = LocalContext.current
    val floatingPrefs = remember(context) {
        context.getSharedPreferences("vyrox_floating_position", android.content.Context.MODE_PRIVATE)
    }
    // Read the saved state on the first composition so the launcher never flashes
    // the wrong ON/OFF state while its lifecycle refresh is starting.
    var enabled by remember(floatingPrefs) {
        mutableStateOf(floatingPrefs.getBoolean("enabled", false))
    }
    val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    fun refreshEnabledState() {
        enabled = floatingPrefs.getBoolean("enabled", false)
    }
    val hostLifecycle = (context as? androidx.activity.ComponentActivity)?.lifecycle
    var hostResumed by remember { mutableStateOf(true) }
    DisposableEffect(hostLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    hostResumed = true
                    refreshEnabledState()
                }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> hostResumed = false
                else -> Unit
            }
        }
        hostLifecycle?.addObserver(observer)
        onDispose { hostLifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(hostResumed) {
        if (hostResumed) {
            refreshEnabledState()
            while (true) {
                kotlinx.coroutines.delay(350)
                refreshEnabledState()
            }
        }
    }

    val neon = Color(0xFF00CFFF)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motionScale = vyroxMotionDuration(context, 1000)
    val motionEnabled = motionScale > 0
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = if (motionEnabled) spring(dampingRatio = 0.72f, stiffness = 520f)
            else tween(0),
        label = "floating-switch-press"
    )
    val pulseTransition = rememberInfiniteTransition(label = "controllerGlow")
    val glowAnimationSpec: AnimationSpec<Float> =
        if (motionEnabled) infiniteRepeatable<Float>(
            animation = tween(durationMillis = vyroxMotionDuration(context, 1100)),
            repeatMode = RepeatMode.Reverse
        ) else snap()
    val shineAnimationSpec: AnimationSpec<Float> =
        if (motionEnabled) infiniteRepeatable<Float>(
            animation = tween(durationMillis = vyroxMotionDuration(context, 1650)),
            repeatMode = RepeatMode.Restart
        ) else snap()
    val animatedGlow by pulseTransition.animateFloat(
        initialValue = 7f, targetValue = 14f,
        animationSpec = glowAnimationSpec,
        label = "controllerGlowPulse"
    )
    val animatedShine by pulseTransition.animateFloat(
        initialValue = -72f, targetValue = 72f,
        animationSpec = shineAnimationSpec,
        label = "floatingMetallicShine"
    )
    // Avoid running infinite 1 ms loops when Android's animator scale is zero.
    val glowPulse = if (motionEnabled) animatedGlow else 7f
    val shineOffset = if (motionEnabled) animatedShine else 0f
    val trackOn by animateColorAsState(
        targetValue = if (enabled) Color(0xFF123044) else Color(0xFF101A2B),
        animationSpec = tween(vyroxMotionDuration(context, 170)),
        label = "floatingTrack"
    )
    val borderOn by animateColorAsState(
        targetValue = if (enabled) neon else Color(0xFF287BFF),
        animationSpec = tween(vyroxMotionDuration(context, 170)),
        label = "floatingBorder"
    )
    val knobOffset by animateDpAsState(
        targetValue = if (enabled) (if (compact) 21.dp else 31.dp) else 0.dp,
        animationSpec = if (motionEnabled) spring(dampingRatio = 0.78f, stiffness = 420f) else tween(0),
        label = "floatingKnob"
    )

    Column(
        modifier = modifier
            .widthIn(min = 88.dp)
            .wrapContentHeight()
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clickable(interactionSource = interaction, indication = null) {
                if (enabled) {
                    context.stopService(Intent(context, VyroxFloatingService::class.java))
                    VyroxNoticeBus.show("DRAW OVERLAY DISABLED")
                } else if (!hasPermission) {
                    VyroxNoticeBus.show("ALLOW DISPLAY OVER OTHER APPS")
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + context.packageName)
                        )
                    )
                } else {
                    val intent = Intent(context, VyroxFloatingService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                    VyroxNoticeBus.show("DRAW OVERLAY ENABLED")
                }
            }
            .padding(horizontal = 2.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = if (compact) (if (enabled) "FLOATING ON" else "FLOATING OFF") else if (enabled) "DRAW OVERLAY ON" else "ENABLE DRAW OVERLAY",
            color = if (enabled) neon else Color(0xFF9AA9BA),
            fontSize = if (compact) 8.sp else 8.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.1.sp,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .width(if (compact) 48.dp else 64.dp)
                .height(if (compact) 26.dp else 32.dp)
                .shadow(
                    elevation = if (enabled) glowPulse.dp else 0.dp,
                    shape = RoundedCornerShape(6.dp),
                    ambientColor = neon,
                    spotColor = neon
                )
                .background(trackOn, RoundedCornerShape(6.dp))
                .border(1.5.dp, borderOn, RoundedCornerShape(6.dp))
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (enabled) {
                Box(
                    Modifier.matchParentSize()
                        .graphicsLayer { translationX = shineOffset }
                        .background(Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.12f), Color.Transparent)
                        ))
                )
            }
            Box(
                modifier = Modifier
                    .offset(x = knobOffset)
                    .size(if (compact) 18.dp else 24.dp)
                    .shadow(
                        elevation = if (enabled) 8.dp else 1.dp,
                        shape = CircleShape,
                        ambientColor = neon,
                        spotColor = neon
                    )
                    .background(if (enabled) Color.White else Color(0xFF7EDFFF), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(if (compact) 6.dp else 7.dp)
                        .background(if (enabled) Color(0xFF65717D) else Color(0xFF657486), CircleShape)
                )
            }
        }
    }
}
