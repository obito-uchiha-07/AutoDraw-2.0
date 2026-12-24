package com.obito.autodraw

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LiveNeon = Color(0xFF00D9FF)
private val LiveCyan = Color(0xFF00D9FF)
private val LiveMuted = Color(0xFF9AA6BA)

@Composable
fun VyroxLiveCenter(
    plan: VyroxStrokePlan?, completedStrokes: Int, drawingActive: Boolean, paused: Boolean,
    events: List<String>, sessionActive: Boolean, currentMode: String, currentSubMode: String,
    processing: Boolean, sessionMessage: String, onStart: () -> Unit, onPauseResume: () -> Unit, onStop: () -> Unit
) {
    var tab by remember { mutableStateOf("PREVIEW") }
    val total = plan?.strokes?.size ?: 0
    val actualExecution = VyroxDrawingSession.service != null && (VyroxDrawingSession.running || VyroxDrawingSession.completed > 0)
    val visibleCompleted = if (actualExecution) VyroxDrawingSession.completed else completedStrokes
    Column(
        Modifier.fillMaxWidth()
            .background(Color(0xEE05070B), RoundedCornerShape(4.dp))
            .border(1.dp, LiveNeon.copy(alpha = .3f), RoundedCornerShape(4.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("LIVE CENTER", color = LiveNeon, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("PREVIEW", "LIVE MIRROR").forEach { item ->
                val interaction = remember(item) { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                Box(
                    Modifier.weight(1f)
                        .shadow(if (pressed) 12.dp else 0.dp, RoundedCornerShape(4.dp), ambientColor = LiveNeon, spotColor = LiveNeon)
                        .background(if (tab == item || pressed) LiveNeon.copy(alpha = .13f) else Color(0xFF080B13), RoundedCornerShape(4.dp))
                        .border(if (pressed) 2.dp else 1.dp, if (tab == item || pressed) LiveNeon else LiveMuted.copy(alpha = .25f), RoundedCornerShape(4.dp))
                        .clickable(interactionSource = interaction, indication = null) { tab = item }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(item, color = if (tab == item || pressed) LiveNeon else LiveMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(230.dp)
                .border(1.dp, LiveMuted.copy(alpha = .18f), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (tab == "PREVIEW") {
                if (plan != null) VyroxStrokeCanvas(plan, total, Modifier.fillMaxSize())
                else Text("SELECT AN IMAGE", color = LiveMuted, fontSize = 10.sp)
            } else {
                if (plan != null) VyroxStrokeCanvas(plan, visibleCompleted, Modifier.fillMaxSize())
                else Text("WAITING FOR DRAWING", color = LiveMuted, fontSize = 10.sp)
            }
            if (processing) LinearProgressIndicator(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                color = LiveCyan, trackColor = LiveMuted.copy(alpha = .2f)
            )
        }
        Text("MODE  ·  $currentMode", color = LiveNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("STYLE  ·  $currentSubMode", color = LiveMuted, fontSize = 9.sp)
        if (tab == "LIVE MIRROR" && total > 0) {
            val remaining = VyroxDrawingSession.estimatedRemainingSeconds
            val percent = (visibleCompleted * 100 / total).coerceIn(0, 100)
            LinearProgressIndicator(
                progress = { visibleCompleted.toFloat() / total.toFloat() },
                modifier = Modifier.fillMaxWidth(), color = LiveNeon, trackColor = LiveMuted.copy(alpha = .2f)
            )
            Text("$percent% COMPLETE · $visibleCompleted / $total STROKES", color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(
                if (actualExecution) "EST. REMAINING · ${remaining / 60}m ${remaining % 60}s"
                else "ETA · WAITING FOR LIVE DRAWING",
                color = LiveMuted, fontSize = 9.sp
            )
        }
        Text(if (tab == "LIVE MIRROR") sessionMessage else if (sessionActive) "PROCESSED RESULT" else "READY", color = LiveMuted, fontSize = 9.sp)
    }
}
