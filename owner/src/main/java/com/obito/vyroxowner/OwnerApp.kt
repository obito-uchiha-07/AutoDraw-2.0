package com.obito.vyroxowner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val OwnerBg = Color(0xFF090C10)
private val OwnerPanel = Color(0xFF171C22)
private val OwnerRaised = Color(0xFF222932)
private val OwnerText = Color(0xFFF0F2F4)
private val OwnerMuted = Color(0xFFA5AFB9)
private val OwnerEdge = Color(0xFF39434D)

private enum class OwnerPage(val title: String, val glyph: String) {
    OVERVIEW("Overview", "⌂"), USERS("Users", "♙"), ACTIVITY("Live Activity", "◷"),
    DEVICES("Devices", "▣"), UPDATES("Update Center", "⇧"), NOTIFICATIONS("Notifications", "◉"),
    SERVER("Server Control", "⏻"), SECURITY("Security", "◇"), AUDIT("Owner History", "≡"),
    SETTINGS("Settings", "⚙")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerApp() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("vyrox_owner_settings", android.content.Context.MODE_PRIVATE) }
    var baseUrl by remember { mutableStateOf(prefs.getString("api_url", "") ?: "") }
    var ownerKey by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var selectedPage by rememberSaveable { mutableStateOf(OwnerPage.OVERVIEW) }
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var apiConnected by remember { mutableStateOf(false) }
    var userQuery by rememberSaveable { mutableStateOf("") }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingTitle by remember { mutableStateOf("") }
    var pendingMessage by remember { mutableStateOf("") }
    var refreshKey by remember { mutableIntStateOf(0) }
    var dashboard by remember { mutableStateOf<OwnerDashboardData?>(null) }
    var users by remember { mutableStateOf<List<OwnerUserData>>(emptyList()) }
    var events by remember { mutableStateOf<List<OwnerEventData>>(emptyList()) }
    var releases by remember { mutableStateOf<List<OwnerReleaseData>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val drawerState = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)

    LaunchedEffect(token, selectedPage, refreshKey, userQuery) {
        if (token.isBlank()) return@LaunchedEffect
        loading = true
        message = ""
        try {
            when (selectedPage) {
                OwnerPage.OVERVIEW, OwnerPage.SERVER -> dashboard = OwnerApi.dashboard(baseUrl, token)
                OwnerPage.USERS, OwnerPage.DEVICES -> users = OwnerApi.users(baseUrl, token, userQuery)
                OwnerPage.ACTIVITY, OwnerPage.AUDIT -> events = OwnerApi.activity(baseUrl, token)
                OwnerPage.UPDATES -> releases = OwnerApi.releases()
                else -> Unit
            }
            apiConnected = true
        } catch (e: Exception) {
            apiConnected = false
            val errorText = e.message ?: "Unable to load server data"
            if (errorText.contains("owner_auth_required", ignoreCase = true)) {
                token = ""
                message = "Owner session expired. Please sign in again."
            } else {
                message = errorText
            }
        } finally {
            loading = false
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFBFC7D0), secondary = Color(0xFF858F9A),
        background = OwnerBg, surface = OwnerPanel, surfaceVariant = OwnerRaised,
        onPrimary = OwnerBg, onBackground = OwnerText, onSurface = OwnerText,
        onSurfaceVariant = OwnerMuted, outline = OwnerEdge
    )) {
        if (pendingAction != null) {
            AlertDialog(
                onDismissRequest = { pendingAction = null },
                title = { Text(pendingTitle) },
                text = { Text(pendingMessage) },
                confirmButton = {
                    TextButton(onClick = {
                        val action = pendingAction
                        pendingAction = null
                        action?.invoke()
                    }) { Text("CONFIRM") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingAction = null }) { Text("CANCEL") }
                },
                containerColor = OwnerPanel,
                titleContentColor = OwnerText,
                textContentColor = OwnerMuted
            )
        }
        if (token.isBlank()) {
            OwnerLoginScreen(
                baseUrl = baseUrl,
                onBaseUrlChange = { baseUrl = it },
                ownerKey = ownerKey,
                onOwnerKeyChange = { ownerKey = it },
                loading = loading,
                message = message,
                onLogin = {
                    scope.launch {
                        loading = true
                        message = ""
                        try {
                            val cleanUrl = baseUrl.trim().trimEnd('/')
                            val newToken = OwnerApi.login(cleanUrl, ownerKey)
                            prefs.edit().putString("api_url", cleanUrl).apply()
                            token = newToken
                            ownerKey = ""
                        } catch (e: Exception) {
                            message = e.message ?: "Owner login failed"
                        } finally {
                            loading = false
                        }
                    }
                }
            )
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = OwnerPanel, modifier = Modifier.fillMaxWidth(.86f)) {
                        Column(Modifier.padding(20.dp)) {
                            Text("VYROX", color = OwnerText, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                            Text("OWNER CONTROL", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                        Divider(color = OwnerEdge)
                        OwnerPage.entries.forEach { page ->
                            NavigationDrawerItem(
                                label = { Text(page.title, fontWeight = if (selectedPage == page) FontWeight.Bold else FontWeight.Medium) },
                                icon = { Text(page.glyph, color = OwnerText, fontSize = 18.sp) },
                                selected = selectedPage == page,
                                onClick = { selectedPage = page; scope.launch { drawerState.close() } },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("PRIVATE OWNER APP", color = OwnerMuted, fontSize = 9.sp, letterSpacing = 1.5.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                }
            ) {
                Scaffold(
                    containerColor = OwnerBg,
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text("VYROX OWNER", fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                                    Text(selectedPage.title.uppercase(), color = OwnerMuted, fontSize = 9.sp, letterSpacing = 1.8.sp)
                                }
                            },
                            navigationIcon = { IconButton(onClick = { scope.launch { drawerState.open() } }) { Text("☰", color = OwnerText, fontSize = 23.sp) } },
                            actions = {
                                Text(if (loading) "SYNCING" else if (apiConnected) "CONNECTED" else "OFFLINE", color = if (loading) OwnerMuted else if (apiConnected) Color(0xFFB7C8B7) else Color(0xFFE2B9B9), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                IconButton(onClick = { refreshKey++ }) { Text("↻", color = OwnerText, fontSize = 21.sp) }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = OwnerBg, titleContentColor = OwnerText)
                        )
                    }
                ) { insets ->
                    Column(
                        modifier = Modifier.fillMaxSize().padding(insets).background(OwnerBg)
                            .verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (message.isNotBlank()) OwnerMessage(message)
                        when (selectedPage) {
                            OwnerPage.OVERVIEW -> OverviewPage(dashboard)
                            OwnerPage.USERS -> UsersPage(users, loading, userQuery, { userQuery = it }) { user, blocked ->
                                pendingTitle = if (blocked) "Block this installation?" else "Unblock this installation?"
                                pendingMessage = if (blocked) {
                                    "This will revoke this installation's server access. Local drawing on the device is not remotely disabled."
                                } else {
                                    "This will restore this installation's server access."
                                }
                                pendingAction = {
                                    scope.launch {
                                        try { OwnerApi.setBlocked(baseUrl, token, user.id, blocked); refreshKey++ }
                                        catch (e: Exception) {
                                            val errorText = e.message ?: "User action failed"
                                            if (errorText.contains("owner_auth_required", ignoreCase = true)) {
                                                token = ""
                                                message = "Owner session expired. Please sign in again."
                                            } else message = errorText
                                        }
                                    }
                                }
                            }
                            OwnerPage.DEVICES -> DevicesPage(users, userQuery, { userQuery = it })
                            OwnerPage.ACTIVITY -> ActivityPage(events)
                            OwnerPage.AUDIT -> ActivityPage(events.filter { it.installationId == "OWNER" })
                            OwnerPage.SERVER -> ServerPage(dashboard, loading) { enabled ->
                                pendingTitle = if (enabled) "Enable maintenance?" else "Disable maintenance?"
                                pendingMessage = if (enabled) {
                                    "Server-dependent VYROX services will be gated. Offline drawing on users' phones will remain available."
                                } else {
                                    "Server-dependent VYROX services will become available again."
                                }
                                pendingAction = {
                                    scope.launch {
                                        try { OwnerApi.setMaintenance(baseUrl, token, enabled); refreshKey++ }
                                        catch (e: Exception) {
                                            val errorText = e.message ?: "Server action failed"
                                            if (errorText.contains("owner_auth_required", ignoreCase = true)) {
                                                token = ""
                                                message = "Owner session expired. Please sign in again."
                                            } else message = errorText
                                        }
                                    }
                                }
                            }
                            OwnerPage.SETTINGS -> SettingsPage(baseUrl, { baseUrl = it }, {
                                prefs.edit().putString("api_url", baseUrl.trim().trimEnd('/')).apply()
                                token = ""
                                selectedPage = OwnerPage.OVERVIEW
                                message = ""
                            })
                            OwnerPage.UPDATES -> UpdatesPage(releases, loading)
                            OwnerPage.NOTIFICATIONS -> InfoPage("NOTIFICATIONS", "Push announcements need Firebase Cloud Messaging credentials and a configured notification sender.")
                            OwnerPage.SECURITY -> InfoPage("SECURITY", "Owner access uses a short-lived server token. Keep the owner key private and protect this phone with a screen lock.")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdatesPage(releases: List<OwnerReleaseData>, loading: Boolean) {
    Text("GITHUB RELEASES", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
    Text("Latest published builds and attached APK assets. This page is read-only; publishing a release still happens through the verified build workflow.", color = OwnerMuted, fontSize = 11.sp)
    if (loading && releases.isEmpty()) Text("Loading release history…", color = OwnerText)
    if (!loading && releases.isEmpty()) Text("No published releases found, or the release service is unavailable.", color = OwnerMuted, fontSize = 12.sp)
    releases.forEach { release ->
        Surface(color = OwnerPanel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(release.name.ifBlank { release.tag }, color = OwnerText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(release.tag + " · " + release.publishedAt, color = OwnerMuted, fontSize = 10.sp)
                Text(if (release.assets.isEmpty()) "No APK assets attached" else "ASSETS: " + release.assets.joinToString(" · "), color = OwnerText, fontSize = 11.sp)
                if (release.notes.isNotBlank()) Text(release.notes.take(700), color = OwnerMuted, fontSize = 11.sp)
                Text(release.htmlUrl, color = OwnerMuted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun OwnerLoginScreen(baseUrl: String, onBaseUrlChange: (String) -> Unit, ownerKey: String, onOwnerKeyChange: (String) -> Unit, loading: Boolean, message: String, onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(OwnerBg).verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("VYROX", color = OwnerText, fontSize = 31.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
        Text("OWNER CONTROL", color = OwnerMuted, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(26.dp))
        Surface(color = OwnerPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("OWNER SIGN IN", color = OwnerText, fontWeight = FontWeight.Bold)
                OutlinedTextField(baseUrl, onBaseUrlChange, modifier = Modifier.fillMaxWidth(), label = { Text("HTTPS Worker URL") }, singleLine = true)
                OutlinedTextField(ownerKey, onOwnerKeyChange, modifier = Modifier.fillMaxWidth(), label = { Text("Owner access key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (message.isNotBlank()) Text(message, color = Color(0xFFE2B9B9), fontSize = 12.sp)
                Button(onClick = onLogin, enabled = !loading && baseUrl.startsWith("https://") && ownerKey.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = OwnerRaised, contentColor = OwnerText)) {
                    Text(if (loading) "CONNECTING..." else "CONNECT TO VYROX SERVER")
                }
            }
        }
        Text("Owner credentials are checked by the server. The access key is not saved in app preferences.", color = OwnerMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 14.dp))
    }
}

@Composable
private fun OverviewPage(data: OwnerDashboardData?) {
    Surface(color = OwnerPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("SERVER CONNECTION", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Text(if (data == null) "Loading server overview" else if (data.maintenance) "VYROX SERVER OFF — MAINTENANCE" else "VYROX SERVER ONLINE", color = OwnerText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
    Text("OVERVIEW", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard("TOTAL USERS", data?.totalUsers?.toString() ?: "—", "Registered installs", Modifier.weight(1f))
        MetricCard("ONLINE NOW", data?.onlineFiveMinutes?.toString() ?: "—", "Seen in last 5 min", Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard("BLOCKED", data?.blockedUsers?.toString() ?: "—", "Access revoked", Modifier.weight(1f))
        MetricCard("EVENTS", data?.events?.toString() ?: "—", "Recorded app events", Modifier.weight(1f))
    }
    Text("ACTIVE USERS", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricCard("DAILY", data?.activeDaily?.toString() ?: "—", "Last 24 hours", Modifier.weight(1f))
        MetricCard("WEEKLY", data?.activeWeekly?.toString() ?: "—", "Last 7 days", Modifier.weight(1f))
        MetricCard("MONTHLY", data?.activeMonthly?.toString() ?: "—", "Last 30 days", Modifier.weight(1f))
    }
    Text("Activity metrics count distinct opted-in installations with app-open or heartbeat events. They are not total downloads.", color = OwnerMuted, fontSize = 10.sp)
}

@Composable
private fun UsersPage(users: List<OwnerUserData>, loading: Boolean, query: String, onQueryChange: (String) -> Unit, onBlock: (OwnerUserData, Boolean) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("ALL") }
    var selectedUser by remember { mutableStateOf<OwnerUserData?>(null) }
    Text("REGISTERED INSTALLATIONS", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
    OutlinedTextField(query, onQueryChange, modifier = Modifier.fillMaxWidth(), label = { Text("Search ID, device or app version") }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("ALL", "ACTIVE", "BLOCKED").forEach { option ->
            TextButton(onClick = { filter = option }) {
                Text(option, color = if (filter == option) OwnerText else OwnerMuted, fontWeight = if (filter == option) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
    val visibleUsers = users.filter { user ->
        val q = query.trim().lowercase()
        val matchesQuery = q.isBlank() || listOf(user.id, user.deviceModel, user.appVersion, user.androidVersion).any { it.lowercase().contains(q) }
        val matchesFilter = when (filter) {
            "ACTIVE" -> !user.blocked
            "BLOCKED" -> user.blocked
            else -> true
        }
        matchesQuery && matchesFilter
    }
    Text("${visibleUsers.size} RESULTS · SHOWING UP TO 200", color = OwnerMuted, fontSize = 9.sp)
    if (users.isEmpty() && !loading) Text("No opted-in installations recorded yet.", color = OwnerMuted, fontSize = 12.sp)
    else if (visibleUsers.isEmpty()) Text("No matching installations.", color = OwnerMuted, fontSize = 12.sp)
    visibleUsers.forEach { user ->
        Surface(color = OwnerPanel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(user.id, color = OwnerText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("${user.deviceModel} · Android ${user.androidVersion} · VYROX ${user.appVersion}", color = OwnerMuted, fontSize = 11.sp)
                Text(if (user.blocked) "ACCESS BLOCKED" else "SERVER ACCESS ACTIVE", color = if (user.blocked) Color(0xFFE2B9B9) else Color(0xFFB7C8B7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { selectedUser = user }) { Text("DETAILS") }
                    Button(onClick = { onBlock(user, !user.blocked) }, colors = ButtonDefaults.buttonColors(containerColor = OwnerRaised, contentColor = OwnerText)) {
                        Text(if (user.blocked) "UNBLOCK" else "BLOCK")
                    }
                }
            }
        }
    }
    selectedUser?.let { user ->
        AlertDialog(
            onDismissRequest = { selectedUser = null },
            title = { Text("INSTALLATION DETAILS") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Installation ID\n${user.id}")
                    Text("Device\n${user.deviceModel}")
                    Text("Android version\n${user.androidVersion}")
                    Text("VYROX version\n${user.appVersion}")
                    Text("First registered\n${user.createdAt}")
                    Text("Last seen\n${user.lastSeen}")
                    Text("Access\n${if (user.blocked) "Blocked" else "Active"}")
                }
            },
            confirmButton = { TextButton(onClick = { selectedUser = null }) { Text("CLOSE") } },
            containerColor = OwnerPanel,
            titleContentColor = OwnerText,
            textContentColor = OwnerMuted
        )
    }
}

@Composable
private fun DevicesPage(users: List<OwnerUserData>, query: String, onQueryChange: (String) -> Unit) {
    Text("REGISTERED DEVICES", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
    OutlinedTextField(query, onQueryChange, modifier = Modifier.fillMaxWidth(), label = { Text("Search device, ID or version") }, singleLine = true)
    val visibleUsers = users.filter { user ->
        val q = query.trim().lowercase()
        q.isBlank() || listOf(user.id, user.deviceModel, user.appVersion, user.androidVersion).any { it.lowercase().contains(q) }
    }
    visibleUsers.forEach { user ->
        Surface(color = OwnerPanel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(user.deviceModel.ifBlank { "Unknown device" }, color = OwnerText, fontWeight = FontWeight.Bold)
                Text("Android ${user.androidVersion} · App ${user.appVersion}", color = OwnerMuted, fontSize = 11.sp)
                Text(user.id, color = OwnerMuted, fontSize = 10.sp)
            }
        }
    }
    if (users.isEmpty()) Text("No device records yet.", color = OwnerMuted, fontSize = 12.sp)
}

@Composable
private fun ActivityPage(events: List<OwnerEventData>) {
    var query by rememberSaveable { mutableStateOf("") }
    var typeFilter by rememberSaveable { mutableStateOf("ALL") }
    Text("RECENT EVENTS", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
    OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search installation or event") }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("ALL", "APP", "OWNER").forEach { option ->
            TextButton(onClick = { typeFilter = option }) {
                Text(option, color = if (typeFilter == option) OwnerText else OwnerMuted, fontWeight = if (typeFilter == option) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
    val visible = events.filter { event ->
        val q = query.trim().lowercase()
        val matchesQuery = q.isBlank() || event.installationId.lowercase().contains(q) || event.type.lowercase().contains(q) || event.detail.lowercase().contains(q)
        val matchesType = when (typeFilter) {
            "OWNER" -> event.installationId == "OWNER"
            "APP" -> event.installationId != "OWNER"
            else -> true
        }
        matchesQuery && matchesType
    }
    Text("${visible.size} EVENTS · LATEST 200", color = OwnerMuted, fontSize = 9.sp)
    visible.forEach { event ->
        Surface(color = OwnerPanel, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(event.type.uppercase(), color = OwnerText, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(event.installationId, color = OwnerMuted, fontSize = 10.sp)
                Text(event.createdAt + if (event.detail.isBlank()) "" else " · " + event.detail, color = OwnerMuted, fontSize = 10.sp)
            }
        }
    }
    if (visible.isEmpty()) Text("No matching activity events.", color = OwnerMuted, fontSize = 12.sp)
}

@Composable
private fun ServerPage(data: OwnerDashboardData?, loading: Boolean, onMaintenance: (Boolean) -> Unit) {
    Surface(color = OwnerPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("GLOBAL SERVICE CONTROL", color = OwnerText, fontWeight = FontWeight.Bold)
            Text("Maintenance blocks server-dependent VYROX services. Phone-local drawing and Android permissions remain on the user's device.", color = OwnerMuted, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("VYROX SERVER OFF", color = OwnerText, fontWeight = FontWeight.Bold)
                    Text(if (data?.maintenance == true) "Maintenance is enabled" else "Services are available", color = OwnerMuted, fontSize = 10.sp)
                }
                Switch(checked = data?.maintenance == true, onCheckedChange = onMaintenance, enabled = data != null && !loading)
            }
        }
    }
}

@Composable
private fun SettingsPage(baseUrl: String, onUrlChange: (String) -> Unit, onLogout: () -> Unit) {
    Surface(color = OwnerPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("BACKEND URL", color = OwnerText, fontWeight = FontWeight.Bold)
            OutlinedTextField(baseUrl, onUrlChange, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(onClick = onLogout, colors = ButtonDefaults.buttonColors(containerColor = OwnerRaised, contentColor = OwnerText)) { Text("DISCONNECT OWNER SESSION") }
        }
    }
}

@Composable
private fun InfoPage(title: String, description: String) {
    Surface(color = OwnerPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Text(description, color = OwnerText, fontSize = 13.sp)
        }
    }
}

@Composable
private fun OwnerMessage(message: String) {
    Surface(color = OwnerRaised, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text(message, color = OwnerText, fontSize = 11.sp, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun MetricCard(label: String, value: String, detail: String, modifier: Modifier = Modifier) {
    Surface(color = OwnerPanel, shape = RoundedCornerShape(16.dp), modifier = modifier) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, color = OwnerMuted, fontSize = 9.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold)
            Text(value, color = OwnerText, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = OwnerMuted, fontSize = 10.sp)
        }
    }
}
