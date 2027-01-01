package com.obito.autodraw

import java.io.File

import android.graphics.Bitmap
import android.app.ActivityManager
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import android.graphics.ImageDecoder
import androidx.exifinterface.media.ExifInterface
import android.content.Intent
import android.provider.Settings
import com.obito.autodraw.overlay.VyroxReferenceOverlayService
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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

private val Neon: Color @Composable get() = MaterialTheme.colorScheme.primary
private val Cyan: Color @Composable get() = MaterialTheme.colorScheme.secondary
private val Background: Color @Composable get() = MaterialTheme.colorScheme.background
private val Panel: Color @Composable get() = MaterialTheme.colorScheme.surface
private val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

// Prevent overlapping decode/process/plan jobs when the user changes image or style quickly.
private val imagePipelineMutex = Mutex()

private data class ModeTuning(val maxDimension: Int, val detail: Float, val description: String)
private fun tuningFor(mode: String, context: android.content.Context): ModeTuning {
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
        "OUTLINE" -> ModeTuning(1024, 82f, "Fine edge tracing · preserved contours")
        "COLOR" -> ModeTuning(1024, 72f, "Original 120-swatch colour system")
        "COLOR-QUANTIZATION" -> ModeTuning(1024, 72f, "Fine 6-bit RGB quantization · 120-swatch palette")
        "SHADING" -> ModeTuning(1024, 72f, "Layered tonal values · cross-hatched shadow depth")
        "BLACK & WHITE" -> ModeTuning(1024, 78f, "True two-tone black ink · white paper")
        "12-SHADE" -> ModeTuning(1024, 84f, "Twelve exact grayscale pens · tonal separation")
        "SKETCH" -> ModeTuning(1024, 72f, "Pencil contours · fine graphite hatching")
        "COMIC" -> ModeTuning(1024, 82f, "Bold ink contours · posterized comic shadows")
        "PIXEL ART" -> ModeTuning(1024, 76f, "Block-aligned pixels · limited tonal steps")
        "DITHER" -> ModeTuning(1024, 74f, "Ordered halftone pattern · four-tone diffusion")
        else -> ModeTuning(1024, 70f, "Detailed drawing")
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
    "COLOR-QUANTIZATION" -> "120-SHADE QUANTIZATION"
    "SHADING" -> "SOFT"
    "BLACK & WHITE" -> "PURE B&W"
    "12-SHADE" -> "12 GREYSCALE PENS"
    "SKETCH" -> "CLEAN"
    "COMIC" -> "CLASSIC"
    "DITHER" -> "FLOYD-STEINBERG"
    else -> "16-BIT"
}
private fun subModesFor(mode: String) = when (mode) {
    "OUTLINE" -> listOf("FULL", "OUTER", "INNER")
    "COLOR" -> listOf("120-SHADE PALETTE")
    "COLOR-QUANTIZATION" -> listOf("120-SHADE QUANTIZATION")
    "SHADING" -> listOf("SOFT", "DETAILED")
    "BLACK & WHITE" -> listOf("PURE B&W", "GRAYSCALE")
    "12-SHADE" -> listOf("12 GREYSCALE PENS")
    "SKETCH" -> listOf("CLEAN", "ROUGH")
    "COMIC" -> listOf("CLASSIC", "MANGA")
    "DITHER" -> listOf("FLOYD-STEINBERG", "ATKINSON")
    else -> listOf("16-BIT", "8-BIT")
}
private fun isVyroxAccessibilityEnabled(context: android.content.Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    return enabled.split(':').any { it.contains(context.packageName, ignoreCase = true) }
}

private fun applyDrawingImageTransform(
    source: Bitmap, rotationDegrees: Int, flipHorizontal: Boolean, flipVertical: Boolean, cropInsetPercent: Int
): Bitmap {
    val transformed = if (rotationDegrees % 360 != 0 || flipHorizontal || flipVertical) {
        val matrix = Matrix().apply {
            if (rotationDegrees % 360 != 0) postRotate(rotationDegrees.toFloat())
            if (flipHorizontal || flipVertical) postScale(if (flipHorizontal) -1f else 1f, if (flipVertical) -1f else 1f)
        }
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    } else source
    if (transformed !== source && !source.isRecycled) source.recycle()
    val insetX = (transformed.width * cropInsetPercent.coerceIn(0, 20) / 100).coerceAtMost((transformed.width - 1) / 2)
    val insetY = (transformed.height * cropInsetPercent.coerceIn(0, 20) / 100).coerceAtMost((transformed.height - 1) / 2)
    if (insetX == 0 && insetY == 0) return transformed
    val cropped = Bitmap.createBitmap(transformed, insetX, insetY,
        (transformed.width - insetX * 2).coerceAtLeast(1), (transformed.height - insetY * 2).coerceAtLeast(1))
    if (cropped !== transformed && !transformed.isRecycled) transformed.recycle()
    return cropped
}

private fun savedProjectImageExtension(path: String): String {
    val header = runCatching {
        File(path).inputStream().use { input ->
            val buffer = ByteArray(12)
            val count = input.read(buffer)
            if (count > 0) buffer.copyOf(count) else byteArrayOf()
        }
    }.getOrDefault(byteArrayOf())
    return when {
        header.size >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() -> ".png"
        header.size >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte() -> ".jpg"
        header.size >= 6 && String(header, 0, 3, Charsets.US_ASCII) == "GIF" -> ".gif"
        header.size >= 12 && String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WEBP" -> ".webp"
        header.size >= 12 && String(header, 4, 4, Charsets.US_ASCII) == "ftyp" -> ".heic"
        header.size >= 2 && header[0] == 0x42.toByte() && header[1] == 0x4D.toByte() -> ".bmp"
        else -> ".img"
    }
}

