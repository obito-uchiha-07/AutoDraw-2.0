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
fun FloatingLauncherControls() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF0B1510), RoundedCornerShape(14.dp))
            .border(1.dp, Color(0xFF00FF66).copy(alpha = .35f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text("FLOATING SCREEN", color = Color(0xFF00FF66), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text("A small draggable V bubble. Tap to expand; tap the square control to collapse.", color = Color(0xFF8AA394), fontSize = 10.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).background(Color(0xFF102419), RoundedCornerShape(9.dp))
                    .clickable {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                            context.startActivity(intent)
                        } else {
                            val intent = Intent(context, VyroxFloatingService::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                            enabled = true
                        }
                    }.padding(12.dp),
                contentAlignment = Alignment.Center
            ) { Text("FLOAT ON", color = Color(0xFF00FF66), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            Box(
                Modifier.weight(1f).background(Color(0xFF102419), RoundedCornerShape(9.dp))
                    .clickable {
                        context.stopService(Intent(context, VyroxFloatingService::class.java))
                        enabled = false
                    }.padding(12.dp),
                contentAlignment = Alignment.Center
            ) { Text("FLOAT OFF", color = Color(0xFF00FF66), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
        Text(if (enabled) "FLOATING CONTROLLER REQUESTED" else "FLOATING CONTROLLER OFF", color = Color(0xFF8AA394), fontSize = 9.sp)
    }
}
