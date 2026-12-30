package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obito.autodraw.overlay.SmartDrawingFrameService
import kotlinx.coroutines.delay

@Composable
fun SmartDrawingFrameControl(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    LaunchedEffect(Unit) {
        while (true) {
            enabled = context.getSharedPreferences(SmartDrawingFrameService.PREFS, android.content.Context.MODE_PRIVATE)
                .getBoolean("enabled", false)
            delay(350)
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Column(
        modifier.fillMaxWidth().background(VyroxDesign.Glass, RoundedCornerShape(12.dp))
            .border(1.dp, VyroxDesign.GlassEdge, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("PRECISION FRAME", color = Color(0xFF00CFFF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Box(
            Modifier.fillMaxWidth().shadow(if (pressed) 14.dp else 0.dp, RoundedCornerShape(10.dp), ambientColor = VyroxDesign.AmbientCyan, spotColor = VyroxDesign.AmbientBlue)
                .background(if (pressed) Color(0xFF17314A) else Color(0xFF101A2B), RoundedCornerShape(10.dp))
                .border(if (pressed) 2.dp else 1.dp, Color(0xFF00CFFF), RoundedCornerShape(10.dp))
                .clickable(interactionSource = interaction, indication = null) {
                    if (!allowed) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                    } else if (enabled) {
                        context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_STOP))
                        enabled = false
                    } else {
                        context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_SHOW))
                        enabled = true
                    }
                }.padding(vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (enabled) "PRECISION FRAME  ·  ON" else "ENABLE PRECISION FRAME", color = Color(0xFF00CFFF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
