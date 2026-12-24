package com.obito.autodraw

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LiveNeon = Color(0xFF00FF66)
private val LiveMuted = Color(0xFF8AA394)

@Composable
fun VyroxLiveCenter(preview: Bitmap?, events: List<String>, sessionActive: Boolean, currentMode: String, processing: Boolean, sessionMessage: String) {
    var tab by remember { mutableStateOf("PREVIEW") }
    Column(Modifier.fillMaxWidth().background(Color(0xFF0B1510), RoundedCornerShape(14.dp)).border(1.dp, LiveNeon.copy(alpha = .3f), RoundedCornerShape(14.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("LIVE CENTER", color = LiveNeon, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("PREVIEW", "LIVE MIRROR", "ENGINE LOG").forEach { item ->
                Box(Modifier.weight(1f).background(if (tab == item) LiveNeon.copy(alpha = .13f) else Color(0xFF07100B), RoundedCornerShape(8.dp)).border(1.dp, if (tab == item) LiveNeon else LiveMuted.copy(alpha = .25f), RoundedCornerShape(8.dp)).clickable { tab = item }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(item, color = if (tab == item) LiveNeon else LiveMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        when (tab) {
            "PREVIEW" -> {
                Box(Modifier.fillMaxWidth().height(230.dp).background(Color(0xFF050807), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    if (preview != null) Image(preview.asImageBitmap(), contentDescription = "Processed drawing preview", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else Text("SELECT AN IMAGE TO GENERATE PREVIEW", color = LiveMuted, fontSize = 9.sp)
                }
                if (processing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LiveNeon, trackColor = LiveMuted.copy(alpha = .2f))
                Text("MODE: $currentMode", color = LiveNeon, fontSize = 9.sp)
                Text(sessionMessage, color = LiveMuted, fontSize = 9.sp)
            }
            "LIVE MIRROR" -> {
                Text("LOCAL STROKE CANVAS · NOT CONNECTED", color = LiveNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("The progressive mirror needs a shared stroke-plan engine. This screen currently shows the processed preview only; no simulated strokes or WePlay screen feed are displayed.", color = LiveMuted, fontSize = 10.sp)
            }
            else -> {
                Text(if (sessionActive) sessionMessage else "SESSION: IDLE", color = LiveNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                if (events.isEmpty()) Text("No engine events yet.", color = LiveMuted, fontSize = 9.sp)
                events.takeLast(14).asReversed().forEach { Text("› $it", color = LiveMuted, fontSize = 9.sp) }
                Text("Completed strokes and remaining work will appear only after a real stroke executor is connected.", color = LiveMuted, fontSize = 9.sp)
            }
        }
    }
}