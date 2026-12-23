package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Neon = Color(0xFF00FF66)
private val Background = Color(0xFF050807)
private val Panel = Color(0xFF0B1510)
private val Muted = Color(0xFF8AA394)

@Composable
fun VyroxDashboard() {
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf("OUTLINE") }
    var detail by remember { mutableFloatStateOf(55f) }
    var opacity by remember { mutableFloatStateOf(75f) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var resultBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("IDLE • SELECT A PHOTO") }
    var processing by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        imageUri = uri
        sourceBitmap = null
        resultBitmap = null
        status = if (uri == null) "IDLE • SELECT A PHOTO" else "PHOTO SELECTED • READY"
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            BitmapFactory.decodeStream(input)
                        }
                    }.getOrNull()
                }
                sourceBitmap = loaded
                if (loaded == null) status = "COULD NOT READ IMAGE • TRY ANOTHER PHOTO"
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Neon, background = Background, surface = Panel)) {
        Box(Modifier.fillMaxSize().background(Background)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                Text("VYROX", color = Neon, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 5.sp)
                Text("MADE BY OBITO  //  MATRIX ENGINE", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                HorizontalDivider(color = Neon.copy(alpha = .4f))

                SectionLabel("IMAGE SOURCE")
                ImagePanel(bitmap = sourceBitmap, emptyText = if (imageUri == null) "NO IMAGE SELECTED" else "LOADING IMAGE…")
                NeonActionButton("＋  SELECT PHOTO", Modifier.fillMaxWidth()) { picker.launch("image/*") }

                SectionLabel("DRAWING MODE")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("OUTLINE", "COLOR", "SHADING").forEach { item ->
                        Box(
                            Modifier.weight(1f).border(1.dp, if (mode == item) Neon else Muted, RoundedCornerShape(9.dp))
                                .background(if (mode == item) Neon.copy(alpha = .12f) else Panel, RoundedCornerShape(9.dp))
                                .clickable { mode = item }.padding(vertical = 13.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(item, color = if (mode == item) Neon else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Text("DETAIL  ${detail.toInt()}", color = Neon, fontSize = 12.sp)
                Slider(value = detail, onValueChange = { detail = it }, valueRange = 0f..100f,
                    colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))
                Text("REFERENCE OPACITY  ${opacity.toInt()}%", color = Neon, fontSize = 12.sp)
                Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 10f..100f,
                    colors = SliderDefaults.colors(thumbColor = Neon, activeTrackColor = Neon))

                NeonActionButton(
                    if (processing) "PROCESSING…" else "⚡  GENERATE DRAWING PREVIEW",
                    Modifier.fillMaxWidth(),
                    enabled = sourceBitmap != null && !processing
                ) {
                    val input = sourceBitmap
                    if (input != null) {
                        processing = true
                        status = "PROCESSING IMAGE • PLEASE WAIT"
                        scope.launch {
                            val output = withContext(Dispatchers.Default) {
                                runCatching { ImageProcessor.process(input, mode, detail) }.getOrNull()
                            }
                            resultBitmap = output
                            processing = false
                            status = if (output != null) "PREVIEW READY • NOT DRAWN ON OTHER APP" else "PROCESSING FAILED"
                        }
                    }
                }

                SectionLabel("LIVE BOARD • EXPECTED RESULT")
                ImagePanel(bitmap = resultBitmap, emptyText = "GENERATE A PREVIEW TO SEE THE RESULT")

                Text("SYSTEM STATUS  •  $status", color = Neon, fontSize = 11.sp)
                Text(
                    "NOTE: This preview converts the selected image. Automatic touch drawing, floating overlay and LIVE MIRROR are not implemented yet.",
                    color = Muted, fontSize = 11.sp, lineHeight = 16.sp
                )
                Text("VYROX  //  MADE BY OBITO", color = Muted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
}

@Composable
private fun ImagePanel(bitmap: Bitmap?, emptyText: String) {
    Box(
        Modifier.fillMaxWidth().height(220.dp).background(Panel, RoundedCornerShape(14.dp))
            .border(1.dp, Neon.copy(alpha = .55f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                update = { it.setImageBitmap(bitmap) },
                modifier = Modifier.fillMaxSize().padding(6.dp)
            )
        } else {
            Text(emptyText, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun NeonActionButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier.height(52.dp)
            .border(1.5.dp, if (enabled) Neon else Muted, RoundedCornerShape(12.dp))
            .background(Panel, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (enabled) Neon else Muted, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, fontSize = 12.sp)
    }
}
