package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obito.autodraw.overlay.SmartDrawingFrameService
import com.obito.autodraw.overlay.VyroxFloatingService
import kotlinx.coroutines.launch

private val ShellBg: Color @Composable get() = MaterialTheme.colorScheme.background
private val ShellCard: Color @Composable get() = MaterialTheme.colorScheme.surface
private val ShellViolet: Color @Composable get() = MaterialTheme.colorScheme.primary
private val ShellBlue: Color @Composable get() = MaterialTheme.colorScheme.secondary
private val ShellMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val ShellText: Color @Composable get() = MaterialTheme.colorScheme.onSurface

private enum class VyroxPage(val label: String, val icon: String) {
    HOME("Home", "⌂"), DRAWING("Drawing", "✎"), TOOLS("Image Tools", "◈"),
    QUEUE("Image Queue", "▤"), PROJECTS("Saved Projects", "▣"),
    PERMISSIONS("Permissions Center", "✓"), SETTINGS("Settings", "⚙"),
    HELP("Help & Support", "?"), ABOUT("About VYROX", "V")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VyroxAppShell() {
    val context = LocalContext.current
    val uiPrefs = remember(context) { context.getSharedPreferences("vyrox_ui_settings", android.content.Context.MODE_PRIVATE) }
    var theme by remember(uiPrefs) { mutableStateOf(uiPrefs.getString("theme", "Dark") ?: "Dark") }
    val darkTheme = when (theme) {
        "Light" -> false
        "System" -> androidx.compose.foundation.isSystemInDarkTheme()
        else -> true
    }
    val scheme = if (darkTheme) darkColorScheme(
        primary = Color(0xFF12D6C5), secondary = Color(0xFF62DDF5),
        background = Color(0xFF08121A), surface = Color(0xFF12212B),
        onBackground = Color(0xFFF4F6FB), onSurface = Color(0xFFF4F6FB),
        onSurfaceVariant = Color(0xFF9AA6BA)
    ) else lightColorScheme(
        primary = Color(0xFF087F78), secondary = Color(0xFF087EAA),
        background = Color(0xFFF2F7F7), surface = Color(0xFFFFFFFF),
        onBackground = Color(0xFF172033), onSurface = Color(0xFF172033),
        onSurfaceVariant = Color(0xFF5D687A)
    )
    androidx.compose.runtime.SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            window.statusBarColor = if (darkTheme) android.graphics.Color.rgb(8, 18, 26) else android.graphics.Color.rgb(242, 247, 247)
            window.navigationBarColor = if (darkTheme) android.graphics.Color.rgb(8, 18, 26) else android.graphics.Color.rgb(242, 247, 247)
            window.decorView.systemUiVisibility = if (darkTheme) 0 else
                android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }
    MaterialTheme(colorScheme = scheme) {
        VyroxAppShellContent(theme, onThemeChange = { selected ->
            theme = selected
            uiPrefs.edit().putString("theme", selected).apply()
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VyroxAppShellContent(theme: String, onThemeChange: (String) -> Unit) {
    val context = LocalContext.current
    val overlayGranted = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)
    val accessibilityGranted = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?.split(':')?.any { it.contains(context.packageName, true) } == true
    var page by remember { mutableStateOf(if (!overlayGranted || !accessibilityGranted) VyroxPage.PERMISSIONS else VyroxPage.HOME) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = ShellCard,
                modifier = Modifier.fillMaxWidth(0.86f).widthIn(max = 300.dp)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("VYROX", color = ShellText, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    Text("DRAWING WORKSPACE", color = ShellBlue, fontSize = 10.sp)
                }
                HorizontalDivider(color = ShellViolet.copy(alpha = .35f))
                VyroxPage.values().forEach { item ->
                    NavigationDrawerItem(
                        label = { Text(item.label) },
                        selected = page == item,
                        onClick = { page = item; scope.launch { drawer.close() } },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = ShellViolet.copy(alpha = .22f),
                            selectedTextColor = ShellText,
                            unselectedTextColor = ShellMuted
                        )
                    )
                }
            }
        }
    ) {
        Scaffold(
            containerColor = ShellBg,
            topBar = {
                Row(
                    Modifier.fillMaxWidth().background(ShellBg).padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("☰", color = ShellBlue, fontSize = 24.sp,
                        modifier = Modifier.clickable { scope.launch { drawer.open() } }.padding(end = 16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(page.label, color = ShellText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("VYROX DRAWING SYSTEM", color = ShellMuted, fontSize = 9.sp, letterSpacing = 1.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(7.dp).background(if (overlayGranted) Color(0xFF25D6A2) else Color(0xFFFFB45B), RoundedCornerShape(50)))
                        Box(Modifier.size(7.dp).background(if (accessibilityGranted) Color(0xFF25D6A2) else Color(0xFFFFB45B), RoundedCornerShape(50)))
                        Text("V", color = ShellViolet, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = ShellCard, contentColor = ShellText) {
                    listOf(VyroxPage.HOME, VyroxPage.DRAWING, VyroxPage.PROJECTS, VyroxPage.TOOLS).forEach { item ->
                        NavigationBarItem(
                            selected = page == item,
                            onClick = { page = item },
                            icon = { Text(item.icon, fontSize = 18.sp) },
                            label = { Text(item.label, fontSize = 9.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = ShellBlue,
                                selectedTextColor = ShellBlue,
                                indicatorColor = ShellViolet.copy(alpha = .22f),
                                unselectedIconColor = ShellMuted,
                                unselectedTextColor = ShellMuted
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                val dashboardPage = page in setOf(VyroxPage.DRAWING, VyroxPage.TOOLS, VyroxPage.QUEUE, VyroxPage.PROJECTS)
                VyroxDashboard(
                    page = page.name,
                    modifier = if (dashboardPage) Modifier.fillMaxSize() else Modifier.size(0.dp)
                )
                when (page) {
                    VyroxPage.DRAWING, VyroxPage.TOOLS, VyroxPage.QUEUE, VyroxPage.PROJECTS -> Unit
                    VyroxPage.HOME -> VyroxHomePage(onOpen = { page = it })
                    VyroxPage.SETTINGS -> VyroxSettingsPage(theme, onThemeChange)
                    VyroxPage.PERMISSIONS -> VyroxPermissionsPage()
                    VyroxPage.HELP -> VyroxFeaturePage(
                        "Help & Support", "Guides and troubleshooting for the VYROX drawing workflow.",
                        listOf(
                            "GET STARTED · Grant Accessibility and Display Over Other Apps access in Permissions Center.",
                            "PREPARE · Open Drawing, select an image, choose a drawing style and wait for the preview to finish.",
                            "DRAW · Open your target drawing app, position the Smart Drawing Frame and use the Floating Controller to start.",
                            "CONTROL · Use Pause to temporarily stop execution, Resume to continue and Stop to end the current session.",
                            "QUEUE · Add multiple images, select an item, move through the queue or reorder items before drawing.",
                            "IMAGE TOOLS · Adjust crop, rotation, flips, brightness, contrast, detail, sharpening and inversion before drawing.",
                            "PROJECTS · Save a project to this device and reopen it later from Saved Projects.",
                            "RECOVERY · If Android stops a background service, return to VYROX, check permissions and reopen the controller.",
                            "PERMISSIONS · Android requires you to approve Accessibility, overlay and notification access manually.",
                            "SAFETY · Keep the target drawing app visible and check the frame alignment before starting a long session."
                        ),
                        "Open Permissions Center"
                    ) { page = VyroxPage.PERMISSIONS }
                    VyroxPage.ABOUT -> VyroxFeaturePage(
                        "About VYROX", "VYROX-DRAW · Android drawing automation",
                        listOf("Premium dark workspace", "Local image processing", "Accessibility-based drawing controls", "Drawing engine and stroke planning are kept separate from the interface"),
                        "Back to Home"
                    ) { page = VyroxPage.HOME }
                }
            }
        }
    }
}

@Composable
private fun VyroxHomePage(onOpen: (VyroxPage) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(ShellBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.fillMaxWidth().background(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(ShellViolet.copy(alpha = .18f), ShellCard)),
            RoundedCornerShape(22.dp)
        ).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("VYROX", color = ShellText, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
            Text("Turn images into precise drawing paths.", color = ShellBlue, fontSize = 14.sp)
            Text("Choose a workspace to get started.", color = ShellMuted, fontSize = 12.sp)
            Button(onClick = { onOpen(VyroxPage.DRAWING) }, colors = ButtonDefaults.buttonColors(containerColor = ShellViolet)) {
                Text("Open Drawing Workspace")
            }
        }
        listOf(
            VyroxPage.TOOLS to "Edit, adjust and prepare images",
            VyroxPage.QUEUE to "Manage multiple images",
            VyroxPage.PROJECTS to "Continue saved drawing projects",
            VyroxPage.PERMISSIONS to "Check required Android access",
            VyroxPage.SETTINGS to "Appearance and controller settings"
        ).forEach { (item, subtitle) ->
            ShellCard(item.label, subtitle, item.icon) { onOpen(item) }
        }
    }
}

@Composable
private fun VyroxSettingsPage(theme: String, onThemeChange: (String) -> Unit) {
    val context = LocalContext.current
    val uiPrefs = remember { context.getSharedPreferences("vyrox_ui_settings", android.content.Context.MODE_PRIVATE) }
    val floatingPrefs = remember { context.getSharedPreferences("vyrox_floating_position", android.content.Context.MODE_PRIVATE) }
    val framePrefs = remember { context.getSharedPreferences(SmartDrawingFrameService.PREFS, android.content.Context.MODE_PRIVATE) }
    val drawingPrefs = remember { context.getSharedPreferences("vyrox_drawing_settings", android.content.Context.MODE_PRIVATE) }
    val imagePrefs = remember { context.getSharedPreferences("vyrox_image_adjustments", android.content.Context.MODE_PRIVATE) }
    val density = context.resources.displayMetrics.density
    val screenWidth = context.resources.displayMetrics.widthPixels
    val screenHeight = context.resources.displayMetrics.heightPixels
    var haptics by remember { mutableStateOf(uiPrefs.getBoolean("haptics", true)) }
    var bubbleSize by remember { mutableIntStateOf(floatingPrefs.getInt("bubble_size_dp", 44)) }
    var panelWidth by remember { mutableIntStateOf(floatingPrefs.getInt("panel_width", (screenWidth * .94f).toInt())) }
    var panelHeight by remember { mutableIntStateOf(floatingPrefs.getInt("panel_height", 0)) }
    var controllerAccent by remember { mutableIntStateOf(floatingPrefs.getInt("controller_accent", 0xFF795CFF.toInt())) }
    var controllerOpacity by remember { mutableFloatStateOf(floatingPrefs.getFloat("controller_opacity", 0.94f)) }
    var frameWidth by remember { mutableIntStateOf(framePrefs.getInt("width", (screenWidth * .72f).toInt())) }
    var frameHeight by remember { mutableIntStateOf(framePrefs.getInt("height", (screenHeight * .48f).toInt())) }
    var frameOpacity by remember { mutableFloatStateOf(framePrefs.getFloat("opacity", .88f)) }
    var frameColor by remember { mutableIntStateOf(framePrefs.getInt("frame_color", 0xFF795CFF.toInt())) }
    var defaultSpeed by remember { mutableFloatStateOf(drawingPrefs.getFloat("default_speed", 12.5f)) }
    var defaultMode by remember { mutableStateOf(drawingPrefs.getString("default_mode", "OUTLINE") ?: "OUTLINE") }
    var confirmStop by remember { mutableStateOf(drawingPrefs.getBoolean("confirm_stop", true)) }
    var defaultDetail by remember { mutableFloatStateOf(imagePrefs.getFloat("detail", 70f)) }
    var cacheBytes by remember { mutableLongStateOf(0L) }

    fun refreshFloating() {
        if (floatingPrefs.getBoolean("enabled", false)) {
            context.startService(Intent(context, VyroxFloatingService::class.java).setAction(VyroxFloatingService.ACTION_REFRESH))
        }
    }
    fun refreshFrame() {
        if (framePrefs.getBoolean("enabled", false)) {
            context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_REFRESH))
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard("Appearance", "Choose your preferred interface appearance", "◐") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Dark", "Light", "System").forEach { option ->
                    FilterChip(selected = theme == option, onClick = {
                        onThemeChange(option)
                    }, label = { Text(option) })
                }
            }
            Text("Theme applies immediately and is saved on this device. System follows your Android appearance setting.", color = ShellMuted, fontSize = 11.sp)
        }

        ShellCard("Floating Controller", "Controller visibility and compact launcher", "◉") {
            FloatingLauncherControls(Modifier.fillMaxWidth())
            Text("Bubble size · ${bubbleSize} dp", color = ShellText, fontSize = 12.sp)
            Slider(value = bubbleSize.toFloat(), onValueChange = {
                bubbleSize = it.toInt()
                floatingPrefs.edit().putInt("bubble_size_dp", bubbleSize).apply()
                refreshFloating()
            }, valueRange = 32f..72f, steps = 39)
            Text("Expanded panel width · ${(panelWidth / density).toInt()} dp", color = ShellText, fontSize = 12.sp)
            Slider(value = panelWidth.toFloat(), onValueChange = {
                panelWidth = it.toInt()
                floatingPrefs.edit().putInt("panel_width", panelWidth).apply()
                refreshFloating()
            }, valueRange = (190f * density)..(screenWidth * .94f), steps = 20)
            Text("Panel height · ${if (panelHeight == 0) "Auto" else "${(panelHeight / density).toInt()} dp"}", color = ShellText, fontSize = 12.sp)
            Slider(value = (if (panelHeight == 0) 220f * density else panelHeight.toFloat()),
                onValueChange = {
                    panelHeight = it.toInt()
                    floatingPrefs.edit().putInt("panel_height", panelHeight).apply()
                    refreshFloating()
                }, valueRange = (140f * density)..(420f * density), steps = 27)
            Text("Controller colour", color = ShellText, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Violet" to 0xFF795CFF.toInt(),
                    "Blue" to 0xFF35A7FF.toInt(),
                    "Cyan" to 0xFF00D9FF.toInt(),
                    "Green" to 0xFF28C995.toInt(),
                    "Amber" to 0xFFFFB547.toInt()
                ).forEach { (name, value) ->
                    FilterChip(selected = controllerAccent == value, onClick = {
                        controllerAccent = value
                        floatingPrefs.edit().putInt("controller_accent", value).apply()
                        refreshFloating()
                    }, label = { Text(name) })
                }
            }
            Text("Controller opacity · ${(controllerOpacity * 100).toInt()}%", color = ShellText, fontSize = 12.sp)
            Slider(value = controllerOpacity, onValueChange = {
                controllerOpacity = it
                floatingPrefs.edit().putFloat("controller_opacity", it).apply()
            }, onValueChangeFinished = { refreshFloating() }, valueRange = 0.70f..1f, steps = 11)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    panelHeight = 0
                    floatingPrefs.edit().putInt("panel_height", 0).putInt("x", (screenWidth - panelWidth) / 2).putInt("y", (180f * density).toInt()).apply()
                    refreshFloating()
                }) { Text("Auto Height") }
                OutlinedButton(onClick = {
                    floatingPrefs.edit().putInt("x", (screenWidth - panelWidth) / 2).putInt("y", (180f * density).toInt()).apply()
                    refreshFloating()
                }) { Text("Reset Position") }
            }
        }

        ShellCard("Smart Drawing Frame", "Frame size, visibility, border colour and opacity", "▣") {
            SmartDrawingFrameControl(Modifier.fillMaxWidth())
            Text("Frame width · ${(frameWidth / density).toInt()} dp", color = ShellText, fontSize = 12.sp)
            Slider(value = frameWidth.toFloat(), onValueChange = {
                frameWidth = it.toInt()
                framePrefs.edit().putInt("width", frameWidth).apply()
                refreshFrame()
            }, valueRange = (140f * density)..screenWidth.toFloat(), steps = 24)
            Text("Frame height · ${(frameHeight / density).toInt()} dp", color = ShellText, fontSize = 12.sp)
            Slider(value = frameHeight.toFloat(), onValueChange = {
                frameHeight = it.toInt()
                framePrefs.edit().putInt("height", frameHeight).apply()
                refreshFrame()
            }, valueRange = (140f * density)..screenHeight.toFloat(), steps = 24)
            Text("Frame opacity · ${(frameOpacity * 100).toInt()}%", color = ShellText, fontSize = 12.sp)
            Slider(value = frameOpacity, onValueChange = {
                frameOpacity = it
                framePrefs.edit().putFloat("opacity", frameOpacity).apply()
                refreshFrame()
            }, valueRange = .2f..1f, steps = 15)
            Text("Border colour", color = ShellText, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Violet" to 0xFF795CFF.toInt(),
                    "Blue" to 0xFF35A7FF.toInt(),
                    "Green" to 0xFF28C995.toInt(),
                    "Amber" to 0xFFFFB547.toInt()
                ).forEach { (name, value) ->
                    FilterChip(selected = frameColor == value, onClick = {
                        frameColor = value
                        framePrefs.edit().putInt("frame_color", value).apply()
                        refreshFrame()
                    }, label = { Text(name) })
                }
            }
            OutlinedButton(onClick = {
                frameWidth = (screenWidth * .72f).toInt()
                frameHeight = (screenHeight * .48f).toInt()
                frameOpacity = .88f
                frameColor = 0xFF795CFF.toInt()
                framePrefs.edit().putInt("width", frameWidth).putInt("height", frameHeight)
                    .putFloat("opacity", frameOpacity).putInt("frame_color", frameColor)
                    .putInt("x", (screenWidth - frameWidth) / 2).putInt("y", screenHeight / 3).apply()
                refreshFrame()
            }) { Text("Reset Frame") }
        }

