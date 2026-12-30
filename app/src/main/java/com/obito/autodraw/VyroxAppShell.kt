package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.launch

private val ShellBg = Color(0xFF0B0E14)
private val ShellCard = Color(0xFF171F2D)
private val ShellViolet = Color(0xFF795CFF)
private val ShellBlue = Color(0xFF35A7FF)
private val ShellMuted = Color(0xFF9AA6BA)

private enum class VyroxPage(val label: String, val icon: String) {
    HOME("Home", "⌂"), DRAWING("Drawing", "✎"), TOOLS("Image Tools", "◈"),
    QUEUE("Image Queue", "▤"), PROJECTS("Saved Projects", "▣"),
    PERMISSIONS("Permissions Center", "✓"), SETTINGS("Settings", "⚙"),
    HELP("Help & Support", "?"), ABOUT("About VYROX", "V")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VyroxAppShell() {
    var page by remember { mutableStateOf(VyroxPage.HOME) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = ShellCard,
                modifier = Modifier.width(300.dp)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("VYROX", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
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
                            selectedTextColor = Color.White,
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
                        Text(page.label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("VYROX DRAWING SYSTEM", color = ShellMuted, fontSize = 9.sp, letterSpacing = 1.sp)
                    }
                    Text("V", color = ShellViolet, fontSize = 20.sp, fontWeight = FontWeight.Black)
                }
            },
            bottomBar = {
                NavigationBar(containerColor = ShellCard, contentColor = Color.White) {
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
                when (page) {
                    VyroxPage.DRAWING -> VyroxDashboard()
                    VyroxPage.HOME -> VyroxHomePage(
                        onOpen = { page = it }
                    )
                    VyroxPage.TOOLS -> VyroxFeaturePage(
                        "Image Tools",
                        "Prepare your image before drawing.",
                        listOf("Crop and rotate", "Flip horizontal or vertical", "Brightness and contrast", "Sharpen and invert", "Drawing styles and preview"),
                        "Open Drawing Workspace"
                    ) { page = VyroxPage.DRAWING }
                    VyroxPage.QUEUE -> VyroxFeaturePage(
                        "Image Queue",
                        "Load multiple images and move through them from the Drawing Workspace.",
                        listOf("Add multiple images", "Previous and next image", "Remove or clear queue", "Open selected image for drawing"),
                        "Open Drawing Workspace"
                    ) { page = VyroxPage.DRAWING }
                    VyroxPage.PROJECTS -> VyroxFeaturePage(
                        "Saved Projects",
                        "Your saved drawing sessions stay on this device.",
                        listOf("Save a project from Drawing", "Open a saved project", "Review project mode and saved date"),
                        "Manage Projects"
                    ) { page = VyroxPage.DRAWING }
                    VyroxPage.SETTINGS -> VyroxSettingsPage()
                    VyroxPage.PERMISSIONS -> VyroxPermissionsPage()
                    VyroxPage.HELP -> VyroxFeaturePage(
                        "Help & Support", "Quick guidance for using VYROX.",
                        listOf("1. Grant Accessibility and overlay permissions", "2. Select an image and drawing style", "3. Open your drawing app", "4. Start and control drawing with the floating controller", "5. Save your project to continue later"),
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
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF242044), Color(0xFF111B2B))),
            RoundedCornerShape(22.dp)
        ).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("VYROX", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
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
private fun VyroxSettingsPage() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("vyrox_ui_settings", android.content.Context.MODE_PRIVATE) }
    var theme by remember { mutableStateOf(prefs.getString("theme", "Dark") ?: "Dark") }
    var haptics by remember { mutableStateOf(prefs.getBoolean("haptics", true)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard("Appearance", "Choose the preferred app appearance", "◐") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Dark", "Light", "System").forEach { option ->
                    FilterChip(selected = theme == option, onClick = {
                        theme = option; prefs.edit().putString("theme", option).apply()
                    }, label = { Text(option) })
                }
            }
            Text("Theme preference is saved. The current workspace remains on its dark palette during this redesign phase.", color = ShellMuted, fontSize = 11.sp)
        }
        ShellCard("Floating Controller", "Turn the on-screen drawing controls on or off", "◉") {
            FloatingLauncherControls(Modifier.fillMaxWidth())
            Text("Drag the controller to reposition it. Tap the compact bubble to expand controls.", color = ShellMuted, fontSize = 11.sp)
        }
        ShellCard("Smart Drawing Frame", "Show, hide and position the drawing boundary", "▣") {
            SmartDrawingFrameControl(Modifier.fillMaxWidth())
            Text("Use the move and resize grips on the frame. Drawing touch coordinates are not changed by these settings.", color = ShellMuted, fontSize = 11.sp)
        }
        ShellCard("General", "Interface preferences", "⚙") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Haptic feedback preference", color = Color.White, modifier = Modifier.weight(1f))
                Switch(checked = haptics, onCheckedChange = {
                    haptics = it; prefs.edit().putBoolean("haptics", it).apply()
                })
            }
        }
    }
}

@Composable
private fun VyroxPermissionsPage() {
    val context = LocalContext.current
    val overlay = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)
    val accessibility = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            accessibility.value = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.any { it.contains(context.packageName, true) } == true
            kotlinx.coroutines.delay(800)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard("Accessibility Service", if (accessibility.value) "Enabled" else "Required", "✓") {
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Open Accessibility Settings") }
        }
        ShellCard("Display Over Other Apps", if (overlay) "Enabled" else "Required", "▣") {
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }) {
                Text("Open Overlay Permission")
            }
        }
        ShellCard("Notifications", "Manage VYROX notification access in Android settings", "♢") {
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }) {
                Text("Open Notification Settings")
            }
        }
        Text("Android requires you to approve Accessibility and overlay access manually. VYROX cannot grant these permissions automatically.", color = ShellMuted, fontSize = 11.sp)
    }
}

@Composable
private fun VyroxFeaturePage(title: String, description: String, details: List<String>, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard(title, description, "V") {
            details.forEach { Text("•  $it", color = Color.White, fontSize = 13.sp) }
            Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = ShellViolet)) { Text(action) }
        }
    }
}

@Composable
private fun ShellCard(title: String, subtitle: String, icon: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().background(ShellCard, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(icon, color = ShellBlue, fontSize = 20.sp)
            Column {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = ShellMuted, fontSize = 11.sp)
            }
        }
        content()
    }
}
