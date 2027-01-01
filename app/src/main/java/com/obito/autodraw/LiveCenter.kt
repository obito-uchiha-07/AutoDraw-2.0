package com.obito.autodraw

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LiveNeon = Color(0xFFBFC7D0)
private val LiveMuted = Color(0xFFA5AFB9)

@Composable
fun VyroxLiveCenter(
    plan: VyroxStrokePlan?, completedStrokes: Int, drawingActive: Boolean, paused: Boolean,
    currentMode: String, currentSubMode: String,
    processing: Boolean, sessionMessage: String,
    onPreviousColor: () -> Unit, onNextColor: () -> Unit
) {
    val context = LocalContext.current
    val total = plan?.strokes?.size ?: 0
    val completed = maxOf(completedStrokes, VyroxDrawingSession.completed).coerceIn(0, total)
    val remaining = (total - completed).coerceAtLeast(0)
    val percent = if (total > 0) completed * 100 / total else 0
    val eta = VyroxDrawingSession.estimatedRemainingSeconds.coerceAtLeast(0)
    val paletteMode = currentMode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")
    val colorIndex = VyroxDrawingSession.requiredColorIndex
    val swatch = if (colorIndex in 0 until ColorPalette.SLOT_COUNT) Color(ColorPalette.swatchAt(colorIndex) ?: android.graphics.Color.BLACK) else LiveNeon
    val status = when { processing -> "PREPARING"; drawingActive && paused -> "PAUSED"; drawingActive -> "DRAWING"; total > 0 && completed >= total -> "COMPLETE"; plan != null -> "READY"; else -> "WAITING" }
    val statusColor = when (status) { "DRAWING", "READY", "COMPLETE" -> Color(0xFFBFC7D0); "PAUSED" -> Color(0xFF929DA8); "PREPARING" -> Color(0xFF929DA8); else -> LiveMuted }

    Column(Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(5.dp), ambientColor = VyroxDesign.AmbientCyan, spotColor = VyroxDesign.AmbientBlue)
        .background(VyroxDesign.GlassBrush, RoundedCornerShape(5.dp))
        .border(1.dp, LiveNeon.copy(alpha = .48f), RoundedCornerShape(5.dp)).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("LIVE DRAWING STUDIO", color = LiveNeon, fontSize = VyroxDesign.TYPE_SECTION.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Text(status, color = statusColor, fontSize = VyroxDesign.TYPE_BODY.sp, fontWeight = FontWeight.ExtraBold)
        }
        Text("$currentMode  ·  $currentSubMode", color = LiveMuted, fontSize = VyroxDesign.TYPE_BODY.sp)
        Box(Modifier.fillMaxWidth().height(184.dp).background(Color(0xFF090C10), RoundedCornerShape(7.dp))
            .border(1.dp, LiveNeon.copy(alpha = .5f), RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
            if (plan != null) VyroxStrokeCanvas(plan, completed, Modifier.fillMaxSize().padding(5.dp))
            else Text(if (processing) "Preparing stroke path…" else "Select an image on Home", color = LiveMuted, fontSize = VyroxDesign.TYPE_CONTROL.sp)
            Canvas(Modifier.fillMaxSize().padding(7.dp)) {
                val guide = LiveNeon.copy(alpha = .16f)
                val arm = size.minDimension * .07f
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
                listOf(0f to 0f, size.width to 0f, 0f to size.height, size.width to size.height).forEach { (x, y) ->
                    val sx = if (x == 0f) 1f else -1f
                    val sy = if (y == 0f) 1f else -1f
                    drawLine(guide, androidx.compose.ui.geometry.Offset(x, y + sy * arm), androidx.compose.ui.geometry.Offset(x, y), strokeWidth = stroke.width)
                    drawLine(guide, androidx.compose.ui.geometry.Offset(x + sx * arm, y), androidx.compose.ui.geometry.Offset(x, y), strokeWidth = stroke.width)
                }
                drawLine(guide.copy(alpha = .07f), androidx.compose.ui.geometry.Offset(size.width / 2f, 0f), androidx.compose.ui.geometry.Offset(size.width / 2f, size.height), 1.dp.toPx())
                drawLine(guide.copy(alpha = .07f), androidx.compose.ui.geometry.Offset(0f, size.height / 2f), androidx.compose.ui.geometry.Offset(size.width, size.height / 2f), 1.dp.toPx())
            }
            if (processing) LinearProgressIndicator(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = LiveNeon)
        }
        if (total > 0) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    AnimatedContent(targetState = percent, transitionSpec = { fadeIn(tween(vyroxMotionDuration(context, 160))) togetherWith fadeOut(tween(vyroxMotionDuration(context, 120))) }, label = "percentCounter") { value -> Text("$value% COMPLETE", color = LiveNeon, fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                    AnimatedContent(targetState = completed, transitionSpec = { fadeIn(tween(vyroxMotionDuration(context, 140))) togetherWith fadeOut(tween(vyroxMotionDuration(context, 100))) }, label = "strokeCounter") { value -> Text("$value / $total strokes", color = LiveMuted, fontSize = 10.sp) }
                }
                val ringProgress by animateFloatAsState(completed.toFloat() / total, tween(vyroxMotionDuration(context, 420)), label = "liveProgressRing")
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { ringProgress }, modifier = Modifier.fillMaxSize(),
                        color = LiveNeon, trackColor = LiveNeon.copy(alpha = .13f), strokeWidth = 3.dp)
                    Text("$percent%", color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            val animatedProgress by animateFloatAsState(completed.toFloat() / total, tween(vyroxMotionDuration(context, 420)), label = "liveProgressFill")
            LinearProgressIndicator(progress = { animatedProgress }, modifier = Modifier.fillMaxWidth().height(5.dp), color = Color(0xFFBFC7D0))
            AnimatedVisibility(
                visible = completed >= total,
                enter = fadeIn(tween(vyroxMotionDuration(context, 180))) + scaleIn(initialScale = .82f, animationSpec = tween(vyroxMotionDuration(context, 240)))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompletionCheckmark()
                    Text("DRAWING COMPLETE", color = Color(0xFFBFC7D0), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VyroxDesign.SPACE_1.dp)) {
                MetricTile("REMAINING", remaining.toString(), LiveNeon, Modifier.weight(1f))
                MetricTile("TIME LEFT", if (drawingActive && !paused) "%02d:%02d".format(eta / 60, eta % 60) else "—", Color(0xFF858F9A), Modifier.weight(1f))
                MetricTile("DONE", "$percent%", Color(0xFFBFC7D0), Modifier.weight(1f))
            }
        }
        if (paletteMode) {
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xD9222932), VyroxDesign.GlassRaised)), RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("COLOUR SEQUENCE", color = Color(0xFF9AA4AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.size(32.dp).background(swatch, RoundedCornerShape(5.dp)).border(1.dp, Color.White.copy(alpha = .5f), RoundedCornerShape(5.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(if (colorIndex >= 0) "COLOUR " + (colorIndex + 1) else "WAITING FOR COLOUR", color = LiveNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(if (colorIndex >= 0) (ColorPalette.hexAt(colorIndex) ?: "Palette slot") else "Colour prompt", color = LiveMuted, fontSize = 9.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPreviousColor, modifier = Modifier.weight(1f), enabled = total > 0) { Text("‹ PREVIOUS") }
                    Button(onClick = onNextColor, modifier = Modifier.weight(1f), enabled = colorIndex >= 0) { Text("NEXT COLOUR ›") }
                }
            }
        }
        if (sessionMessage.isNotBlank()) Text(sessionMessage, color = LiveMuted, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun MetricTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(modifier.shadow(3.dp, RoundedCornerShape(5.dp), ambientColor = accent.copy(alpha = .16f), spotColor = Color.Black.copy(alpha = .24f))
        .background(Brush.linearGradient(listOf(accent.copy(alpha = .16f), Color(0xB3171C22))), RoundedCornerShape(5.dp))
        .border(1.dp, accent.copy(alpha = .34f), RoundedCornerShape(5.dp)).padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = accent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        Text(value, color = Color(0xFFE0E5EA), fontSize = VyroxDesign.TYPE_SECTION.sp, fontWeight = FontWeight.Black)
    }
}


@Composable
private fun CompletionCheckmark() {
    val context = LocalContext.current
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val progress by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(vyroxMotionDuration(context, 520)),
        label = "completionCheckmarkDraw"
    )
    Canvas(Modifier.size(20.dp)) {
        val start = androidx.compose.ui.geometry.Offset(size.width * .12f, size.height * .52f)
        val middle = androidx.compose.ui.geometry.Offset(size.width * .40f, size.height * .78f)
        val end = androidx.compose.ui.geometry.Offset(size.width * .90f, size.height * .18f)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        if (progress <= .45f) {
            val fraction = (progress / .45f).coerceIn(0f, 1f)
            drawLine(Color(0xFFBFC7D0), start, androidx.compose.ui.geometry.Offset(
                start.x + (middle.x - start.x) * fraction,
                start.y + (middle.y - start.y) * fraction
            ), strokeWidth = stroke.width, cap = stroke.cap)
        } else {
            drawLine(Color(0xFFBFC7D0), start, middle, strokeWidth = stroke.width, cap = stroke.cap)
            val fraction = ((progress - .45f) / .55f).coerceIn(0f, 1f)
            drawLine(Color(0xFFBFC7D0), middle, androidx.compose.ui.geometry.Offset(
                middle.x + (end.x - middle.x) * fraction,
                middle.y + (end.y - middle.y) * fraction
            ), strokeWidth = stroke.width, cap = stroke.cap)
        }
    }
}