        ShellCard("Drawing Settings", "Default execution speed and drawing behaviour", "✎") {
            Text("Default speed · ${"%.1f".format(defaultSpeed)} / 15", color = ShellText, fontSize = 12.sp)
            Slider(value = defaultSpeed, onValueChange = {
                defaultSpeed = it
                drawingPrefs.edit().putFloat("default_speed", it).apply()
                VyroxDrawingSession.updateMasterSpeed(defaultSpeed)
            }, valueRange = 1f..15f, steps = 27)
            Text("Default drawing style", color = ShellText, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("OUTLINE", "COLOR", "SHADING", "DITHER").forEach { mode ->
                    FilterChip(selected = defaultMode == mode, onClick = {
                        defaultMode = mode
                        drawingPrefs.edit().putString("default_mode", mode).apply()
                    }, label = { Text(mode) })
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Confirm before stopping", color = ShellText, modifier = Modifier.weight(1f))
                Switch(checked = confirmStop, onCheckedChange = {
                    confirmStop = it
                    drawingPrefs.edit().putBoolean("confirm_stop", it).apply()
                })
            }
            Text("Drawing progress recovery is handled by the existing session checkpoint.", color = ShellMuted, fontSize = 11.sp)
        }

        ShellCard("Image Settings", "Default image preparation", "◈") {
            Text("Default detail · ${defaultDetail.toInt()}%", color = ShellText, fontSize = 12.sp)
            Slider(value = defaultDetail, onValueChange = {
                defaultDetail = it
                imagePrefs.edit().putFloat("detail", it).apply()
            }, valueRange = 0f..100f)
            Text("Preview is generated locally before drawing. Image adjustments are saved automatically.", color = ShellMuted, fontSize = 11.sp)
        }

        ShellCard("Device & Battery", "Android runtime and background operation", "▣") {
            val power = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
            val batteryAllowed = android.os.Build.VERSION.SDK_INT < 23 || power.isIgnoringBatteryOptimizations(context.packageName)
            Text("Android ${android.os.Build.VERSION.RELEASE} · API ${android.os.Build.VERSION.SDK_INT}", color = ShellText, fontSize = 12.sp)
            Text("Battery optimisation exemption · ${if (batteryAllowed) "Granted" else "Not granted"}", color = if (batteryAllowed) Color(0xFF28C995) else Color(0xFFFFB547), fontSize = 11.sp)
            OutlinedButton(onClick = { context.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
                Text("Open Battery Settings")
            }
        }

        ShellCard("Notifications", "Drawing and service notification access", "♢") {
            val notificationGranted = android.os.Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
            Text(if (notificationGranted) "Notifications enabled" else "Notification permission required", color = if (notificationGranted) Color(0xFF28C995) else Color(0xFFFFB547), fontSize = 11.sp)
            OutlinedButton(onClick = {
                context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text("Open Notification Settings") }
        }

        ShellCard("Storage", "Temporary files only · saved projects are kept", "▤") {
            fun measureSize(file: java.io.File): Long =
                if (file.isFile) file.length() else file.listFiles()?.sumOf { measureSize(it) } ?: 0L
            cacheBytes = measureSize(context.cacheDir)
            Text("Temporary cache · ${"%.1f".format(cacheBytes / (1024f * 1024f))} MB", color = ShellText, fontSize = 12.sp)
            OutlinedButton(onClick = {
                context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                cacheBytes = measureSize(context.cacheDir)
                Toast.makeText(context, "Temporary files cleared. Saved projects were kept.", Toast.LENGTH_SHORT).show()
            }) { Text("Clear Temporary Files") }
        }

        ShellCard("General", "Interface preferences", "⚙") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Haptic feedback preference", color = ShellText, modifier = Modifier.weight(1f))
                Switch(checked = haptics, onCheckedChange = {
                    haptics = it
                    uiPrefs.edit().putBoolean("haptics", it).apply()
                })
            }
        }
    }
}

