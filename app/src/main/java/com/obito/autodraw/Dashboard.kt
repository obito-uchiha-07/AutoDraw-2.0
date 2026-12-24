package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Intent
import android.provider.Settings
import com.obito.autodraw.overlay.VyroxReferenceOverlayService
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Neon = Color(0xFF00FF66)
private val Background = Color(0xFF050807)
private val Panel = Color(0xFF0B1510)
private val Muted = Color(0xFF8AA394)

private data class ModeTuning(val maxDimension: Int, val detail: Float, val description: String)
private fun tuningFor(mode: String) = when (mode) {
    "OUTLINE" -> ModeTuning(2560, 82f, "Fine edge tracing · preserved contours · balanced refresh")
    "COLOR" -> ModeTuning(2048, 72f, "Palette mapping · colour-region grouping · exact swatches required")
    "SHADING" -> ModeTuning(2048, 68f, "Smooth tonal transitions · controlled contrast · dense fill regions")
    "BLACK & WHITE" -> ModeTuning(2560, 76f, "Clean threshold separation · crisp dark/light regions")
    "SKETCH" -> ModeTuning(1920, 64f, "Pencil-like line extraction · lighter processing load")
    "COMIC" -> ModeTuning(1920, 78f, "Bold contours · simplified tones · strong separation")
    else -> ModeTuning(1536, 70f, "Grid-aligned blocks · simplified regions · pixel-friendly output")
}

