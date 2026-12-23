package com.obito.autodraw

import android.net.Uri
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView

private val Neon = Color(0xFF00FF66)
private val Background = Color(0xFF050807)
private val Panel = Color(0xFF0B1510)
private val Muted = Color(0xFF8AA394)

private data class DetailOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val density: String
)

private val detailOptions = listOf(
    DetailOption("FAST", "FAST", "Quick preview and lighter stroke planning", "LOW"),
    DetailOption("DETAILED", "DETAILED", "Fine edges and balanced texture", "HIGH"),
    DetailOption("ULTRA", "ULTRA", "Dense detail, slower processing", "VERY HIGH"),
    DetailOption("MAXIMUM", "MAXIMUM", "Highest practical detail; longest processing", "MAX")
)

@Composable
fun VyroxDashboard() {
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf("OUTLINE") }
    var detail by remember { mutableStateOf("ULTRA") }
    var opacity by remember { mutableFloatStateOf(75f) }
    var stroke by remember { mutableFloatStateOf(3f) }
    var drawingStarted by remember { mutableStateOf(false) }
    var currentColorIndex by remember { mutableIntStateOf(-1) }
    var completedColors by remember { mutableIntStateOf(0) }
    var isPaused by remember { mutableStateOf(false) }
    var sessionMessage by remember { mutableStateOf("READY · SELECT AN IMAGE") }

    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        imageUri = uri
        drawingStarted = false
        currentColorIndex = -1
        completedColors = 0
        sessionMessage = if (uri != null) "IMAGE READY · CHOOSE YOUR MODE" else "READY · SELECT AN IMAGE"
    }

    val currentColorName = when {
        currentColorIndex == 0 -> "BLACK"
        currentColorIndex in 1..99 -> "PALETTE SLOT ${currentColorIndex + 1}"
        currentColorIndex == 100 -> "COMPLETE"
        else -> "NOT STARTED"
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Neon,
            background = Background,
            surface = Panel,
            onSurface = Color.White
        )
    ) {
        Box(Modifier.fillMaxSize().background(Background)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("VYROX", color = Neon, fontSize = 31.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                        Text("MADE BY OBITO  ·  DRAWING STUDIO", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                    }
                    Text("01 / STUDIO", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Neon.copy(alpha = .35f))

                VyroxPanel("IMAGE SOURCE", "Choose the reference image for your drawing.") {
                    Box(
                        Modifier.fillMaxWidth().height(190.dp)
                            .background(Color(0xFF07100B), RoundedCornerShape(12.dp))
                            .border(1.dp, Neon.copy(alpha = .35f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (imageUri != null) {
                            AndroidView(
                                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                                update = { it.setImageURI(imageUri) },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text("NO IMAGE SELECTED", color = Muted, fontSize = 11.sp)
                        }
                    }
                    NeonActionButton("＋  SELECT IMAGE") { picker.launch("image/*") }
                }

                VyroxPanel("DRAWING MODE", "Choose the processing approach.") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf("OUTLINE", "COLOR", "SHADING").forEach { item ->
                            Box(
                                Modifier.weight(1f)
                                    .border(1.dp, if (mode == item) Neon else Muted.copy(alpha = .45f), RoundedCornerShape(9.dp))
                                    .background(if (mode == item) Neon.copy(alpha = .12f) else Color(0xFF07100B), RoundedCornerShape(9.dp))
                                    .clickable { mode = item }
                                    .padding(vertical = 13.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(item, color = if (mode == item) Neon else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                VyroxPanel("DETAIL ENGINE", "Higher detail uses more processing time and memory.") {
                    detailOptions.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth()
                                .border(1.dp, if (detail == option.id) Neon.copy(alpha = .75f) else Color(0xFF203329), RoundedCornerShape(10.dp))
                                .background(if (detail == option.id) Neon.copy(alpha = .08f) else Color(0xFF07100B), RoundedCornerShape(10.dp))
                                .clickable { detail = option.id }
                                .padding(11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = detail == option.id, onClick = { detail = option.id }, colors = RadioButtonDefaults.colors(selectedColor = Neon, unselectedColor = Muted))
                            Column(Modifier.weight(1f)) {
                                Text(option.title, color = if (detail == option.id) Neon else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(option.subtitle, color = Muted, fontSize = 10.sp)
                            }
                            Text(option.density, color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (mode == "COLOR") {
                    VyroxPanel("COLOR CONTROL · FIXED 100", "Palette order is locked. Your supplied palette will fill these slots.") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(34.dp).background(Color.Black, RoundedCornerShape(8.dp)).border(1.dp, Color.White.copy(alpha = .5f), RoundedCornerShape(8.dp)))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("01 · BLACK FIRST", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("Every color session begins with black.", color = Muted, fontSize = 10.sp)
                            }
                            Text("LOCKED", color = Neon, fontSize = 9.sp)
                        }
                        HorizontalDivider(color = Neon.copy(alpha = .2f))
                        Text("100 fixed slots · no add/remove controls", color = Neon, fontSize = 11.sp)
                        Text("Palette not loaded yet. Unprovided slots remain placeholders until you share your exact colors.", color = Muted, fontSize = 10.sp)
                        if (drawingStarted && currentColorIndex in 0..99) {
                            ColorStepCard(currentColorIndex, currentColorName, completedColors)
                            if (!isPaused) NeonActionButton("CONTINUE · ${if (currentColorIndex == 99) "FINISH" else "NEXT COLOR"}") {
                                completedColors = (completedColors + 1).coerceAtMost(100)
                                currentColorIndex = if (currentColorIndex < 99) currentColorIndex + 1 else 100
                                sessionMessage = if (currentColorIndex == 100) "COLOR SEQUENCE COMPLETE" else "SELECT ${colorLabel(currentColorIndex)} IN YOUR DRAWING APP, THEN CONTINUE"
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SmallAction("RETRY SAME COLOR") { sessionMessage = "RETRY ${currentColorName} · CURRENT STEP KEPT" }
                                SmallAction(if (isPaused) "RESUME" else "PAUSE") {
                                    isPaused = !isPaused
                                    sessionMessage = if (isPaused) "PAUSED · ${currentColorName}" else "RESUMED · ${currentColorName}"
                                }
                            }
                            if (currentColorIndex == 100) Text("All 100 palette steps have been acknowledged. Actual drawing automation is a separate engine milestone.", color = Neon, fontSize = 10.sp)
                        }
                    }
                }

                VyroxPanel("REFERENCE SETTINGS", "Overlay tuning for the planned reference window.") {
                    Text("REFERENCE OPACITY  ${opacity.toInt()}%", color = Neon, fontSize = 11.sp)
                    Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0f..100f, colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))
                    Text("STROKE WIDTH  ${stroke.toInt()}", color = Neon, fontSize = 11.sp)
                    Slider(value = stroke, onValueChange = { stroke = it }, valueRange = 1f..10f, colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))
                }

                NeonActionButton(if (drawingStarted) "RESET SESSION" else "▶  START SESSION") {
                    if (drawingStarted) {
                        drawingStarted = false
                        currentColorIndex = -1
                        completedColors = 0
                        isPaused = false
                        sessionMessage = "SESSION RESET"
                    } else if (imageUri == null) {
                        sessionMessage = "SELECT AN IMAGE FIRST"
                    } else if (mode == "COLOR") {
                        drawingStarted = true
                        currentColorIndex = 0
                        completedColors = 0
                        isPaused = false
                        sessionMessage = "BLACK FIRST · COLOR STEP 01 / 100"
                    } else {
                        drawingStarted = true
                        sessionMessage = "$mode · $detail · SESSION READY"
                    }
                }
                if (drawingStarted && mode != "COLOR") {
                    SmallAction("STOP SESSION") { drawingStarted = false; sessionMessage = "SESSION STOPPED" }
                }
                Text("●  $sessionMessage", color = Neon, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                FloatingLauncherControls()
                Text("VYROX · MADE BY OBITO", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun VyroxPanel(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp))
            .border(1.dp, Neon.copy(alpha = .28f), RoundedCornerShape(14.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = Neon, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Text(subtitle, color = Muted, fontSize = 10.sp)
        content()
    }
}

@Composable
private fun ColorStepCard(index: Int, name: String, completed: Int) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF07100B), RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(42.dp).background(if (index == 0) Color.Black else Color(0xFF17251C), RoundedCornerShape(9.dp)).border(1.dp, Neon.copy(alpha = .55f), RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("NEXT COLOR", color = Muted, fontSize = 9.sp)
            Text(name, color = Neon, fontSize = 16.sp, fontWeight = FontWeight.Black)
            Text("STEP ${index + 1} / 100", color = Muted, fontSize = 9.sp)
        }
        Text("$completed%", color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit) {
    Box(Modifier.border(1.dp, Neon.copy(alpha = .6f), RoundedCornerShape(8.dp)).clickable { onClick() }.padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(text, color = Neon, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

private fun colorLabel(index: Int): String = if (index == 0) "BLACK" else "PALETTE SLOT ${index + 1}"

@Composable
private fun NeonActionButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(50.dp).border(1.5.dp, Neon, RoundedCornerShape(11.dp))
            .background(Color(0xFF08110B), RoundedCornerShape(11.dp)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Neon, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp, fontSize = 11.sp)
    }
}
