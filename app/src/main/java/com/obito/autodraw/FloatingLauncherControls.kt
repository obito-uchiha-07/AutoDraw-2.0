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
import com.obito.autodraw.overlay.VyroxFloatingService
import kotlinx.coroutines.delay

@Composable
fun FloatingLauncherControls(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    LaunchedEffect(Unit) {
        while (true) {
            val storedEnabled = context.getSharedPreferences("vyrox_floating_position", android.content.Context.MODE_PRIVATE)
                .getBoolean("enabled", false)
            // Preferences can be stale if Android terminates the overlay process.
            enabled = storedEnabled && VyroxFloatingService.isActive()
            delay(350)
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Column(
        modifier.fillMaxWidth().background(Color(0xEE05070B), RoundedCornerShape(4.dp))
            .border(1.dp, Color(0xFF00D9FF).copy(alpha = .3f), RoundedCornerShape(4.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("FLOATING CONTROLLER", color = Color(0xFF00D9FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Box(
            Modifier.fillMaxWidth()
                .shadow(if (pressed) 14.dp else 0.dp, RoundedCornerShape(4.dp), ambientColor = Color(0xFF00D9FF), spotColor = Color(0xFF00D9FF))
                .background(if (pressed) Color(0xFF05070B) else Color(0xFF05070B), RoundedCornerShape(4.dp))
                .border(if (pressed) 2.dp else 1.dp, Color(0xFF00D9FF), RoundedCornerShape(4.dp))
                .clickable(interactionSource = interaction, indication = null) {
                    if (enabled || VyroxFloatingService.isActive()) {
                        context.startService(Intent(context, VyroxFloatingService::class.java)
                            .setAction(VyroxFloatingService.ACTION_STOP))
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                    } else {
                        val intent = Intent(context, VyroxFloatingService::class.java)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                    }
                }.padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (enabled) "FLOAT  ·  ON" else "FLOAT  ·  OFF", color = Color(0xFF00D9FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
