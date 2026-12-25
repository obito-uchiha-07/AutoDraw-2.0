package com.obito.autodraw

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
    val context = LocalContext.current
    var tab by remember { mutableStateOf("PREVIEW") }
    val total = plan?.strokes?.size ?: 0
    val actualExecution = VyroxDrawingSession.service != null && (VyroxDrawingSession.running || VyroxDrawingSession.completed > 0)
    val visibleCompleted = if (actualExecution) VyroxDrawingSession.completed else completedStrokes
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(context, VyroxScreenMirrorService::class.java)
                .putExtra(VyroxScreenMirrorService.EXTRA_RESULT_CODE, result.resultCode)
                .putExtra(VyroxScreenMirrorService.EXTRA_RESULT_DATA, data)
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(serviceIntent)
            else context.startService(serviceIntent)
        }
    }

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
                val frame = VyroxScreenMirror.latestFrame
                if (frame != null) {
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = "Live capture of the device screen",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (VyroxScreenMirror.active) "WAITING FOR SCREEN FRAME" else "SCREEN CAPTURE NOT STARTED",
                            color = LiveMuted, fontSize = 10.sp
                        )
                        Text(
                            "START SCREEN MIRROR",
                            color = LiveNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(Color(0xFF07151B), RoundedCornerShape(4.dp))
                                .border(1.dp, LiveNeon, RoundedCornerShape(4.dp))
                                .clickable {
                                    val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    captureLauncher.launch(manager.createScreenCaptureIntent())
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            if (processing && tab == "PREVIEW") LinearProgressIndicator(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                color = LiveCyan, trackColor = LiveMuted.copy(alpha = .2f)
            )
        }
        if (tab == "LIVE MIRROR") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (VyroxScreenMirror.active) "LOCAL SCREEN MIRROR ACTIVE" else "CONSENT REQUIRED · LOCAL ONLY",
                    color = if (VyroxScreenMirror.active) LiveNeon else LiveMuted,
                    fontSize = 9.sp, fontWeight = FontWeight.Bold
                )
                if (VyroxScreenMirror.active) {
                    Text(
                        "STOP",
                        color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            context.startService(Intent(context, VyroxScreenMirrorService::class.java).setAction(VyroxScreenMirrorService.ACTION_STOP))
                        }.padding(6.dp)
                    )
                }
            }
            Text("Android will ask permission before mirroring. Switch to the drawing app after allowing capture.", color = LiveMuted, fontSize = 9.sp)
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
            Text("$percent% DRAWING PROGRESS · $visibleCompleted / $total STROKES", color = LiveNeon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(
                if (actualExecution) "EST. REMAINING · ${remaining / 60}m ${remaining % 60}s"
                else "ETA · WAITING FOR DRAWING",
                color = LiveMuted, fontSize = 9.sp
            )
        }
        Text(if (tab == "LIVE MIRROR") sessionMessage else if (sessionActive) "PROCESSED RESULT" else "READY", color = LiveMuted, fontSize = 9.sp)
    }
}
