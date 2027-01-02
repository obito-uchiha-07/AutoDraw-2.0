package com.obito.autodraw

import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obito.autodraw.overlay.SmartDrawingFrameService
import com.obito.autodraw.overlay.VyroxFloatingService
import kotlinx.coroutines.launch

object VyroxDesign {
    const val SPACE_1 = 8
    const val SPACE_2 = 16
    const val SPACE_3 = 24
    const val SPACE_4 = 32
    const val TYPE_BODY = 12
    const val TYPE_CONTROL = 14
    const val TYPE_SECTION = 18
    const val TYPE_HERO = 24

    // Keep shared surfaces readable in Dark, Light and System appearance modes.
    val Glass: Color @Composable get() = MaterialTheme.colorScheme.surface
    val GlassRaised: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val GlassEdge: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .62f)
    val AmbientCyan: Color @Composable get() = MaterialTheme.colorScheme.primary.copy(alpha = .07f)
    val AmbientBlue: Color @Composable get() = MaterialTheme.colorScheme.secondary.copy(alpha = .05f)
    val GlassBrush: Brush @Composable get() = Brush.linearGradient(
        listOf(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .92f),
            MaterialTheme.colorScheme.surface
        )
    )
    val GlassHighlight: Color @Composable get() = MaterialTheme.colorScheme.primary.copy(alpha = .10f)
}
private val ShellBg: Color @Composable get() = MaterialTheme.colorScheme.background
private val ShellCard: Color @Composable get() = MaterialTheme.colorScheme.surface
private val ShellViolet: Color @Composable get() = MaterialTheme.colorScheme.primary
private val ShellBlue: Color @Composable get() = MaterialTheme.colorScheme.secondary
private val ShellMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val ShellText: Color @Composable get() = MaterialTheme.colorScheme.onSurface

private enum class VyroxPage(val label: String, val icon: String) {
    HOME("Home", "⌂"), SMART_FRAME("Smart Drawing Frame", "▣"), DRAWING_VIEW("Drawing View", "◉"), SETTINGS("Settings", "⚙"),
    HELP("Help & Support", "?"), WEPLAY_PROFILE("WePlay Profile", "◎"),
    DRAWING("Drawing", "✎"), TOOLS("Image Tools", "◈"), QUEUE("Image Queue", "▤")
}
@Composable
private fun shellAccent(page: VyroxPage): Color = MaterialTheme.colorScheme.primary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VyroxAppShell() {
    val context = LocalContext.current
    val uiPrefs = remember(context) { context.getSharedPreferences("vyrox_ui_settings", android.content.Context.MODE_PRIVATE) }
    var theme by remember { mutableStateOf("Dark") }
    SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            if (uiPrefs.getBoolean("keep_screen_on", false)) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    // Fixed monochrome black-and-grey interface.
    val darkTheme = true
    val scheme = if (darkTheme) darkColorScheme(
        primary = Color(0xFFBFC7D0), secondary = Color(0xFF858F9A),
        background = Color(0xFF090C10), surface = Color(0xFF171C22), surfaceVariant = Color(0xFF222932), outlineVariant = Color(0xFF626D78),
        onBackground = Color(0xFFF0F2F4), onSurface = Color(0xFFF0F2F4),
        onSurfaceVariant = Color(0xFFA5AFB9)
    ) else lightColorScheme(
        primary = Color(0xFF424B55), secondary = Color(0xFF68737E),
        background = Color(0xFFF1F3F5), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE4E8EC), outlineVariant = Color(0xFF9AA4AE),
        onBackground = Color(0xFF171C22), onSurface = Color(0xFF171C22),
        onSurfaceVariant = Color(0xFF59636E)
    )
    androidx.compose.runtime.SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            window.statusBarColor = if (darkTheme) android.graphics.Color.rgb(9, 12, 16) else android.graphics.Color.rgb(241, 243, 245)
            window.navigationBarColor = if (darkTheme) android.graphics.Color.rgb(9, 12, 16) else android.graphics.Color.rgb(241, 243, 245)
            window.decorView.systemUiVisibility = if (darkTheme) 0 else
                android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }
     MaterialTheme(colorScheme = scheme) {
        var showCinematicIntro by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(1750)
            showCinematicIntro = false
        }
        var serverOff by remember { mutableStateOf(false) }
        var accessBlocked by remember { mutableStateOf(VyroxTelemetry.isBlocked(context)) }
        LaunchedEffect(Unit) {
            runCatching { VyroxTelemetry.track(context, "app_open") }
            while (true) {
                kotlinx.coroutines.delay(60_000)
                runCatching { VyroxTelemetry.track(context, "heartbeat") }
                accessBlocked = VyroxTelemetry.isBlocked(context)
            }
        }
        LaunchedEffect(Unit) {
            while (true) {
                VyroxTelemetry.checkMaintenance(context)?.let { serverOff = it }
                kotlinx.coroutines.delay(30_000)
            }
        }
        Box(Modifier.fillMaxSize()) {
            VyroxAppShellContent(theme, onThemeChange = { selected ->
                theme = selected
                uiPrefs.edit().putString("theme", selected).apply()
            })
            VyroxAnimatedNoticeHost()
            VyroxNetworkStatusPrompt()
            if (accessBlocked) {
                Surface(
                    color = Color(0xFF3A2428),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(.94f).padding(top = 8.dp)
                ) {
                    Text(
                        "VYROX ACCESS BLOCKED  ·  CONTACT OWNER",
                        color = Color(0xFFF0DADD),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = .8.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                    )
                }
            }
            if (serverOff) {
                Surface(
                    color = Color(0xFF252A30),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(.94f).padding(top = 8.dp)
                ) {
                    Text(
                        "VYROX SERVER OFF",
                        color = Color(0xFFE2E6EA),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                    )
                }
            }
            if (showCinematicIntro) {
                Box(Modifier.fillMaxSize()) { VyroxCinematicIntro() }
            }
         }
    }
}


