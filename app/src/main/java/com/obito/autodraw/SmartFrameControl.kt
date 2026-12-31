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
fun SmartDrawingFrameControl(modifier: Modifier = Modifier, onSaveAndExit: () -> Unit = {}) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    LaunchedEffect(Unit) {
        while (true) {
            enabled = context.getSharedPreferences(SmartDrawingFrameService.PREFS, android.content.Context.MODE_PRIVATE)
                .getBoolean("enabled", false)
            delay(300)
        }
    }

    val cyan = Color(0xFFBFC7D0)
    val navy = Color(0xFF171C22)
    Column(
        modifier.fillMaxWidth()
            .background(VyroxDesign.Glass, RoundedCornerShape(7.dp))
            .border(1.dp, cyan.copy(alpha = .42f), RoundedCornerShape(7.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("SMART FRAME", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                Text("Move and resize the transparent drawing boundary", color = Color(0xFF929DA8), fontSize = 10.sp)
            }
            Text(if (enabled) "ACTIVE" else "READY", color = if (enabled) Color(0xFFB8C1CA) else Color(0xFF929DA8), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).height(54.dp)
                    .shadow(8.dp, RoundedCornerShape(6.dp), ambientColor = cyan.copy(alpha = .3f))
                    .background(if (enabled) Color(0xFF303943) else navy, RoundedCornerShape(6.dp))
                    .border(1.dp, cyan.copy(alpha = .8f), RoundedCornerShape(6.dp))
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
                Text(if (enabled) "FRAME · ON" else "FRAME · OFF", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
            Box(
                Modifier.weight(1f).height(54.dp)
                    .background(Color(0xFF252C34), RoundedCornerShape(6.dp))
                    .border(1.dp, Color(0xFF89939E), RoundedCornerShape(6.dp))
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
                Text("SAVE & EXIT", color = Color(0xFFE0E5EA), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}
