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

private val Neon = Color(0xFFA56BFF)
private val Cyan = Color(0xFF00D9FF)
private val Background = Color(0xFF080B13)
private val Panel = Color(0xEE111827)
private val Muted = Color(0xFF9AA6BA)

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
    var accessibilityEnabled by remember { mutableStateOf(isVyroxAccessibilityEnabled(context)) }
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
        while (true) { accessibilityEnabled = isVyroxAccessibilityEnabled(context); delay(1500) }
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
        paletteMessage = if (loaded) "EXACT 120-COLOUR PALETTE READY" else "PALETTE LOAD FAILED · ORIGINAL 12×10 REQUIRED"
        if (loaded) { currentColorIndex = 0; completedColors = 0 }
    }

    LaunchedEffect(imageUri, mode, subMode, paletteMessage) {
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
                val transformed = bitmap
                if (mode == "COLOR") require(ColorPalette.isLoaded) { "Load your original 120-shade palette first" }
                ImageProcessor.process(transformed, mode, tuning.detail, subMode)
            }.getOrNull()
        }
        val result = processedPair?.second
        if (imageUri == uri) {
            processedPreview = result
            VyroxDrawingSession.referenceBitmap = result
            strokePlan = result?.let { VyroxStrokePlanner.build(it, preserveExactColors = mode == "COLOR") }
            val generatedPlan = strokePlan
            VyroxDrawingSession.setPlan(strokePlan, mode)
            withContext(Dispatchers.IO) {
                VyroxDrawingSession.savePlan(context)
            }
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

    var activeTab by remember { mutableStateOf("HOME") }
    MaterialTheme(colorScheme = darkColorScheme(primary = Neon, secondary = Cyan, background = Background, surface = Panel)) {
        Box(Modifier.fillMaxSize().background(Background)) {
            MatrixRain()
            Column(
                Modifier.fillMaxSize().background(Background.copy(alpha = .78f)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("VYROX", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                        Text("OBITO UCHIHA  ·  DRAWING SYSTEM", color = Cyan, fontSize = 9.sp, letterSpacing = 1.2.sp)
                    }
                    Text(if (processing) "PREPARING" else if (strokePlan != null) "READY" else "STANDBY",
                        color = if (processing) Cyan else Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Neon.copy(alpha = .35f))
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (activeTab) {
                        "HOME" -> {
                            PanelCard("DRAWING WORKSPACE", "SELECT IMAGE · CHOOSE HOW IT SHOULD BE DRAWN") {
                                if (processedPreview != null) {
                                    Image(processedPreview!!.asImageBitmap(), null,
                                        Modifier.fillMaxWidth().height(170.dp).background(Color(0xFF080B13), RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Fit)
                                } else {
                                    Box(Modifier.fillMaxWidth().height(132.dp).background(Color(0xAA080B13), RoundedCornerShape(10.dp))
                                        .border(1.dp, Cyan.copy(alpha = .35f), RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text("◈", color = Cyan, fontSize = 30.sp)
                                            Text(if (imageUri == null) "NO IMAGE SELECTED" else if (processing) "PREPARING DRAWING…" else sessionMessage,
                                                color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                NeonButton(if (imageUri == null) "＋  SELECT IMAGE" else "CHANGE IMAGE") { picker.launch("image/*") }
                                if (imageUri != null || strokePlan != null) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        SmallButton("REMOVE IMAGE") { resetSession("READY · SELECT AN IMAGE") }
                                    }
                                }
                                if (processing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan, trackColor = Muted.copy(alpha = .2f))
                            }
                            PanelCard("DRAWING STYLE", "CHOOSE THE RESULT · VYROX HANDLES THE PREPARATION") {
                                val modes = listOf("OUTLINE", "COLOR", "SHADING", "BLACK & WHITE", "SKETCH", "COMIC", "PIXEL ART")
                                modes.chunked(3).forEach { rowModes ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                                }
                                            }
                                        }
                                        repeat(3 - rowModes.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                Text("STYLE", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    subModesFor(mode).forEach { style ->
                                        ModeChip(style, subMode == style, Modifier.weight(1f)) { subMode = style }
                                    }
                                }
                                Text("DRAWING SPEED", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("FAST", "BALANCED", "DETAIL").forEach { profile ->
                                        ModeChip(profile, performanceProfile == profile, Modifier.weight(1f)) { performanceProfile = profile }
                                    }
                                }
                                if (mode == "COLOR" && !ColorPalette.isLoaded) {
                                    Text("COLOR MODE NEEDS YOUR ORIGINAL 120-SHADE PALETTE. LOAD IT ONCE IN COLOR STUDIO.",
                                        color = Muted, fontSize = 9.sp)
                                }
                            }
                            PanelCard("ENGINE STATUS", "") {
                                Text(if (processing) "AUTOMATIC PREPARATION IN PROGRESS" else sessionMessage,
                                    color = if (processing) Cyan else Muted, fontSize = 10.sp)
                                Text("DRAWING MODE · $mode  /  $performanceProfile", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(if (strokePlan != null) "${strokePlan?.strokes?.size ?: 0} STROKES PLANNED" else "WAITING FOR IMAGE",
                                    color = Muted, fontSize = 9.sp)
                                if (imageUri != null && mode != "COLOR" || imageUri != null && ColorPalette.isLoaded) {
                                    Text("Preparation runs automatically after image or style selection.", color = Muted, fontSize = 8.sp)
                                }
                            }
                        }
                        "MIRROR" -> {
                            VyroxLiveCenter(
                                plan = strokePlan, completedStrokes = completedStrokes, drawingActive = drawingActive,
                                paused = drawingPaused, events = emptyList(), sessionActive = imageUri != null || strokePlan != null,
                                currentMode = mode, currentSubMode = subMode, processing = processing, sessionMessage = sessionMessage,
                                onStart = {}, onPauseResume = {}, onStop = {}
                            )
                        }
                        "COLOR" -> {
                            PanelCard("COLOR STUDIO", "ORIGINAL PALETTE IS USED EXACTLY · NO GENERATED SWATCHES") {
                                Text(if (ColorPalette.isLoaded) "120 ORIGINAL SWATCHES READY" else paletteMessage,
                                    color = if (ColorPalette.isLoaded) Neon else Muted, fontSize = 10.sp)
                                if (!ColorPalette.isLoaded) NeonButton("LOAD ORIGINAL 12×10 PALETTE") { palettePicker.launch("image/*") }
                                if (ColorPalette.isLoaded) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        for (rowIndex in 0 until 10) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                for (columnIndex in 0 until 12) {
                                                    val swatch = ColorPalette.swatchAt(rowIndex * 12 + columnIndex) ?: android.graphics.Color.BLACK
                                                    Box(Modifier.weight(1f).aspectRatio(1f).background(Color(swatch), RoundedCornerShape(2.dp)))
                                                }
                                            }
                                        }
                                    }
                                }
                                Text("COLOR drawing may ask you to select each matching brush colour in WePlay.",
                                    color = Muted, fontSize = 9.sp)
                            }
                        }
                        "TOOLS" -> {
                            PanelCard("QUICK CONTROLS", "OVERLAYS AND REQUIRED ANDROID PERMISSIONS") {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FloatingLauncherControls(Modifier.weight(1f))
                                    SmartDrawingFrameControl(Modifier.weight(1f))
                                }
                                if (!accessibilityEnabled) NeonButton("ENABLE DRAWING ACCESSIBILITY") {
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().background(Color(0xF2111725), RoundedCornerShape(16.dp))
                        .border(1.dp, Neon.copy(alpha = .32f), RoundedCornerShape(16.dp)).padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("HOME" to "⌂", "MIRROR" to "◫", "COLOR" to "◉", "TOOLS" to "⚙").forEach { (tab, glyph) ->
                        val selected = activeTab == tab
                        Column(
                            Modifier.weight(1f).background(if (selected) Neon.copy(alpha = .16f) else Color.Transparent, RoundedCornerShape(11.dp))
                                .clickable { activeTab = tab }.padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(glyph, color = if (selected) Cyan else Muted, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(tab, color = if (selected) Color.White else Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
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