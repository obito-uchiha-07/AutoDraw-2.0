package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
    var allowed by remember(context) {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context))
    }
    LaunchedEffect(Unit) {
        while (true) {
            enabled = framePrefs.getBoolean("enabled", false)
            allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
            delay(300)
        }
    }

    val cyan = Color(0xFFBFC7D0)
    val electricBlue = Color(0xFF858F9A)
    val navy = Color(0xFF171C22)
    val panelShape = RoundedCornerShape(9.dp)

    Column(
        modifier.fillMaxWidth()
            .shadow(12.dp, panelShape, ambientColor = cyan.copy(alpha = .16f), spotColor = electricBlue.copy(alpha = .12f))
            .background(
                Brush.linearGradient(listOf(Color(0xF0222932), Color(0xF0090C10), Color(0xF0171C22))),
                panelShape
            )
            .border(1.dp, Brush.linearGradient(listOf(cyan.copy(alpha = .78f), Color(0x66626D78), electricBlue.copy(alpha = .62f))), panelShape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(2.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF303943), cyan.copy(alpha = .82f), Color(0xFF303943)))))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("VYROX  /  SMART FRAME", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp)
                Text("PRECISION OVERLAY · TRANSPARENT CANVAS", color = Color(0xFFBFC7D0), fontSize = 8.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .45.sp)
            }
            Row(
                Modifier.background(if (enabled) Color(0x33BFC7D0) else Color(0x33222932), RoundedCornerShape(20.dp))
                    .border(1.dp, if (enabled) cyan.copy(alpha = .75f) else Color(0x66626D78), RoundedCornerShape(20.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(Modifier.size(6.dp).background(if (enabled) cyan else Color(0xFF929DA8), RoundedCornerShape(50)))
                Text(if (enabled) "ACTIVE" else "STANDBY", color = if (enabled) cyan else Color(0xFFBFC7D0), fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
            }
        }

        Column(
            Modifier.fillMaxWidth()
                .background(Color(0x66222932), RoundedCornerShape(7.dp))
                .border(1.dp, Color(0x55626D78), RoundedCornerShape(7.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("RESIZE CURSOR", color = Color(0xFFE0E5EA), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .7.sp)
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
                    thumbColor = Color(0xFFF0F2F4),
                    activeTrackColor = cyan,
                    inactiveTrackColor = Color(0xFF424B55),
                    activeTickColor = Color(0xFFE0E5EA),
                    inactiveTickColor = Color(0xFF68737E)
                )
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).height(46.dp)
                    .shadow(7.dp, RoundedCornerShape(7.dp), ambientColor = cyan.copy(alpha = .2f))
                    .background(
                        if (enabled) Brush.linearGradient(listOf(Color(0xFF303943), Color(0xFF222932)))
                        else Brush.linearGradient(listOf(Color(0xFF171C22), navy)),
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
                    .background(Brush.linearGradient(listOf(Color(0xFF303943), Color(0xFF171C22))), RoundedCornerShape(7.dp))
                    .border(1.dp, Color(0xFF858F9A), RoundedCornerShape(7.dp))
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
                Text("SAVE & EXIT", color = Color(0xFFF0F2F4), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .45.sp)
            }
        }
        Text(
            "Drag the frame edges to reposition · use the corner grip to resize · SAVE AND OFF is also available in the notification.",
            color = Color(0xFFA5AFB9), fontSize = 8.sp, lineHeight = 12.sp
        )
    }
}
