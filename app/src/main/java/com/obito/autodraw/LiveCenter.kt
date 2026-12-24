package com.obito.autodraw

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LiveNeon = Color(0xFF00FF66)
private val LiveMuted = Color(0xFF8AA394)

@Composable
fun VyroxLiveCenter(
    plan: VyroxStrokePlan?, completedStrokes: Int, drawingActive: Boolean, paused: Boolean,
    events: List<String>, sessionActive: Boolean, currentMode: String, processing: Boolean,
    sessionMessage: String, onStart: () -> Unit, onPauseResume: () -> Unit, onStop: () -> Unit
) {
    var tab by remember { mutableStateOf("PREVIEW") }
    val total = plan?.strokes?.size ?: 0
    val actualExecution = VyroxDrawingSession.service != null && (VyroxDrawingSession.running || VyroxDrawingSession.completed > 0)
    val visibleCompleted = if (actualExecution) VyroxDrawingSession.completed else completedStrokes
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
                Box(Modifier.fillMaxWidth().height(230.dp).border(1.dp, LiveMuted.copy(alpha = .18f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    if (plan != null) VyroxStrokeCanvas(plan, total, Modifier.fillMaxSize()) else Text("SELECT AN IMAGE TO GENERATE PREVIEW", color = LiveMuted, fontSize = 9.sp)
                }
                if (processing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LiveNeon, trackColor = LiveMuted.copy(alpha = .2f))
                Text("MODE: $currentMode", color = LiveNeon, fontSize = 9.sp)
                Text(sessionMessage, color = LiveMuted, fontSize = 9.sp)
            }
            "LIVE MIRROR" -> {
                Box(Modifier.fillMaxWidth().height(230.dp).border(1.dp, LiveMuted.copy(alpha = .18f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    if (plan != null) VyroxStrokeCanvas(plan, visibleCompleted, Modifier.fillMaxSize()) else Text("WAITING FOR A STROKE PLAN", color = LiveMuted, fontSize = 9.sp)
                }
                Text((if (actualExecution) "ACTUAL GESTURES" else "LOCAL STROKE CANVAS") + " · $visibleCompleted / $total", color = LiveNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("REMAINING STROKES · ${(total - visibleCompleted).coerceAtLeast(0)}", color = LiveMuted, fontSize = 9.sp)
                if (total > 0) LinearProgressIndicator(progress = { visibleCompleted.toFloat() / total.toFloat() }, modifier = Modifier.fillMaxWidth(), color = LiveNeon, trackColor = LiveMuted.copy(alpha = .2f))
                Text(if (actualExecution) "Drawing gestures are being dispatched through Android Accessibility inside the saved frame." else "Local preview playback only. Enable accessibility and the frame to send gestures to WePlay.", color = LiveMuted, fontSize = 9.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    MiniAction("START", Modifier.weight(1f), onStart)
                    MiniAction(if (actualExecution) "FLOAT CONTROL" else if (paused) "RESUME" else "PAUSE", Modifier.weight(1f), onPauseResume)
                    MiniAction("STOP", Modifier.weight(1f), onStop)
                }
            }
            else -> {
                Text(if (sessionActive) sessionMessage else "SESSION: IDLE", color = LiveNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                if (actualExecution) Text("ACCESSIBILITY ENGINE · ${VyroxDrawingSession.status} · $visibleCompleted/$total", color = LiveNeon, fontSize = 9.sp)
                else if (drawingActive) Text("LOCAL ENGINE · ${if (paused) "PAUSED" else "RUNNING"} · $completedStrokes/$total strokes", color = LiveNeon, fontSize = 9.sp)
                if (events.isEmpty()) Text("No engine events yet.", color = LiveMuted, fontSize = 9.sp)
                events.takeLast(14).asReversed().forEach { Text("› $it", color = LiveMuted, fontSize = 9.sp) }
                Text(if (actualExecution) "Actual Android gesture execution is active or awaiting manual colour confirmation." else "No real gesture executor is active; use local preview playback or enable accessibility.", color = LiveMuted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun MiniAction(label: String, modifier: Modifier, action: () -> Unit) {
    Box(modifier.border(1.dp, LiveNeon.copy(alpha = .6f), RoundedCornerShape(7.dp)).clickable(onClick = action).padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
        Text(label, color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}