@Composable
private fun VyroxNetworkStatusPrompt() {
    val context = LocalContext.current
    val connectivity = remember(context) {
        context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as android.net.ConnectivityManager
    }
    fun hasValidatedInternet(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
    var online by remember(connectivity) { mutableStateOf(hasValidatedInternet()) }
    var dismissed by remember { mutableStateOf(false) }

    DisposableEffect(connectivity) {
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            private fun refresh() {
                val connected = hasValidatedInternet()
                online = connected
                if (connected) dismissed = false
            }
            override fun onAvailable(network: android.net.Network) = refresh()
            override fun onLost(network: android.net.Network) = refresh()
            override fun onCapabilitiesChanged(
                network: android.net.Network,
                networkCapabilities: android.net.NetworkCapabilities
            ) = refresh()
        }
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { connectivity.unregisterNetworkCallback(callback) } }
    }

    if (!online && !dismissed) {
        AlertDialog(
            onDismissRequest = { dismissed = true },
            title = { Text("INTERNET CONNECTION REQUIRED", fontWeight = FontWeight.Bold) },
            text = {
                Text("VYROX needs an internet connection for WePlay profile lookup and online services. Turn on Wi-Fi or mobile data, then return to the app.")
            },
            confirmButton = {
                TextButton(onClick = {
                    dismissed = true
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            context.startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                        } else {
                            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                        }
                    }.onFailure {
                        runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                    }
                }) { Text("TURN ON INTERNET") }
            },
            dismissButton = {
                TextButton(onClick = { dismissed = true }) { Text("LATER") }
            }
        )
    }
}

