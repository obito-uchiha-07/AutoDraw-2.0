package com.obito.autodraw

import android.os.Bundle
import android.net.Uri
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

private val MatrixGreen = Color(0xFF00D9FF)
private val MatrixCyan = Color(0xFF00D9FF)
private val DarkBackground = Color(0xFF000000)
private val CardBackground = Color(0xEE05070B)
private val MutedGreen = Color(0xFF9AA6BA)

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        VyroxDrawingSession.service?.markDashboardForeground()
        // Prevent an active accessibility executor from drawing on the VYROX dashboard
        // when the user returns from WePlay. Resume from the floating controller in WePlay.
        if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) VyroxDrawingSession.pause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 11, 19)
        window.navigationBarColor = android.graphics.Color.rgb(8, 11, 19)
        setContent { VyroxAppShell() }
    }
}

@Composable
fun CyberParticles(enabled: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "cyberParticles")
    val drift by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing)),
        label = "particleDrift"
    )
    val pulse by transition.animateFloat(
        initialValue = .35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "particlePulse"
    )
    val visibility by animateFloatAsState(
        targetValue = if (enabled) 1f else .12f,
        animationSpec = tween(500), label = "particleVisibility"
    )
    val particles = remember {
        List(42) { index ->
            Triple(((index * 37) % 101) / 100f, ((index * 61 + 17) % 103) / 103f, 1.2f + (index % 4) * .55f)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        particles.forEachIndexed { index, particle ->
            val phase = (drift + index * .071f) % 1f
            val x = (particle.first * size.width + kotlin.math.sin(phase * 6.283f + index) * 12f).coerceIn(0f, size.width)
            val y = ((particle.second + phase * .22f) % 1f) * size.height
            val color = if (index % 5 == 0) Color(0xFFA855F7) else Color(0xFF00CFFF)
            val glow = if (index % 6 == 0) 1.8f else 1f
            drawCircle(color.copy(alpha = (.13f + .15f * pulse) * visibility), particle.third * 3.2f * glow, Offset(x, y))
            drawCircle(color.copy(alpha = (.35f + .32f * pulse) * visibility), particle.third * glow, Offset(x, y))
        }
    }
}

@Composable
fun NeonButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glow = if (pressed && enabled) MatrixGreen else Color.Transparent

    Box(
        modifier = modifier
            .height(54.dp)
            .shadow(
                elevation = if (pressed) 18.dp else 0.dp,
                shape = RoundedCornerShape(12.dp),
                ambientColor = MatrixGreen,
                spotColor = MatrixGreen
            )
            .background(
                if (pressed) Color(0xFF07151B) else Color(0xFF05070B),
                RoundedCornerShape(12.dp)
            )
            .border(
                width = if (pressed) 2.dp else 1.dp,
                color = if (!enabled) Color.DarkGray else MatrixGreen,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) MatrixGreen else Color.Gray,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            fontSize = 14.sp
        )
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        color = MatrixGreen,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp
    )
}

@Composable
fun AutoDrawApp() {
    var selectedImage by remember { mutableStateOf<Uri?>(null) }
    var selectedMode by remember { mutableStateOf("Outline") }
    var isDrawing by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        selectedImage = uri
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = MatrixGreen,
            background = DarkBackground,
            surface = CardBackground
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DarkBackground)
        ) {
            CyberParticles(enabled = !isDrawing)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp)
                    .padding(top = 25.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "VYROX",
                    color = MatrixGreen,
                    fontSize = 31.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )

                Text(
                    "MADE BY OBITO  //  MATRIX ENGINE",
                    color = MutedGreen,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp
                )

                Spacer(Modifier.height(30.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = CardBackground
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, Color(0xFF00D9FF)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        SectionTitle("IMAGE SOURCE")

                        Spacer(Modifier.height(16.dp))

                        Text(
                            if (selectedImage == null)
                                "NO IMAGE SELECTED"
                            else "IMAGE SELECTED SUCCESSFULLY",
                            color = Color.White,
                            fontSize = 13.sp
                        )

                        Spacer(Modifier.height(16.dp))

                        NeonButton(
                            text = "＋  SELECT PHOTO",
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            imagePicker.launch("image/*")
                        }
                    }
                }

                Spacer(Modifier.height(25.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = CardBackground
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, Color(0xFF176B38)
                    )
                ) {
                    Column(Modifier.padding(18.dp)) {
                        SectionTitle("DRAWING MODE")

                        Spacer(Modifier.height(10.dp))

                        listOf("Outline", "Color", "Shading").forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedMode = mode }
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedMode == mode,
                                    onClick = { selectedMode = mode },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = MatrixGreen,
                                        unselectedColor = MutedGreen
                                    )
                                )
                                Text(
                                    mode.uppercase(),
                                    color = if (selectedMode == mode)
                                        MatrixGreen else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(25.dp))

                NeonButton(
                    text = "▶  START DRAWING",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = selectedImage != null
                ) {
                    isDrawing = true
                }

                Spacer(Modifier.height(12.dp))

                NeonButton(
                    text = "■  STOP DRAWING",
                    modifier = Modifier.fillMaxWidth()
                ) {
                    isDrawing = false
                }

                Spacer(Modifier.height(22.dp))

                Text(
                    if (isDrawing) "●  STATUS: READY FOR DRAWING ENGINE"
                    else "●  STATUS: IDLE",
                    color = MatrixGreen,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp
                )

                Spacer(Modifier.weight(1f))

                Text(
                    "VYROX SYSTEM ONLINE",
                    color = Color(0xFF39734D),
                    fontSize = 9.sp,
                    letterSpacing = 1.5.sp
                )
            }
        }
    }
}
