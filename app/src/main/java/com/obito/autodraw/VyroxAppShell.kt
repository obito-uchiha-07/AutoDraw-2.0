package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.animation.animateContentSize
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
    HOME("Home", "⌂"), PROJECTS("Projects", "▣"), SETTINGS("Settings", "⚙"),
    DRAWING_VIEW("Drawing View", "◉"), PERMISSIONS("Permissions Center", "✓"),
    HELP("Help & Support", "?"), ABOUT("About VYROX", "V"),
    DRAWING("Drawing", "✎"), TOOLS("Image Tools", "◈"), QUEUE("Image Queue", "▤")
}
private fun shellAccent(page: VyroxPage): Color = when (page) {
    VyroxPage.HOME, VyroxPage.DRAWING -> Color(0xFF00CFFF)
    VyroxPage.PROJECTS -> Color(0xFFA855F7)
    VyroxPage.SETTINGS -> Color(0xFFFFB547)
    VyroxPage.DRAWING_VIEW -> Color(0xFF20E3A2)
    VyroxPage.PERMISSIONS -> Color(0xFF287BFF)
    VyroxPage.HELP -> Color(0xFF43F3FF)
    VyroxPage.ABOUT -> Color(0xFFFF6B9A)
    VyroxPage.TOOLS -> Color(0xFFFFB547)
    VyroxPage.QUEUE -> Color(0xFF287BFF)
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
        primary = Color(0xFF00CFFF), secondary = Color(0xFF287BFF),
        background = Color(0xFF070B14), surface = Color(0xFF101A2B), surfaceVariant = Color(0xFF14263B), outlineVariant = Color(0xFF287BFF),
        onBackground = Color(0xFFF5FAFF), onSurface = Color(0xFFF5FAFF),
        onSurfaceVariant = Color(0xFF9AAEC4)
    ) else lightColorScheme(
        primary = Color(0xFF087BDF), secondary = Color(0xFF009FC7),
        background = Color(0xFFF4F6FB), surface = Color(0xFFFFFFFF),
        onBackground = Color(0xFF172033), onSurface = Color(0xFF172033),
        onSurfaceVariant = Color(0xFF5D687A)
    )
    androidx.compose.runtime.SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            window.statusBarColor = if (darkTheme) android.graphics.Color.rgb(7, 11, 20) else android.graphics.Color.rgb(244, 246, 251)
            window.navigationBarColor = if (darkTheme) android.graphics.Color.rgb(11, 14, 20) else android.graphics.Color.rgb(244, 246, 251)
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
    var page by remember { mutableStateOf(VyroxPage.HOME) }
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
                HorizontalDivider(color = ShellViolet.copy(alpha = .48f))
                listOf(VyroxPage.HOME, VyroxPage.DRAWING_VIEW, VyroxPage.PROJECTS, VyroxPage.SETTINGS, VyroxPage.PERMISSIONS, VyroxPage.HELP, VyroxPage.ABOUT).forEach { item ->
                    NavigationDrawerItem(
                        label = { Text(item.label, fontWeight = if (page == item) FontWeight.Bold else FontWeight.Medium) },
                        icon = { Text(item.icon, color = shellAccent(item), fontSize = 19.sp, fontWeight = FontWeight.Bold) },
                        selected = page == item,
                        onClick = { page = item; scope.launch { drawer.close() } },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = ShellViolet.copy(alpha = .22f),
                            selectedTextColor = shellAccent(item),
                            unselectedTextColor = ShellMuted
                        )
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    color = ShellViolet.copy(alpha = .35f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable {
                            scope.launch { drawer.close() }
                            // Stop the active drawing generation and clear only transient session state.
                            VyroxDrawingSession.pause()
                            VyroxDrawingSession.setPlan(null, VyroxDrawingSession.mode)
                            VyroxDrawingSession.referenceBitmap = null
                            VyroxDrawingSession.clearSavedPlan(context)
                            context.getSharedPreferences("vyrox_image_queue", android.content.Context.MODE_PRIVATE)
                                .edit().remove("items").remove("active_index").apply()
                            context.getSharedPreferences("vyrox_floating_position", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("enabled", false).apply()
                            context.getSharedPreferences(SmartDrawingFrameService.PREFS, android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("enabled", false).apply()
                            context.stopService(Intent(context, VyroxFloatingService::class.java))
                            context.stopService(Intent(context, SmartDrawingFrameService::class.java))
                            (context as? android.app.Activity)?.finishAndRemoveTask()
                        }
                        .padding(horizontal = 22.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("⏻", color = Color(0xFFFF647C), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("EXIT APP", color = Color(0xFFFF8795), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    ) {
        Scaffold(
            containerColor = ShellBg,
            topBar = {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().background(ShellBg).padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Column(
                        modifier = Modifier.width(24.dp).height(22.dp)
                            .clickable { scope.launch { drawer.open() } }.padding(vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Box(Modifier.width(19.dp).height(2.dp).background(ShellBlue, RoundedCornerShape(2.dp)))
                        Box(Modifier.width(19.dp).height(2.dp).background(ShellBlue, RoundedCornerShape(2.dp)))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            if (page == VyroxPage.HOME) "VYROX-DRAW" else page.label.uppercase(),
                            color = ShellText, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                            letterSpacing = .7.sp, maxLines = 1, softWrap = false
                        )
                        Text("OBITO UCHIHA", color = ShellBlue, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, maxLines = 1)
                    }
                    if (page == VyroxPage.HOME) {
                        FloatingLauncherControls(Modifier.width(126.dp).wrapContentHeight())
                    } else {
                        Text("V", color = ShellBlue, fontSize = 19.sp, fontWeight = FontWeight.Black)
                    }
                }
            },
            bottomBar = {},
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                val dashboardPage = page in setOf(VyroxPage.HOME, VyroxPage.PROJECTS, VyroxPage.DRAWING_VIEW, VyroxPage.QUEUE)
                VyroxDashboard(
                    page = when (page) {
                        VyroxPage.HOME -> "DRAWING"
                        VyroxPage.DRAWING_VIEW -> "DRAWING_VIEW"
                        else -> page.name
                    },
                    modifier = if (dashboardPage) Modifier.fillMaxSize() else Modifier.size(0.dp)
                )
                when (page) {
                    VyroxPage.HOME, VyroxPage.PROJECTS, VyroxPage.DRAWING_VIEW, VyroxPage.QUEUE -> Unit
                    VyroxPage.DRAWING, VyroxPage.TOOLS, VyroxPage.QUEUE -> Unit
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
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(ShellViolet.copy(alpha = .24f), ShellCard)),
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
    val floatingPrefs = remember { context.getSharedPreferences("vyrox_floating_position", android.content.Context.MODE_PRIVATE) }
    val framePrefs = remember { context.getSharedPreferences(SmartDrawingFrameService.PREFS, android.content.Context.MODE_PRIVATE) }
    val drawingPrefs = remember { context.getSharedPreferences("vyrox_drawing_settings", android.content.Context.MODE_PRIVATE) }
    val density = context.resources.displayMetrics.density
    val screenWidth = context.resources.displayMetrics.widthPixels
    val screenHeight = context.resources.displayMetrics.heightPixels
    var controllerAccent by remember { mutableIntStateOf(floatingPrefs.getInt("controller_accent", 0xFF168CFF.toInt())) }
    var controllerOpacity by remember { mutableFloatStateOf(floatingPrefs.getFloat("controller_opacity", 0.94f)) }
    var frameWidth by remember { mutableIntStateOf(framePrefs.getInt("width", (screenWidth * .72f).toInt())) }
    var frameHeight by remember { mutableIntStateOf(framePrefs.getInt("height", (screenHeight * .48f).toInt())) }
    var frameOpacity by remember { mutableFloatStateOf(framePrefs.getFloat("opacity", .88f)) }
    var frameColor by remember { mutableIntStateOf(framePrefs.getInt("frame_color", 0xFF168CFF.toInt())) }
    var defaultSpeed by remember { mutableFloatStateOf(drawingPrefs.getFloat("default_speed", 12.5f)) }
    fun refreshFloating() { if (floatingPrefs.getBoolean("enabled", false)) context.startService(Intent(context, VyroxFloatingService::class.java).setAction(VyroxFloatingService.ACTION_REFRESH)) }
    fun refreshFrame() { if (framePrefs.getBoolean("enabled", false)) context.startService(Intent(context, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_REFRESH)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard("Appearance", "Interface appearance", "◐") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Dark", "Light", "System").forEach { option -> FilterChip(selected = theme == option, onClick = { onThemeChange(option) }, label = { Text(option) }) }
            }
        }
        ShellCard("App Updates", "Install new versions without uninstalling", "⇧") {
            AppUpdaterCard()
        }
        ShellCard("Floating Controller", "Visibility and appearance", "◉") {
            FloatingLauncherControls(Modifier.fillMaxWidth())
            Text("Controller colour", color = ShellText, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Blue" to 0xFF168CFF.toInt(), "Cyan" to 0xFF00D9FF.toInt(), "Green" to 0xFF28C995.toInt(), "Amber" to 0xFFFFB547.toInt()).forEach { (name, value) ->
                    FilterChip(selected = controllerAccent == value, onClick = { controllerAccent = value; floatingPrefs.edit().putInt("controller_accent", value).apply(); refreshFloating() }, label = { Text(name) })
                }
            }
            Text("Controller opacity · ${(controllerOpacity * 100).toInt()}%", color = ShellText, fontSize = 12.sp)
            Slider(value = controllerOpacity, onValueChange = { controllerOpacity = it; floatingPrefs.edit().putFloat("controller_opacity", it).apply() }, onValueChangeFinished = { refreshFloating() }, valueRange = .70f..1f, steps = 11)
        }
        ShellCard("Smart Drawing Frame", "Frame appearance and dimensions", "▣") {
            SmartDrawingFrameControl(Modifier.fillMaxWidth())
            Text("Frame width · ${(frameWidth / density).toInt()} dp", color = ShellText, fontSize = 12.sp)
            Slider(value = frameWidth.toFloat(), onValueChange = { frameWidth = it.toInt(); framePrefs.edit().putInt("width", frameWidth).apply(); refreshFrame() }, valueRange = 140f * density..screenWidth.toFloat(), steps = 24)
            Text("Frame height · ${(frameHeight / density).toInt()} dp", color = ShellText, fontSize = 12.sp)
            Slider(value = frameHeight.toFloat(), onValueChange = { frameHeight = it.toInt(); framePrefs.edit().putInt("height", frameHeight).apply(); refreshFrame() }, valueRange = 140f * density..screenHeight.toFloat(), steps = 24)
            Text("Frame opacity · ${(frameOpacity * 100).toInt()}%", color = ShellText, fontSize = 12.sp)
            Slider(value = frameOpacity, onValueChange = { frameOpacity = it; framePrefs.edit().putFloat("opacity", it).apply(); refreshFrame() }, valueRange = .2f..1f, steps = 15)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Blue" to 0xFF168CFF.toInt(), "Green" to 0xFF28C995.toInt(), "Amber" to 0xFFFFB547.toInt()).forEach { (name, value) ->
                    FilterChip(selected = frameColor == value, onClick = { frameColor = value; framePrefs.edit().putInt("frame_color", value).apply(); refreshFrame() }, label = { Text(name) })
                }
            }
        }
        ShellCard("Drawing Speed", "Execution speed", "◉") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1f, 2.5f, 5f, 7.5f, 10f, 12.5f, 15f).forEach { speed ->
                    FilterChip(selected = defaultSpeed == speed, onClick = { defaultSpeed = speed; drawingPrefs.edit().putFloat("default_speed", speed).apply(); VyroxDrawingSession.updateMasterSpeed(speed) }, label = { Text(if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) })
                }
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
        Modifier.fillMaxWidth().animateContentSize()
            .background(ShellCard, RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .68f), RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val iconAccent = when (title.lowercase()) {
                "appearance" -> Color(0xFFA855F7)
                "app updates" -> Color(0xFF20E3A2)
                "floating controller" -> Color(0xFF00CFFF)
                "smart drawing frame" -> Color(0xFF287BFF)
                "drawing speed" -> Color(0xFFFFB547)
                else -> ShellBlue
            }
            Box(Modifier.size(30.dp).background(iconAccent.copy(alpha = .13f), RoundedCornerShape(9.dp))
                .border(1.dp, iconAccent.copy(alpha = .55f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Text(icon, color = iconAccent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Column {
                Text(title, color = ShellText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = ShellMuted, fontSize = 11.sp)
            }
        }
        content()
    }
}
