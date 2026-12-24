package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.content.Intent
import android.provider.Settings
import com.obito.autodraw.overlay.VyroxReferenceOverlayService
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
private fun tuningFor(mode: String, profile: String = "BALANCED"): ModeTuning {
    val base = when (mode) {
        "OUTLINE" -> ModeTuning(2560, 82f, "Fine edge tracing · preserved contours")
        "COLOR" -> ModeTuning(2048, 72f, "Exact 120-swatch palette mapping")
        "SHADING" -> ModeTuning(2048, 68f, "Smooth tonal transitions")
        "BLACK & WHITE" -> ModeTuning(2560, 76f, "Clean threshold separation")
        "SKETCH" -> ModeTuning(1920, 64f, "Pencil-like line extraction")
        "COMIC" -> ModeTuning(1920, 78f, "Bold contours · simplified tones")
        else -> ModeTuning(1536, 70f, "Pixel art")
    }
    // Profiles affect gesture pacing only; source resolution and detail stay
    // identical so a faster profile never silently sacrifices image accuracy.
    val resolutionFactor = 1f
    val detailFactor = 1f
    return base.copy(
        maxDimension = (base.maxDimension * resolutionFactor).toInt().coerceIn(768, 3072),
        detail = (base.detail * detailFactor).coerceIn(35f, 100f)
    )
}
private fun defaultSubMode(mode: String) = when (mode) {
    "OUTLINE" -> "FULL"
    "COLOR" -> "120-SHADE PALETTE"
    "SHADING" -> "SOFT"
    "BLACK & WHITE" -> "PURE B&W"
    "SKETCH" -> "CLEAN"
    "COMIC" -> "CLASSIC"
    else -> "16-BIT"
}
private fun subModesFor(mode: String) = when (mode) {
    "OUTLINE" -> listOf("FULL", "OUTER", "INNER")
    "COLOR" -> listOf("120-SHADE PALETTE")
    "SHADING" -> listOf("SOFT", "DETAILED")
    "BLACK & WHITE" -> listOf("PURE B&W", "GRAYSCALE")
    "SKETCH" -> listOf("CLEAN", "ROUGH")
    "COMIC" -> listOf("CLASSIC", "MANGA")
    else -> listOf("16-BIT", "8-BIT")
}
private fun isVyroxAccessibilityEnabled(context: android.content.Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    return enabled.split(':').any { it.contains(context.packageName, ignoreCase = true) }
}

