package com.obito.autodraw

import android.graphics.Bitmap
import android.app.ActivityManager
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.ImageDecoder
import androidx.exifinterface.media.ExifInterface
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Neon = Color(0xFF00D9FF)
private val Cyan = Color(0xFF00D9FF)
private val Background = Color(0xFF080B13)
private val Panel = Color(0xEE05070B)
private val Muted = Color(0xFF9AA6BA)

// Prevent overlapping decode/process/plan jobs when the user changes image or style quickly.
private val imagePipelineMutex = Mutex()

private data class ModeTuning(val maxDimension: Int, val detail: Float, val description: String)
private fun tuningFor(mode: String, profile: String = "BALANCED", context: android.content.Context): ModeTuning {
    // Adapt the decoded working size to the actual device memory class rather
    // than assuming every Android phone can afford a 1024px multi-buffer pass.
    val activityManager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as ActivityManager
    val memoryClassMb = activityManager.memoryClass
    val memoryInfo = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
    // Re-evaluate available RAM for each image/mode change. A phone can have a
    // large memory class but still be under pressure from other foreground apps.
    val deviceLimit = when {
        activityManager.isLowRamDevice || memoryClassMb <= 128 ||
            memoryInfo.lowMemory || memoryInfo.availMem < 256L * 1024L * 1024L -> 512
        memoryClassMb <= 192 || memoryInfo.availMem < 384L * 1024L * 1024L -> 640
        memoryClassMb <= 256 || memoryInfo.availMem < 640L * 1024L * 1024L -> 768
        else -> 1024
    }
    val base = when (mode) {
        "OUTLINE" -> ModeTuning(1024, 88f, "Fine edge tracing · preserved contours")
        "COLOR" -> ModeTuning(1024, 82f, "Perceptual 120-swatch palette mapping")
        "SHADING" -> ModeTuning(1024, 80f, "Rich tonal depth · preserved highlights")
        "BLACK & WHITE" -> ModeTuning(1024, 86f, "Crisp contrast · fine shadow detail")
        "SKETCH" -> ModeTuning(1024, 80f, "Sharper pencil contours · deeper strokes")
        "COMIC" -> ModeTuning(1024, 86f, "Bold ink contours · richer tone separation")
        else -> ModeTuning(1024, 80f, "Fine pixel detail · stronger tonal steps")
    }
    // Never upscale beyond the device's safe working-resolution tier.
    return base.copy(maxDimension = minOf(base.maxDimension, deviceLimit))
}

private fun applyExifOrientation(context: android.content.Context, uri: Uri, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setRotate(180f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    val oriented = runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
    // EXIF transforms allocate a replacement bitmap. Release the decoded source
    // immediately once the oriented copy exists instead of retaining both.
    if (oriented !== bitmap && !bitmap.isRecycled) bitmap.recycle()
    return oriented
}

private fun decodeWorkingBitmap(
    context: android.content.Context,
    uri: Uri,
    sample: Int,
    targetWidth: Int,
    targetHeight: Int
): Bitmap {
    val bitmapFactoryResult = context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
            inSampleSize = sample.coerceAtLeast(1)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    }
    if (bitmapFactoryResult != null) {
        return applyExifOrientation(context, uri, bitmapFactoryResult)
    }

    // ImageDecoder is the platform fallback for modern formats such as HEIF/HEIC.
    // Android applies EXIF orientation during ImageDecoder decoding.
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
        decoder.setTargetSize(targetWidth.coerceAtLeast(1), targetHeight.coerceAtLeast(1))
    }
}

