package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

private val Neon = Color(0xFF00FF66)
private val Background = Color(0xFF050807)
private val Panel = Color(0xFF0B1510)
private val Muted = Color(0xFF8AA394)

@Composable
fun VyroxDashboard() {
    val context = LocalContext.current
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf("OUTLINE") }
    var detail by remember { mutableStateOf("ULTRA") }
    var detailStrength by remember { mutableFloatStateOf(82f) }
    var autoTune by remember { mutableStateOf(true) }
    var processedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var processing by remember { mutableStateOf(false) }
    var sessionActive by remember { mutableStateOf(false) }
    var events by remember { mutableStateOf(listOf("VYROX initialized · local preview engine ready")) }
    var sessionMessage by remember { mutableStateOf("READY · SELECT AN IMAGE") }
    var currentColorIndex by remember { mutableIntStateOf(-1) }
    var completedColors by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }

    fun addEvent(message: String) {
        events = (events + message).takeLast(80)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        imageUri = uri
        processedPreview = null
        sessionActive = uri != null
        currentColorIndex = -1
        completedColors = 0
        paused = false
        if (uri != null) {
            sessionMessage = "IMAGE SELECTED · PREPARING PREVIEW"
            addEvent("Image selected · preview queued")
        } else {
            sessionMessage = "READY · SELECT AN IMAGE"
            addEvent("Image selection cancelled")
        }
    }

    LaunchedEffect(imageUri, mode, detail, detailStrength, autoTune) {
        val uri = imageUri ?: return@LaunchedEffect
        delay(250)
        processing = true
        processedPreview = null
        addEvent("Processing started · $mode · $detail")
        sessionMessage = "PROCESSING PREVIEW · $mode"
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                val maxDimension = when (detail) {
                    "FAST" -> 1280
                    "DETAILED" -> 1920
                    "ULTRA" -> 2560
                    else -> 3072
                }
                var sample = 1
                while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
                    sample *= 2
                }
                val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
                val bitmap = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                } ?: error("Could not decode image")
                val strength = if (autoTune) detailStrength else 65f
                ImageProcessor.process(bitmap, mode, strength)
            }.getOrNull()
        }
        processedPreview = result
        processing = false
        if (result != null) {
            addEvent("Preview ready · ${result.width}×${result.height}")
            if (mode == "COLOR" && !ColorPalette.isLoaded) {
                addEvent("COLOR preview retained original · exact 120-swatch palette not loaded")
                sessionMessage = "PREVIEW READY · 120-COLOUR PALETTE REQUIRED"
            } else {
                sessionMessage = "PREVIEW READY · DRAWING AUTOMATION NOT CONNECTED"
            }
            if (mode == "COLOR" && ColorPalette.isLoaded && currentColorIndex < 0) {
                currentColorIndex = 0
                addEvent("120-colour palette loaded · grayscale ramp starts white and ends black")
            }
        } else {
            addEvent("ERROR · image decode or processing failed")
            sessionMessage = "PREVIEW FAILED · TRY ANOTHER IMAGE"
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Neon, background = Background, surface = Panel)) {
        Box(Modifier.fillMaxSize().background(Background)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("VYROX", color = Neon, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                        Text("MADE BY OBITO · DRAWING STUDIO", color = Muted, fontSize = 9.sp, letterSpacing = 1.4.sp)
                    }
                    Text("OFFLINE ENGINE", color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Neon.copy(alpha = .35f))

                PanelCard("IMAGE SOURCE", "Select a reference image. Preview processing starts automatically.") {
                    Text(if (imageUri == null) "NO IMAGE SELECTED" else "IMAGE SELECTED", color = Color.White, fontSize = 11.sp)
                    NeonButton("＋  SELECT IMAGE") { picker.launch("image/*") }
                }

                PanelCard("LIVE ENGINE LOG", "Real local processing events · no simulated drawing progress.") {
                    Text(sessionMessage, color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    if (processing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon, trackColor = Muted.copy(alpha = .2f))
                    events.takeLast(7).asReversed().forEach {
                        Text("› $it", color = Muted, fontSize = 9.sp)
                    }
                }

                PanelCard("DRAWING MODE", "Choose how the local preview is processed.") {
                    val modes = listOf("OUTLINE", "COLOR", "SHADING", "BLACK & WHITE")
                    modes.chunked(2).forEach { rowModes ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowModes.forEach { item ->
                                ModeChip(item, mode == item, Modifier.weight(1f)) {
                                    mode = item
                                    if (item != "COLOR") currentColorIndex = -1
                                }
                            }
                            if (rowModes.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                PanelCard("DETAIL ENGINE + REFRESH SETTINGS", "Higher quality uses more memory and processing time.") {
                    listOf("FAST", "DETAILED", "ULTRA", "MAXIMUM").forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().clickable { detail = option }.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(detail == option, onClick = { detail = option }, colors = RadioButtonDefaults.colors(selectedColor = Neon))
                            Column(Modifier.weight(1f)) {
                                Text(option, color = if (detail == option) Neon else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text(when (option) {
                                    "FAST" -> "Fast preview · lower memory"
                                    "DETAILED" -> "Balanced fine detail"
                                    "ULTRA" -> "High detail · slower"
                                    else -> "Maximum practical resolution · slowest"
                                }, color = Muted, fontSize = 9.sp)
                            }
                        }
                    }
                    HorizontalDivider(color = Neon.copy(alpha = .2f))
                    Text("DETAIL STRENGTH · ${detailStrength.toInt()}%", color = Neon, fontSize = 10.sp)
                    Slider(detailStrength, { detailStrength = it }, valueRange = 0f..100f, colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("AUTO TUNING", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("Use selected quality and detail strength", color = Muted, fontSize = 9.sp)
                        }
                        Switch(autoTune, { autoTune = it }, colors = SwitchDefaults.colors(checkedThumbColor = Neon, checkedTrackColor = Neon.copy(alpha = .35f)))
                    }
                    Text("Preview refresh: automatic after image, mode or setting changes.", color = Muted, fontSize = 9.sp)
                }

                if (mode == "COLOR") {
                    PanelCard("COLOR WORKFLOW · FIXED 120", "Exact 12×10 reference palette · row-major order, white-to-black grayscale row first.") {
                        Text(if (ColorPalette.isLoaded) "EXACT 120-COLOUR PALETTE LOADED" else "EXACT 120-COLOUR REFERENCE PALETTE LOADED", color = if (ColorPalette.isLoaded) Neon else Muted, fontSize = 10.sp)
                        Text("Colors are mapped to the supplied 120 swatches. Preview quantization is not a connected pen-color execution system.", color = Muted, fontSize = 9.sp)
                        if (ColorPalette.isLoaded && currentColorIndex in 0..119) {
                            Text("${ColorPalette.slotLabel(currentColorIndex)} · STEP ${currentColorIndex + 1}/120", color = Neon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("Acknowledged steps: $completedColors / 120", color = Muted, fontSize = 10.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SmallButton(if (paused) "RESUME" else "PAUSE") { paused = !paused; addEvent(if (paused) "Colour workflow paused" else "Colour workflow resumed") }
                                SmallButton("CONTINUE") {
                                    if (!paused) {
                                        completedColors = (completedColors + 1).coerceAtMost(120)
                                        currentColorIndex = if (currentColorIndex < 119) currentColorIndex + 1 else 120
                                        addEvent("User acknowledged palette step $completedColors")
                                    }
                                }
                            }
                        }
                    }
                }

                VyroxLiveCenter(
                    preview = processedPreview,
                    events = events,
                    sessionActive = sessionActive,
                    currentMode = mode,
                    detail = detail
                )

                PanelCard("FLOATING CONTROLLER", "Compact movable on-screen controller.") {
                    FloatingLauncherControls()
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("RESET PREVIEW") {
                        processedPreview = null
                        sessionActive = false
                        currentColorIndex = -1
                        completedColors = 0
                        sessionMessage = "PREVIEW RESET"
                        addEvent("Preview reset by user")
                    }
                    SmallButton("STOP SESSION") {
                        sessionActive = false
                        paused = true
                        sessionMessage = "SESSION STOPPED · PREVIEW PROCESSING ONLY"
                        addEvent("Session stopped by user")
                    }
                }
                Text("VYROX · MADE BY OBITO", color = Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun PanelCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp))
            .border(1.dp, Neon.copy(alpha = .28f), RoundedCornerShape(14.dp)).padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text(title, color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        Text(subtitle, color = Muted, fontSize = 9.sp)
        content()
    }
}

@Composable
private fun NeonButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(46.dp).border(1.4.dp, Neon, RoundedCornerShape(10.dp))
            .background(Color(0xFF08110B), RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Neon, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
}

@Composable
private fun ModeChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.border(1.dp, if (selected) Neon else Muted.copy(alpha = .4f), RoundedCornerShape(8.dp))
            .background(if (selected) Neon.copy(alpha = .12f) else Color(0xFF07100B), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (selected) Neon else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.border(1.dp, Neon.copy(alpha = .65f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 9.dp)
    ) { Text(text, color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
}
