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

@Composable
fun VyroxDashboard() {
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mode by remember { mutableStateOf("OUTLINE") }
    var opacity by remember { mutableFloatStateOf(75f) }
    var stroke by remember { mutableFloatStateOf(3f) }

    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> imageUri = uri }

    MaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    "VYROX",
                    color = Neon,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 5.sp
                )

                Text(
                    "MADE BY OBITO  //  MATRIX ENGINE",
                    color = Muted,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp
                )

                HorizontalDivider(color = Neon.copy(alpha = 0.4f))

                Text("IMAGE WORKSPACE", color = Neon, fontSize = 13.sp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(Panel, RoundedCornerShape(16.dp))
                        .border(
                            1.dp,
                            Neon.copy(alpha = 0.6f),
                            RoundedCornerShape(16.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (imageUri != null) {
                        AndroidView(
                            factory = {
                                ImageView(it).apply {
                                    scaleType = ImageView.ScaleType.FIT_CENTER
                                }
                            },
                            update = { it.setImageURI(imageUri) },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            "NO IMAGE SELECTED",
                            color = Muted,
                            fontSize = 12.sp
                        )
                    }
                }

                NeonActionButton("＋  SELECT IMAGE") {
                    picker.launch("image/*")
                }

                Text("DRAWING MODE", color = Neon, fontSize = 13.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("OUTLINE", "COLOR", "SHADING").forEach { item ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    1.dp,
                                    if (mode == item) Neon else Muted,
                                    RoundedCornerShape(10.dp)
                                )
                                .background(
                                    if (mode == item) Neon.copy(alpha = 0.12f)
                                    else Panel,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { mode = item }
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                item,
                                color = if (mode == item) Neon else Muted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Text(
                    "OVERLAY OPACITY  ${opacity.toInt()}%",
                    color = Neon
                )

                Slider(
                    value = opacity,
                    onValueChange = { opacity = it },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = Neon,
                        activeTrackColor = Neon
                    )
                )

                Text(
                    "STROKE WIDTH  ${stroke.toInt()}",
                    color = Neon
                )

                Slider(
                    value = stroke,
                    onValueChange = { stroke = it },
                    valueRange = 1f..10f,
                    colors = SliderDefaults.colors(
                        thumbColor = Neon,
                        activeTrackColor = Neon
                    )
                )

                HorizontalDivider(color = Neon.copy(alpha = 0.3f))

                Text("FLOATING WORKSPACE", color = Neon, fontSize = 13.sp)

                Text(
                    "Use your reference image over another drawing app with VYROX FLOAT.",
                    color = Muted,
                    fontSize = 12.sp
                )

                NeonActionButton("VYROX FLOAT  →") {
                    android.widget.Toast.makeText(
                        context,
                        "Floating panel setup is coming next.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }

                Text(
                    "SYSTEM STATUS  •  READY",
                    color = Neon,
                    fontSize = 11.sp
                )

                Text(
                    "VYROX  //  MADE BY OBITO",
                    color = Muted,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun NeonActionButton(
    text: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .border(1.5.dp, Neon, RoundedCornerShape(12.dp))
            .background(Panel, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = Neon,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp
        )
    }
}
