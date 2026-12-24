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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obito.autodraw.overlay.SmartDrawingFrameService

@Composable
fun SmartDrawingFrameControl(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    Column(modifier.fillMaxWidth().background(Color(0xFF07100B), RoundedCornerShape(10.dp)).border(1.dp, Color(0xFF00FF66).copy(alpha = .3f), RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("SMART DRAWING FRAME", color = Color(0xFF00FF66), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("Transparent movable boundary overlay.", color = Color(0xFF8AA394), fontSize = 9.sp)
        Box(Modifier.fillMaxWidth().background(Color(0xFF102419), RoundedCornerShape(8.dp)).clickable {
            if (!allowed) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            } else if (enabled) {
                context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_STOP))
                enabled = false
            } else {
                context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_SHOW))
                enabled = true
            }
        }.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
            Text(if (enabled) "FRAME ON · TAP OFF" else "FRAME OFF · TAP ON", color = Color(0xFF00FF66), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        Text(if (allowed) "Drag inside · resize edges and corners" else "Overlay permission required", color = Color(0xFF8AA394), fontSize = 8.sp)
    }
}