@Composable
fun VyroxDashboard(page: String = "DRAWING", modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val adjustmentPrefs = remember(context) {
        context.getSharedPreferences("vyrox_image_adjustments", android.content.Context.MODE_PRIVATE)
    }
    val queuePrefs = remember(context) {
        context.getSharedPreferences("vyrox_image_queue", android.content.Context.MODE_PRIVATE)
    }
    val restoredQueue = remember(queuePrefs) {
        queuePrefs.getString("items", "").orEmpty()
            .split("\n").mapNotNull { raw -> raw.takeIf { it.isNotBlank() }?.let(Uri::parse) }
            .distinct()
    }
    var queueIndex by remember(queuePrefs) {
        mutableIntStateOf(queuePrefs.getInt("active_index", 0).coerceIn(0, (restoredQueue.size - 1).coerceAtLeast(0)))
    }
    var imageUri by remember { mutableStateOf(restoredQueue.getOrNull(queueIndex)) }
    var queuedImages by remember { mutableStateOf(restoredQueue) }
    var cropInsetPercent by remember { mutableIntStateOf(adjustmentPrefs.getInt("crop_inset", 0)) }
    var invertImage by remember { mutableStateOf(adjustmentPrefs.getBoolean("invert", false)) }
    var sharpenAmount by remember { mutableFloatStateOf(adjustmentPrefs.getFloat("sharpen", 0f)) }
    var showSaveProjectDialog by remember { mutableStateOf(false) }
    var showAdjustments by remember { mutableStateOf(false) }
    var selectedAdjustment by remember { mutableStateOf<String?>(null) }
    var showProjectsDialog by remember { mutableStateOf(false) }
    var projectName by remember { mutableStateOf(VyroxProjectStore.suggestedName()) }
    var selectedProjectIds by remember { mutableStateOf(setOf<String>()) }
    var confirmDeleteAllProjects by remember { mutableStateOf(false) }
    var confirmDeleteSelectedProjects by remember { mutableStateOf(false) }
    var deleteProjectTarget by remember { mutableStateOf<VyroxSavedProject?>(null) }
    var autoSavedProjectKey by remember { mutableStateOf("") }
    var savedProjects by remember { mutableStateOf(VyroxProjectStore.list(context)) }
    var projectSearch by remember { mutableStateOf("") }
    var projectSort by remember { mutableStateOf("Newest") }
    var projectSortSelection by remember { mutableStateOf<String?>("Newest") }
    var projectLayout by remember { mutableStateOf("List") }
    var projectLayoutSelection by remember { mutableStateOf<String?>("List") }
    var renameTarget by remember { mutableStateOf<VyroxSavedProject?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var projectMenuTargetId by remember { mutableStateOf<String?>(null) }
    var exportTarget by remember { mutableStateOf<VyroxSavedProject?>(null) }
    val drawingPrefs = remember(context) { context.getSharedPreferences("vyrox_drawing_settings", android.content.Context.MODE_PRIVATE) }
    var drawingSpeed by remember(drawingPrefs) { mutableFloatStateOf(VyroxDrawingSpeed.normalize(drawingPrefs.getFloat("default_speed", VyroxDrawingSpeed.DEFAULT))) }
    var mode by remember { mutableStateOf("") }
    var subMode by remember { mutableStateOf(defaultSubMode("OUTLINE")) }
    var detailLevel by remember { mutableFloatStateOf(adjustmentPrefs.getFloat("detail", 70f)) }
    var brightness by remember { mutableFloatStateOf(adjustmentPrefs.getFloat("brightness", 0f)) }
    var contrast by remember { mutableFloatStateOf(adjustmentPrefs.getFloat("contrast", 1f)) }
    var rotationDegrees by remember { mutableIntStateOf(adjustmentPrefs.getInt("rotation", 0)) }
    var flipHorizontal by remember { mutableStateOf(adjustmentPrefs.getBoolean("flip_horizontal", false)) }
    var flipVertical by remember { mutableStateOf(adjustmentPrefs.getBoolean("flip_vertical", false)) }
    var accessibilityEnabled by remember { mutableStateOf(isVyroxAccessibilityEnabled(context)) }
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
    var showPaletteColors by remember { mutableStateOf(false) }
    var selectedPalettePreviewIndex by remember { mutableIntStateOf(0) }
    var studioPreviewVisible by remember { mutableStateOf(true) }
    var studioPlaying by remember { mutableStateOf(false) }
    var studioProgress by remember { mutableIntStateOf(0) }
    var completedColors by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }

    fun addEvent(message: String) { events = (events + message).takeLast(80) }
    fun activateQueuedImage(index: Int) {
        if (drawingActive) {
            VyroxNoticeBus.show("Stop drawing before changing the queued image")
            return
        }
        val target = queuedImages.getOrNull(index) ?: return
        queueIndex = index
        if (imageUri != target) {
            mode = ""
            subMode = defaultSubMode("OUTLINE")
            imageUri = target
            processedPreview = null
            strokePlan = null
            VyroxDrawingSession.referenceBitmap = null
            VyroxDrawingSession.setPlan(null, mode)
            VyroxDrawingSession.clearSavedPlan(context)
            completedStrokes = 0
            currentColorIndex = -1
            completedColors = 0
            sessionMessage = "IMAGE SELECTED · PREPARING PREVIEW"
            addEvent("Queue image ${index + 1} selected")
        }
    }
    fun removeQueuedImage(index: Int) {
        if (drawingActive) {
            VyroxNoticeBus.show("Stop drawing before editing the queue")
            return
        }
        if (index !in queuedImages.indices) return
        val removedWasActive = index == queueIndex
        val items = queuedImages.toMutableList().also { it.removeAt(index) }
        queuedImages = items
        if (items.isEmpty()) {
            queueIndex = 0
            imageUri = null
            processedPreview = null
            strokePlan = null
            VyroxDrawingSession.referenceBitmap = null
            VyroxDrawingSession.setPlan(null, mode)
            VyroxDrawingSession.clearSavedPlan(context)
            completedStrokes = 0
            sessionMessage = "READY · QUEUE EMPTY"
        } else {
            val nextIndex = when {
                index < queueIndex -> queueIndex - 1
                removedWasActive -> index.coerceAtMost(items.lastIndex)
                else -> queueIndex
            }.coerceIn(0, items.lastIndex)
            queueIndex = nextIndex
            if (removedWasActive) activateQueuedImage(nextIndex)
        }
        addEvent("Removed image ${index + 1} · ${items.size} remaining")
    }
    fun openSavedProject(project: VyroxSavedProject) {
        if (drawingActive) {
            VyroxNoticeBus.show("Stop drawing before opening a saved project")
            return
        }
        context.startService(Intent(context, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
        VyroxDrawingSession.referenceBitmap = null
        VyroxDrawingSession.setPlan(null, project.mode)
        VyroxDrawingSession.clearSavedPlan(context)
        imageUri = project.imageUri
        mode = project.mode
        subMode = project.subMode
        detailLevel = project.detail
        brightness = project.brightness.toFloat()
        contrast = project.contrast
        rotationDegrees = project.rotation
        flipHorizontal = project.flipHorizontal
        flipVertical = project.flipVertical
        cropInsetPercent = project.cropInsetPercent
        invertImage = project.invert
        sharpenAmount = project.sharpen
        queuedImages = emptyList()
        queueIndex = 0
        processedPreview = null
        strokePlan = null
        completedStrokes = 0
        drawingActive = false
        drawingPaused = false
        processing = false
        currentColorIndex = -1
        completedColors = 0
        paused = false
        sessionMessage = "SAVED PROJECT OPENED · PREPARING PREVIEW"
        showProjectsDialog = false
        addEvent("Saved project opened · ${project.name}")
    }

    fun resetSession(message: String) {
        context.startService(Intent(context, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
        VyroxDrawingSession.referenceBitmap = null
        imageUri = null
        queuedImages = emptyList()
        queueIndex = 0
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
        autoSavedProjectKey = ""
        events = listOf("VYROX ready · session cleared", "Select an image to begin")
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) addEvent("Image selection cancelled · current session kept")
        else {
            context.startService(Intent(context, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
            VyroxDrawingSession.referenceBitmap = null
            imageUri = uri
            mode = ""
            subMode = defaultSubMode("OUTLINE")
            autoSavedProjectKey = ""
            queuedImages = emptyList()
            queueIndex = 0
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

    val projectExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/*")) { destination ->
        val project = exportTarget
        if (destination != null && project != null) {
            val copied = runCatching {
                File(project.imagePath).inputStream().use { input ->
                    context.contentResolver.openOutputStream(destination)?.use { output -> input.copyTo(output) }
                        ?: error("Export destination could not be opened")
                }
            }
            VyroxNoticeBus.show(if (copied.isSuccess) "Project image exported" else "Export failed")
        }
        exportTarget = null
    }

    val multiImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val accepted = uris.filter { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }.isSuccess
            }
            val additions = accepted.distinct()
            if (additions.isEmpty()) {
                VyroxNoticeBus.show("Selected images could not be granted persistent access")
                addEvent("Image queue unchanged · persistent file access unavailable")
            } else {
                val previousActive = imageUri
                queuedImages = (queuedImages + additions).distinct()
                val activeIndex = queuedImages.indexOf(previousActive)
                if (previousActive == null || activeIndex < 0) {
                    activateQueuedImage(queuedImages.lastIndex.coerceAtLeast(0))
                } else {
                    queueIndex = activeIndex
                }
                addEvent("Added ${additions.size} images · queue has ${queuedImages.size}")
            }
        }
    }

    LaunchedEffect(queuedImages, queueIndex) {
        queuePrefs.edit()
            .putString("items", queuedImages.joinToString("\n") { it.toString() })
            .putInt("active_index", queueIndex.coerceIn(0, (queuedImages.size - 1).coerceAtLeast(0)))
            .apply()
    }

    LaunchedEffect(detailLevel, brightness, contrast, rotationDegrees, flipHorizontal, flipVertical, cropInsetPercent, invertImage, sharpenAmount) {
        adjustmentPrefs.edit()
            .putFloat("detail", detailLevel)
            .putFloat("brightness", brightness)
            .putFloat("contrast", contrast)
            .putInt("rotation", rotationDegrees)
            .putBoolean("flip_horizontal", flipHorizontal)
            .putBoolean("flip_vertical", flipVertical)
            .putInt("crop_inset", cropInsetPercent)
            .putBoolean("invert", invertImage)
            .putFloat("sharpen", sharpenAmount)
            .apply()
    }

    fun refreshAccessibilityStatus() {
        accessibilityEnabled = isVyroxAccessibilityEnabled(context)
    }
    val hostLifecycle = (context as? androidx.activity.ComponentActivity)?.lifecycle
    LaunchedEffect(Unit) { refreshAccessibilityStatus() }
    DisposableEffect(hostLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) refreshAccessibilityStatus()
        }
        hostLifecycle?.addObserver(observer)
        onDispose { hostLifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        paletteMessage = if (ColorPalette.restore(context)) "EXACT 120-COLOUR PALETTE RESTORED" else if (ColorPalette.loadBundledDefault(context)) "ORIGINAL 120-COLOUR PALETTE READY · BUNDLED" else "PALETTE LOAD FAILED"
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


    LaunchedEffect(imageUri, mode, subMode, paletteMessage, detailLevel, brightness, contrast, rotationDegrees, flipHorizontal, flipVertical, cropInsetPercent, invertImage, sharpenAmount) {
        val uri = imageUri ?: return@LaunchedEffect
        if (mode.isBlank()) {
            processing = false
            strokePlan = null
            completedStrokes = 0
            VyroxDrawingSession.setPlan(null, "")
            VyroxDrawingSession.referenceBitmap = null
            val original = withContext(Dispatchers.IO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                    var sample = 1
                    while (bounds.outWidth / sample > 1000 || bounds.outHeight / sample > 1000) sample *= 2
                    decodeWorkingBitmap(
                        context, uri, sample,
                        (bounds.outWidth / sample).coerceAtLeast(1),
                        (bounds.outHeight / sample).coerceAtLeast(1)
                    )
                }
            }
            if (imageUri == uri && mode.isBlank()) {
                processedPreview = original
                sessionMessage = "ORIGINAL PREVIEW · SELECT A DRAWING STYLE"
                addEvent("Original image preview ready · no drawing mode selected")
            } else {
                original?.takeUnless { it.isRecycled }?.recycle()
            }
            return@LaunchedEffect
        }
        if (mode in setOf("COLOR", "COLOR-QUANTIZATION") && !ColorPalette.isLoaded) {
            processing = false
            processedPreview = null
            strokePlan = null
            VyroxDrawingSession.setPlan(null, mode)
            sessionMessage = "LOAD ORIGINAL 120-SHADE PALETTE"
            return@LaunchedEffect
        }
        val tuning = tuningFor(mode, context)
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
                    if (mode in setOf("COLOR", "COLOR-QUANTIZATION")) require(ColorPalette.isLoaded) { "Load your original 120-shade palette first" }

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
                                val decodedBitmap = decodeWorkingBitmap(
                                    context, uri, sample, targetWidth, targetHeight
                                )
                                val workingBitmap = applyDrawingImageTransform(
                                    decodedBitmap, rotationDegrees, flipHorizontal, flipVertical, cropInsetPercent
                                )
                                decoded = workingBitmap
                                processed = ImageProcessor.process(
                                    workingBitmap, mode, detailLevel.coerceIn(0f, 100f), subMode,
                                    brightness.toInt().coerceIn(-100, 100), contrast.coerceIn(0.5f, 2f),
                                    invertImage, sharpenAmount
                                )
                                processingContext.ensureActive()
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
            processedPreview = result
            VyroxDrawingSession.referenceBitmap = result
            val generatedPlan = try {
                imagePipelineMutex.lock()
                try {
                    withContext(Dispatchers.Default) {
                        result?.let { SourceDrawingEngine.build(it, mode) }
                    }
                } finally {
                    imagePipelineMutex.unlock()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            }
            strokePlan = generatedPlan
            VyroxDrawingSession.setPlan(strokePlan, mode)
            withContext(Dispatchers.IO) {
                VyroxDrawingSession.savePlan(context)
            }
            completedStrokes = 0
            processing = false
            if (result != null && strokePlan != null) {
                val autoProjectKey = listOf(uri.toString(), mode, subMode, detailLevel, brightness, contrast, rotationDegrees, flipHorizontal, flipVertical, cropInsetPercent, invertImage, sharpenAmount).joinToString("|")
                if (autoSavedProjectKey != autoProjectKey) {
                    runCatching {
                        VyroxProjectStore.save(context, uri, VyroxProjectStore.nextProjectName(context), mode, subMode,
                            detailLevel, brightness.toInt(), contrast, rotationDegrees, flipHorizontal, flipVertical,
                            cropInsetPercent, invertImage, sharpenAmount)
                    }.onSuccess { autoSavedProjectKey = autoProjectKey; savedProjects = VyroxProjectStore.list(context) }
                     .onFailure { addEvent("Project auto-save failed") }
                }
                addEvent("Preview ready · ${result.width}×${result.height}")
                addEvent("Shared stroke plan generated · ${strokePlan?.strokes?.size ?: 0} local strokes")
                sessionMessage = "PREVIEW READY · LOCAL PREVIEW ONLY"
                if (mode in setOf("COLOR", "COLOR-QUANTIZATION") && ColorPalette.isLoaded && currentColorIndex < 0) currentColorIndex = 0
            } else if (result != null) {
                addEvent("ERROR · preview ready but stroke plan could not be allocated")
                sessionMessage = "PLAN FAILED · TRY A SMALLER IMAGE"
            } else {
                addEvent("ERROR · image decode or processing failed")
                sessionMessage = "PREVIEW FAILED · TRY ANOTHER IMAGE"
            }
        }
    }

     LaunchedEffect(strokePlan) {
        studioPlaying = false
        studioProgress = 0
    }

    // Studio playback is an isolated visual preview. It never calls the drawing service.
    LaunchedEffect(studioPlaying, strokePlan, studioPreviewVisible) {
        if (!studioPlaying || !studioPreviewVisible) return@LaunchedEffect
        val total = strokePlan?.strokes?.size ?: 0
        while (studioProgress < total) {
            delay(24)
            studioProgress = (studioProgress + maxOf(1, total / 900)).coerceAtMost(total)
        }
        studioPlaying = false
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
    val dashboardColorScheme = MaterialTheme.colorScheme.copy(primary = Neon, secondary = Cyan)
     MaterialTheme(colorScheme = dashboardColorScheme) {
        Box(
            modifier.fillMaxSize()
                .background(
                    when (page) {
                        "DRAWING_VIEW" -> Brush.linearGradient(listOf(Color(0xFF07090D), Color(0xFF171D25), Color(0xFF090C10)))
                        "QUEUE" -> Brush.radialGradient(
                            listOf(Color(0xFF56616D).copy(alpha = .17f), Color(0xFF252C34).copy(alpha = .12f), Color(0xFF090C10)),
                            center = Offset(0f, 0f), radius = 1250f
                        )
                        else -> Brush.linearGradient(listOf(Color(0xFF090C10), Color(0xFF303943), Color(0xFF151B22), Color(0xFF080B0F)))
                    }
                )
                .drawBehind {
                    when (page) {
                        "DRAWING_VIEW" -> {
                            val gap = 34.dp.toPx()
                            val line = Color(0xFF9AA4AE).copy(alpha = .075f)
                            var x = -size.height
                            while (x < size.width + size.height) {
                                drawLine(line, Offset(x, 0f), Offset(x + size.height, size.height), strokeWidth = 1.dp.toPx())
                                x += gap
                            }
                            var y = 0f
                            while (y < size.height) {
                                drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                                y += gap
                            }
                        }
                        "DRAWING" -> {
                            val ribbon = Color(0xFFBFC7D0).copy(alpha = .035f)
                            for (i in 0..5) {
                                val y = size.height * (i / 5f)
                                drawLine(ribbon, Offset(-size.width * .15f, y), Offset(size.width * 1.1f, y - size.height * .12f), strokeWidth = 18.dp.toPx())
                            }
                            drawRect(Brush.radialGradient(listOf(Color(0xFFCAD1D8).copy(alpha = .055f), Color.Transparent),
                                center = Offset(size.width * .72f, size.height * .18f), radius = size.minDimension * .72f))
                        }
                        "QUEUE" -> {
                            drawRect(Brush.radialGradient(listOf(Color(0xFFADB7C1).copy(alpha = .075f), Color.Transparent),
                                center = Offset(size.width * .82f, size.height * .24f), radius = size.minDimension * .78f))
                            drawRect(Brush.radialGradient(listOf(Color(0xFF697581).copy(alpha = .065f), Color.Transparent),
                                center = Offset(size.width * .12f, size.height * .76f), radius = size.minDimension * .82f))
                        }
                        else -> Unit
                    }
                }
         ) {
             Column(
                Modifier.fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    run {
                            if (page in setOf("DRAWING", "TOOLS", "QUEUE", "PROJECTS")) {
                            PanelCard("IMAGE WORKSPACE", "") {
                                if (page == "DRAWING") {
                                    if (previewImage != null) {
                                        var previewVisible by remember(imageUri) { mutableStateOf(false) }
                                        LaunchedEffect(imageUri) { previewVisible = true }
                                        val previewAlpha by animateFloatAsState(if (previewVisible) 1f else 0f, tween(vyroxMotionDuration(context, 260)), label = "previewFade")
                                        val previewScale by animateFloatAsState(if (previewVisible) 1f else .975f, tween(vyroxMotionDuration(context, 300)), label = "previewZoom")
                                        Image(previewImage!!, contentDescription = "Selected drawing preview",
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 300.dp)
                                                .border(1.dp, Cyan.copy(alpha = .55f), RoundedCornerShape(7.dp))
                                                .graphicsLayer { alpha = previewAlpha; scaleX = previewScale; scaleY = previewScale }
                                                .clickable(enabled = !drawingActive) { picker.launch("image/*") },
                                            contentScale = ContentScale.Fit)
                                    } else {
                                        val selectionPulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "imageSelectionPulse")
                                            .animateFloat(
                                                initialValue = .22f,
                                                targetValue = .78f,
                                                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                                    animation = tween(1350),
                                                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                                                ),
                                                label = "imageSelectionBorder"
                                            )
                                        Box(Modifier.fillMaxWidth().height(210.dp).background(Panel, RoundedCornerShape(6.dp))
                                            .border(1.dp, Cyan.copy(alpha = selectionPulse), RoundedCornerShape(6.dp))
                                            .clickable(enabled = !drawingActive) { picker.launch("image/*") }, contentAlignment = Alignment.Center) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text("＋", color = Cyan, fontSize = 24.sp, fontWeight = FontWeight.Light,
                                                    modifier = Modifier.graphicsLayer {
                                                        scaleX = 1f + selectionPulse * .08f
                                                        scaleY = 1f + selectionPulse * .08f
                                                    })
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text("SELECT DRAWING IMAGE", color = MaterialTheme.colorScheme.onSurface, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                    Text("Tap to choose an image", color = Muted, fontSize = 9.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                                when (page) {
                                    "DRAWING" -> {
                                        if (imageUri != null) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                                SmallButton("REMOVE IMAGE", enabled = !drawingActive && !processing) {
                                                    resetSession("READY · SELECT AN IMAGE")
                                                }
                                            }
                                        }
                                    }
                                    "QUEUE" -> {
                                        NeonButton("＋  ADD MORE IMAGES") {
                                            if (!drawingActive) multiImagePicker.launch(arrayOf("image/*"))
                                            else VyroxNoticeBus.show("Stop drawing before adding images")
                                        }
                                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                SmallButton("‹  PREVIOUS", enabled = queuedImages.isNotEmpty() && queueIndex > 0 && !drawingActive, modifier = Modifier.weight(1f)) {
                                                    activateQueuedImage(queueIndex - 1)
                                                }
                                                SmallButton("NEXT  ›", enabled = queuedImages.isNotEmpty() && queueIndex < queuedImages.lastIndex && !drawingActive, modifier = Modifier.weight(1f)) {
                                                    activateQueuedImage(queueIndex + 1)
                                                }
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                SmallButton("REMOVE CURRENT", enabled = queuedImages.isNotEmpty() && !drawingActive, modifier = Modifier.weight(1f)) {
                                                    removeQueuedImage(queueIndex)
                                                }
                                                SmallButton("CLEAR ALL", enabled = queuedImages.isNotEmpty() && !drawingActive, modifier = Modifier.weight(1f)) {
                                                    queuedImages = emptyList()
                                                    queueIndex = 0
                                                    imageUri = null
                                                    processedPreview = null
                                                    strokePlan = null
                                                    VyroxDrawingSession.referenceBitmap = null
                                                    VyroxDrawingSession.setPlan(null, mode)
                                                    VyroxDrawingSession.clearSavedPlan(context)
                                                    completedStrokes = 0
                                                    sessionMessage = "READY · QUEUE EMPTY"
                                                    addEvent("Image queue cleared")
                                                }
                                            }
                                        }
                                        if (queuedImages.isNotEmpty()) {
                                            Text("CURRENT IMAGE  ${queueIndex + 1} / ${queuedImages.size}  ·  ${queuedImages.size} TOTAL",
                                                color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                SmallButton("MOVE LEFT", enabled = queueIndex > 0 && !drawingActive) {
                                                    val items = queuedImages.toMutableList()
                                                    val item = items.removeAt(queueIndex)
                                                    items.add(queueIndex - 1, item)
                                                    queuedImages = items
                                                    queueIndex -= 1
                                                }
                                                SmallButton("MOVE RIGHT", enabled = queueIndex < queuedImages.lastIndex && !drawingActive) {
                                                    val items = queuedImages.toMutableList()
                                                    val item = items.removeAt(queueIndex)
                                                    items.add(queueIndex + 1, item)
                                                    queuedImages = items
                                                    queueIndex += 1
                                                }
                                            }
                                        } else {
                                            Text("Your image queue is empty. Add images to build a drawing sequence.",
                                                color = Muted, fontSize = 11.sp)
                                        }
                                    }
                                    "TOOLS" -> {
                                        NeonButton(if (imageUri == null) "＋  SELECT IMAGE" else "CHANGE IMAGE") {
                                            if (!drawingActive) picker.launch("image/*")
                                            else VyroxNoticeBus.show("Stop drawing before changing the image")
                                        }
                                        Text(
                                            if (imageUri == null) "Select an image to enable the adjustment preview."
                                            else if (processing) "Applying adjustments and rebuilding the drawing preview…"
                                            else "Adjustments are applied automatically to the selected image.",
                                            color = Muted, fontSize = 10.sp
                                        )
                                        if (imageUri != null) {
                                            SmallButton("REMOVE IMAGE") {
                                                if (!drawingActive) resetSession("READY · SELECT AN IMAGE")
                                                else VyroxNoticeBus.show("Stop drawing before removing the image")
                                            }
                                        }
                                    }
                                    "PROJECTS" -> {
                                        NeonButton("MANAGE SAVED PROJECTS") { savedProjects = VyroxProjectStore.list(context); showProjectsDialog = true }
                                        Text("${savedProjects.size} SAVED PROJECTS", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (page == "QUEUE" && queuedImages.isNotEmpty()) {
                                    queuedImages.forEachIndexed { index, uri ->
                                        Row(Modifier.fillMaxWidth()
                                            .background(if (index == queueIndex) Panel else Background, RoundedCornerShape(5.dp))
                                            .border(1.dp, if (index == queueIndex) Neon.copy(alpha = .65f) else Cyan.copy(alpha = .12f), RoundedCornerShape(5.dp))
                                            .clickable(enabled = !drawingActive) { activateQueuedImage(index) }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("${index + 1}", color = Cyan, fontWeight = FontWeight.Bold)
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text("Image ${index + 1}", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                                Text(if (index == queueIndex) "Active image" else "Tap to select",
                                                    color = Muted, fontSize = 9.sp)
                                            }
                                            if (index == queueIndex) Text("ACTIVE", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                            SmallButton("↑", enabled = index > 0 && !drawingActive) {
                                                val items = queuedImages.toMutableList()
                                                val item = items.removeAt(index)
                                                items.add(index - 1, item)
                                                queuedImages = items
                                                if (queueIndex == index) queueIndex = index - 1 else if (queueIndex == index - 1) queueIndex = index
                                            }
                                            SmallButton("↓", enabled = index < queuedImages.lastIndex && !drawingActive) {
                                                val items = queuedImages.toMutableList()
                                                val item = items.removeAt(index)
                                                items.add(index + 1, item)
                                                queuedImages = items
                                                if (queueIndex == index) queueIndex = index + 1 else if (queueIndex == index + 1) queueIndex = index
                                            }
                                            SmallButton("REMOVE", enabled = !drawingActive) { removeQueuedImage(index) }
                                        }
                                    }
                                }
                                if (processing) ShimmerLoadingBar(Modifier.fillMaxWidth())
                            }
                            }
                            if (page == "DRAWING" && !showAdjustments) {
                            PanelCard("DRAWING WORKFLOW", "") {
                                Text("DRAWING STYLE", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                val modes = listOf("OUTLINE", "COLOR", "COLOR-QUANTIZATION", "SHADING", "BLACK & WHITE", "12-SHADE", "SKETCH", "COMIC", "PIXEL ART", "DITHER")
                                modes.chunked(2).forEach { rowModes ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowModes.forEach { item ->
                                            ModeChip(if (item == "COLOR-QUANTIZATION") "COLOR QUANT." else item, mode == item, Modifier.weight(1f)) {
                                                if (mode == item) {
                                                    mode = ""
                                                    subMode = ""
                                                    strokePlan = null
                                                    VyroxDrawingSession.setPlan(null, "")
                                                    VyroxDrawingSession.clearSavedPlan(context)
                                                    completedStrokes = 0
                                                    drawingActive = false
                                                    drawingPaused = false
                                                    currentColorIndex = -1
                                                    completedColors = 0
                                                } else {
                                                    mode = item
                                                    subMode = defaultSubMode(item)
                                                    strokePlan = null
                                                    VyroxDrawingSession.setPlan(null, item)
                                                    VyroxDrawingSession.clearSavedPlan(context)
                                                    completedStrokes = 0
                                                    drawingActive = false
                                                    drawingPaused = false
                                                    currentColorIndex = if (item in setOf("COLOR", "COLOR-QUANTIZATION") && ColorPalette.isLoaded) 0 else -1
                                                    completedColors = 0
                                                }
                                            }
                                        }
                                        repeat(2 - rowModes.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                if (mode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")) {
                                    Text(
                                        if (ColorPalette.isLoaded) (if (mode == "12-SHADE") "12 GREYSCALE PENS READY · FIRST 12 PALETTE SLOTS" else if (mode == "COLOR-QUANTIZATION") "120 / 120 SWATCHES · 6-BIT RGB QUANTIZATION ACTIVE" else "120 / 120 SWATCHES LOADED · ORIGINAL COLOUR SYSTEM")
                                        else "LOAD THE ORIGINAL 120-COLOUR PALETTE FIRST.",
                                        color = if (ColorPalette.isLoaded) Cyan else Muted, fontSize = 9.sp
                                    )
                                    if (ColorPalette.isLoaded) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(Modifier.size(24.dp).background(
                                                Color(ColorPalette.swatchAt(0) ?: android.graphics.Color.BLACK),
                                                RoundedCornerShape(3.dp)
                                            ).border(1.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(3.dp)))
                                            Text("SLOT 1 · BLACK · " + (ColorPalette.hexAt(0) ?: "#000000"),
                                                color = MaterialTheme.colorScheme.onSurface, fontSize = 9.sp,
                                                modifier = Modifier.weight(1f))
                                            SmallButton(if (showPaletteColors) "HIDE COLORS" else "SHOW COLORS") {
                                                showPaletteColors = !showPaletteColors
                                            }
                                        }
                                        if (showPaletteColors) {
                                            val visibleSlots = if (mode == "12-SHADE") 12 else 120
                                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                (0 until visibleSlots).chunked(10).forEach { slots ->
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        slots.forEach { slot ->
                                                            val swatch = Color(ColorPalette.swatchAt(slot) ?: android.graphics.Color.BLACK)
                                                            val isSelected = selectedPalettePreviewIndex == slot
                                                            val rawSwatch = ColorPalette.swatchAt(slot) ?: android.graphics.Color.BLACK
                                                            val brightness = (android.graphics.Color.red(rawSwatch) * 299 +
                                                                android.graphics.Color.green(rawSwatch) * 587 +
                                                                android.graphics.Color.blue(rawSwatch) * 114) / 1000
                                                            val markerColor = if (brightness > 140) Color.Black else Color.White
                                                            Box(
                                                                Modifier.weight(1f).aspectRatio(1f)
                                                                    .clip(RoundedCornerShape(3.dp))
                                                                    .background(swatch)
                                                                    .border(
                                                                        if (isSelected) 2.dp else 1.dp,
                                                                        if (isSelected) markerColor else MaterialTheme.colorScheme.outline.copy(alpha = .45f),
                                                                        RoundedCornerShape(3.dp)
                                                                    )
                                                                    .clickable { selectedPalettePreviewIndex = slot },
                                                                contentAlignment = Alignment.TopEnd
                                                            ) {
                                                                if (isSelected) {
                                                                    Text("✓", color = markerColor, fontSize = 8.sp,
                                                                        fontWeight = FontWeight.Black,
                                                                        modifier = Modifier.padding(end = 1.dp, top = 0.dp))
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                Text(
                                                    "SELECTED · " + (selectedPalettePreviewIndex + 1) + " · " +
                                                        (ColorPalette.colorNameAt(selectedPalettePreviewIndex) ?: "COLOUR") + " · " +
                                                        (ColorPalette.hexAt(selectedPalettePreviewIndex) ?: ""),
                                                    color = Cyan, fontSize = 8.sp, fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            }
                            if (page == "DRAWING" && !showAdjustments && mode.isNotBlank()) {
                                PanelCard("STYLE PRESET", "PRESETS FOR $mode") {
                                    subModesFor(mode).chunked(2).forEach { styleRow ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            styleRow.forEach { style ->
                                                ModeChip(style, subMode == style, Modifier.weight(1f)) {
                                                    subMode = if (subMode == style) "" else style
                                                    strokePlan = null
                                                    VyroxDrawingSession.setPlan(null, mode)
                                                    VyroxDrawingSession.clearSavedPlan(context)
                                                    completedStrokes = 0
                                                    drawingActive = false
                                                    drawingPaused = false
                                                }
                                            }
                                            repeat(2 - styleRow.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                            if (page == "DRAWING_VIEW" && mode.isNotBlank() && strokePlan != null) {
                                PanelCard("LIVE DRAWING STUDIO", "VISUAL PREVIEW · DOES NOT EXECUTE DRAWING") {
                                    if (studioPreviewVisible) {
                                        val studioPlan = strokePlan
                                        val total = studioPlan?.strokes?.size ?: 0
                                        val currentStroke = studioPlan?.strokes?.getOrNull(
                                            (studioProgress - 1).coerceAtLeast(0)
                                        )
                                        val currentColor = currentStroke?.color ?: android.graphics.Color.WHITE
                                        val nextColor = studioPlan?.strokes?.let { strokes ->
                                            var upcoming = currentColor
                                            for (index in studioProgress.coerceAtMost(total) until strokes.size) {
                                                if (strokes[index].color != currentColor) {
                                                    upcoming = strokes[index].color
                                                    break
                                                }
                                            }
                                            upcoming
                                        } ?: currentColor
                                        val studioColorSequence = remember(studioPlan) {
                                            val sequence = mutableListOf<Int>()
                                            studioPlan?.strokes?.forEach { stroke ->
                                                if (sequence.lastOrNull() != stroke.color) sequence.add(stroke.color)
                                            }
                                            sequence
                                        }
                                        val activeColorStep = studioColorSequence.indexOf(currentColor)
                                        VyroxStrokeCanvas(
                                            plan = studioPlan,
                                            completed = studioProgress,
                                            modifier = Modifier.fillMaxWidth().height(190.dp)
                                                .border(1.dp, Cyan.copy(alpha = .5f), RoundedCornerShape(7.dp))
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.size(22.dp).background(Color(currentColor), RoundedCornerShape(3.dp))
                                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)))
                                            Text("CURRENT", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                            Box(Modifier.size(22.dp).background(Color(nextColor), RoundedCornerShape(3.dp))
                                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)))
                                            Text("NEXT", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.weight(1f))
                                            Text("$studioProgress / $total", color = Cyan, fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold)
                                        }
                                        LinearProgressIndicator(
                                            progress = { if (total == 0) 0f else studioProgress.toFloat() / total },
                                            modifier = Modifier.fillMaxWidth().height(4.dp)
                                        )
                                        Text("COLOUR ORDER · ${studioColorSequence.size} STEPS",
                                            color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                        Row(
                                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            studioColorSequence.forEachIndexed { index, colour ->
                                                val active = index == activeColorStep
                                                Column(
                                                    Modifier.width(34.dp).border(
                                                        if (active) 1.5.dp else 1.dp,
                                                        if (active) Cyan else MaterialTheme.colorScheme.outline.copy(alpha = .35f),
                                                        RoundedCornerShape(4.dp)
                                                    ).padding(3.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Box(Modifier.fillMaxWidth().height(17.dp)
                                                        .background(Color(colour), RoundedCornerShape(2.dp)))
                                                    Text("${index + 1}", color = if (active) Cyan else Muted,
                                                        fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            SmallButton(if (studioPlaying) "PLAYING" else "START",
                                                enabled = !studioPlaying && total > 0,
                                                modifier = Modifier.weight(1f)) {
                                                if (studioProgress >= total) studioProgress = 0
                                                studioPlaying = true
                                            }
                                            SmallButton("PAUSE", enabled = studioPlaying,
                                                modifier = Modifier.weight(1f)) { studioPlaying = false }
                                            SmallButton("RESTART", enabled = total > 0,
                                                modifier = Modifier.weight(1f)) {
                                                studioPlaying = false
                                                studioProgress = 0
                                            }
                                        }
                                    }
                                }
                            }
                            if (page == "DRAWING" && imageUri != null) {
                                PanelCard(
                                    "IMAGE EDITING",
                                    if (showAdjustments) "SELECT A TOOL · CONTROL OPENS BELOW" else "EDIT TOOLS OFF · TURN ON TO ADJUST",
                                    trailing = {
                                        SmallButton(if (showAdjustments) "EDIT TOOLS OFF" else "EDIT TOOLS ON",
                                            enabled = !drawingActive && !processing) {
                                            showAdjustments = !showAdjustments
                                            selectedAdjustment = null
                                        }
                                    }
                                ) {
                                    if (showAdjustments) {
                                    val tools = listOf("DETAIL", "BRIGHTNESS", "CONTRAST", "ROTATE 90°", "FLIP H", "FLIP V", "SHARPEN", "INVERT", "CENTER CROP")
                                    tools.chunked(3).forEach { toolRow ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            toolRow.forEach { tool ->
                                                ModeChip(tool, selectedAdjustment == tool, Modifier.weight(1f)) {
                                                    if (tool == "ROTATE 90°" || tool == "FLIP H" || tool == "FLIP V" || tool == "INVERT") {
                                                        if (imageUri == null || drawingActive) VyroxNoticeBus.show("Select an image and stop drawing first")
                                                        else when (tool) {
                                                            "ROTATE 90°" -> rotationDegrees = (rotationDegrees + 90) % 360
                                                            "FLIP H" -> flipHorizontal = !flipHorizontal
                                                            "FLIP V" -> flipVertical = !flipVertical
                                                            "INVERT" -> invertImage = !invertImage
                                                        }
                                                    } else selectedAdjustment = if (selectedAdjustment == tool) null else tool
                                                }
                                            }
                                            repeat(3 - toolRow.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                    when (selectedAdjustment) {
                                        "DETAIL" -> {
                                            Text("DETAIL · " + detailLevel.toInt() + "%", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Slider(value = detailLevel, onValueChange = { detailLevel = it }, valueRange = 0f..100f,
                                                enabled = imageUri != null && !drawingActive && !processing && mode !in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE"))
                                        }
                                        "BRIGHTNESS" -> {
                                            Text("BRIGHTNESS · " + brightness.toInt(), color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -100f..100f, enabled = imageUri != null && !drawingActive && !processing)
                                        }
                                        "CONTRAST" -> {
                                            Text("CONTRAST · " + "%.2f".format(contrast), color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.5f..2f, enabled = imageUri != null && !drawingActive && !processing)
                                        }
                                        "SHARPEN" -> {
                                            Text("SHARPEN · " + "%.1f".format(sharpenAmount), color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Slider(value = sharpenAmount, onValueChange = { sharpenAmount = it }, valueRange = 0f..2f, enabled = imageUri != null && !drawingActive && !processing)
                                        }
                                        "CENTER CROP" -> {
                                            Text("CENTER CROP INSET · " + cropInsetPercent + "%", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Slider(value = cropInsetPercent.toFloat(), onValueChange = { cropInsetPercent = it.toInt() }, valueRange = 0f..20f, steps = 19, enabled = imageUri != null && !drawingActive && !processing)
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        SmallButton("RESET ADJUSTMENTS", enabled = imageUri != null && !drawingActive && !processing) {
                                            detailLevel = 70f; brightness = 0f; contrast = 1f
                                            rotationDegrees = 0; flipHorizontal = false; flipVertical = false
                                            cropInsetPercent = 0; invertImage = false; sharpenAmount = 0f
                                            selectedAdjustment = null
                                        }
                                    }
                                    }
                                }
                            }
                            if (page == "SETTINGS") {
                                PanelCard("DRAWING SPEED", "SET THE DEFAULT BATCH RATE") {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text("PRECISE", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        Text("${drawingSpeed.toInt()} / 15", color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 18.sp, fontWeight = FontWeight.Black)
                                        Text("FAST", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Slider(
                                        value = drawingSpeed,
                                        onValueChange = {
                                            drawingSpeed = VyroxDrawingSpeed.normalize(it)
                                            drawingPrefs.edit().putFloat("default_speed", drawingSpeed).apply()
                                            VyroxDrawingSession.updateMasterSpeed(drawingSpeed)
                                        },
                                        valueRange = 1f..15f,
                                        steps = 13,
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color(0xFFBFC7D0),
                                            activeTrackColor = Color(0xFFBFC7D0),
                                            inactiveTrackColor = Color(0xFF303943),
                                            activeTickColor = Color(0xFFBFC7D0),
                                            inactiveTickColor = Color(0xFF65717D)
                                        )
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        VyroxDrawingSpeed.PRESETS.forEach { (label, value) ->
                                            val selected = kotlin.math.abs(drawingSpeed - value) < .01f
                                            OutlinedButton(
                                                onClick = {
                                                    // Tapping the active preset clears its preset selection
                                                    // and leaves a valid in-between speed on the slider.
                                                    drawingSpeed = if (selected) {
                                                        if (value == VyroxDrawingSpeed.MAX) value - 1f else value + 1f
                                                    } else value
                                                    drawingPrefs.edit().putFloat("default_speed", drawingSpeed).apply()
                                                    VyroxDrawingSession.updateMasterSpeed(drawingSpeed)
                                                },
                                                modifier = Modifier.weight(1f).height(34.dp),
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                                border = androidx.compose.foundation.BorderStroke(1.dp,
                                                    if (selected) Color(0xFFBFC7D0) else Color(0xFF46515D)),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = if (selected) Color(0xFFBFC7D0) else Muted
                                                ),
                                                shape = RoundedCornerShape(4.dp)
                                            ) { Text(label, fontSize = 8.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                                PanelCard("SYSTEM STATUS", "LIVE DEVICE AND ENGINE STATE") {
                                    val overlayAllowed = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)
                                    val engineState = when {
                                        processing -> "PROCESSING"
                                        strokePlan != null -> "STROKE PLAN READY"
                                        imageUri != null -> "IMAGE LOADED · PREVIEW PENDING"
                                        else -> "WAITING FOR IMAGE"
                                    }
                                    val connectionState = if (accessibilityEnabled && overlayAllowed) "ACCESSIBILITY + OVERLAY AVAILABLE"
                                        else if (!accessibilityEnabled) "ACCESSIBILITY NOT ENABLED" else "OVERLAY NOT ALLOWED"
                                    listOf(
                                        "ENGINE STATUS" to engineState,
                                        "CONNECTION STATUS" to connectionState,
                                        "LAST OPERATION" to (events.lastOrNull() ?: "No operation yet"),
                                        "PROCESSING STATUS" to if (processing) "RUNNING" else "IDLE"
                                    ).forEach { (label, value) ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                            Text(value, color = if (value.contains("NOT ENABLED") || value.contains("NOT ALLOWED")) Color(0xFF929DA8) else Cyan,
                                                fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                        }
                                    }
                                }
                            }


                        }
                }
            }
            if (showSaveProjectDialog) {
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { showSaveProjectDialog = false },
                    title = { Text("Save drawing project") },
                    text = { OutlinedTextField(value = projectName, onValueChange = { projectName = it }, label = { Text("Project name") }, singleLine = true) },
                    confirmButton = {
                        TextButton(onClick = {
                            val source = imageUri
                            if (source != null) {
                                val result = runCatching { VyroxProjectStore.save(context, source, projectName, mode, subMode,
                                    detailLevel, brightness.toInt(), contrast, rotationDegrees, flipHorizontal, flipVertical, cropInsetPercent, invertImage, sharpenAmount) }
                                if (result.isSuccess) {
                                    savedProjects = VyroxProjectStore.list(context)
                                    VyroxNoticeBus.show("Project saved on this device")
                                } else VyroxNoticeBus.show(result.exceptionOrNull()?.message ?: "Save failed")
                            }
                            showSaveProjectDialog = false
                        }) { Text("SAVE") }
                    },
                    dismissButton = { TextButton(onClick = { showSaveProjectDialog = false }) { Text("CANCEL") } }
                )
            }
            if (renameTarget != null) {
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { renameTarget = null },
                    title = { Text("Rename project") },
                    text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it.take(64) }, label = { Text("Project name") }, singleLine = true) },
                    confirmButton = {
                        TextButton(onClick = {
                            val result = runCatching {
                                renameTarget?.let { VyroxProjectStore.rename(context, it, renameValue) }
                            }
                            result.onSuccess {
                                savedProjects = VyroxProjectStore.list(context)
                                renameTarget = null
                            }.onFailure {
                                VyroxNoticeBus.show(it.message ?: "Could not rename project")
                            }
                        }) { Text("SAVE") }
                    },
                    dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("CANCEL") } }
                )
            }
            if (showProjectsDialog) {
                val filteredProjects = savedProjects
                    .filter { it.name.contains(projectSearch, ignoreCase = true) || it.mode.contains(projectSearch, ignoreCase = true) }
                    .let { items -> when (projectSort) {
                        "Name" -> items.sortedBy { it.name.lowercase() }
                        "Oldest" -> items.sortedBy { it.savedAt }
                        else -> items.sortedByDescending { it.savedAt }
                    } }
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { showProjectsDialog = false },
                    title = { Text("Saved projects") },
                    text = {
                        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = projectSearch, onValueChange = { projectSearch = it }, label = { Text("Search projects") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Newest", "Oldest", "Name").forEach { option ->
                                    FilterChip(selected = projectSortSelection == option, onClick = {
                                        projectSortSelection = if (projectSortSelection == option) null else option
                                        projectSort = projectSortSelection ?: "Newest"
                                    }, label = { Text(option) })
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("List", "Grid").forEach { option ->
                                    FilterChip(selected = projectLayoutSelection == option, onClick = {
                                        projectLayoutSelection = if (projectLayoutSelection == option) null else option
                                        projectLayout = projectLayoutSelection ?: "List"
                                    }, label = { Text("$option view") })
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                TextButton(onClick = { selectedProjectIds = filteredProjects.map { it.id }.toSet() }) { Text("SELECT ALL") }
                                TextButton(onClick = { selectedProjectIds = emptySet() }) { Text("CLEAR") }
                                TextButton(onClick = { confirmDeleteSelectedProjects = true }, enabled = selectedProjectIds.isNotEmpty()) {
                                    Text("DELETE SELECTED", color = Color(0xFF929DA8))
                                }
                                TextButton(onClick = { confirmDeleteAllProjects = true }, enabled = savedProjects.isNotEmpty()) { Text("DELETE ALL", color = Color(0xFF929DA8)) }
                            }
                            if (filteredProjects.isEmpty()) Text(if (savedProjects.isEmpty()) "No saved projects yet." else "No projects match your search.", color = Muted)
                            if (projectLayout == "Grid") {
                                filteredProjects.chunked(2).forEach { rowProjects ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowProjects.forEach { project ->
                                            Column(Modifier.weight(1f).background(Panel, RoundedCornerShape(5.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Checkbox(checked = project.id in selectedProjectIds, onCheckedChange = { checked -> selectedProjectIds = if (checked) selectedProjectIds + project.id else selectedProjectIds - project.id })
                                                ProjectThumbnail(
                                                    imagePath = project.imagePath,
                                                    modifier = Modifier.fillMaxWidth().height(82.dp),
                                                    sampleSize = 8
                                                )
                                                Text(project.name, fontWeight = FontWeight.Bold, maxLines = 1, fontSize = 12.sp)
                                                Text(project.mode, color = Muted, fontSize = 10.sp)
                                                TextButton(onClick = {
                                                    openSavedProject(project)
                                                }) { Text("OPEN") }
                                                ProjectActionsMenu(
                                                    expanded = projectMenuTargetId == project.id,
                                                    onOpen = { projectMenuTargetId = project.id },
                                                    onDismiss = { projectMenuTargetId = null },
                                                    onRename = { projectMenuTargetId = null; renameTarget = project; renameValue = project.name },
                                                    onDuplicate = {
                                                        projectMenuTargetId = null
                                                        runCatching { VyroxProjectStore.duplicate(context, project) }
                                                            .onSuccess {
                                                                savedProjects = VyroxProjectStore.list(context)
                                                                VyroxNoticeBus.show("Project duplicated")
                                                            }
                                                            .onFailure { VyroxNoticeBus.show(it.message ?: "Could not duplicate project") }
                                                    },
                                                    onExport = {
                                                        projectMenuTargetId = null
                                                        runCatching {
                                                            exportTarget = project
                                                            projectExportLauncher.launch(project.name.replace(Regex("[^A-Za-z0-9._-]"), "_") + savedProjectImageExtension(project.imagePath))
                                                        }.onFailure {
                                                            exportTarget = null
                                                            VyroxNoticeBus.show(it.message ?: "Could not export project")
                                                        }
                                                    },
                                                    onDelete = { projectMenuTargetId = null; deleteProjectTarget = project }
                                                )
                                            }
                                        }
                                        if (rowProjects.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                filteredProjects.forEach { project ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = project.id in selectedProjectIds, onCheckedChange = { checked -> selectedProjectIds = if (checked) selectedProjectIds + project.id else selectedProjectIds - project.id })
                                        ProjectThumbnail(
                                            imagePath = project.imagePath,
                                            modifier = Modifier.size(52.dp),
                                            sampleSize = 12
                                        )
                                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                            Text(project.name, fontWeight = FontWeight.Bold)
                                            Text("${project.mode} · ${java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(project.savedAt))}", fontSize = 10.sp, color = Muted)
                                        }
                                        TextButton(onClick = {
                                            openSavedProject(project)
                                        }) { Text("OPEN") }
                                        ProjectActionsMenu(
                                            expanded = projectMenuTargetId == project.id,
                                            onOpen = { projectMenuTargetId = project.id },
                                            onDismiss = { projectMenuTargetId = null },
                                            onRename = { projectMenuTargetId = null; renameTarget = project; renameValue = project.name },
                                            onDuplicate = {
                                                projectMenuTargetId = null
                                                runCatching { VyroxProjectStore.duplicate(context, project) }
                                                    .onSuccess {
                                                        savedProjects = VyroxProjectStore.list(context)
                                                        VyroxNoticeBus.show("Project duplicated")
                                                    }
                                                    .onFailure { VyroxNoticeBus.show(it.message ?: "Could not duplicate project") }
                                            },
                                            onExport = {
                                                projectMenuTargetId = null
                                                runCatching {
                                                    exportTarget = project
                                                    projectExportLauncher.launch(project.name.replace(Regex("[^A-Za-z0-9._-]"), "_") + savedProjectImageExtension(project.imagePath))
                                                }.onFailure {
                                                    exportTarget = null
                                                    VyroxNoticeBus.show(it.message ?: "Could not export project")
                                                }
                                            },
                                            onDelete = { projectMenuTargetId = null; deleteProjectTarget = project }
                                        )
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showProjectsDialog = false }) { Text("CLOSE") } }
                )
            }
            if (confirmDeleteSelectedProjects) {
                val selectedCount = savedProjects.count { it.id in selectedProjectIds }
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { confirmDeleteSelectedProjects = false },
                    title = { Text("Delete selected projects?") },
                    text = { Text("This permanently removes $selectedCount selected project(s) and their saved images from this device.") },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching {
                                VyroxProjectStore.deleteMany(context, selectedProjectIds)
                            }.onSuccess {
                                savedProjects = VyroxProjectStore.list(context)
                                selectedProjectIds = emptySet()
                                confirmDeleteSelectedProjects = false
                            }.onFailure {
                                savedProjects = VyroxProjectStore.list(context)
                                VyroxNoticeBus.show(it.message ?: "Could not delete all selected projects")
                            }
                        }) { Text("DELETE SELECTED", color = Color(0xFF929DA8)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmDeleteSelectedProjects = false }) { Text("CANCEL") }
                    }
                )
            }
            if (deleteProjectTarget != null) {
                val target = deleteProjectTarget
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { deleteProjectTarget = null },
                    title = { Text("Delete project?") },
                    text = { Text("“${target?.name.orEmpty()}” and its saved image will be permanently removed from this device.") },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching {
                                target?.let { VyroxProjectStore.delete(context, it) }
                            }.onSuccess {
                                savedProjects = VyroxProjectStore.list(context)
                                selectedProjectIds = selectedProjectIds - (target?.id ?: "")
                                deleteProjectTarget = null
                            }.onFailure {
                                VyroxNoticeBus.show(it.message ?: "Could not delete project")
                            }
                        }) { Text("DELETE", color = Color(0xFF929DA8)) }
                    },
                    dismissButton = { TextButton(onClick = { deleteProjectTarget = null }) { Text("CANCEL") } }
                )
            }
            if (confirmDeleteAllProjects) {
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { confirmDeleteAllProjects = false },
                    title = { Text("Delete every project?") },
                    text = { Text("This permanently removes all saved project images from this device.") },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching { VyroxProjectStore.deleteAll(context) }
                            .onSuccess {
                                savedProjects = emptyList()
                                selectedProjectIds = emptySet()
                                confirmDeleteAllProjects = false
                            }.onFailure {
                                savedProjects = VyroxProjectStore.list(context)
                                VyroxNoticeBus.show(it.message ?: "Could not delete projects")
                            }
                        }) { Text("DELETE ALL", color = Color(0xFF929DA8)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmDeleteAllProjects = false }) { Text("CANCEL") } }
                )
            }
        }
    }
}

@Composable
private fun uiAccent(label: String): Color {
    val value = label.uppercase()
    return when {
        listOf("DELETE", "REMOVE", "CLEAR ALL", "STOP", "EXIT", "CANCEL").any { value.contains(it) } -> Color(0xFFE36B73)
        listOf("RESTART", "RESET", "PAUSE").any { value.contains(it) } -> Color(0xFFE2A95C)
        listOf("START", "RESUME", "SAVE", "APPLY", "ENABLE", "ALLOW").any { value.contains(it) } -> Color(0xFF62C995)
        listOf("EXPORT", "SHARE").any { value.contains(it) } -> Color(0xFF6FA9E8)
        listOf("OPEN", "PREVIEW", "STUDIO", "PROJECT").any { value.contains(it) } -> Color(0xFFAD91E8)
        listOf("NEXT", "PREVIOUS", "MOVE", "QUEUE").any { value.contains(it) } -> Color(0xFF71B8D8)
        listOf("IMAGE", "PHOTO", "SELECT", "ADD", "CHANGE").any { value.contains(it) } -> Color(0xFF65C4C8)
        listOf("SHOW COLORS", "HIDE COLORS", "COLOR").any { value.contains(it) } -> Color(0xFFE0BD68)
        listOf("OUTLINE").any { value.contains(it) } -> Color(0xFFB7C6D8)
        listOf("SHADING", "DITHER").any { value.contains(it) } -> Color(0xFF9C9FE5)
        listOf("SKETCH").any { value.contains(it) } -> Color(0xFFB5A18C)
        listOf("COMIC").any { value.contains(it) } -> Color(0xFFE58D63)
        listOf("PIXEL").any { value.contains(it) } -> Color(0xFF7FCB9C)
        listOf("BRIGHTNESS", "CONTRAST").any { value.contains(it) } -> Color(0xFFE0BD68)
        listOf("ROTATE", "FLIP", "CROP").any { value.contains(it) } -> Color(0xFF71B8D8)
        listOf("DETAIL", "SHARPEN", "INVERT").any { value.contains(it) } -> Color(0xFFAD91E8)
        else -> MaterialTheme.colorScheme.primary
    }
}
private fun uiGlyph(label: String): String {
    val value = label.uppercase()
    return when {
        listOf("DELETE", "REMOVE", "CLEAR ALL", "STOP", "EXIT", "CANCEL", "CLOSE STUDIO").any { value.contains(it) } -> "×"
        listOf("OPEN STUDIO").any { value.contains(it) } -> "▣"
        listOf("PREVIEW").any { value.contains(it) } -> "◉"
        listOf("RESTART", "RESET").any { value.contains(it) } -> "↺"
        listOf("START", "RESUME").any { value.contains(it) } -> "▶"
        listOf("PAUSE").any { value.contains(it) } -> "Ⅱ"
        listOf("SAVE", "PROJECT").any { value.contains(it) } -> "▣"
        listOf("EXPORT", "SHARE").any { value.contains(it) } -> "⇧"
        listOf("NEXT", "MOVE RIGHT").any { value.contains(it) } -> "→"
        listOf("PREVIOUS", "MOVE LEFT").any { value.contains(it) } -> "←"
        listOf("MOVE UP").any { value.contains(it) } -> "↑"
        listOf("MOVE DOWN").any { value.contains(it) } -> "↓"
        listOf("MOVE").any { value.contains(it) } -> "↕"
        listOf("IMAGE", "PHOTO", "SELECT", "ADD", "CHANGE").any { value.contains(it) } -> "▧"
        listOf("OUTLINE").any { value.contains(it) } -> "◇"
        listOf("COLOR").any { value.contains(it) } -> "◉"
        listOf("SHADING").any { value.contains(it) } -> "◐"
        listOf("SKETCH").any { value.contains(it) } -> "✎"
        listOf("COMIC").any { value.contains(it) } -> "▤"
        listOf("PIXEL").any { value.contains(it) } -> "▦"
        listOf("DITHER").any { value.contains(it) } -> "⠿"
        listOf("BRIGHTNESS").any { value.contains(it) } -> "☼"
        listOf("CONTRAST").any { value.contains(it) } -> "◑"
        listOf("ROTATE").any { value.contains(it) } -> "⟳"
        listOf("FLIP").any { value.contains(it) } -> "⇋"
        listOf("DETAIL", "SHARPEN").any { value.contains(it) } -> "✧"
        listOf("INVERT").any { value.contains(it) } -> "◒"
        listOf("CROP").any { value.contains(it) } -> "⌗"
        else -> "✦"
    }
}
@Composable
private fun PanelCard(
    title: String,
    subtitle: String,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val cardAlpha by animateFloatAsState(
        if (entered) 1f else 0f,
        tween(vyroxMotionDuration(context, 240), easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "panelFadeUpAlpha"
    )
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth()
        .graphicsLayer { alpha = cardAlpha; translationY = (1f - cardAlpha) * 12.dp.toPx() }
        .shadow(9.dp, RoundedCornerShape(7.dp), ambientColor = VyroxDesign.AmbientCyan, spotColor = VyroxDesign.AmbientBlue)
        .background(VyroxDesign.GlassBrush, RoundedCornerShape(7.dp))
        .border(1.dp, accent.copy(alpha = .48f), RoundedCornerShape(7.dp))
        .animateContentSize()
        .padding(VyroxDesign.SPACE_2.dp),
        verticalArrangement = Arrangement.spacedBy(VyroxDesign.SPACE_1.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(29.dp).background(accent.copy(alpha = .13f), RoundedCornerShape(9.dp))
                .border(1.dp, accent.copy(alpha = .55f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Text(uiGlyph(title), color = accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, color = accent, fontSize = VyroxDesign.TYPE_CONTROL.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .6.sp)
                if (subtitle.isNotBlank()) Text(subtitle, color = Muted, fontSize = VyroxDesign.TYPE_BODY.sp)
            }
            trailing?.invoke(this)
        }
        content()
    }
}
@Composable
private fun ShimmerLoadingBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val motionDuration = vyroxMotionDuration(context, 1050)
    val shift = if (motionDuration > 0) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "loadingShimmer")
        transition.animateFloat(
            initialValue = -1f, targetValue = 2f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(tween(motionDuration)),
            label = "loadingShimmerShift"
        ).value
    } else 0f
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (motionDuration > 0) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.5.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Box(Modifier.size(13.dp).border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
        }
        Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (motionDuration > 0) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(.32f)
                    .graphicsLayer { translationX = size.width * shift * 3f }
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.primary.copy(alpha = .8f), Color.Transparent))))
            } else {
                Box(Modifier.fillMaxHeight().fillMaxWidth(.38f).background(MaterialTheme.colorScheme.primary.copy(alpha = .65f)))
            }
        }
    }
}

@Composable
private fun NeonButton(text: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val accent = uiAccent(text)
    val pressScale by animateFloatAsState(if (pressed) .97f else 1f, tween(vyroxMotionDuration(LocalContext.current, 140)), label = "buttonPressScale")
    val fill by animateColorAsState(if (pressed) accent.copy(alpha = .96f) else accent.copy(alpha = .88f), tween(vyroxMotionDuration(LocalContext.current, 160)), label = "buttonFill")
    val shineAlpha by animateFloatAsState(if (pressed) .32f else 0f, tween(vyroxMotionDuration(LocalContext.current, 180)), label = "metallicShine")
    Box(Modifier.fillMaxWidth().height(44.dp).graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        .shadow(if (pressed) 12.dp else 4.dp, RoundedCornerShape(6.dp), ambientColor = accent, spotColor = accent)
        .border(if (pressed) 2.dp else 1.dp, accent, RoundedCornerShape(6.dp))
        .background(fill, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shineAlpha }
            .background(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .7f), Color.Transparent))))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(uiGlyph(text), color = Color(0xFF171C22), fontSize = 16.sp, fontWeight = FontWeight.Black)
            Text(text, color = Color(0xFF171C22), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = .55.sp, maxLines = 1)
        }
    }
}
@Composable
private fun ModeChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = uiAccent(text)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) .965f else 1f,
        tween(vyroxMotionDuration(LocalContext.current, 125)),
        label = "modeChipPress"
    )
    val selectedFill by animateFloatAsState(
        if (selected) .12f else 0f,
        tween(vyroxMotionDuration(LocalContext.current, 180)),
        label = "modeChipSelection"
    )
    // Compact press feedback keeps the drawing-mode grid responsive without
    // adding heavy effects or changing the selected drawing palette.
    Column(modifier.heightIn(min = 40.dp).graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        .border(if (selected) 1.6.dp else 1.dp,
            accent.copy(alpha = if (selected) 1f else .42f), RoundedCornerShape(6.dp))
        .background(
            if (selected) accent.copy(alpha = selectedFill) else MaterialTheme.colorScheme.surfaceVariant,
            RoundedCornerShape(6.dp)
        )
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(uiGlyph(text), color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(text, color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
            fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 2, lineHeight = 10.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
@Composable
private fun SmallButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val accent = uiAccent(text)
    val pressScale by animateFloatAsState(
        if (pressed && enabled) .975f else 1f,
        tween(vyroxMotionDuration(LocalContext.current, 120)),
        label = "smallButtonPress"
    )
    val shineAlpha by animateFloatAsState(
        if (pressed && enabled) .22f else 0f,
        tween(vyroxMotionDuration(LocalContext.current, 170)),
        label = "smallButtonMetallicShine"
    )
    Box(modifier.heightIn(min = 37.dp).graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        .shadow(if (pressed && enabled) 5.dp else 0.dp, RoundedCornerShape(5.dp), ambientColor = accent, spotColor = accent)
        .border(if (pressed && enabled) 1.5.dp else 1.dp, accent.copy(alpha = if (enabled) .78f else .22f), RoundedCornerShape(5.dp))
        .background(if (pressed && enabled) accent.copy(alpha = .14f) else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(5.dp))
        .clip(RoundedCornerShape(5.dp))
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = shineAlpha }
            .background(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .55f), Color.Transparent))))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(uiGlyph(text), color = if (enabled) accent else Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(text, color = if (enabled) Color(0xFFE0E5EA) else Muted, fontSize = 8.sp,
                fontWeight = FontWeight.Bold, letterSpacing = .1.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ProjectThumbnail(
    imagePath: String,
    modifier: Modifier = Modifier,
    sampleSize: Int
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = imagePath, key2 = sampleSize) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(
                imagePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            )
        }
    }
    DisposableEffect(bitmap) {
        onDispose {
            bitmap?.takeUnless { it.isRecycled }?.recycle()
        }
    }
    if (bitmap != null && !bitmap!!.isRecycled) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Saved project thumbnail",
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = modifier.background(Panel, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("NO PREVIEW", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
private fun ProjectActionsMenu(
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    Box {
        TextButton(onClick = onOpen) {
            Text("⋮", color = Neon, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
            DropdownMenuItem(text = { Text("Rename") }, onClick = onRename)
            DropdownMenuItem(text = { Text("Duplicate") }, onClick = onDuplicate)
            DropdownMenuItem(text = { Text("Export") }, onClick = onExport)
            DropdownMenuItem(text = { Text("Delete", color = Color(0xFF929DA8)) }, onClick = onDelete)
        }
    }
}

@Composable
private fun vyroxDialogEntranceModifier(): Modifier {
    val context = LocalContext.current
    val duration = vyroxMotionDuration(context, 220)
    val scale = remember(duration) {
        androidx.compose.animation.core.Animatable(if (duration == 0) 1f else .92f)
    }
    LaunchedEffect(scale) {
        if (duration > 0) {
            scale.animateTo(
                1f,
                animationSpec = tween(duration, easing = androidx.compose.animation.core.FastOutSlowInEasing)
            )
        }
    }
    return Modifier.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        alpha = if (duration == 0) 1f else ((scale.value - .92f) / .08f).coerceIn(0f, 1f)
    }
}


                        }
                }
            }
            if (showSaveProjectDialog) {
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { showSaveProjectDialog = false },
                    title = { Text("Save drawing project") },
                    text = { OutlinedTextField(value = projectName, onValueChange = { projectName = it }, label = { Text("Project name") }, singleLine = true) },
                    confirmButton = {
                        TextButton(onClick = {
                            val source = imageUri
                            if (source != null) {
                                val result = runCatching { VyroxProjectStore.save(context, source, projectName, mode, subMode,
                                    detailLevel, brightness.toInt(), contrast, rotationDegrees, flipHorizontal, flipVertical, cropInsetPercent, invertImage, sharpenAmount) }
                                if (result.isSuccess) {
                                    savedProjects = VyroxProjectStore.list(context)
                                    VyroxNoticeBus.show("Project saved on this device")
                                } else VyroxNoticeBus.show(result.exceptionOrNull()?.message ?: "Save failed")
                            }
                            showSaveProjectDialog = false
                        }) { Text("SAVE") }
                    },
                    dismissButton = { TextButton(onClick = { showSaveProjectDialog = false }) { Text("CANCEL") } }
                )
            }
            if (renameTarget != null) {
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { renameTarget = null },
                    title = { Text("Rename project") },
                    text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it.take(64) }, label = { Text("Project name") }, singleLine = true) },
                    confirmButton = {
                        TextButton(onClick = {
                            val result = runCatching {
                                renameTarget?.let { VyroxProjectStore.rename(context, it, renameValue) }
                            }
                            result.onSuccess {
                                savedProjects = VyroxProjectStore.list(context)
                                renameTarget = null
                            }.onFailure {
                                VyroxNoticeBus.show(it.message ?: "Could not rename project")
                            }
                        }) { Text("SAVE") }
                    },
                    dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("CANCEL") } }
                )
            }
            if (showProjectsDialog) {
                val filteredProjects = savedProjects
                    .filter { it.name.contains(projectSearch, ignoreCase = true) || it.mode.contains(projectSearch, ignoreCase = true) }
                    .let { items -> when (projectSort) {
                        "Name" -> items.sortedBy { it.name.lowercase() }
                        "Oldest" -> items.sortedBy { it.savedAt }
                        else -> items.sortedByDescending { it.savedAt }
                    } }
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { showProjectsDialog = false },
                    title = { Text("Saved projects") },
                    text = {
                        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = projectSearch, onValueChange = { projectSearch = it }, label = { Text("Search projects") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("Newest", "Oldest", "Name").forEach { option ->
                                    FilterChip(selected = projectSortSelection == option, onClick = {
                                        projectSortSelection = if (projectSortSelection == option) null else option
                                        projectSort = projectSortSelection ?: "Newest"
                                    }, label = { Text(option) })
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("List", "Grid").forEach { option ->
                                    FilterChip(selected = projectLayoutSelection == option, onClick = {
                                        projectLayoutSelection = if (projectLayoutSelection == option) null else option
                                        projectLayout = projectLayoutSelection ?: "List"
                                    }, label = { Text("$option view") })
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                TextButton(onClick = { selectedProjectIds = filteredProjects.map { it.id }.toSet() }) { Text("SELECT ALL") }
                                TextButton(onClick = { selectedProjectIds = emptySet() }) { Text("CLEAR") }
                                TextButton(onClick = { confirmDeleteSelectedProjects = true }, enabled = selectedProjectIds.isNotEmpty()) {
                                    Text("DELETE SELECTED", color = Color(0xFF929DA8))
                                }
                                TextButton(onClick = { confirmDeleteAllProjects = true }, enabled = savedProjects.isNotEmpty()) { Text("DELETE ALL", color = Color(0xFF929DA8)) }
                            }
                            if (filteredProjects.isEmpty()) Text(if (savedProjects.isEmpty()) "No saved projects yet." else "No projects match your search.", color = Muted)
                            if (projectLayout == "Grid") {
                                filteredProjects.chunked(2).forEach { rowProjects ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowProjects.forEach { project ->
                                            Column(Modifier.weight(1f).background(Panel, RoundedCornerShape(5.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Checkbox(checked = project.id in selectedProjectIds, onCheckedChange = { checked -> selectedProjectIds = if (checked) selectedProjectIds + project.id else selectedProjectIds - project.id })
                                                ProjectThumbnail(
                                                    imagePath = project.imagePath,
                                                    modifier = Modifier.fillMaxWidth().height(82.dp),
                                                    sampleSize = 8
                                                )
                                                Text(project.name, fontWeight = FontWeight.Bold, maxLines = 1, fontSize = 12.sp)
                                                Text(project.mode, color = Muted, fontSize = 10.sp)
                                                TextButton(onClick = {
                                                    openSavedProject(project)
                                                }) { Text("OPEN") }
                                                ProjectActionsMenu(
                                                    expanded = projectMenuTargetId == project.id,
                                                    onOpen = { projectMenuTargetId = project.id },
                                                    onDismiss = { projectMenuTargetId = null },
                                                    onRename = { projectMenuTargetId = null; renameTarget = project; renameValue = project.name },
                                                    onDuplicate = {
                                                        projectMenuTargetId = null
                                                        runCatching { VyroxProjectStore.duplicate(context, project) }
                                                            .onSuccess {
                                                                savedProjects = VyroxProjectStore.list(context)
                                                                VyroxNoticeBus.show("Project duplicated")
                                                            }
                                                            .onFailure { VyroxNoticeBus.show(it.message ?: "Could not duplicate project") }
                                                    },
                                                    onExport = {
                                                        projectMenuTargetId = null
                                                        runCatching {
                                                            exportTarget = project
                                                            projectExportLauncher.launch(project.name.replace(Regex("[^A-Za-z0-9._-]"), "_") + savedProjectImageExtension(project.imagePath))
                                                        }.onFailure {
                                                            exportTarget = null
                                                            VyroxNoticeBus.show(it.message ?: "Could not export project")
                                                        }
                                                    },
                                                    onDelete = { projectMenuTargetId = null; deleteProjectTarget = project }
                                                )
                                            }
                                        }
                                        if (rowProjects.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                filteredProjects.forEach { project ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = project.id in selectedProjectIds, onCheckedChange = { checked -> selectedProjectIds = if (checked) selectedProjectIds + project.id else selectedProjectIds - project.id })
                                        ProjectThumbnail(
                                            imagePath = project.imagePath,
                                            modifier = Modifier.size(52.dp),
                                            sampleSize = 12
                                        )
                                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                            Text(project.name, fontWeight = FontWeight.Bold)
                                            Text("${project.mode} · ${java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(project.savedAt))}", fontSize = 10.sp, color = Muted)
                                        }
                                        TextButton(onClick = {
                                            openSavedProject(project)
                                        }) { Text("OPEN") }
                                        ProjectActionsMenu(
                                            expanded = projectMenuTargetId == project.id,
                                            onOpen = { projectMenuTargetId = project.id },
                                            onDismiss = { projectMenuTargetId = null },
                                            onRename = { projectMenuTargetId = null; renameTarget = project; renameValue = project.name },
                                            onDuplicate = {
                                                projectMenuTargetId = null
                                                runCatching { VyroxProjectStore.duplicate(context, project) }
                                                    .onSuccess {
                                                        savedProjects = VyroxProjectStore.list(context)
                                                        VyroxNoticeBus.show("Project duplicated")
                                                    }
                                                    .onFailure { VyroxNoticeBus.show(it.message ?: "Could not duplicate project") }
                                            },
                                            onExport = {
                                                projectMenuTargetId = null
                                                runCatching {
                                                    exportTarget = project
                                                    projectExportLauncher.launch(project.name.replace(Regex("[^A-Za-z0-9._-]"), "_") + savedProjectImageExtension(project.imagePath))
                                                }.onFailure {
                                                    exportTarget = null
                                                    VyroxNoticeBus.show(it.message ?: "Could not export project")
                                                }
                                            },
                                            onDelete = { projectMenuTargetId = null; deleteProjectTarget = project }
                                        )
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showProjectsDialog = false }) { Text("CLOSE") } }
                )
            }
            if (confirmDeleteSelectedProjects) {
                val selectedCount = savedProjects.count { it.id in selectedProjectIds }
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { confirmDeleteSelectedProjects = false },
                    title = { Text("Delete selected projects?") },
                    text = { Text("This permanently removes $selectedCount selected project(s) and their saved images from this device.") },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching {
                                VyroxProjectStore.deleteMany(context, selectedProjectIds)
                            }.onSuccess {
                                savedProjects = VyroxProjectStore.list(context)
                                selectedProjectIds = emptySet()
                                confirmDeleteSelectedProjects = false
                            }.onFailure {
                                savedProjects = VyroxProjectStore.list(context)
                                VyroxNoticeBus.show(it.message ?: "Could not delete all selected projects")
                            }
                        }) { Text("DELETE SELECTED", color = Color(0xFF929DA8)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmDeleteSelectedProjects = false }) { Text("CANCEL") }
                    }
                )
            }
            if (deleteProjectTarget != null) {
                val target = deleteProjectTarget
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { deleteProjectTarget = null },
                    title = { Text("Delete project?") },
                    text = { Text("“${target?.name.orEmpty()}” and its saved image will be permanently removed from this device.") },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching {
                                target?.let { VyroxProjectStore.delete(context, it) }
                            }.onSuccess {
                                savedProjects = VyroxProjectStore.list(context)
                                selectedProjectIds = selectedProjectIds - (target?.id ?: "")
                                deleteProjectTarget = null
                            }.onFailure {
                                VyroxNoticeBus.show(it.message ?: "Could not delete project")
                            }
                        }) { Text("DELETE", color = Color(0xFF929DA8)) }
                    },
                    dismissButton = { TextButton(onClick = { deleteProjectTarget = null }) { Text("CANCEL") } }
                )
            }
            if (confirmDeleteAllProjects) {
                AlertDialog(
                    modifier = vyroxDialogEntranceModifier(),
                    onDismissRequest = { confirmDeleteAllProjects = false },
                    title = { Text("Delete every project?") },
                    text = { Text("This permanently removes all saved project images from this device.") },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching { VyroxProjectStore.deleteAll(context) }
                            .onSuccess {
                                savedProjects = emptyList()
                                selectedProjectIds = emptySet()
                                confirmDeleteAllProjects = false
                            }.onFailure {
                                savedProjects = VyroxProjectStore.list(context)
                                VyroxNoticeBus.show(it.message ?: "Could not delete projects")
                            }
                        }) { Text("DELETE ALL", color = Color(0xFF929DA8)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmDeleteAllProjects = false }) { Text("CANCEL") } }
                )
            }
        }
    }
}

@Composable
private fun uiAccent(label: String): Color {
    val value = label.uppercase()
    return when {
        listOf("DELETE", "REMOVE", "CLEAR ALL", "STOP", "EXIT", "CANCEL").any { value.contains(it) } -> Color(0xFFE36B73)
        listOf("RESTART", "RESET", "PAUSE").any { value.contains(it) } -> Color(0xFFE2A95C)
        listOf("START", "RESUME", "SAVE", "APPLY", "ENABLE", "ALLOW").any { value.contains(it) } -> Color(0xFF62C995)
        listOf("EXPORT", "SHARE").any { value.contains(it) } -> Color(0xFF6FA9E8)
        listOf("OPEN", "PREVIEW", "STUDIO", "PROJECT").any { value.contains(it) } -> Color(0xFFAD91E8)
        listOf("NEXT", "PREVIOUS", "MOVE", "QUEUE").any { value.contains(it) } -> Color(0xFF71B8D8)
        listOf("IMAGE", "PHOTO", "SELECT", "ADD", "CHANGE").any { value.contains(it) } -> Color(0xFF65C4C8)
        listOf("SHOW COLORS", "HIDE COLORS", "COLOR").any { value.contains(it) } -> Color(0xFFE0BD68)
        listOf("OUTLINE").any { value.contains(it) } -> Color(0xFFB7C6D8)
        listOf("SHADING", "DITHER").any { value.contains(it) } -> Color(0xFF9C9FE5)
        listOf("SKETCH").any { value.contains(it) } -> Color(0xFFB5A18C)
        listOf("COMIC").any { value.contains(it) } -> Color(0xFFE58D63)
        listOf("PIXEL").any { value.contains(it) } -> Color(0xFF7FCB9C)
        listOf("BRIGHTNESS", "CONTRAST").any { value.contains(it) } -> Color(0xFFE0BD68)
        listOf("ROTATE", "FLIP", "CROP").any { value.contains(it) } -> Color(0xFF71B8D8)
        listOf("DETAIL", "SHARPEN", "INVERT").any { value.contains(it) } -> Color(0xFFAD91E8)
        else -> MaterialTheme.colorScheme.primary
    }
}
private fun uiGlyph(label: String): String {
    val value = label.uppercase()
    return when {
        listOf("DELETE", "REMOVE", "CLEAR ALL", "STOP", "EXIT", "CANCEL", "CLOSE STUDIO").any { value.contains(it) } -> "×"
        listOf("OPEN STUDIO").any { value.contains(it) } -> "▣"
        listOf("PREVIEW").any { value.contains(it) } -> "◉"
        listOf("RESTART", "RESET").any { value.contains(it) } -> "↺"
        listOf("START", "RESUME").any { value.contains(it) } -> "▶"
        listOf("PAUSE").any { value.contains(it) } -> "Ⅱ"
        listOf("SAVE", "PROJECT").any { value.contains(it) } -> "▣"
        listOf("EXPORT", "SHARE").any { value.contains(it) } -> "⇧"
        listOf("NEXT", "MOVE RIGHT").any { value.contains(it) } -> "→"
        listOf("PREVIOUS", "MOVE LEFT").any { value.contains(it) } -> "←"
        listOf("MOVE UP").any { value.contains(it) } -> "↑"
        listOf("MOVE DOWN").any { value.contains(it) } -> "↓"
        listOf("MOVE").any { value.contains(it) } -> "↕"
        listOf("IMAGE", "PHOTO", "SELECT", "ADD", "CHANGE").any { value.contains(it) } -> "▧"
        listOf("OUTLINE").any { value.contains(it) } -> "◇"
        listOf("COLOR").any { value.contains(it) } -> "◉"
        listOf("SHADING").any { value.contains(it) } -> "◐"
        listOf("SKETCH").any { value.contains(it) } -> "✎"
        listOf("COMIC").any { value.contains(it) } -> "▤"
        listOf("PIXEL").any { value.contains(it) } -> "▦"
        listOf("DITHER").any { value.contains(it) } -> "⠿"
        listOf("BRIGHTNESS").any { value.contains(it) } -> "☼"
        listOf("CONTRAST").any { value.contains(it) } -> "◑"
        listOf("ROTATE").any { value.contains(it) } -> "⟳"
        listOf("FLIP").any { value.contains(it) } -> "⇋"
        listOf("DETAIL", "SHARPEN").any { value.contains(it) } -> "✧"
        listOf("INVERT").any { value.contains(it) } -> "◒"
        listOf("CROP").any { value.contains(it) } -> "⌗"
        else -> "✦"
    }
}
@Composable
private fun PanelCard(
    title: String,
    subtitle: String,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val cardAlpha by animateFloatAsState(
        if (entered) 1f else 0f,
        tween(vyroxMotionDuration(context, 240), easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "panelFadeUpAlpha"
    )
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth()
        .graphicsLayer { alpha = cardAlpha; translationY = (1f - cardAlpha) * 12.dp.toPx() }
        .shadow(9.dp, RoundedCornerShape(7.dp), ambientColor = VyroxDesign.AmbientCyan, spotColor = VyroxDesign.AmbientBlue)
        .background(VyroxDesign.GlassBrush, RoundedCornerShape(7.dp))
        .border(1.dp, accent.copy(alpha = .48f), RoundedCornerShape(7.dp))
        .animateContentSize()
        .padding(VyroxDesign.SPACE_2.dp),
        verticalArrangement = Arrangement.spacedBy(VyroxDesign.SPACE_1.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(29.dp).background(accent.copy(alpha = .13f), RoundedCornerShape(9.dp))
                .border(1.dp, accent.copy(alpha = .55f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Text(uiGlyph(title), color = accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, color = accent, fontSize = VyroxDesign.TYPE_CONTROL.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .6.sp)
                if (subtitle.isNotBlank()) Text(subtitle, color = Muted, fontSize = VyroxDesign.TYPE_BODY.sp)
            }
            trailing?.invoke(this)
        }
        content()
    }
}
@Composable
private fun ShimmerLoadingBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val motionDuration = vyroxMotionDuration(context, 1050)
    val shift = if (motionDuration > 0) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "loadingShimmer")
        transition.animateFloat(
            initialValue = -1f, targetValue = 2f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(tween(motionDuration)),
            label = "loadingShimmerShift"
        ).value
    } else 0f
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (motionDuration > 0) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.5.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Box(Modifier.size(13.dp).border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
        }
        Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (motionDuration > 0) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(.32f)
                    .graphicsLayer { translationX = size.width * shift * 3f }
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.primary.copy(alpha = .8f), Color.Transparent))))
            } else {
                Box(Modifier.fillMaxHeight().fillMaxWidth(.38f).background(MaterialTheme.colorScheme.primary.copy(alpha = .65f)))
            }
        }
    }
}

@Composable
private fun NeonButton(text: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val accent = uiAccent(text)
    val pressScale by animateFloatAsState(if (pressed) .97f else 1f, tween(vyroxMotionDuration(LocalContext.current, 140)), label = "buttonPressScale")
    val fill by animateColorAsState(if (pressed) accent.copy(alpha = .96f) else accent.copy(alpha = .88f), tween(vyroxMotionDuration(LocalContext.current, 160)), label = "buttonFill")
    val shineAlpha by animateFloatAsState(if (pressed) .32f else 0f, tween(vyroxMotionDuration(LocalContext.current, 180)), label = "metallicShine")
    Box(Modifier.fillMaxWidth().height(44.dp).graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        .shadow(if (pressed) 12.dp else 4.dp, RoundedCornerShape(6.dp), ambientColor = accent, spotColor = accent)
        .border(if (pressed) 2.dp else 1.dp, accent, RoundedCornerShape(6.dp))
        .background(fill, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shineAlpha }
            .background(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .7f), Color.Transparent))))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(uiGlyph(text), color = Color(0xFF171C22), fontSize = 16.sp, fontWeight = FontWeight.Black)
            Text(text, color = Color(0xFF171C22), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = .55.sp, maxLines = 1)
        }
    }
}
@Composable
private fun ModeChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = uiAccent(text)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) .965f else 1f,
        tween(vyroxMotionDuration(LocalContext.current, 125)),
        label = "modeChipPress"
    )
    val selectedFill by animateFloatAsState(
        if (selected) .12f else 0f,
        tween(vyroxMotionDuration(LocalContext.current, 180)),
        label = "modeChipSelection"
    )
    // Compact press feedback keeps the drawing-mode grid responsive without
    // adding heavy effects or changing the selected drawing palette.
    Column(modifier.heightIn(min = 40.dp).graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        .border(if (selected) 1.6.dp else 1.dp,
            accent.copy(alpha = if (selected) 1f else .42f), RoundedCornerShape(6.dp))
        .background(
            if (selected) accent.copy(alpha = selectedFill) else MaterialTheme.colorScheme.surfaceVariant,
            RoundedCornerShape(6.dp)
        )
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(uiGlyph(text), color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(text, color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
            fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 2, lineHeight = 10.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
@Composable
private fun SmallButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val accent = uiAccent(text)
    val pressScale by animateFloatAsState(
        if (pressed && enabled) .975f else 1f,
        tween(vyroxMotionDuration(LocalContext.current, 120)),
        label = "smallButtonPress"
    )
    val shineAlpha by animateFloatAsState(
        if (pressed && enabled) .22f else 0f,
        tween(vyroxMotionDuration(LocalContext.current, 170)),
        label = "smallButtonMetallicShine"
    )
    Box(modifier.heightIn(min = 37.dp).graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        .shadow(if (pressed && enabled) 5.dp else 0.dp, RoundedCornerShape(5.dp), ambientColor = accent, spotColor = accent)
        .border(if (pressed && enabled) 1.5.dp else 1.dp, accent.copy(alpha = if (enabled) .78f else .22f), RoundedCornerShape(5.dp))
        .background(if (pressed && enabled) accent.copy(alpha = .14f) else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(5.dp))
        .clip(RoundedCornerShape(5.dp))
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = shineAlpha }
            .background(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .55f), Color.Transparent))))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(uiGlyph(text), color = if (enabled) accent else Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(text, color = if (enabled) Color(0xFFE0E5EA) else Muted, fontSize = 8.sp,
                fontWeight = FontWeight.Bold, letterSpacing = .1.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ProjectThumbnail(
    imagePath: String,
    modifier: Modifier = Modifier,
    sampleSize: Int
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = imagePath, key2 = sampleSize) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(
                imagePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            )
        }
    }
    DisposableEffect(bitmap) {
        onDispose {
            bitmap?.takeUnless { it.isRecycled }?.recycle()
        }
    }
    if (bitmap != null && !bitmap!!.isRecycled) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Saved project thumbnail",
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = modifier.background(Panel, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("NO PREVIEW", color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
private fun ProjectActionsMenu(
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    Box {
        TextButton(onClick = onOpen) {
            Text("⋮", color = Neon, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
            DropdownMenuItem(text = { Text("Rename") }, onClick = onRename)
            DropdownMenuItem(text = { Text("Duplicate") }, onClick = onDuplicate)
            DropdownMenuItem(text = { Text("Export") }, onClick = onExport)
            DropdownMenuItem(text = { Text("Delete", color = Color(0xFF929DA8)) }, onClick = onDelete)
        }
    }
}

@Composable
private fun vyroxDialogEntranceModifier(): Modifier {
    val context = LocalContext.current
    val duration = vyroxMotionDuration(context, 220)
    val scale = remember(duration) {
        androidx.compose.animation.core.Animatable(if (duration == 0) 1f else .92f)
    }
    LaunchedEffect(scale) {
        if (duration > 0) {
            scale.animateTo(
                1f,
                animationSpec = tween(duration, easing = androidx.compose.animation.core.FastOutSlowInEasing)
            )
        }
    }
    return Modifier.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        alpha = if (duration == 0) 1f else ((scale.value - .92f) / .08f).coerceIn(0f, 1f)
    }
}
