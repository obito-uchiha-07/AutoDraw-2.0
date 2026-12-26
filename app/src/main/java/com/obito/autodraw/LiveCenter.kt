package com.obito.autodraw

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LiveNeon = Color(0xFF00D9FF)
private val LiveMuted = Color(0xFF9AA6BA)

@Composable
fun VyroxLiveCenter(
    plan: VyroxStrokePlan?, completedStrokes: Int, drawingActive: Boolean, paused: Boolean,
    events: List<String>, sessionActive: Boolean, currentMode: String, currentSubMode: String,
    brushWidthPx: Int, processing: Boolean, sessionMessage: String,
    onStart: () -> Unit, onPauseResume: () -> Unit, onStop: () -> Unit
) {
    val total = plan?.strokes?.size ?: 0
    val serviceCompleted = VyroxDrawingSession.completed
    val completed = maxOf(completedStrokes, serviceCompleted).coerceIn(0, total)
    val percent = if (total > 0) completed * 100 / total else 0
    val remaining = VyroxDrawingSession.estimatedRemainingSeconds

    Column(
        Modifier.fillMaxWidth()
            .background(Color(0xEE05070B), RoundedCornerShape(4.dp))
            .border(1.dp, LiveNeon.copy(alpha = .3f), RoundedCornerShape(4.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text("DRAWING VIEW", color = LiveNeon, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
        Text(
            "YOUR DRAWING APPEARS HERE AS STROKES ARE COMPLETED",
            color = LiveMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold
        )
        Box(
            Modifier.fillMaxWidth().height(230.dp)
                .border(1.dp, LiveMuted.copy(alpha = .18f), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (plan != null) {
                VyroxStrokeCanvas(plan, completed, Modifier.fillMaxSize(), brushWidthPx)
            } else {
                Text(if (processing) "PREPARING DRAWING…" else "SELECT AN IMAGE TO START", color = LiveMuted, fontSize = 10.sp)
            }
            if (processing) LinearProgressIndicator(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                color = LiveNeon, trackColor = LiveMuted.copy(alpha = .2f)
            )
        }
        if (total > 0) {
            LinearProgressIndicator(
                progress = { completed.toFloat() / total.toFloat() },
                modifier = Modifier.fillMaxWidth(),
                color = LiveNeon,
                trackColor = LiveMuted.copy(alpha = .2f)
            )
            Text(
                "$percent% DRAWN · $completed / $total STROKES",
                color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold
            )
            Text(
                if (drawingActive && !paused) "EST. REMAINING · ${remaining / 60}m ${remaining % 60}s"
                else if (paused) "DRAWING PAUSED"
                else if (completed >= total) "DRAWING COMPLETE"
                else "READY TO DRAW",
                color = LiveMuted, fontSize = 9.sp
            )
        }
        Text("MODE · $currentMode    STYLE · $currentSubMode", color = LiveMuted, fontSize = 9.sp)
        if (sessionMessage.isNotBlank()) Text(sessionMessage, color = LiveMuted, fontSize = 9.sp)
    }
}
