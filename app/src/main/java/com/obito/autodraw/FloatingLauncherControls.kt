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
import com.obito.autodraw.overlay.VyroxFloatingService

@Composable
fun FloatingLauncherControls(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    Column(
        modifier.fillMaxWidth().background(Color(0xFF07100B), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFF00FF66).copy(alpha = .3f), RoundedCornerShape(10.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("FLOATING CONTROLLER", color = Color(0xFF00FF66), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("A compact draggable V bubble. Tap to expand or collapse.", color = Color(0xFF8AA394), fontSize = 9.sp)
        Box(
            Modifier.fillMaxWidth().background(Color(0xFF102419), RoundedCornerShape(9.dp))
                .clickable {
                    if (enabled) {
                        context.stopService(Intent(context, VyroxFloatingService::class.java))
                        enabled = false
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    } else {
                        val intent = Intent(context, VyroxFloatingService::class.java)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                        enabled = true
                    }
                }.padding(13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (enabled) "FLOAT ON  ·  TAP TO TURN OFF" else "FLOAT OFF  ·  TAP TO TURN ON", color = Color(0xFF00FF66), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            when {
                enabled -> "CONTROLLER START REQUESTED"
                !hasPermission -> "OVERLAY PERMISSION REQUIRED · ALLOW IT, THEN TAP AGAIN"
                else -> "CONTROLLER OFF"
            },
            color = Color(0xFF8AA394), fontSize = 9.sp
        )
    }
}