@Composable
private fun VyroxCinematicIntro() {
    val context = LocalContext.current
    val motion = vyroxMotionDuration(context, 720)
    val entrance by androidx.compose.animation.core.animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(motion, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "vyroxLogoEntrance"
    )
    val subtitle by androidx.compose.animation.core.animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(vyroxMotionDuration(context, 560), delayMillis = if (motion == 0) 0 else 180),
        label = "vyroxSubtitleReveal"
    )
    val lineReveal by androidx.compose.animation.core.animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(vyroxMotionDuration(context, 520), delayMillis = if (motion == 0) 0 else 260),
        label = "vyroxIntroLine"
    )
    val sweep = if (motion > 0) {
        val transition = rememberInfiniteTransition(label = "vyroxLogoSweep")
        transition.animateFloat(
            initialValue = -190f, targetValue = 390f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = tween(vyroxMotionDuration(context, 1250), easing = androidx.compose.animation.core.LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "silverLogoSweep"
        ).value
    } else 0f
    Box(Modifier.fillMaxSize().background(Color(0xFF090C10)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_vyrox),
                contentDescription = "VYROX metallic V emblem",
                modifier = Modifier.size(78.dp).graphicsLayer {
                    alpha = entrance
                    scaleX = .82f + .18f * entrance
                    scaleY = .82f + .18f * entrance
                }
            )
            Box(Modifier.width(220.dp).height(70.dp), contentAlignment = Alignment.Center) {
                Text(
                    "VYROX", color = Color(0xFFE0E5EA), fontSize = 36.sp,
                    fontWeight = FontWeight.Black, letterSpacing = 6.sp,
                    modifier = Modifier.graphicsLayer {
                        alpha = entrance
                        scaleX = .78f + .22f * entrance
                        scaleY = .78f + .22f * entrance
                        translationY = (1f - entrance) * 18f
                    }
                )
                Box(Modifier.fillMaxHeight().width(46.dp).graphicsLayer { translationX = sweep }
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .38f), Color.Transparent))))
            }
            Text(
                "DRAWING WORKSPACE", color = Color(0xFF929DA8), fontSize = 9.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 2.2.sp,
                modifier = Modifier.graphicsLayer { alpha = subtitle; translationY = (1f - subtitle) * 7f }
            )
            Box(Modifier.width(74.dp * lineReveal).height(1.dp).background(Color(0xFF7E8995)))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VyroxAppShellContent(theme: String, onThemeChange: (String) -> Unit) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf(VyroxPage.HOME) }
    BackHandler(enabled = page == VyroxPage.HELP) { page = VyroxPage.HOME }
    // Refresh UI was removed; permission state still updates automatically on resume.
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val setupPrefs = remember(context) { context.getSharedPreferences("vyrox_permission_setup", android.content.Context.MODE_PRIVATE) }
    val weplayPrefs = remember(context) { context.getSharedPreferences("vyrox_weplay_registration", android.content.Context.MODE_PRIVATE) }
    var weplayRegistrationComplete by remember(weplayPrefs) {
        mutableStateOf(weplayPrefs.getBoolean("registration_complete", false))
    }
    var savedWeplayId by remember(weplayPrefs) {
        mutableStateOf(weplayPrefs.getString("weplay_user_id", "").orEmpty())
    }
    var savedWeplayNickname by remember(weplayPrefs) {
        mutableStateOf(weplayPrefs.getString("weplay_nickname", "").orEmpty())
    }
    var savedWeplayCharm by remember(weplayPrefs) {
        mutableStateOf(weplayPrefs.getString("weplay_charm", "").orEmpty())
    }
    var savedWeplayPhoto by remember(weplayPrefs) {
        mutableStateOf(weplayPrefs.getString("weplay_profile_photo", "").orEmpty())
    }
    var showWePlayRegistration by remember { mutableStateOf(false) }
    var firstRunSetupComplete by remember(setupPrefs) {
        mutableStateOf(setupPrefs.getBoolean("first_run_complete", false))
    }
    var restrictionsConfirmed by remember(setupPrefs) { mutableStateOf(setupPrefs.getBoolean("restricted_settings_confirmed", false)) }
    var restrictionsVisible by remember(setupPrefs) { mutableStateOf(setupPrefs.getBoolean("accessibility_settings_opened", false)) }
    var overlayGranted by remember { mutableStateOf(Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)) }
    var accessibilityGranted by remember {
        mutableStateOf(Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.contains(context.packageName, true) } == true)
    }
    var notificationGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    var backgroundUnrestricted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            (context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName))
    }
    fun refreshSetupPermissions() {
        overlayGranted = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)
        accessibilityGranted = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.contains(context.packageName, true) } == true
        notificationGranted = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        backgroundUnrestricted = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            (context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)
        if (!firstRunSetupComplete && accessibilityGranted && overlayGranted) {
            setupPrefs.edit().putBoolean("first_run_complete", true).apply()
            firstRunSetupComplete = true
        }
    }
    val hostLifecycle = (context as? androidx.activity.ComponentActivity)?.lifecycle
    LaunchedEffect(Unit) { refreshSetupPermissions() }
    DisposableEffect(hostLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) refreshSetupPermissions()
        }
        hostLifecycle?.addObserver(observer)
        onDispose { hostLifecycle?.removeObserver(observer) }
    }
    val notificationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> notificationGranted = granted }

    // Keep the main app shell mounted during first-run setup. This ensures the Home
    // header and Floating ON/OFF control are identical on first launch and later launches.
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = firstRunSetupComplete,
        modifier = Modifier.pointerInput(drawer, firstRunSetupComplete) {
            var edgeDrag = false
            var dragged = 0f
            detectHorizontalDragGestures(
                onDragStart = { start -> edgeDrag = firstRunSetupComplete && start.x <= 28.dp.toPx(); dragged = 0f },
                onHorizontalDrag = { _, amount ->
                    if (edgeDrag) {
                        dragged += amount
                        if (dragged > 48f) {
                            edgeDrag = false
                            scope.launch { if (!drawer.isOpen) drawer.open() }
                        }
                    }
                },
                onDragEnd = { edgeDrag = false; dragged = 0f },
                onDragCancel = { edgeDrag = false; dragged = 0f }
            )
        },
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = ShellCard,
                modifier = Modifier.fillMaxWidth(0.86f).widthIn(max = 300.dp)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("VYROX", color = ShellText, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    
                }
                HorizontalDivider(color = ShellViolet.copy(alpha = .48f))
                listOf(VyroxPage.HOME, VyroxPage.SMART_FRAME, VyroxPage.DRAWING_VIEW, VyroxPage.WEPLAY_PROFILE, VyroxPage.SETTINGS, VyroxPage.HELP).forEachIndexed { index, item ->
                    var rowVisible by remember(item) { mutableStateOf(false) }
                    LaunchedEffect(drawer.isOpen, item) {
                        if (drawer.isOpen) { kotlinx.coroutines.delay(index * 32L); rowVisible = true }
                        else rowVisible = false
                    }
                    val rowAlpha by androidx.compose.animation.core.animateFloatAsState(
                        if (rowVisible) 1f else 0f, animationSpec = tween(vyroxMotionDuration(context, 160)), label = "drawer-row-alpha"
                    )
                    val rowOffset by androidx.compose.animation.core.animateDpAsState(
                        if (rowVisible) 0.dp else 8.dp, animationSpec = tween(vyroxMotionDuration(context, 180)), label = "drawer-row-offset"
                    )
                    NavigationDrawerItem(
                        label = { Text(item.label, fontWeight = if (page == item) FontWeight.Bold else FontWeight.Medium) },
                        icon = { Text(item.icon, color = shellAccent(item), fontSize = 19.sp, fontWeight = FontWeight.Bold) },
                        selected = page == item,
                        onClick = { page = item; scope.launch { drawer.close() } },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp).graphicsLayer { alpha = rowAlpha }.offset(y = rowOffset),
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
                            // Exit must never erase saved drawing plans, queued images, or project data.
                            // Pause active automation and stop overlay services only.
                            VyroxDrawingSession.pause()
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
                    Text("🚪", color = Color(0xFF858F9A), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("EXIT APP", color = Color(0xFFBFC7D0), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    ) {
        Scaffold(
            modifier = Modifier
                .background(
                    when (page) {
                        VyroxPage.SMART_FRAME, VyroxPage.DRAWING_VIEW -> Brush.linearGradient(
                            listOf(Color(0xFF07090D), Color(0xFF171D25), Color(0xFF090C10))
                        )
                        VyroxPage.SETTINGS, VyroxPage.QUEUE -> Brush.radialGradient(
                            colors = listOf(Color(0xFF697581).copy(alpha = .13f), Color(0xFF252C34).copy(alpha = .15f), Color(0xFF090C10)),
                            radius = 1250f
                        )
                        VyroxPage.HOME -> Brush.linearGradient(
                            listOf(Color(0xFF090C10), Color(0xFF303943), Color(0xFF151B22), Color(0xFF080B0F))
                        )
                        else -> Brush.linearGradient(listOf(Color(0xFF090C10), Color(0xFF252C34), Color(0xFF11161C), Color(0xFF090C10)))
                    }
                )
                .drawBehind {
                    when (page) {
                        VyroxPage.SMART_FRAME, VyroxPage.DRAWING_VIEW -> {
                            val gap = 34.dp.toPx()
                            val line = Color(0xFF9AA4AE).copy(alpha = .075f)
                            var x = -size.height
                            while (x < size.width + size.height) {
                                drawLine(line, androidx.compose.ui.geometry.Offset(x, 0f),
                                    androidx.compose.ui.geometry.Offset(x + size.height, size.height), strokeWidth = 1.dp.toPx())
                                x += gap
                            }
                            var y = 0f
                            while (y < size.height) {
                                drawLine(line, androidx.compose.ui.geometry.Offset(0f, y),
                                    androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = 1.dp.toPx())
                                y += gap
                            }
                        }
                        VyroxPage.HOME -> {
                            // Liquid-metal ribbons: low-contrast highlights, no bright hotspot.
                            val ribbon = Color(0xFFBFC7D0).copy(alpha = .035f)
                            for (i in 0..5) {
                                val y = size.height * (i / 5f)
                                drawLine(ribbon, androidx.compose.ui.geometry.Offset(-size.width * .15f, y),
                                    androidx.compose.ui.geometry.Offset(size.width * 1.1f, y - size.height * .12f),
                                    strokeWidth = 18.dp.toPx())
                            }
                            drawRect(Brush.radialGradient(
                                listOf(Color(0xFFCAD1D8).copy(alpha = .055f), Color.Transparent),
                                center = androidx.compose.ui.geometry.Offset(size.width * .72f, size.height * .18f),
                                radius = size.minDimension * .72f
                            ))
                        }
                        VyroxPage.SETTINGS, VyroxPage.QUEUE -> {
                            // Silver-smoke layers for settings and queue.
                            drawRect(Brush.radialGradient(
                                listOf(Color(0xFFADB7C1).copy(alpha = .075f), Color.Transparent),
                                center = androidx.compose.ui.geometry.Offset(size.width * .82f, size.height * .24f),
                                radius = size.minDimension * .78f
                            ))
                            drawRect(Brush.radialGradient(
                                listOf(Color(0xFF697581).copy(alpha = .065f), Color.Transparent),
                                center = androidx.compose.ui.geometry.Offset(size.width * .12f, size.height * .76f),
                                radius = size.minDimension * .82f
                            ))
                        }
                        else -> Unit
                    }
                },
            containerColor = Color.Transparent,
            topBar = {
                if (firstRunSetupComplete) Row(
                    Modifier.fillMaxWidth().statusBarsPadding().background(ShellBg).padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Column(
                        modifier = Modifier.width(40.dp).height(22.dp)
                            .clickable {
                                scope.launch { if (drawer.isOpen) drawer.close() else drawer.open() }
                            }.padding(vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Box(Modifier.width(19.dp).height(2.dp).background(ShellBlue, RoundedCornerShape(2.dp)))
                        Box(Modifier.width(19.dp).height(2.dp).background(ShellBlue, RoundedCornerShape(2.dp)))
                    }
                    Column(
                        Modifier.weight(1f).clickable(enabled = drawer.isOpen) {
                            scope.launch { drawer.close() }
                        },
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            if (page == VyroxPage.HOME) "VYROX" else page.label.uppercase(),
                            color = ShellText, fontSize = VyroxDesign.TYPE_SECTION.sp, fontWeight = FontWeight.ExtraBold,
                            letterSpacing = .7.sp, maxLines = 1, softWrap = false
                        )
                        if (page == VyroxPage.HOME) {
                            Text("OBITO UCHIHA", color = ShellMuted, fontSize = 8.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = 1.35.sp, maxLines = 1)
                        }
                    }
                    if (page != VyroxPage.DRAWING_VIEW) {
                        FloatingLauncherControls(compact = true)
                    }
                }
            },
            bottomBar = {},
        ) { padding ->
            if (!weplayRegistrationComplete || (page == VyroxPage.WEPLAY_PROFILE && showWePlayRegistration)) {
                VyroxWePlayRegistrationPage(
                    initialUserId = savedWeplayId,
                    onConfirmed = { data ->
                        weplayPrefs.edit()
                            .putString("weplay_user_id", data.uid)
                            .putString("weplay_nickname", data.nickname)
                            .putString("weplay_charm", data.charm)
                            .putString("weplay_profile_photo", data.profilePicUrl.orEmpty())
                            .putBoolean("registration_complete", true)
                            .apply()
                        savedWeplayId = data.uid
                        savedWeplayNickname = data.nickname
                        savedWeplayCharm = data.charm
                        savedWeplayPhoto = data.profilePicUrl.orEmpty()
                        weplayRegistrationComplete = true
                        showWePlayRegistration = false
                    }
                )
            } else if (!firstRunSetupComplete) {
                VyroxPermissionsPage(
                    restrictionsConfirmed, restrictionsVisible, accessibilityGranted,
                    notificationGranted, overlayGranted, backgroundUnrestricted,
                    onOpenBackgroundSettings = {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    },
                    onOpenRestrictedSettings = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    },
                    onConfirmRestrictions = {
                        setupPrefs.edit().putBoolean("restricted_settings_confirmed", true).apply()
                        restrictionsConfirmed = true
                    },
                    onOpenAccessibility = {
                        setupPrefs.edit().putBoolean("accessibility_settings_opened", true).apply()
                        restrictionsVisible = true
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRequestNotification = {
                        if (Build.VERSION.SDK_INT >= 33) notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    },
                    onOpenOverlay = {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }
                )
            } else Box(Modifier.fillMaxSize().padding(padding)) {
                    val dashboardPage = page in setOf(VyroxPage.HOME, VyroxPage.DRAWING_VIEW, VyroxPage.QUEUE)
                    VyroxDashboard(
                        page = when (page) {
                            VyroxPage.HOME -> "DRAWING"
                            VyroxPage.DRAWING_VIEW -> "DRAWING_VIEW"
                            else -> page.name
                        },
                        modifier = if (dashboardPage) Modifier.fillMaxSize() else Modifier.size(0.dp)
                    )
                    AnimatedContent(
                        targetState = page,
                        transitionSpec = {
                            (slideInHorizontally(animationSpec = tween(vyroxMotionDuration(context, 220))) { it / 12 } +
                                fadeIn(animationSpec = tween(vyroxMotionDuration(context, 220))) +
                                scaleIn(initialScale = .985f, animationSpec = tween(vyroxMotionDuration(context, 220)))) togetherWith
                                (slideOutHorizontally(animationSpec = tween(vyroxMotionDuration(context, 180))) { -it / 18 } +
                                    fadeOut(animationSpec = tween(vyroxMotionDuration(context, 180))) +
                                    androidx.compose.animation.scaleOut(targetScale = .985f, animationSpec = tween(vyroxMotionDuration(context, 180))))
                        },
                        label = "vyrox-page-slide-fade"
                    ) { targetPage ->
                        when (targetPage) {
                            VyroxPage.HOME, VyroxPage.DRAWING_VIEW, VyroxPage.QUEUE -> Unit
                            VyroxPage.SMART_FRAME -> SmartDrawingFramePage(onSaveAndExit = { page = VyroxPage.HOME })
                            VyroxPage.DRAWING, VyroxPage.TOOLS, VyroxPage.QUEUE -> Unit
                            VyroxPage.SETTINGS -> VyroxSettingsPage(theme, onThemeChange)
                            VyroxPage.HELP -> HelpSupportPage()
                            VyroxPage.WEPLAY_PROFILE -> VyroxWePlayProfilePage(
                                uid = savedWeplayId,
                                nickname = savedWeplayNickname,
                                charm = savedWeplayCharm,
                                photoUrl = savedWeplayPhoto,
                                onVerify = { showWePlayRegistration = true }
                            )
                        }
                    }
            }
        }
    }
}

@Composable
private fun SmartDrawingFramePage(onSaveAndExit: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ShellCard(
            "SMART DRAWING FRAME",
            "Position and control the precision frame over your drawing app.",
            "▣"
        ) {
            Text(
                "Enable the frame when you are ready to align the drawing area. Overlay permission is required.",
                color = ShellMuted,
                fontSize = 11.sp
            )
            SmartDrawingFrameControl(Modifier.fillMaxWidth(), onSaveAndExit = onSaveAndExit)
        }
    }
}

