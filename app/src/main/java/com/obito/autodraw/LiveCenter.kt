package com.obito.autodraw

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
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
private val LiveMuted = Color(0xFF929DA8)

@Composable
fun VyroxLiveCenter(
    plan: VyroxStrokePlan?, completedStrokes: Int, drawingActive: Boolean, paused: Boolean,
    events: List<String>, sessionActive: Boolean, currentMode: String, currentSubMode: String,
    processing: Boolean, sessionMessage: String,
    onPreviousColor: () -> Unit, onNextColor: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("vyrox_drawing_settings", android.content.Context.MODE_PRIVATE) }
    var speed by remember { mutableFloatStateOf(prefs.getFloat("default_speed", 12.5f).coerceIn(1f, 15f)) }
    val total = plan?.strokes?.size ?: 0
    val completed = maxOf(completedStrokes, VyroxDrawingSession.completed).coerceIn(0, total)
    val remaining = (total - completed).coerceAtLeast(0)
    val percent = if (total > 0) completed * 100 / total else 0
    val eta = VyroxDrawingSession.estimatedRemainingSeconds.coerceAtLeast(0)
    val paletteMode = currentMode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")
    val colorIndex = VyroxDrawingSession.requiredColorIndex
    val swatch = if (colorIndex in 0 until ColorPalette.SLOT_COUNT) Color(ColorPalette.swatchAt(colorIndex) ?: android.graphics.Color.BLACK) else LiveNeon
    val status = when { processing -> "PREPARING"; drawingActive && paused -> "PAUSED"; drawingActive -> "DRAWING"; total > 0 && completed >= total -> "COMPLETE"; plan != null -> "READY"; else -> "WAITING" }
    val statusColor = when (status) { "DRAWING", "READY", "COMPLETE" -> Color(0xFFB8C1CA); "PAUSED" -> Color(0xFFFFB547); "PREPARING" -> Color(0xFF89939E); else -> LiveMuted }

    Column(Modifier.fillMaxWidth().shadow(12.dp, RoundedCornerShape(5.dp), ambientColor = VyroxDesign.AmbientCyan, spotColor = VyroxDesign.AmbientBlue)
        .background(VyroxDesign.GlassBrush, RoundedCornerShape(5.dp))
        .border(1.dp, LiveNeon.copy(alpha = .48f), RoundedCornerShape(5.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("LIVE DRAWING STUDIO", color = LiveNeon, fontSize = VyroxDesign.TYPE_SECTION.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Text(status, color = statusColor, fontSize = VyroxDesign.TYPE_BODY.sp, fontWeight = FontWeight.ExtraBold)
        }
        Text("$currentMode  ·  $currentSubMode", color = LiveMuted, fontSize = VyroxDesign.TYPE_BODY.sp)
        Box(Modifier.fillMaxWidth().height(210.dp).background(Color(0xFF070B14), RoundedCornerShape(7.dp))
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                AnimatedContent(targetState = percent, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "percentCounter") { value -> Text("$value% COMPLETE", color = LiveNeon, fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                AnimatedContent(targetState = completed, transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) }, label = "strokeCounter") { value -> Text("$value / $total strokes", color = LiveMuted, fontSize = 10.sp) }
            }
            val animatedProgress by animateFloatAsState(completed.toFloat() / total, tween(420), label = "liveProgressFill")
            LinearProgressIndicator(progress = { animatedProgress }, modifier = Modifier.fillMaxWidth().height(5.dp), color = Color(0xFF89939E))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VyroxDesign.SPACE_1.dp)) {
                MetricTile("REMAINING", remaining.toString(), LiveNeon, Modifier.weight(1f))
                MetricTile("TIME LEFT", if (drawingActive && !paused) "%02d:%02d".format(eta / 60, eta % 60) else "—", Color(0xFF9AA4AE), Modifier.weight(1f))
                MetricTile("DONE", "$percent%", Color(0xFFB8C1CA), Modifier.weight(1f))
            }
        }
        if (paletteMode) {
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xD91B3048), VyroxDesign.GlassRaised)), RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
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
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF14263B), Color(0xFF0B1422))), RoundedCornerShape(7.dp))
                .border(1.dp, LiveNeon.copy(alpha = .32f), RoundedCornerShape(7.dp))
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("DRAWING SPEED", color = LiveNeon, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .8.sp)
                    Text("BATCH RATE · FINE CONTROL", color = LiveMuted, fontSize = 8.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .5.sp)
                }
                Box(
                    Modifier.background(Color(0xFF082B3A), RoundedCornerShape(9.dp))
                        .border(1.dp, LiveNeon.copy(alpha = .65f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("%.1f".format(speed), color = Color(0xFF43F3FF), fontSize = 19.sp, fontWeight = FontWeight.Black)
                        Text("/ 15", color = LiveMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Slider(
                value = speed,
                onValueChange = {
                    speed = kotlin.math.round(it * 2f) / 2f
                    prefs.edit().putFloat("default_speed", speed).apply()
                    VyroxDrawingSession.updateMasterSpeed(speed)
                },
                valueRange = 1f..15f,
                steps = 27,
                modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = LiveNeon,
                    inactiveTrackColor = Color(0xFF34445B),
                    activeTickColor = Color(0xFF087B91),
                    inactiveTickColor = LiveMuted.copy(alpha = .42f)
                )
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("1 · PRECISE", color = LiveMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                Text("0.5 STEP", color = LiveNeon, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
                Text("15 · FAST", color = LiveMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("SLOW" to 4f, "BALANCED" to 8f, "FAST" to 12f).forEach { (label, value) ->
                    val selected = kotlin.math.abs(speed - value) < .01f
                    OutlinedButton(
                        onClick = {
                            speed = value
                            prefs.edit().putFloat("default_speed", speed).apply()
                            VyroxDrawingSession.updateMasterSpeed(speed)
                        },
                        modifier = Modifier.weight(1f).height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) LiveNeon else Color(0xFF34445B)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (selected) LiveNeon else LiveMuted
                        ),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(label, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    }
                }
            }
        }
        if (sessionMessage.isNotBlank()) Text(sessionMessage, color = LiveMuted, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun MetricTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(modifier.shadow(4.dp, RoundedCornerShape(6.dp), ambientColor = accent.copy(alpha = .18f), spotColor = Color.Black.copy(alpha = .28f))
        .background(Brush.linearGradient(listOf(accent.copy(alpha = .16f), Color(0xB3101A2B))), RoundedCornerShape(6.dp))
        .border(1.dp, accent.copy(alpha = .38f), RoundedCornerShape(11.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = accent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        Text(value, color = Color(0xFFF5FAFF), fontSize = VyroxDesign.TYPE_SECTION.sp, fontWeight = FontWeight.Black)
    }
}