@Composable
private fun VyroxPermissionsPage() {
    val context = LocalContext.current
    var overlay by remember { mutableStateOf(Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)) }
    var notification by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    var batteryExempt by remember {
        val power = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        mutableStateOf(Build.VERSION.SDK_INT < 23 || power.isIgnoringBatteryOptimizations(context.packageName))
    }
    var accessibility by remember { mutableStateOf(false) }

    fun refreshStatus() {
        overlay = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)
        notification = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val power = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        batteryExempt = Build.VERSION.SDK_INT < 23 || power.isIgnoringBatteryOptimizations(context.packageName)
        accessibility = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.contains(context.packageName, true) } == true
    }

    val notificationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        notification = granted
        Toast.makeText(context, if (granted) "Notifications enabled" else "Notification permission not granted", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        refreshStatus()
        while (true) {
            kotlinx.coroutines.delay(1000)
            refreshStatus()
        }
    }

    fun openAppDetails() {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Permission status updates automatically", color = ShellMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { refreshStatus() }) { Text("Refresh") }
        }
        ShellCard("Accessibility Service", if (accessibility) "Enabled" else "Required for drawing automation", "✓") {
            Text(if (accessibility) "VYROX drawing accessibility is enabled." else "Enable VYROX in Android Accessibility settings, then return here to verify.", color = ShellMuted, fontSize = 11.sp)
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Open Accessibility Settings") }
        }
        ShellCard("Display Over Other Apps", if (overlay) "Enabled" else "Required for floating controls", "▣") {
            Text("Allows the Floating Controller and Smart Drawing Frame to appear over your drawing app.", color = ShellMuted, fontSize = 11.sp)
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }) { Text("Open Overlay Permission") }
        }
        ShellCard("Notifications", if (notification) "Allowed" else "Not allowed", "♢") {
            Text("Notifications help Android show foreground-service status while the floating controller is active.", color = ShellMuted, fontSize = 11.sp)
            if (Build.VERSION.SDK_INT >= 33 && !notification) {
                Button(onClick = { notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Allow Notifications")
                }
            } else {
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Open Notification Settings") }
            }
        }
        ShellCard("Battery Optimisation", if (batteryExempt) "Exemption granted" else "Optimisation may restrict background work", "▤") {
            Text("Some Android versions may pause background services to save battery. Behaviour depends on the device manufacturer.", color = ShellMuted, fontSize = 11.sp)
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text("Open Battery Settings") }
        }
        ShellCard("Photos & Media", "Use Android's system photo picker", "◈") {
            Text("VYROX selects images through Android's system photo picker and does not need broad access to the full media library for normal image selection.", color = ShellMuted, fontSize = 11.sp)
            OutlinedButton(onClick = { openAppDetails() }) { Text("Open App Settings") }
        }
        ShellCard("Background Operation", "Foreground service and device restrictions", "◉") {
            Text("Keep VYROX and the target drawing app available during long sessions. If Android stops a service, reopen VYROX and verify these permissions.", color = ShellMuted, fontSize = 11.sp)
            OutlinedButton(onClick = { openAppDetails() }) { Text("Open VYROX App Settings") }
        }
        Text("Android requires you to approve protected permissions manually. VYROX cannot grant Accessibility or overlay access automatically.", color = ShellMuted, fontSize = 11.sp)
    }
}
@Composable
private fun VyroxFeaturePage(title: String, description: String, details: List<String>, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard(title, description, "V") {
            details.forEach { Text("•  $it", color = ShellText, fontSize = 13.sp) }
            Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = ShellViolet)) { Text(action) }
        }
    }
}

@Composable
private fun ShellCard(title: String, subtitle: String, icon: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth()
            .background(ShellCard, RoundedCornerShape(20.dp))
            .border(1.dp, ShellBlue.copy(alpha = .14f), RoundedCornerShape(20.dp))
            .padding(17.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(36.dp).background(ShellBlue.copy(alpha = .10f), RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) { Text(icon, color = ShellBlue, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            Column {
                Text(title, color = ShellText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = ShellMuted, fontSize = 11.sp)
            }
        }
        content()
    }
}