@Composable
private fun VyroxPermissionsPage(
    restrictionsConfirmed: Boolean,
    restrictionsVisible: Boolean,
    accessibilityGranted: Boolean,
    notificationGranted: Boolean,
    overlayGranted: Boolean,
    backgroundUnrestricted: Boolean,
    onOpenBackgroundSettings: () -> Unit,
    onOpenRestrictedSettings: () -> Unit,
    onConfirmRestrictions: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenOverlay: () -> Unit
) {
    VyroxFirstLaunchPermissionSetup(
        restrictionsConfirmed = restrictionsConfirmed,
        restrictionsVisible = restrictionsVisible,
        accessibilityGranted = accessibilityGranted,
        notificationGranted = notificationGranted,
        overlayGranted = overlayGranted,
        backgroundUnrestricted = backgroundUnrestricted,
        onOpenBackgroundSettings = onOpenBackgroundSettings,
        onOpenRestrictedSettings = onOpenRestrictedSettings,
        onConfirmRestrictions = onConfirmRestrictions,
        onOpenAccessibility = onOpenAccessibility,
        onRequestNotification = onRequestNotification,
        onOpenOverlay = onOpenOverlay
    )
}

@Composable
private fun VyroxSettingsPage(theme: String, onThemeChange: (String) -> Unit) {
    val context = LocalContext.current
    val drawingPrefs = remember(context) {
        context.getSharedPreferences("vyrox_drawing_settings", android.content.Context.MODE_PRIVATE)
    }
    val uiPrefs = remember(context) {
        context.getSharedPreferences("vyrox_ui_settings", android.content.Context.MODE_PRIVATE)
    }
    var drawingSpeed by remember(drawingPrefs) {
        mutableFloatStateOf(VyroxDrawingSpeed.normalize(drawingPrefs.getFloat("default_speed", VyroxDrawingSpeed.DEFAULT)))
    }
    var keepScreenOn by remember(uiPrefs) {
        mutableStateOf(uiPrefs.getBoolean("keep_screen_on", false))
    }
    SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            if (keepScreenOn) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard("Appearance", "Fixed monochrome interface", "◐") {
            Text("BLACK & GREY  ·  DARK MODE", color = ShellText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            
        }
        ShellCard("Drawing Speed", "Default pace used for new drawing sessions", "↗") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("PRECISE", color = ShellMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("${drawingSpeed.toInt()} / 15", color = ShellText, fontSize = 18.sp, fontWeight = FontWeight.Black)
                Text("FAST", color = ShellMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Slider(value = drawingSpeed, onValueChange = {
                drawingSpeed = VyroxDrawingSpeed.normalize(it)
                drawingPrefs.edit().putFloat("default_speed", drawingSpeed).apply()
                VyroxDrawingSession.updateMasterSpeed(drawingSpeed)
            }, valueRange = 1f..15f, steps = 13)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VyroxDrawingSpeed.PRESETS.forEach { (label, value) ->
                    val selected = kotlin.math.abs(drawingSpeed - value) < .01f
                    OutlinedButton(onClick = {
                        drawingSpeed = if (selected) {
                            if (value == VyroxDrawingSpeed.MAX) value - 1f else value + 1f
                        } else value
                        drawingPrefs.edit().putFloat("default_speed", drawingSpeed).apply()
                        VyroxDrawingSession.updateMasterSpeed(drawingSpeed)
                    }, modifier = Modifier.weight(1f).height(34.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) ShellViolet else ShellMuted.copy(alpha = .45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (selected) ShellViolet else ShellMuted)) {
                        Text(label, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        // Backend endpoint and installation registration are managed internally.
        // Keep API configuration out of the normal user's Settings UI.
        ShellCard("Display", "Keep VYROX visible while you work", "◉") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Keep screen on", color = ShellText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    
                }
                val switchScale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (keepScreenOn) 1f else .96f,
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = .62f, stiffness = 620f
                    ),
                    label = "keepScreenSpring"
                )
                Switch(
                    checked = keepScreenOn,
                    onCheckedChange = {
                        keepScreenOn = it
                        uiPrefs.edit().putBoolean("keep_screen_on", it).apply()
                    },
                    modifier = Modifier.graphicsLayer {
                        scaleX = if (vyroxMotionDuration(context, 1) == 0) 1f else switchScale
                        scaleY = if (vyroxMotionDuration(context, 1) == 0) 1f else switchScale
                    }
                )
            }
        }

    }
}