private fun defaultSubMode(mode: String) = when (mode) {
    "OUTLINE" -> "FULL"
    "COLOR" -> "120-SHADE PALETTE"
    "SHADING" -> "SOFT"
    "BLACK & WHITE" -> "PURE B&W"
    "12-SHADE" -> "12 GREYSCALE PENS"
    "SKETCH" -> "CLEAN"
    "COMIC" -> "CLASSIC"
    else -> "16-BIT"
}
private fun subModesFor(mode: String) = when (mode) {
    "OUTLINE" -> listOf("FULL", "OUTER", "INNER")
    "COLOR" -> listOf("120-SHADE PALETTE")
    "SHADING" -> listOf("SOFT", "DETAILED")
    "BLACK & WHITE" -> listOf("PURE B&W", "GRAYSCALE")
    "12-SHADE" -> listOf("12 GREYSCALE PENS")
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
    var drawingRoute by remember { mutableStateOf("DISTRIBUTED") }
    val brushProfilePrefs = remember { context.getSharedPreferences("vyrox_brush_profile", android.content.Context.MODE_PRIVATE) }
    var brushProfile by remember { mutableStateOf(brushProfilePrefs.getString("profile", "POINT_1") ?: "POINT_1") }
    var performanceProfile by remember { mutableStateOf("BALANCED") }
    var accessibilityEnabled by remember { mutableStateOf(isVyroxAccessibilityEnabled(context)) }
    var paletteUri by remember { mutableStateOf<Uri?>(null) }
    var paletteMessage by remember { mutableStateOf("120-COLOUR PALETTE NOT LOADED") }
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

    LaunchedEffect(Unit) {
        paletteMessage = if (ColorPalette.restore(context)) "EXACT 120-COLOUR PALETTE RESTORED" else if (ColorPalette.loadBundledDefault(context)) "ORIGINAL 120-COLOUR PALETTE READY · BUNDLED" else "PALETTE LOAD FAILED"
        if (VyroxDrawingSession.restorePlan(context)) {
            if (VyroxDrawingSession.mode == "GREEN") {
                // Do not resume a saved plan from the removed green-only renderer.
                VyroxDrawingSession.setPlan(null, "OUTLINE")
                VyroxDrawingSession.clearSavedPlan(context)
                mode = "OUTLINE"
                sessionMessage = "OLD GREEN SESSION CLEARED · SELECT AN IMAGE"
                addEvent("Legacy GREEN plan cleared · select the image again")
            } else {
                strokePlan = VyroxDrawingSession.plan
                completedStrokes = VyroxDrawingSession.completed
                mode = VyroxDrawingSession.mode
                sessionMessage = "RECOVERED STROKE PLAN · READY TO RESUME"
                addEvent("Previous stroke plan recovered · resume from floating controller in WePlay")
            }
        }
    }

    LaunchedEffect(VyroxDrawingSession.status) {
        if (strokePlan == null && VyroxDrawingSession.plan != null) {
            if (VyroxDrawingSession.mode == "GREEN") {
                VyroxDrawingSession.setPlan(null, "OUTLINE")
                VyroxDrawingSession.clearSavedPlan(context)
                mode = "OUTLINE"
                sessionMessage = "OLD GREEN SESSION CLEARED · SELECT AN IMAGE"
            } else {
                strokePlan = VyroxDrawingSession.plan
                completedStrokes = VyroxDrawingSession.completed
                mode = VyroxDrawingSession.mode
                sessionMessage = "RECOVERED STROKE PLAN · READY TO RESUME"
            }
        }
    }


    LaunchedEffect(paletteUri) {
        val uri = paletteUri ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: error("Palette image could not be decoded")
                try {
                    ColorPalette.loadFromBitmap(context, bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }.getOrDefault(false)
        }
        paletteMessage = if (loaded) "EXACT 120-COLOUR PALETTE READY" else "PALETTE LOAD FAILED · ORIGINAL 12×10 REQUIRED"
        if (loaded) { currentColorIndex = 0; completedColors = 0 }
    }

    LaunchedEffect(imageUri, mode, subMode, paletteMessage, drawingRoute, brushProfile) {
        val uri = imageUri ?: return@LaunchedEffect
        if (mode == "COLOR" && !ColorPalette.isLoaded) {
            processing = false
            // Keep the last image preview visible while the palette is prepared.
            VyroxDrawingSession.setPlan(null, mode)
            sessionMessage = "LOAD ORIGINAL 120-SHADE PALETTE"
            return@LaunchedEffect
        }
        val tuning = tuningFor(mode, performanceProfile, context)
        delay(180)
        context.startService(Intent(context, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
        // Invalidate the old executor plan, but retain the last rendered preview
        // until the replacement plan for this same uploaded image is ready.
        processing = true
        VyroxDrawingSession.setPlan(null, mode)
        VyroxDrawingSession.clearSavedPlan(context)
        completedStrokes = 0
        drawingActive = false
        drawingPaused = false
        addEvent("Processing started · $mode · ${tuning.maxDimension}px profile")
        sessionMessage = "PROCESSING PREVIEW · $mode"
        val processedPair = withContext(Dispatchers.IO) {
            val processingContext = currentCoroutineContext()
            imagePipelineMutex.withLock {
                var processed: Bitmap? = null
                try {
                    processingContext.ensureActive()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }
                    var sample = 1
                    while (bounds.outWidth / sample > tuning.maxDimension || bounds.outHeight / sample > tuning.maxDimension) sample *= 2
                    if (mode == "COLOR") require(ColorPalette.isLoaded) { "Load your original 120-shade palette first" }

                    // Retry at progressively smaller decode sizes only when the
                    // device actually runs out of memory. Large originals are never
                    // decoded at their full native dimensions.
                    var lastOutOfMemory: OutOfMemoryError? = null
                    for (attempt in 0 until 5) {
                        processingContext.ensureActive()
                        if (processed == null) {
                            var decoded: Bitmap? = null
                            try {
                                val targetWidth = (bounds.outWidth / sample).coerceAtLeast(1)
                                val targetHeight = (bounds.outHeight / sample).coerceAtLeast(1)
                                val workingBitmap = decodeWorkingBitmap(
                                    context, uri, sample, targetWidth, targetHeight
                                )
                                decoded = workingBitmap
                                val baseProcessed = ImageProcessor.process(workingBitmap, mode, tuning.detail, subMode)
                                var keepBaseBitmap = false
                                try {
                                    // Detail/gap repair runs before stroke planning so the
                                    // preview and Accessibility executor share the same raster.
                                    val enhanced = VyroxDetailGapEngine.enhance(
                                        baseProcessed,
                                        mode = mode,
                                        detail = tuning.detail
                                    )
                                    processed = enhanced.bitmap
                                    keepBaseBitmap = enhanced.bitmap === baseProcessed
                                    processingContext.ensureActive()
                                } finally {
                                    if (!keepBaseBitmap && !baseProcessed.isRecycled) {
                                        baseProcessed.recycle()
                                    }
                                }
                            } catch (memory: OutOfMemoryError) {
                                lastOutOfMemory = memory
                                sample *= 2
                                System.gc()
                            } finally {
                                decoded?.let { if (!it.isRecycled) it.recycle() }
                            }
                        }
                    }
                    processingContext.ensureActive()
                    processed ?: throw (lastOutOfMemory ?: IllegalStateException("Could not process image"))
                } catch (cancelled: CancellationException) {
                    processed?.let { if (!it.isRecycled) it.recycle() }
                    throw cancelled
                } catch (_: OutOfMemoryError) {
                    null
                } catch (_: Exception) {
                    null
                }
            }
        }
        val result = processedPair
        if (imageUri == uri) {
            val generatedPlan = try {
                imagePipelineMutex.lock()
                try {
                    withContext(Dispatchers.Default) {
                        result?.let { VyroxStrokePlanner.build(it, preserveExactColors = mode == "COLOR", mode = mode, distributedScan = drawingRoute == "DISTRIBUTED", brushWidthPx = if (brushProfile == "POINT_2") 2 else 1) }
                    }
                } finally {
                    imagePipelineMutex.unlock()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (memory: OutOfMemoryError) {
                android.util.Log.e("VYROX", "Stroke plan allocation failed · mode=$mode", memory)
                null
            } catch (error: Exception) {
                android.util.Log.e("VYROX", "Stroke plan generation failed · mode=$mode", error)
                null
            }
            // Publish the processed preview and its plan atomically. If planning
            // fails, keep the previous preview visible instead of pairing a new
            // bitmap with stale stroke coordinates from the previous image/mode.
            if (generatedPlan != null && result != null) {
                processedPreview = result
                VyroxDrawingSession.referenceBitmap = result
                strokePlan = generatedPlan
            } else if (result != null && !result.isRecycled) {
                result.recycle()
            }
            VyroxDrawingSession.setPlan(generatedPlan, mode)
            withContext(Dispatchers.IO) {
                if (generatedPlan != null) VyroxDrawingSession.savePlan(context)
                else VyroxDrawingSession.clearSavedPlan(context)
            }
            completedStrokes = 0
            processing = false
            if (result != null && generatedPlan != null) {
                addEvent("Preview ready · ${result.width}×${result.height}")
                addEvent("Shared stroke plan generated · ${strokePlan?.strokes?.size ?: 0} local strokes")
                sessionMessage = "PREVIEW READY · LOCAL PREVIEW ONLY"
                if (mode == "COLOR" && ColorPalette.isLoaded && currentColorIndex < 0) currentColorIndex = 0
            } else if (result != null) {
                addEvent("ERROR · preview ready but stroke plan could not be allocated")
                sessionMessage = "PLAN FAILED · TRY A SMALLER IMAGE"
            } else {
                addEvent("ERROR · image decode or processing failed")
                sessionMessage = "PREVIEW FAILED · TRY ANOTHER IMAGE"
            }
        }
    }

    // Mirror the real Accessibility service checkpoint. Never simulate drawing
    // progress locally: the UI must only advance after Android confirms a gesture.
    LaunchedEffect(strokePlan) {
        while (true) {
            completedStrokes = VyroxDrawingSession.completed
            drawingActive = VyroxDrawingSession.running
            drawingPaused = VyroxDrawingSession.paused || VyroxDrawingSession.awaitingColor
            delay(120)
        }
    }

    // Release replaced preview bitmaps after Compose stops displaying them.
    DisposableEffect(processedPreview) {
        val displayedBitmap = processedPreview
        onDispose {
            if (displayedBitmap != null &&
                displayedBitmap !== VyroxDrawingSession.referenceBitmap &&
                !displayedBitmap.isRecycled
            ) displayedBitmap.recycle()
        }
    }

    // Cache the Compose bitmap wrapper so progress updates do not recreate it.
    val previewImage = remember(processedPreview) { processedPreview?.asImageBitmap() }
    MaterialTheme(colorScheme = darkColorScheme(primary = Neon, secondary = Cyan, background = Background, surface = Panel)) {
        Box(Modifier.fillMaxSize().background(Background)) {
            MatrixRain(enabled = !processing && !drawingActive)
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                    .background(Background.copy(alpha = .78f)).padding(horizontal = 14.dp, vertical = 12.dp),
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
                    run {
                            PanelCard("DRAWING WORKSPACE", "EXACT STROKE-PLAN PREVIEW · SAME ROUTE USED ON THE TARGET CANVAS") {
                                if (strokePlan != null) {
                                    // Render the actual generated strokes, not merely the source
                                    // bitmap. This is the same plan used by the live Drawing View
                                    // and Android gesture executor.
                                    VyroxStrokeCanvas(
                                        plan = strokePlan,
                                        completed = strokePlan?.strokes?.size ?: 0,
                                        modifier = Modifier.fillMaxWidth().height(170.dp)
                                            .border(1.dp, Cyan.copy(alpha = .45f), RoundedCornerShape(4.dp)),
                                        brushWidthPx = if (brushProfile == "POINT_2") 2 else 1
                                    )
                                } else {
                                    Box(Modifier.fillMaxWidth().height(132.dp).background(Color(0xAA080B13), RoundedCornerShape(4.dp))
                                        .border(1.dp, Cyan.copy(alpha = .35f), RoundedCornerShape(4.dp)),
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
                                val modes = listOf("OUTLINE", "COLOR", "SHADING", "BLACK & WHITE", "12-SHADE", "SKETCH", "COMIC", "PIXEL ART")
                                modes.chunked(3).forEach { rowModes ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        rowModes.forEach { item ->
                                            ModeChip(item, mode == item, Modifier.weight(1f)) {
                                                if (mode != item) {
                                                    mode = item
                                                    subMode = defaultSubMode(item)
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
                                Text("WEPLAY BRUSH PROFILE", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ModeChip("POINT 1 · 1 PX", brushProfile == "POINT_1", Modifier.weight(1f)) {
                                        if (brushProfile != "POINT_1") {
                                            brushProfile = "POINT_1"
                                            brushProfilePrefs.edit().putString("profile", brushProfile).apply()
                                            if (imageUri == null && strokePlan != null) {
                                                VyroxDrawingSession.setPlan(null, mode)
                                                VyroxDrawingSession.clearSavedPlan(context)
                                                completedStrokes = 0
                                                sessionMessage = "POINT 1 SELECTED · SELECT IMAGE TO REBUILD PLAN"
                                            }
                                        }
                                    }
                                    ModeChip("POINT 2 · 2 PX", brushProfile == "POINT_2", Modifier.weight(1f)) {
                                        if (brushProfile != "POINT_2") {
                                            brushProfile = "POINT_2"
                                            brushProfilePrefs.edit().putString("profile", brushProfile).apply()
                                            if (imageUri == null && strokePlan != null) {
                                                strokePlan = null
                                                VyroxDrawingSession.setPlan(null, mode)
                                                VyroxDrawingSession.clearSavedPlan(context)
                                                completedStrokes = 0
                                                sessionMessage = "POINT 2 SELECTED · SELECT IMAGE TO REBUILD PLAN"
                                            }
                                        }
                                    }
                                }
                                Text(
                                    if (brushProfile == "POINT_1") "FINE DETAIL · 1 PX BRUSH · SELECT POINT 1 IN WEPLAY"
                                    else "BOLD COVERAGE · 2 PX BRUSH · DENSER OVERLAP · SELECT POINT 2 IN WEPLAY",
                                    color = Cyan, fontSize = 9.sp
                                )
                                Text("DRAWING ROUTE", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ModeChip("STANDARD", drawingRoute == "STANDARD", Modifier.weight(1f)) {
                                        if (drawingRoute != "STANDARD") drawingRoute = "STANDARD"
                                    }
                                    ModeChip("DISTRIBUTED", drawingRoute == "DISTRIBUTED", Modifier.weight(1f)) {
                                        if (drawingRoute != "DISTRIBUTED") drawingRoute = "DISTRIBUTED"
                                    }
                                }
                                Text(
                                    if (drawingRoute == "DISTRIBUTED")
                                        "DISTRIBUTED WHOLE-CANVAS · NORMAL IMAGE STROKES · NO VISIBLE BLOCK/TILE EFFECT · DETAIL PASSES FOLLOW"
                                    else "ORIGINAL LOCAL BLOCK ORDER · EXISTING ROUTE",
                                    color = if (drawingRoute == "DISTRIBUTED") Cyan else Muted,
                                    fontSize = 9.sp
                                )
                                // Expose the mode-specific processing styles. These options
                                // were defined previously but were not rendered in the dashboard.
                                Text("STYLE PRESET", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    subModesFor(mode).forEach { style ->
                                        ModeChip(style, subMode == style, Modifier.weight(1f)) {
                                            if (subMode != style) {
                                                subMode = style
                                                strokePlan = null
                                                VyroxDrawingSession.setPlan(null, mode)
                                                VyroxDrawingSession.clearSavedPlan(context)
                                                completedStrokes = 0
                                                drawingActive = false
                                                drawingPaused = false
                                            }
                                        }
                                    }
                                }
                                if (mode == "COLOR" || mode == "12-SHADE") {
                                    Text(
                                        if (ColorPalette.isLoaded) (if (mode == "12-SHADE") "12 GREYSCALE PENS READY · FIRST 12 PALETTE SLOTS" else "120 / 120 SWATCHES LOADED · RGB + HEX STORED LOCALLY")
                                        else "LOAD THE ORIGINAL 120-COLOUR PALETTE FIRST.",
                                        color = if (ColorPalette.isLoaded) Cyan else Muted, fontSize = 9.sp
                                    )
                                    if (ColorPalette.isLoaded) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(Modifier.size(24.dp).background(
                                                Color(ColorPalette.swatchAt(0) ?: android.graphics.Color.BLACK),
                                                RoundedCornerShape(3.dp)
                                            ).border(1.dp, Color.White, RoundedCornerShape(3.dp)))
                                            Text("SLOT 1 · BLACK · " + (ColorPalette.hexAt(0) ?: "#000000"),
                                                color = Color.White, fontSize = 9.sp)
                                        }
                                    }
                                    NeonButton(if (ColorPalette.isLoaded) "REPLACE / RELOAD ORIGINAL PALETTE" else "LOAD ORIGINAL PALETTE") {
                                        palettePicker.launch("image/*")
                                    }
                                }
                            }
                            PanelCard("DRAWING VIEW", "SEE YOUR DRAWING AS IT IS DRAWN") {
                                VyroxLiveCenter(
                                    plan = strokePlan, completedStrokes = completedStrokes, drawingActive = drawingActive,
                                    paused = drawingPaused, events = emptyList(), sessionActive = imageUri != null || strokePlan != null,
                                    currentMode = mode, currentSubMode = subMode, brushWidthPx = if (brushProfile == "POINT_2") 2 else 1,
                                    processing = processing, sessionMessage = sessionMessage,
                                    // Drawing execution is controlled by the floating overlay
                                    // while a target drawing app is foregrounded. Never fake
                                    // progress locally from this preview panel.
                                    onStart = {
                                        VyroxDrawingSession.start()
                                        sessionMessage = VyroxDrawingSession.status
                                    },
                                    onPauseResume = {
                                        if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) VyroxDrawingSession.pause()
                                        else VyroxDrawingSession.resume()
                                        sessionMessage = VyroxDrawingSession.status
                                    },
                                    onStop = {
                                        VyroxDrawingSession.stop()
                                        sessionMessage = VyroxDrawingSession.status
                                    }
                                )
                            }
                            PanelCard("QUICK CONTROLS", "FLOATING CONTROLLER · SMART FRAME · ACCESSIBILITY") {
                                FloatingLauncherControls(Modifier.fillMaxWidth())
                                SmartDrawingFrameControl(Modifier.fillMaxWidth())
                                if (!accessibilityEnabled) NeonButton("ENABLE DRAWING ACCESSIBILITY") {
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                }
                            }
                        }
                }
            }
            Text(
                "OBITO UCHIHA",
                Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 5.dp),
                color = Cyan.copy(alpha = .72f), fontSize = 8.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
        }
    }
}

@Composable
private fun PanelCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(4.dp)).border(1.dp, Neon.copy(alpha = .28f), RoundedCornerShape(4.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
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
            .shadow(if (pressed) 15.dp else 0.dp, RoundedCornerShape(4.dp), ambientColor = Neon, spotColor = Neon)
            .border(if (pressed) 2.dp else 1.4.dp, Neon, RoundedCornerShape(4.dp))
            .background(Color(0xFF05070B), RoundedCornerShape(4.dp))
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
        modifier.shadow(if (pressed) 12.dp else 0.dp, RoundedCornerShape(4.dp), ambientColor = Neon, spotColor = Neon)
            .border(if (selected || pressed) 1.7.dp else 1.dp, if (selected || pressed) Neon else Muted.copy(alpha = .4f), RoundedCornerShape(4.dp))
            .background(if (selected || pressed) Color(0xFF101820) else Color(0xFF05070B), RoundedCornerShape(4.dp))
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
        Modifier.shadow(if (pressed) 11.dp else 0.dp, RoundedCornerShape(4.dp), ambientColor = Neon, spotColor = Neon)
            .border(if (pressed) 2.dp else 1.dp, Neon.copy(alpha = .85f), RoundedCornerShape(4.dp))
            .background(if (pressed) Neon.copy(alpha = .14f) else Color.Transparent, RoundedCornerShape(4.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Text(text, color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}