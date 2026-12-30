package com.obito.autodraw

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
    private val permissionRefresh = mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        permissionRefresh.intValue++
        VyroxDrawingSession.service?.markDashboardForeground()
        // Prevent an active accessibility executor from drawing on the VYROX dashboard
        // when the user returns from the target app.
        if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) VyroxDrawingSession.pause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == com.obito.autodraw.overlay.VyroxFloatingService.ACTION_CLOSE_APP) {
            VyroxDrawingSession.pause()
            VyroxDrawingSession.persistProgress(this)
            startService(
                Intent(this, com.obito.autodraw.overlay.VyroxFloatingService::class.java)
                    .setAction(com.obito.autodraw.overlay.VyroxFloatingService.ACTION_DISABLE_FLOATING)
            )
            finishAndRemoveTask()
            return
        }
        window.statusBarColor = android.graphics.Color.rgb(8, 11, 19)
        window.navigationBarColor = android.graphics.Color.rgb(8, 11, 19)
        setContent { VYROXEntry(permissionRefresh.intValue) }
    }
}

@Composable
private fun VYROXEntry(refreshKey: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val accessibilityEnabled = remember(refreshKey) {
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        enabled.split(':').any { it.contains(context.packageName, ignoreCase = true) }
    }
    val overlayEnabled = remember(refreshKey) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }
    val notificationsEnabled = remember(refreshKey) {
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val allRequired = accessibilityEnabled && overlayEnabled && notificationsEnabled
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    MaterialTheme(colorScheme = darkColorScheme(primary = MatrixGreen, background = DarkBackground, surface = CardBackground)) {
        if (allRequired) {
            VyroxDashboard()
        } else {
            Box(
                Modifier.fillMaxSize().background(DarkBackground).padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = CardBackground),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MatrixCyan)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("VYROX", color = MatrixGreen, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                        Text("PERMISSION CENTER", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("Drawing controls start after the required Android permissions are enabled.", color = MutedGreen)
                        PermissionRow("Accessibility", accessibilityEnabled, "Required for drawing gestures") {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        PermissionRow("Display over other apps", overlayEnabled, "Required for floating controls") {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                            )
                        }
                        PermissionRow("Notifications", notificationsEnabled, "Required for background controls") {
                            if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        OutlinedButton(
                            onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("APP INFO · ALLOW RESTRICTED SETTINGS") }
                        Text(
                            "If Android shows “Allow restricted settings”, open App Info, tap the three-dot menu, allow it, then enable Accessibility.",
                            color = MutedGreen,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, enabled: Boolean, description: String, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(if (enabled) "ON" else "SET UP", color = if (enabled) MatrixGreen else Color(0xFFFFC857), fontSize = 11.sp)
        }
        Text(description, color = MutedGreen, fontSize = 11.sp)
        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Text(if (enabled) "CHECK SETTINGS" else "ENABLE")
        }
    }
}

@Composable
fun MatrixRain(enabled: Boolean = true) {
    // Lightweight fixed glyph layout: avoid allocating Random instances and
    // rebuilding character strings on every animation frame.
    val columns = 6
    val japanese = remember { "アイウエオカキクケコサシスセソタチツテトナニヌネノうちはオビト" }
    val streams = remember { List(columns) { column ->
        List(6) { index -> japanese[(column * 13 + index * 7) % japanese.length].toString() }
    } }
    val progress = remember { List(columns) { Animatable(-it * 0.12f) } }
    val paint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(0, 217, 255)
            textSize = 19f
            alpha = 92
            typeface = android.graphics.Typeface.MONOSPACE
        }
    }
    LaunchedEffect(enabled) {
        if (enabled) {
            progress.forEachIndexed { index, anim -> launch { launchRain(anim, index) } }
        }
    }
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val spacing = size.width / columns
            progress.forEachIndexed { index, anim ->
                val x = index * spacing + 3f
                val startY = anim.value * size.height
                for (i in 0 until 6) {
                    paint.alpha = if (i == 0) 145 else (88 - i * 7).coerceAtLeast(25)
                    native.drawText(streams[index][i], x, startY - i * 23f, paint)
                }
                if (index % 4 == 0) {
                    paint.alpha = 105
                    paint.textSize = 8f
                    native.drawText("OBITO UCHIHA", x, startY + 14f, paint)
                    paint.textSize = 19f
                }
            }
        }
    }
}
private suspend fun launchRain(anim: Animatable<Float, AnimationVector1D>, index: Int) {
    while (true) {
        anim.snapTo(-Random.nextFloat())
        anim.animateTo(
            1.3f,
            animationSpec = tween(
                durationMillis = Random.nextInt(8000, 16000),
                easing = LinearEasing
            )
        )
        delay(index * 35L)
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
            MatrixRain()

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