@Composable
private fun VyroxFirstLaunchPermissionSetup(
    restrictionsConfirmed: Boolean,
    restrictionsVisible: Boolean,
    accessibilityGranted: Boolean,
    notificationGranted: Boolean,
    overlayGranted: Boolean,
    backgroundUnrestricted: Boolean,
    onOpenBackgroundSettings: () -> Unit,
    onOpenRestrictedSettings: () -> Unit,
    onConfirmRestrictions: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenOverlay: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(Color(0xFF08080B)).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("VYROX", color = Color(0xFFE0E5EA), fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = .8.sp)
                Text("PERMISSIONS", color = Color(0xFF929DA8), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
            Text("◈", color = Color(0xFF929DA8), fontSize = 25.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Text("APP PERMISSIONS", color = Color(0xFFBFC2C8), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
        
        PermissionSetupCard(
            "01  ·  ACCESSIBILITY",
            "Required for VYROX drawing automation. Enable VYROX Drawing Automation in Android Accessibility settings.",
            accessibilityGranted, if (accessibilityGranted) "ENABLED" else "ENABLE ACCESSIBILITY",
            if (accessibilityGranted) ({}) else onOpenAccessibility
        )

        if (restrictionsVisible) {
            if (!restrictionsConfirmed) {
                PermissionSetupCard(
                    "02  ·  RESTRICTED SETTINGS",
                    "Open Android App Info and allow restricted settings if Android shows that option. Android does not expose a reliable status API, so this is a manual check.",
                    false, "OPEN APP INFO", onOpenRestrictedSettings
                )
                OutlinedButton(onClick = onConfirmRestrictions, modifier = Modifier.fillMaxWidth()) {
                    Text("I'VE CHECKED RESTRICTED SETTINGS")
                }
            } else {
                PermissionSetupCard(
                    "02  ·  RESTRICTED SETTINGS",
                    "Manually checked by you. Android does not expose this setting for automatic verification.",
                    true, "MANUALLY CHECKED", {}
                )
            }
        }

        PermissionSetupCard(
            "03  ·  NOTIFICATIONS",
            "Optional. Used for drawing status and foreground-service notifications. This does not block the app.",
            notificationGranted, if (notificationGranted) "ALLOWED" else "ALLOW NOTIFICATIONS",
            if (notificationGranted) ({}) else onRequestNotification
        )
        PermissionSetupCard(
            "04  ·  FLOATING / OVERLAY",
            "Required for the Floating Controller and Smart Drawing Frame to appear over other apps.",
            overlayGranted, if (overlayGranted) "ENABLED" else "ENABLE FLOATING ACCESS",
            if (overlayGranted) ({}) else onOpenOverlay
        )
        PermissionSetupCard(
            "05  ·  BACKGROUND RUNNING · OPTIONAL",
            "Android has no separate background-running permission. VYROX uses a foreground service; battery restrictions can still delay it. Manage battery optimisation here.",
            backgroundUnrestricted,
            if (backgroundUnrestricted) "UNRESTRICTED" else "OPEN BATTERY SETTINGS",
            if (backgroundUnrestricted) ({}) else onOpenBackgroundSettings
        )
    }
}

@Composable
private fun PermissionSetupCard(
    title: String,
    description: String,
    enabled: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val pulseDuration = vyroxMotionDuration(LocalContext.current, 850)
    val alpha = if (pulseDuration > 0) {
        val transition = rememberInfiniteTransition(label = "permission-status")
        transition.animateFloat(
            initialValue = 0.48f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(animation = tween(pulseDuration), repeatMode = RepeatMode.Reverse),
            label = "status-blink"
        ).value
    } else 1f
    val statusColor = if (enabled) Color(0xFF62C995) else Color(0xFF929DA8)
    // Permission action buttons use the same monochrome grey as the rest of VYROX.
    val actionAccent = MaterialTheme.colorScheme.primary
    val actionGlyph = when {
        enabled -> "✓"
        actionLabel.contains("ACCESSIBILITY", true) -> "◎"
        actionLabel.contains("APP INFO", true) -> "ⓘ"
        actionLabel.contains("NOTIFICATION", true) -> "♧"
        actionLabel.contains("FLOATING", true) -> "◈"
        actionLabel.contains("BATTERY", true) -> "ϟ"
        else -> "→"
    }
    Column(
        Modifier.fillMaxWidth().animateContentSize()
            .background(Brush.linearGradient(listOf(Color(0xFF171C22), Color(0xFF090C10), Color(0xFF222932))), RoundedCornerShape(12.dp))
            .border(1.4.dp, Color(0xFF929DA8).copy(alpha = .88f), RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = ShellText, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(10.dp).background(statusColor.copy(alpha = alpha), RoundedCornerShape(50))
                    .shadow(if (enabled) 8.dp else 5.dp, RoundedCornerShape(50), ambientColor = statusColor, spotColor = statusColor)
            )
            Spacer(Modifier.width(7.dp))
            Text(if (enabled) "ON" else "OFF", color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
        }
        
        Button(
            onClick = onAction,
            enabled = !enabled,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = actionAccent,
                disabledContainerColor = Color(0xFF303943),
                disabledContentColor = Color(0xFF929DA8)
            )
        ) {
            Text("$actionGlyph  $actionLabel", fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
    }
}

@Composable
private fun VyroxFeaturePage(title: String, description: String, details: List<String>, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShellCard(title, "", "V") {
            details.forEach { Text("•  $it", color = ShellText, fontSize = 13.sp) }
            Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = ShellViolet)) { Text(action) }
        }
    }
}

