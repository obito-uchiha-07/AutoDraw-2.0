package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obito.autodraw.overlay.SmartDrawingFrameService
import kotlinx.coroutines.delay

@Composable
fun SmartDrawingFrameControl(modifier: Modifier = Modifier, onSaveAndExit: () -> Unit = {}) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    val framePrefs = remember(context) {
        context.getSharedPreferences(SmartDrawingFrameService.PREFS, android.content.Context.MODE_PRIVATE)
    }
    var cursorSize by remember(framePrefs) {
        mutableIntStateOf(framePrefs.getInt("cursor_size_dp", 34).coerceIn(22, 58))
    }
    val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    val motionEnabled = remember(context) {
        runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) > 0f
        }.getOrDefault(true)
    }
    val transition = rememberInfiniteTransition(label = "smart-frame-card-sweep")
    val sweep by transition.animateFloat(
        initialValue = -0.55f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (motionEnabled) 2600 else 0, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "smart-frame-card-sweep-position"
    )

    LaunchedEffect(Unit) {
        while (true) {
            enabled = framePrefs.getBoolean("enabled", false)
            delay(300)
        }
    }

    val cyan = Color(0xFF00CFFF)
    val electricBlue = Color(0xFF287BFF)
    val navy = Color(0xFF07111E)
    val panelShape = RoundedCornerShape(9.dp)

    Column(
        modifier.fillMaxWidth()
            .shadow(12.dp, panelShape, ambientColor = cyan.copy(alpha = .16f), spotColor = electricBlue.copy(alpha = .12f))
            .background(
                Brush.linearGradient(listOf(Color(0xF0142638), Color(0xF0091423), Color(0xF0122032))),
                panelShape
            )
            .border(1.dp, Brush.linearGradient(listOf(cyan.copy(alpha = .78f), Color(0x664B82B8), electricBlue.copy(alpha = .62f))), panelShape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(2.dp))
            .background(Color(0xFF10283B))) {
            if (motionEnabled) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(.28f)
                        .graphicsLayer { translationX = sweep * 280f }
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, cyan.copy(alpha = .95f), Color.Transparent)))
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("VYROX  /  SMART FRAME", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp)
                Text("PRECISION OVERLAY · TRANSPARENT CANVAS", color = Color(0xFF9DB4C8), fontSize = 8.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .45.sp)
            }
            Row(
                Modifier.background(if (enabled) Color(0x3321D6FF) else Color(0x332C4155), RoundedCornerShape(20.dp))
                    .border(1.dp, if (enabled) cyan.copy(alpha = .75f) else Color(0x665F7890), RoundedCornerShape(20.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(Modifier.size(6.dp).background(if (enabled) cyan else Color(0xFF7C8B9A), RoundedCornerShape(50)))
                Text(if (enabled) "ACTIVE" else "STANDBY", color = if (enabled) cyan else Color(0xFFB2C0CD), fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
            }
        }

        Column(
            Modifier.fillMaxWidth()
                .background(Color(0x66203348), RoundedCornerShape(7.dp))
                .border(1.dp, Color(0x554F91B5), RoundedCornerShape(7.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("RESIZE CURSOR", color = Color(0xFFB8D5E7), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .7.sp)
                Text("${cursorSize} dp", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
            }
            Slider(
                value = cursorSize.toFloat(),
                onValueChange = { value ->
                    cursorSize = value.toInt().coerceIn(22, 58)
                    framePrefs.edit().putInt("cursor_size_dp", cursorSize).apply()
                    if (enabled) context.startService(
                        Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_REFRESH)
                    )
                },
                valueRange = 22f..58f,
                steps = 35,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFE7FAFF),
                    activeTrackColor = cyan,
                    inactiveTrackColor = Color(0xFF29445A),
                    activeTickColor = Color(0xFFB5F2FF),
                    inactiveTickColor = Color(0xFF536A7E)
                )
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).height(46.dp)
                    .shadow(7.dp, RoundedCornerShape(7.dp), ambientColor = cyan.copy(alpha = .2f))
                    .background(
                        if (enabled) Brush.linearGradient(listOf(Color(0xFF123B52), Color(0xFF102235)))
                        else Brush.linearGradient(listOf(Color(0xFF0B263B), navy)),
                        RoundedCornerShape(7.dp)
                    )
                    .border(1.dp, cyan.copy(alpha = .82f), RoundedCornerShape(7.dp))
                    .clickable {
                        if (!allowed) {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                        } else {
                            val action = if (enabled) SmartDrawingFrameService.ACTION_HIDE else SmartDrawingFrameService.ACTION_SHOW
                            context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(action))
                            enabled = !enabled
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(if (enabled) "FRAME  ·  ON" else "ENABLE FRAME", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .45.sp)
            }
            Box(
                Modifier.weight(1f).height(46.dp)
                    .background(Brush.linearGradient(listOf(Color(0xFF26394B), Color(0xFF111D2B))), RoundedCornerShape(7.dp))
                    .border(1.dp, Color(0xFF66849D), RoundedCornerShape(7.dp))
                    .clickable {
                        if (!allowed) {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                        } else {
                            context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_SAVE_EXIT))
                            enabled = false
                            onSaveAndExit()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("SAVE & EXIT", color = Color(0xFFE5F5FF), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .45.sp)
            }
        }
        Text(
            "Drag the frame edges to reposition · use the corner grip to resize · SAVE AND OFF is also available in the notification.",
            color = Color(0xFF8FA9BC), fontSize = 8.sp, lineHeight = 12.sp
        )
    }
}
