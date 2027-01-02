package com.obito.autodraw
import androidx.compose.foundation.clickable

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LiveNeon = Color(0xFF00FF66)
private val LiveMuted = Color(0xFF8AA394)

@Composable
fun VyroxLiveCenter(
    preview: Bitmap?,
    events: List<String>,
    sessionActive: Boolean,
    currentMode: String,
    detail: String
) {
    var tab by remember { mutableStateOf("PREVIEW") }
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF0B1510), RoundedCornerShape(14.dp))
            .border(1.dp, LiveNeon.copy(alpha = .3f), RoundedCornerShape(14.dp)).padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("LIVE CENTER", color = LiveNeon, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("PREVIEW", "LIVE MIRROR", "ENGINE LOG").forEach { item ->
                Box(
                    Modifier.weight(1f).background(if (tab == item) LiveNeon.copy(alpha = .13f) else Color(0xFF07100B), RoundedCornerShape(8.dp))
                        .border(1.dp, if (tab == item) LiveNeon else LiveMuted.copy(alpha = .25f), RoundedCornerShape(8.dp))
                        .clickable { tab = item }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(item, color = if (tab == item) LiveNeon else LiveMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        when (tab) {
            "PREVIEW" -> {
                Box(
                    Modifier.fillMaxWidth().height(230.dp).background(Color(0xFF050807), RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (preview != null) {
                        Image(preview.asImageBitmap(), contentDescription = "Processed drawing preview", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else {
                        Text("PROCESS AN IMAGE TO GENERATE PREVIEW", color = LiveMuted, fontSize = 9.sp)
                    }
                }
                Text("MODE: $currentMode  ·  QUALITY: $detail", color = LiveNeon, fontSize = 9.sp)
                Text("This is a locally processed preview, not a live drawing feed.", color = LiveMuted, fontSize = 9.sp)
            }
            "LIVE MIRROR" -> {
                Text("SCREEN MIRROR NOT CONNECTED", color = LiveNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Android MediaProjection permission flow and a real capture session are still required. No fake screen feed is shown.", color = LiveMuted, fontSize = 10.sp)
            }
            else -> {
                Text(if (sessionActive) "PREVIEW: READY · DRAWING ENGINE NOT CONNECTED" else "SESSION: IDLE", color = LiveNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                if (events.isEmpty()) Text("No events yet. Select an image and start a preview.", color = LiveMuted, fontSize = 9.sp)
                events.takeLast(12).asReversed().forEach { event ->
                    Text("› $event", color = LiveMuted, fontSize = 9.sp)
                }
                Text("Stroke automation, colour execution and ETA will appear only when the real drawing engine supplies them.", color = LiveMuted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
fun VyroxLiveCenter(
    plan: VyroxStrokePlan?,
    completedStrokes: Int,
    drawingActive: Boolean,
    paused: Boolean,
    events: List<String>,
    sessionActive: Boolean,
    currentMode: String,
    currentSubMode: String,
    processing: Boolean,
    sessionMessage: String,
    onStart: () -> Unit,
    onPauseResume: () -> Unit,
    onStop: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        VyroxLiveCenter(
            preview = VyroxDrawingSession.referenceBitmap,
            events = events + listOfNotNull(sessionMessage.takeIf { it.isNotBlank() }),
            sessionActive = sessionActive && plan != null,
            currentMode = currentMode,
            detail = currentSubMode
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                Modifier.weight(1f)
                    .background(Color(0xFF14221A), RoundedCornerShape(7.dp))
                    .border(1.dp, LiveNeon.copy(alpha = .55f), RoundedCornerShape(7.dp))
                    .clickable(enabled = !processing) {
                        if (drawingActive) onPauseResume() else onStart()
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (processing) "PREPARING" else if (drawingActive && paused) "RESUME" else if (drawingActive) "PAUSE" else "START",
                    color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold
                )
            }
            Box(
                Modifier.weight(1f)
                    .background(Color(0xFF14221A), RoundedCornerShape(7.dp))
                    .border(1.dp, LiveNeon.copy(alpha = .55f), RoundedCornerShape(7.dp))
                    .clickable(enabled = drawingActive && !processing, onClick = onStop)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("STOP", color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