@Composable
private fun ShellCard(title: String, subtitle: String, icon: String, content: @Composable ColumnScope.() -> Unit = {}) {
    val context = LocalContext.current
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val cardAlpha by androidx.compose.animation.core.animateFloatAsState(if (entered) 1f else 0f, tween(vyroxMotionDuration(context, 240)), label = "cardEntranceAlpha")
    val cardOffset by androidx.compose.animation.core.animateDpAsState(if (entered) 0.dp else 9.dp, tween(vyroxMotionDuration(context, 260)), label = "cardEntranceOffset")
    Column(
        Modifier.fillMaxWidth().graphicsLayer { alpha = cardAlpha }.offset(y = cardOffset).animateContentSize()
            .shadow(10.dp, RoundedCornerShape(7.dp), ambientColor = VyroxDesign.AmbientCyan, spotColor = VyroxDesign.AmbientBlue)
            .background(VyroxDesign.GlassBrush, RoundedCornerShape(7.dp))
            .border(1.dp, VyroxDesign.GlassEdge, RoundedCornerShape(7.dp))
            .padding(VyroxDesign.SPACE_2.dp),
        verticalArrangement = Arrangement.spacedBy(VyroxDesign.SPACE_1.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val iconAccent = ShellBlue
            Box(Modifier.size(30.dp).shadow(3.dp, RoundedCornerShape(9.dp), ambientColor = iconAccent.copy(alpha = .35f), spotColor = iconAccent.copy(alpha = .25f)).background(Brush.linearGradient(listOf(iconAccent.copy(alpha = .24f), iconAccent.copy(alpha = .07f))), RoundedCornerShape(9.dp))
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


@Composable
private fun HelpSupportPage() {
    val context = LocalContext.current
    val ownerId = "384969427"
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("HELP & SUPPORT", color = ShellText, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = .8.sp)
            Text("Need assistance? Reach the VYROX owner through WePlay.", color = ShellMuted, fontSize = 12.sp)
        }

        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF073744), Color(0xFF10191D), Color(0xFF4A3A12))), cardShape)
                .border(1.dp, Color(0xFF00C9E8).copy(alpha = .55f), cardShape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(
                    painter = painterResource(id = R.drawable.owner_weplay_mascot),
                    contentDescription = "VYROX owner WePlay mascot",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(62.dp).clip(RoundedCornerShape(15.dp))
                        .border(1.5.dp, Color(0xFFFFD84A), RoundedCornerShape(15.dp))
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("OBITO UCHIHA", color = ShellText, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .45.sp)
                    Text("VYROX OWNER", color = ShellMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("WePlay Profile", color = ShellMuted, fontSize = 11.sp)
                }
                Text("OWNER", color = Color(0xFFFFE36A), fontSize = 8.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(Color(0xFFFFD84A).copy(alpha = .16f), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 5.dp))
            }
            HorizontalDivider(color = Color(0xFF00C9E8).copy(alpha = .35f))
            Text("OFFICIAL OWNER · WEPLAY ID", color = ShellMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .22f), RoundedCornerShape(9.dp))
                    .border(1.dp, Color(0xFF00C9E8).copy(alpha = .4f), RoundedCornerShape(9.dp))
                    .padding(start = 12.dp, end = 7.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(ownerId, color = ShellText, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("VYROX Owner WePlay ID", ownerId))
                    Toast.makeText(context, "Owner WePlay ID copied", Toast.LENGTH_SHORT).show()
                }) {
                    Text("COPY ID", color = Color(0xFF7DEBFA), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Text(
                "OFFICIAL WEPLAY OWNER CONTACT",
                color = ShellMuted, fontSize = 11.sp
            )
        }

        Column(
            Modifier.fillMaxWidth().background(ShellCard, cardShape)
                .border(1.dp, Color(0xFF00C9E8).copy(alpha = .35f), cardShape).padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("CONTACT THE OWNER ON WEPLAY", color = ShellText, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .35.sp)
            Text(
                "For app support, questions, or assistance, contact the VYROX owner directly on WePlay.",
                color = ShellMuted, fontSize = 11.sp
            )
            listOf(
                "1. Tap COPY ID above.",
                "2. Open the WePlay app.",
                "3. Search for WePlay ID 384969427.",
                "4. Search for Obito Uchiha and send a message on WePlay."
            ).forEach { step ->
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 4.dp).size(5.dp).background(Color(0xFFFFD83D), RoundedCornerShape(50)))
                    Text(step, color = ShellText, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().background(Color(0xFF20262D), RoundedCornerShape(9.dp)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top
        ) {
            Text("i", color = ShellText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(
                "Please include your VYROX app version and a short description of the issue when contacting support. Never share your password or verification codes.",
                color = ShellMuted, fontSize = 10.sp, lineHeight = 15.sp
            )
        }
        Text("VYROX · OWNER SUPPORT", color = ShellMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.7.sp, modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

 
@Composable
private fun VyroxWePlayProfilePage(
    uid: String,
    nickname: String,
    charm: String,
    photoUrl: String,
    onVerify: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("WEPLAY PROFILE", color = ShellText, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = .8.sp)
        Text("Verified account details are saved locally on this device.", color = ShellMuted, fontSize = 12.sp)
        Column(
            Modifier.fillMaxWidth().background(ShellCard, RoundedCornerShape(16.dp))
                .border(1.dp, ShellViolet.copy(alpha = .55f), RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (photoUrl.isNotBlank()) {
                    coil.compose.AsyncImage(
                        model = photoUrl,
                        contentDescription = "WePlay profile photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(66.dp).clip(RoundedCornerShape(13.dp))
                    )
                } else {
                    Box(Modifier.size(66.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center) {
                        Text("W", color = ShellText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(nickname.ifBlank { "No verified profile" }, color = ShellText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(if (uid.isBlank()) "No WePlay ID saved" else "WEPLAY ID · $uid",
                        color = ShellMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            HorizontalDivider(color = ShellViolet.copy(alpha = .3f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("CHARMS", color = ShellMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(charm.ifBlank { "Not available" }, color = ShellText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("STATUS", color = ShellMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(if (uid.isNotBlank() && nickname.isNotBlank()) "SAVED PROFILE" else "NOT VERIFIED",
                    color = if (uid.isNotBlank() && nickname.isNotBlank()) Color(0xFF8FD5AE) else ShellMuted,
                    fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Button(onClick = onVerify, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text(if (uid.isBlank()) "VERIFY WEPLAY ID" else "VERIFY / UPDATE WEPLAY ID",
                fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
        }
    }
}

@Composable
private fun VyroxWePlayRegistrationPage(
    initialUserId: String,
    onConfirmed: (WePlayData) -> Unit
) {
    var userId by rememberSaveable { mutableStateOf(initialUserId) }
    var confirmationVisible by rememberSaveable { mutableStateOf(false) }
    var userAgreed by rememberSaveable { mutableStateOf(false) }
    var profileState by remember { mutableStateOf<WePlayProfileState>(WePlayProfileState.Idle) }
    val debugLogs = remember { mutableStateListOf<String>() }
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var lookupJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val lookupScope = rememberCoroutineScope()
    val profileCache = remember { mutableMapOf<String, Pair<Long, WePlayData>>() }
    val validId = userId.length in 6..15 && userId.all { it.isDigit() }

    // Keep the WebView attached to the Compose hierarchy. It is visually hidden,
    // but remains attached so Android does not throttle its page timers.
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { viewContext ->
            android.webkit.WebView(viewContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }.also { webView = it }
        },
        modifier = Modifier.width(1365.dp).height(1.dp).alpha(0.01f)
    )

    val latestWebView by rememberUpdatedState(webView)
    val latestLookupJob by rememberUpdatedState(lookupJob)
    DisposableEffect(Unit) {
        onDispose {
            latestLookupJob?.cancel()
            latestWebView?.stopLoading()
            latestWebView?.destroy()
        }
    }

    fun submitLookup(uid: String) {
        lookupJob?.cancel()
        userAgreed = false
        confirmationVisible = true
        debugLogs.clear()
        debugLogs.add("[START] Verification requested")
        profileState = WePlayProfileState.Loading

        val cached = profileCache[uid]
        if (cached != null && android.os.SystemClock.elapsedRealtime() - cached.first < 10 * 60 * 1000L) {
            val data = cached.second
            profileState = WePlayProfileState.Verified(data.uid, data.nickname, data.charm, data.profilePicUrl)
            return
        }
        profileCache.remove(uid)

        lookupJob = lookupScope.launch {
            try {
                var host = webView
                var attempts = 0
                while (host == null && attempts < 60) {
                    kotlinx.coroutines.delay(50L)
                    host = webView
                    attempts++
                }
                val readyWebView = host
                    ?: throw IllegalStateException("Profile checker is not ready. Please try again.")
                debugLogs.add("[WEBVIEW] Attached WebView ready")
                val data = WePlayWebViewScraper.lookup(uid, readyWebView) { message ->
                    debugLogs.add("[${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())}] $message")
                    while (debugLogs.size > 80) debugLogs.removeAt(0)
                }
                if (data.uid != uid) throw IllegalStateException("WePlay returned a different ID.")
                debugLogs.add("[SUCCESS] Verified profile received and UID matched")
                profileCache[uid] = android.os.SystemClock.elapsedRealtime() to data
                profileState = WePlayProfileState.Verified(
                    data.uid, data.nickname, data.charm, data.profilePicUrl
                )
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                debugLogs.add("[ERROR] Timeout: ${timeout.message ?: "operation timed out"}")
                // A withTimeout failure is a real lookup result, not a user cancellation.
                // If it is rethrown here, the UI remains stuck in Loading forever.
                profileState = WePlayProfileState.UnverifiedFallback(
                    uid,
                    "WePlay did not respond in time. Check your internet connection and try again."
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // Keep deliberate cancellation (for example, changing the entered ID) silent.
                throw cancelled
            } catch (error: Throwable) {
                debugLogs.add("[ERROR] ${error.javaClass.simpleName}: ${error.message ?: "No error message"}")
                profileState = WePlayProfileState.UnverifiedFallback(
                    uid,
                    error.message ?: "Profile details are temporarily unavailable."
                )
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF090C10)).statusBarsPadding()
            .navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Image(
                painter = painterResource(id = R.drawable.ic_vyrox),
                contentDescription = "VYROX emblem",
                modifier = Modifier.size(38.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("VYROX", color = Color(0xFFE0E5EA), fontSize = 22.sp,
                    fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("ACCOUNT REGISTRATION", color = Color(0xFF858F9A), fontSize = 9.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            }
            Text("01 / 02", color = Color(0xFFBFC7D0), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f).height(3.dp).background(Color(0xFFBFC7D0), RoundedCornerShape(4.dp)))
            Box(Modifier.weight(1f).height(3.dp).background(Color(0xFF343D47), RoundedCornerShape(4.dp)))
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("IDENTITY REGISTRATION", color = Color(0xFF858F9A), fontSize = 10.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
            Text("Connect WePlay", color = Color(0xFFF0F2F4), fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold)
            Text("Enter your WePlay ID, then confirm that the ID belongs to you.",
                color = Color(0xFFA5AFB9), fontSize = 12.sp)
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color(0xFF171C22),
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF626D78).copy(alpha = .7f))
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("WEPLAY ACCOUNT", color = Color(0xFFF0F2F4), fontSize = 12.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
                    Spacer(Modifier.weight(1f))
                    Text("ID REQUIRED", color = Color(0xFFBFC7D0), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Text("WEPLAY USER ID", color = Color(0xFFA5AFB9), fontSize = 10.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = .7.sp)
                OutlinedTextField(
                    value = userId,
                    onValueChange = { value ->
                        lookupJob?.cancel()
                        userId = value.filter { it.isDigit() }.take(15)
                        confirmationVisible = false
                        userAgreed = false
                        profileState = WePlayProfileState.Idle
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Enter numeric WePlay ID", color = Color(0xFF858F9A)) },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFFF0F2F4),
                        unfocusedTextColor = Color(0xFFF0F2F4),
                        focusedBorderColor = Color(0xFFBFC7D0),
                        unfocusedBorderColor = Color(0xFF626D78),
                        cursorColor = Color(0xFFBFC7D0)
                    )
                )
                Button(
                    onClick = { submitLookup(userId) },
                    enabled = validId,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFBFC7D0),
                        contentColor = Color(0xFF090C10),
                        disabledContainerColor = Color(0xFF343D47),
                        disabledContentColor = Color(0xFF858F9A)
                    )
                ) {
                    Text("CONTINUE TO ID CONFIRMATION", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        if (confirmationVisible) {
            val verified = profileState as? WePlayProfileState.Verified
            val isLoading = profileState is WePlayProfileState.Loading
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF171C22),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF858F9A))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("CONFIRM YOUR WEPLAY ID", color = Color(0xFFF0F2F4),
                        fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("WEPLAY PROFILE", color = Color(0xFFA5AFB9), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFF222932), RoundedCornerShape(12.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier.size(58.dp).background(Color(0xFF343D47), RoundedCornerShape(12.dp))
                                .border(1.dp, Color(0xFF626D78), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val photoUrl = verified?.profilePicUrl
                            if (!photoUrl.isNullOrBlank()) {
                                coil.compose.AsyncImage(
                                    model = coil.request.ImageRequest.Builder(LocalContext.current)
                                        .data(photoUrl)
                                        .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                                        .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = "WePlay profile photo",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                                )
                            } else if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(25.dp),
                                    color = Color(0xFFBFC7D0),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("?", color = Color(0xFFBFC7D0), fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                verified?.nickname?.let { "PROFILE: $it" } ?: "PROFILE: UNKNOWN",
                                color = Color(0xFFF0F2F4), fontSize = 12.sp, fontWeight = FontWeight.Bold
                            )
                            Text(
                                verified?.nickname?.let { "NICKNAME: $it" } ?: "NICKNAME: UNKNOWN",
                                color = Color(0xFFA5AFB9), fontSize = 10.sp
                            )
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth().background(Color(0xFF222932), RoundedCornerShape(10.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text("WEPLAY ID", color = Color(0xFFA5AFB9), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(userId, color = Color(0xFFF0F2F4), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        HorizontalDivider(color = Color(0xFF626D78).copy(alpha = .5f))
                        Text(
                            verified?.charm?.let { "CHARMS: $it" } ?: "CHARMS: UNKNOWN",
                            color = Color(0xFFF0F2F4), fontSize = 11.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    when (profileState) {
                        WePlayProfileState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = Color(0xFFBFC7D0))
                                Text("Verifying WePlay ID...", color = Color(0xFFBFC7D0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        is WePlayProfileState.Verified -> {
                            Text("✓ PROFILE VERIFIED BY WEPLAY", color = Color(0xFF8FD5AE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        else -> {
                            Text(
                                "Profile details and charms are temporarily unavailable. The ID shown above is the one you entered and has not been verified by WePlay.",
                                color = Color(0xFFA5AFB9), fontSize = 11.sp
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF10151B),
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF626D78).copy(alpha = .65f))
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("LIVE DEBUG CONSOLE", color = Color(0xFFBFC7D0), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .8.sp)
                                Spacer(Modifier.weight(1f))
                                Text(if (isLoading) "RUNNING" else if (verified != null) "SUCCESS" else "STOPPED", color = if (isLoading) Color(0xFFE4C77A) else if (verified != null) Color(0xFF8FD5AE) else Color(0xFFE58A8A), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(
                                Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (debugLogs.isEmpty()) {
                                    Text("Waiting for verification…", color = Color(0xFF858F9A), fontSize = 10.sp)
                                } else {
                                    debugLogs.forEach { line ->
                                        Text(line, color = if (line.contains("ERROR")) Color(0xFFFF9292) else if (line.contains("SUCCESS") || line.contains("FOUND")) Color(0xFF8FD5AE) else Color(0xFFBFC7D0), fontSize = 9.sp)
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = verified != null) {
                            userAgreed = !userAgreed
                        }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Checkbox(
                            checked = userAgreed,
                            enabled = verified != null,
                            onCheckedChange = { userAgreed = it }
                        )
                        Text(
                            "I confirm this is my own WePlay ID and agree to continue.",
                            color = if (verified != null) Color(0xFFF0F2F4) else Color(0xFF858F9A),
                            fontSize = 11.sp
                        )
                    }
                    Button(
                        onClick = {
                            verified?.takeIf { it.uid == userId }?.let { data ->
                                onConfirmed(WePlayData(data.uid, data.nickname, data.charm, data.profilePicUrl))
                            }
                        },
                        enabled = userAgreed && verified?.uid == userId && !isLoading,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFBFC7D0),
                            contentColor = Color(0xFF090C10),
                            disabledContainerColor = Color(0xFF343D47),
                            disabledContentColor = Color(0xFF858F9A)
                        )
                    ) {
                        Text("I AGREE · CONTINUE", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
        Text("NEXT: PERMISSION CENTER", color = Color(0xFF858F9A), fontSize = 9.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(8.dp))
    }
}
