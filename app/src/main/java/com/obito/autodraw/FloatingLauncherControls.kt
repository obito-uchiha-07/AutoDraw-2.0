package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.delay

@Composable
fun FloatingLauncherControls(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    LaunchedEffect(Unit) {
        while (true) {
            enabled = context.getSharedPreferences("vyrox_floating_position", android.content.Context.MODE_PRIVATE)
                .getBoolean("enabled", false)
            delay(350)
        }
    }
    val activeGreen = Color(0xFF087FC4)
    val inactive = Color(0xFF263341)
    Row(
        modifier = modifier
            .widthIn(max = 220.dp)
            .height(34.dp)
            .background(if (enabled) activeGreen else inactive, RoundedCornerShape(50))
            .clickable {
                if (enabled) {
                    context.stopService(Intent(context, VyroxFloatingService::class.java))
                    Toast.makeText(context, "FLOATING CONTROLLER DISABLED", Toast.LENGTH_SHORT).show()
                } else if (!hasPermission) {
                    Toast.makeText(context, "ALLOW DISPLAY OVER OTHER APPS", Toast.LENGTH_SHORT).show()
                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
                } else {
                    val intent = Intent(context, VyroxFloatingService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
                    Toast.makeText(context, "FLOATING CONTROLLER ENABLED", Toast.LENGTH_SHORT).show()
                }
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (enabled) "FLOATING ON" else "FLOATING OFF",
            modifier = Modifier.weight(1f).padding(start = 2.dp),
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Box(
            Modifier.size(22.dp).background(Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(7.dp).background(if (enabled) activeGreen else inactive, CircleShape))
        }
    }
}