@Composable
fun VyroxDashboard() {
    val context = LocalContext.current
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf("OUTLINE") }
    var subMode by remember { mutableStateOf(defaultSubMode("OUTLINE")) }
    var performanceProfile by remember { mutableStateOf("BALANCED") }
    var localEnhancement by remember { mutableStateOf(false) }
    var historyEntries by remember { mutableStateOf(VyroxDrawingHistory.recent(context)) }
    var accessibilityEnabled by remember { mutableStateOf(isVyroxAccessibilityEnabled(context)) }
    var paletteUri by remember { mutableStateOf<Uri?>(null) }
    var paletteMessage by remember { mutableStateOf("PALETTE NOT LOADED · SELECT ORIGINAL 12×10 IMAGE") }
    var processedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var sourcePreview by remember { mutableStateOf<Bitmap?>(null)}
    var strokePlan by remember { mutableStateOf<VyroxStrokePlan?>(null) }
    var imageDiagnostics by remember { mutableStateOf<VyroxImageDiagnostics?>(null) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var flipHorizontal by remember { mutableStateOf(false) }
    var cropEdges by remember { mutableStateOf(false) }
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
        rotationDegrees = 0
        flipHorizontal = false
        cropEdges = false
        processedPreview = null
        sourcePreview = null
        strokePlan = null
        imageDiagnostics = null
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
            sourcePreview = null
            strokePlan = null
            imageDiagnostics = null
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
        while (true) { accessibilityEnabled = isVyroxAccessibilityEnabled(context); delay(500) }
    }

    LaunchedEffect(performanceProfile) {
        context.getSharedPreferences("vyrox_engine", android.content.Context.MODE_PRIVATE)
            .edit().putString("performance_profile", performanceProfile).apply()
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

    LaunchedEffect(VyroxDrawingSession.completed, VyroxDrawingSession.status) {
        historyEntries = VyroxDrawingHistory.recent(context)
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

    LaunchedEffect(imageUri, mode, subMode, paletteMessage, rotationDegrees, flipHorizontal, cropEdges, performanceProfile, localEnhancement) {
        val uri = imageUri ?: return@LaunchedEffect
        if (mode == "COLOR" && !ColorPalette.isLoaded) {
            processing = false
            processedPreview = null
            strokePlan = null
            VyroxDrawingSession.setPlan(null, mode)
            sessionMessage = "LOAD ORIGINAL 120-SHADE PALETTE"
            return@LaunchedEffect
        }
        val tuning = tuningFor(mode, performanceProfile)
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
        val processedPair = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }
                var sample = 1
                while (bounds.outWidth / sample > tuning.maxDimension || bounds.outHeight / sample > tuning.maxDimension) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: error("Could not decode image")
                val matrix = Matrix().apply {
                    if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
                    if (flipHorizontal) postScale(-1f, 1f, bitmap.width / 2f, bitmap.height / 2f)
                }
                var transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (cropEdges && transformed.width > 20 && transformed.height > 20) {
                    val insetX = (transformed.width * 0.05f).toInt()
                    val insetY = (transformed.height * 0.05f).toInt()
                    transformed = Bitmap.createBitmap(
                        transformed, insetX, insetY,
                        transformed.width - insetX * 2, transformed.height - insetY * 2
                    )
                }
                if (mode == "COLOR") require(ColorPalette.isLoaded) { "Load your original 120-shade palette first" }
                val before = transformed.copy(Bitmap.Config.ARGB_8888, false)
                val enhancementInput = if (localEnhancement) ImageProcessor.enhanceLocally(transformed) else transformed
                before to ImageProcessor.process(enhancementInput, mode, tuning.detail, subMode)
            }.getOrNull()
        }
        val result = processedPair?.second
        if (imageUri == uri) {
            sourcePreview = processedPair?.first
            processedPreview = result
            VyroxDrawingSession.referenceBitmap = result
            strokePlan = result?.let { VyroxStrokePlanner.build(it, preserveExactColors = mode == "COLOR") }
            val generatedPlan = strokePlan
            val sourceForAnalysis = processedPair?.first ?: result
            imageDiagnostics = withContext(Dispatchers.IO) {
                if (sourceForAnalysis != null && generatedPlan != null)
                    VyroxSmartOptimizer.diagnose(sourceForAnalysis, generatedPlan.strokes.size)
                else null
            }
            VyroxDrawingSession.setPlan(strokePlan, mode)
            withContext(Dispatchers.IO) {
                VyroxDrawingSession.savePlan(context)
                generatedPlan?.let { VyroxDrawingHistory.record(context, mode, performanceProfile, it) }
            }
            historyEntries = VyroxDrawingHistory.recent(context)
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
        Box(Modifier.fillMaxSize().background(Background)) {
            MatrixRain()
            Column(Modifier.fillMaxSize().background(Background.copy(alpha = .76f)).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("VYROX", color = Neon, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                    Text("MADE BY OBITO · DRAWING STUDIO", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                }
                Text("LOCAL ENGINE", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            HorizontalDivider(color = Neon.copy(alpha = .35f))
            PanelCard("IMAGE SELECT", "") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when { imageUri != null -> "REFERENCE IMAGE LOADED"; strokePlan != null -> "RECOVERED DRAWING PLAN"; else -> "NO IMAGE SELECTED" }, color = Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    if (imageUri != null || strokePlan != null) SmallButton("REMOVE IMAGE / PLAN") { resetSession("READY · SELECT AN IMAGE") }
                }
                NeonButton("＋  SELECT IMAGE") { picker.launch("image/*") }
                if (imageUri != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton("ROTATE 90°") { rotationDegrees = (rotationDegrees + 90) % 360 }
                        SmallButton("FLIP H") { flipHorizontal = !flipHorizontal }
                        SmallButton(if (cropEdges) "UNCROP" else "CROP") { cropEdges = !cropEdges }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("OFFLINE IMAGE ENHANCEMENT", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            Text("Local edge-aware sharpening · no upload or internet", color = Muted, fontSize = 8.sp)
                        }
                        SmallButton(if (localEnhancement) "ENHANCE ON" else "ENHANCE OFF") {
                            localEnhancement = !localEnhancement
                        }
                    }
                }
            }
            if (sourcePreview != null && processedPreview != null) {
                PanelCard("BEFORE / AFTER", "SOURCE IMAGE  ·  PROCESSED RESULT") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("SOURCE", color = Muted, fontSize = 8.sp)
                            Image(sourcePreview!!.asImageBitmap(), null, Modifier.fillMaxWidth().height(112.dp), contentScale = ContentScale.Fit)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("RESULT", color = Neon, fontSize = 8.sp)
                            Image(processedPreview!!.asImageBitmap(), null, Modifier.fillMaxWidth().height(112.dp), contentScale = ContentScale.Fit)
                        }
                    }
                }
            }
            VyroxLiveCenter(
                plan = strokePlan, completedStrokes = completedStrokes, drawingActive = drawingActive,
                paused = drawingPaused, events = events, sessionActive = imageUri != null || strokePlan != null, currentMode = mode, currentSubMode = subMode,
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
            PanelCard("DRAWING MODE", "") {
                val modes = listOf("OUTLINE", "COLOR", "SHADING", "BLACK & WHITE", "SKETCH", "COMIC", "PIXEL ART")
                modes.chunked(2).forEach { rowModes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowModes.forEach { item ->
                            ModeChip(item, mode == item, Modifier.weight(1f)) {
                                if (mode != item) {
                                    mode = item
                                    subMode = defaultSubMode(item)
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
                HorizontalDivider(color = Neon.copy(alpha = .2f))
                Text("STYLE", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    subModesFor(mode).forEach { style ->
                        ModeChip(style, subMode == style, Modifier.weight(1f)) { subMode = style }
                    }
                }
                Text("PERFORMANCE PROFILE", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("FAST", "BALANCED", "DETAIL").forEach { profile ->
                        ModeChip(profile, performanceProfile == profile, Modifier.weight(1f)) {
                            performanceProfile = profile
                        }
                    }
                }
            }
            if (mode == "COLOR") {
                PanelCard("COLOR · 120 SHADES", "") {
                    Text(paletteMessage, color = if (ColorPalette.isLoaded) Neon else Muted, fontSize = 10.sp)
                    NeonButton("LOAD ORIGINAL 12×10 PALETTE IMAGE") { palettePicker.launch("image/*") }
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
                                    Text(ColorPalette.hexAt(required) ?: "", color = Muted, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                }
            }
            imageDiagnostics?.let { stats ->
                PanelCard("SMART ANALYSIS", "REGION-AWARE STROKE ORDER") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("DETAIL PROFILE", color = Muted, fontSize = 9.sp)
                            Text(stats.detailLevel, color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("EDGE DENSITY", color = Muted, fontSize = 9.sp)
                            Text("${stats.edgeDensity}%", color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("STROKES", color = Muted, fontSize = 9.sp)
                            Text(stats.strokeCount.toString(), color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("ESTIMATED EXECUTION · ${stats.estimatedSeconds / 60}m ${stats.estimatedSeconds % 60}s", color = Muted, fontSize = 9.sp)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("AUTO MODE · ${stats.suggestedMode}", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        if (stats.suggestedMode != "COLOR" || ColorPalette.isLoaded) {
                            SmallButton("APPLY MODE") {
                                mode = stats.suggestedMode
                                subMode = defaultSubMode(stats.suggestedMode)
                            }
                        } else {
                            Text("120-SHADE PALETTE REQUIRED", color = Muted, fontSize = 8.sp)
                        }
                    }
                    Text("Estimate only; actual time depends on target-app response and manual palette changes.", color = Muted, fontSize = 8.sp)
                }
            }
            PanelCard("DRAWING HISTORY", "LAST 30 LOCALLY SAVED PREPARATION SESSIONS") {
                if (historyEntries.isEmpty()) {
                    Text("NO DRAWING HISTORY YET", color = Muted, fontSize = 9.sp)
                } else {
                    historyEntries.take(6).forEach { entry ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${entry.mode} · ${entry.profile}", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text("${entry.completed}/${entry.strokes} strokes · ${entry.status}", color = Muted, fontSize = 8.sp)
                                Text("${entry.width}×${entry.height} · ${entry.profile}", color = Muted, fontSize = 8.sp)
                            }
                            Text(android.text.format.DateFormat.format("dd MMM HH:mm", entry.timestamp).toString(), color = Muted, fontSize = 8.sp)
                        }
                    }
                }
            }
            PanelCard("CONTROLLERS", "") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    FloatingLauncherControls(Modifier.weight(1f))
                    SmartDrawingFrameControl(Modifier.weight(1f))
                }
                if (!accessibilityEnabled) NeonButton("ENABLE DRAWING ACCESSIBILITY") {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }
            Text("VYROX · MADE BY OBITO", color = Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun PanelCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).border(1.dp, Neon.copy(alpha = .28f), RoundedCornerShape(14.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(title, color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        if (subtitle.isNotBlank()) Text(subtitle, color = Muted, fontSize = 9.sp)
        content()
    }
}
@Composable
private fun NeonButton(text: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.fillMaxWidth().height(46.dp)
            .shadow(if (pressed) 15.dp else 0.dp, RoundedCornerShape(10.dp), ambientColor = Neon, spotColor = Neon)
            .border(if (pressed) 2.dp else 1.4.dp, Neon, RoundedCornerShape(10.dp))
            .background(if (pressed) Color(0xFF143B24) else Color(0xFF08110B), RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}
@Composable
private fun ModeChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier.shadow(if (pressed) 12.dp else 0.dp, RoundedCornerShape(8.dp), ambientColor = Neon, spotColor = Neon)
            .border(if (selected || pressed) 1.7.dp else 1.dp, if (selected || pressed) Neon else Muted.copy(alpha = .4f), RoundedCornerShape(8.dp))
            .background(if (selected || pressed) Neon.copy(alpha = .16f) else Color(0xFF07100B), RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected || pressed) Neon else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}
@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.shadow(if (pressed) 11.dp else 0.dp, RoundedCornerShape(8.dp), ambientColor = Neon, spotColor = Neon)
            .border(if (pressed) 2.dp else 1.dp, Neon.copy(alpha = .85f), RoundedCornerShape(8.dp))
            .background(if (pressed) Neon.copy(alpha = .14f) else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Text(text, color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}