@Composable
fun VyroxDashboard() {
    val context = LocalContext.current
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf("OUTLINE") }
    var paletteUri by remember { mutableStateOf<Uri?>(null) }
    var paletteMessage by remember { mutableStateOf("PALETTE NOT LOADED · SELECT ORIGINAL 12×10 IMAGE") }
    var processedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var strokePlan by remember { mutableStateOf<VyroxStrokePlan?>(null) }
    var completedStrokes by remember { mutableIntStateOf(0) }
    var drawingActive by remember { mutableStateOf(false) }
    var drawingPaused by remember { mutableStateOf(false) }
    var processing by remember { mutableStateOf(false) }
    var events by remember { mutableStateOf(listOf("VYROX initialized · local preview engine ready")) }
    var sessionMessage by remember { mutableStateOf("READY · SELECT AN IMAGE") }
    var currentColorIndex by remember { mutableIntStateOf(-1) }
    var completedColors by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }

    fun addEvent(message: String) { events = (events + message).takeLast(80) }
    fun resetSession(message: String) {
        context.startService(Intent(context, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
        VyroxDrawingSession.referenceBitmap = null
        imageUri = null
        processedPreview = null
        strokePlan = null
        VyroxDrawingSession.setPlan(null, mode)
        VyroxDrawingSession.clearSavedPlan(context)
        completedStrokes = 0
        drawingActive = false
        drawingPaused = false
        processing = false
        currentColorIndex = -1
        completedColors = 0
        paused = false
        sessionMessage = message
        events = listOf("VYROX ready · session cleared", "Select an image to begin")
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) addEvent("Image selection cancelled · current session kept")
        else {
            context.startService(Intent(context, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
            VyroxDrawingSession.referenceBitmap = null
            imageUri = uri
            processedPreview = null
            strokePlan = null
            VyroxDrawingSession.setPlan(null, mode)
            VyroxDrawingSession.clearSavedPlan(context)
            completedStrokes = 0
            drawingActive = false
            drawingPaused = false
            currentColorIndex = -1
            completedColors = 0
            paused = false
            sessionMessage = "IMAGE SELECTED · PREPARING PREVIEW"
            addEvent("Image selected · preview queued")
        }
    }

    val palettePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        paletteUri = uri
    }

    LaunchedEffect(Unit) {
        paletteMessage = if (ColorPalette.restore(context)) "EXACT 120-COLOUR PALETTE RESTORED" else "PALETTE NOT LOADED · SELECT ORIGINAL 12×10 IMAGE"
        if (VyroxDrawingSession.restorePlan(context)) {
            strokePlan = VyroxDrawingSession.plan
            completedStrokes = VyroxDrawingSession.completed
            mode = VyroxDrawingSession.mode
            sessionMessage = "RECOVERED STROKE PLAN · READY TO RESUME"
            addEvent("Previous stroke plan recovered · resume from floating controller in WePlay")
        }
    }

    LaunchedEffect(VyroxDrawingSession.status) {
        if (strokePlan == null && VyroxDrawingSession.plan != null) {
            strokePlan = VyroxDrawingSession.plan
            completedStrokes = VyroxDrawingSession.completed
            mode = VyroxDrawingSession.mode
            sessionMessage = "RECOVERED STROKE PLAN · READY TO RESUME"
        }
    }

    LaunchedEffect(paletteUri) {
        val uri = paletteUri ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: error("Palette image could not be decoded")
                ColorPalette.loadFromBitmap(context, bitmap)
            }.getOrDefault(false)
        }
        paletteMessage = if (loaded) "EXACT 120 SWATCHES LOADED AND SAVED" else "PALETTE REJECTED · CROP TO 12×10 WITH BLACK FIRST"
        if (loaded) {
            currentColorIndex = 0
            completedColors = 0
            addEvent("Exact 120-colour palette loaded from selected image")
        } else {
            addEvent("Palette load failed · expected 12×10 swatches with pure black first")
        }
    }

    LaunchedEffect(imageUri, mode, paletteMessage) {
        val uri = imageUri ?: return@LaunchedEffect
        val tuning = tuningFor(mode)
        delay(180)
        context.startService(Intent(context, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
        VyroxDrawingSession.referenceBitmap = null
        processing = true
        processedPreview = null
        strokePlan = null
        VyroxDrawingSession.setPlan(null, mode)
        VyroxDrawingSession.clearSavedPlan(context)
        completedStrokes = 0
        drawingActive = false
        drawingPaused = false
        addEvent("Processing started · $mode · ${tuning.maxDimension}px profile")
        sessionMessage = "PROCESSING PREVIEW · $mode"
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }
                var sample = 1
                while (bounds.outWidth / sample > tuning.maxDimension || bounds.outHeight / sample > tuning.maxDimension) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: error("Could not decode image")
                ImageProcessor.process(bitmap, mode, tuning.detail)
            }.getOrNull()
        }
        if (imageUri == uri) {
            processedPreview = result
            VyroxDrawingSession.referenceBitmap = result
            strokePlan = result?.let { VyroxStrokePlanner.build(it, preserveExactColors = mode == "COLOR" && ColorPalette.isLoaded) }
            VyroxDrawingSession.setPlan(strokePlan, mode)
            withContext(Dispatchers.IO) { VyroxDrawingSession.savePlan(context) }
            completedStrokes = 0
            processing = false
            if (result != null) {
                addEvent("Preview ready · ${result.width}×${result.height}")
                addEvent("Shared stroke plan generated · ${strokePlan?.strokes?.size ?: 0} local strokes")
                sessionMessage = if (mode == "COLOR" && !ColorPalette.isLoaded)
                    "PREVIEW READY · ORIGINAL 120-COLOUR PALETTE REQUIRED"
                else "PREVIEW READY · LOCAL PREVIEW ONLY"
                if (mode == "COLOR" && ColorPalette.isLoaded && currentColorIndex < 0) currentColorIndex = 0
            } else {
                addEvent("ERROR · image decode or processing failed")
                sessionMessage = "PREVIEW FAILED · TRY ANOTHER IMAGE"
            }
        }
    }

    LaunchedEffect(drawingActive, drawingPaused, strokePlan) {
        val total = strokePlan?.strokes?.size ?: 0
        if (drawingActive && !drawingPaused && total > 0) {
            while (completedStrokes < total && drawingActive && !drawingPaused) {
                delay(16)
                completedStrokes = (completedStrokes + 4).coerceAtMost(total)
            }
            if (completedStrokes >= total) {
                drawingActive = false
                drawingPaused = false
                addEvent("Local stroke-plan render completed · $total strokes")
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Neon, background = Background, surface = Panel)) {
        Column(Modifier.fillMaxSize().background(Background).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("VYROX", color = Neon, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                    Text("MADE BY OBITO · DRAWING STUDIO", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                }
                Text("LOCAL ENGINE", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            HorizontalDivider(color = Neon.copy(alpha = .35f))
            PanelCard("IMAGE SELECT", "Choose an image. Processing starts automatically.") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when { imageUri != null -> "REFERENCE IMAGE LOADED"; strokePlan != null -> "RECOVERED DRAWING PLAN"; else -> "NO IMAGE SELECTED" }, color = Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    if (imageUri != null || strokePlan != null) SmallButton("REMOVE IMAGE / PLAN") { resetSession("READY · SELECT AN IMAGE") }
                }
                NeonButton("＋  SELECT IMAGE") { picker.launch("image/*") }
            }
            VyroxLiveCenter(
                plan = strokePlan, completedStrokes = completedStrokes, drawingActive = drawingActive,
                paused = drawingPaused, events = events, sessionActive = imageUri != null || strokePlan != null, currentMode = mode,
                processing = processing, sessionMessage = sessionMessage,
                onStart = {
                    if (strokePlan == null) addEvent("Cannot start · generate a preview first")
                    else {
                        if (completedStrokes >= (strokePlan?.strokes?.size ?: 0)) completedStrokes = 0
                        drawingPaused = false
                        drawingActive = true
                        addEvent("Local LIVE MIRROR playback started · actual WePlay drawing is started from the floating controller")
                    }
                },
                onPauseResume = {
                    if (VyroxDrawingSession.service != null && (VyroxDrawingSession.running || VyroxDrawingSession.completed > 0)) {
                        drawingActive = false
                        if (VyroxDrawingSession.running && !VyroxDrawingSession.paused && !VyroxDrawingSession.awaitingColor) {
                            VyroxDrawingSession.pause()
                            addEvent("Actual drawing paused · resume from floating controller over WePlay")
                        } else {
                            addEvent("Use CONTINUE or RESUME on the floating controller while WePlay is foreground")
                        }
                    } else if (drawingActive) {
                        drawingPaused = !drawingPaused
                        addEvent(if (drawingPaused) "Local preview playback paused" else "Local preview playback resumed")
                    } else if (strokePlan != null) {
                        completedStrokes = 0
                        drawingActive = true
                        drawingPaused = false
                        addEvent("Local preview playback started")
                    }
                },
                onStop = {
                    drawingActive = false
                    drawingPaused = false
                    VyroxDrawingSession.stop()
                    addEvent("Local stroke-plan stopped at stroke $completedStrokes")
                }
            )
            PanelCard("DRAWING MODE", "Each mode automatically selects its own processing profile.") {
                val modes = listOf("OUTLINE", "COLOR", "SHADING", "BLACK & WHITE", "SKETCH", "COMIC", "PIXEL ART")
                modes.chunked(2).forEach { rowModes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowModes.forEach { item ->
                            ModeChip(item, mode == item, Modifier.weight(1f)) {
                                if (mode != item) {
                                    mode = item
                                    strokePlan = null
                                    VyroxDrawingSession.setPlan(null, item)
                                    VyroxDrawingSession.clearSavedPlan(context)
                                    completedStrokes = 0
                                    drawingActive = false
                                    drawingPaused = false
                                    currentColorIndex = if (item == "COLOR" && ColorPalette.isLoaded) 0 else -1
                                    completedColors = 0
                                    paused = false
                                }
                            }
                        }
                        if (rowModes.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                val tuning = tuningFor(mode)
                HorizontalDivider(color = Neon.copy(alpha = .2f))
                Text("AUTO ENGINE PROFILE · $mode", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(tuning.description, color = Muted, fontSize = 9.sp)
                Text("Mode-tuned pipeline: edge-preserving noise cleanup, auto contrast, background cleanup, face-detail protection, stroke optimization and automatic resolution. No separate quality selector.", color = Muted, fontSize = 9.sp)
            }
            if (mode == "COLOR") {
                PanelCard("COLOR WORKFLOW · FIXED 120", "Original 12×10 palette · black first · exact order.") {
                    Text(paletteMessage, color = if (ColorPalette.isLoaded) Neon else Muted, fontSize = 10.sp)
                    NeonButton("LOAD ORIGINAL 12×10 PALETTE IMAGE") { palettePicker.launch("image/*") }
                    Text("Use a tightly cropped 12-column × 10-row image, black in the first cell. The sampled RGB values are saved locally without generating replacements.", color = Muted, fontSize = 9.sp)
                    if (ColorPalette.isLoaded) {
                        Text("120 EXACT SWATCHES · ORIGINAL ORDER PRESERVED", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            for (rowIndex in 0 until 10) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    for (columnIndex in 0 until 12) {
                                        val swatch = ColorPalette.swatchAt(rowIndex * 12 + columnIndex) ?: android.graphics.Color.BLACK
                                        Box(Modifier.weight(1f).aspectRatio(1f).background(Color(swatch), RoundedCornerShape(2.dp)).border(.5.dp, Color.White.copy(alpha = .22f), RoundedCornerShape(2.dp)))
                                    }
                                }
                            }
                        }
                        Text("DRAW EXECUTOR · ${VyroxDrawingSession.status}", color = Muted, fontSize = 9.sp)
                        if (VyroxDrawingSession.awaitingColor && VyroxDrawingSession.requiredColorIndex in 0..119) {
                            val required = VyroxDrawingSession.requiredColorIndex
                            Text("COLOUR STEP ${required + 1}/120 · ${120 - required} REMAINING", color = Muted, fontSize = 9.sp)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(34.dp).background(Color(ColorPalette.swatchAt(required) ?: android.graphics.Color.BLACK), RoundedCornerShape(6.dp)).border(1.dp, Color.White, RoundedCornerShape(6.dp)))
                                Column(Modifier.weight(1f)) {
                                    Text("SELECT ${ColorPalette.slotLabel(required)}", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text("${ColorPalette.hexAt(required)} · Select this brush in WePlay, then continue.", color = Muted, fontSize = 9.sp)
                                }
                            }
                            Text("Keep WePlay open and use CONTINUE / RETRY / SKIP on the floating controller so gestures go to the correct app.", color = Muted, fontSize = 9.sp)
                        } else {
                            Text("To draw in WePlay, open WePlay and press START on the floating controller. Colour prompts will appear there.", color = Muted, fontSize = 9.sp)
                        }
                    }
                }
            }
            PanelCard("CONTROLLERS", "Floating overlay and smart frame controls.") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    FloatingLauncherControls(Modifier.weight(1f))
                    SmartDrawingFrameControl(Modifier.weight(1f))
                }
                SmallButton("ENABLE DRAWING ACCESSIBILITY") { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                Text("DRAW EXECUTOR · ${VyroxDrawingSession.status}", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("ACTUAL GESTURES COMPLETED · ${VyroxDrawingSession.completed}", color = Muted, fontSize = 9.sp)
                Text("Accessibility permission is required. WePlay uses its currently selected brush; automatic brush-colour switching and the exact 120-colour workflow are still pending.", color = Muted, fontSize = 9.sp)
            }
            Text("VYROX · MADE BY OBITO", color = Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun PanelCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).border(1.dp, Neon.copy(alpha = .28f), RoundedCornerShape(14.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(title, color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        Text(subtitle, color = Muted, fontSize = 9.sp)
        content()
    }
}
@Composable
private fun NeonButton(text: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(46.dp).border(1.4.dp, Neon, RoundedCornerShape(10.dp)).background(Color(0xFF08110B), RoundedCornerShape(10.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}
@Composable
private fun ModeChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.border(1.dp, if (selected) Neon else Muted.copy(alpha = .4f), RoundedCornerShape(8.dp)).background(if (selected) Neon.copy(alpha = .12f) else Color(0xFF07100B), RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (selected) Neon else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}
@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Box(Modifier.border(1.dp, Neon.copy(alpha = .65f), RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 9.dp)) {
        Text(text, color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}