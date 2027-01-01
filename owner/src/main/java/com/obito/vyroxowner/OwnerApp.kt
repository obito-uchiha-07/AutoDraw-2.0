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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    OVERVIEW("Overview", "⌂"),
    USERS("Users", "♙"),
    ACTIVITY("Live Activity", "◷"),
    DEVICES("Devices", "▣"),
    UPDATES("Update Center", "⇧"),
    NOTIFICATIONS("Notifications", "◉"),
    SERVER("Server Control", "⏻"),
    SECURITY("Security", "◇"),
    AUDIT("Owner History", "≡"),
    SETTINGS("Settings", "⚙")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerApp() {
    var selectedPage by rememberSaveable { mutableStateOf(OwnerPage.OVERVIEW) }
    val drawerState = androidx.compose.material3.rememberDrawerState(
        initialValue = androidx.compose.material3.DrawerValue.Closed
    )
    val scope = rememberCoroutineScope()

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFBFC7D0),
        secondary = Color(0xFF858F9A),
        background = OwnerBg,
        surface = OwnerPanel,
        surfaceVariant = OwnerRaised,
        onPrimary = OwnerBg,
        onBackground = OwnerText,
        onSurface = OwnerText,
        onSurfaceVariant = OwnerMuted,
        outline = OwnerEdge
    )) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = OwnerPanel,
                    modifier = Modifier.fillMaxWidth(0.86f)
                ) {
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
                            onClick = {
                                selectedPage = page
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "PRIVATE OWNER APP",
                        color = OwnerMuted,
                        fontSize = 9.sp,
                        letterSpacing = 1.5.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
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
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Text("☰", color = OwnerText, fontSize = 23.sp)
                            }
                        },
                        actions = {
                            Surface(color = OwnerRaised, shape = RoundedCornerShape(20.dp)) {
                                Text(
                                    "OFFLINE",
                                    color = OwnerMuted,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = OwnerBg,
                            titleContentColor = OwnerText
                        )
                    )
                }
            ) { insets ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(insets)
                        .background(OwnerBg)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (selectedPage == OwnerPage.OVERVIEW) {
                        OverviewPage()
                    } else {
                        SectionPage(selectedPage)
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewPage() {
    Surface(
        color = OwnerPanel,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SERVER CONNECTION", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("NOT CONNECTED", color = Color(0xFFB9A78D), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Text("Owner backend setup required", color = OwnerText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                "Live user records and server controls will appear after secure owner authentication and backend deployment.",
                color = OwnerMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }
    }

    Text("OVERVIEW", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard("TOTAL USERS", "—", "Registered accounts", Modifier.weight(1f))
        MetricCard("ONLINE NOW", "—", "Recent heartbeat", Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard("DEVICES", "—", "Registered installs", Modifier.weight(1f))
        MetricCard("APP OPENS", "—", "Recorded launches", Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard("BLOCKED", "—", "Access revoked", Modifier.weight(1f))
        MetricCard("APP VERSION", "—", "Latest release", Modifier.weight(1f))
    }

    Text("QUICK CONTROL", color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
    Surface(color = OwnerPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("SERVER MAINTENANCE", color = OwnerText, fontWeight = FontWeight.Bold)
            Text("Controls stay locked until the authenticated backend is connected.", color = OwnerMuted, fontSize = 11.sp)
            Button(
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(disabledContainerColor = OwnerRaised, disabledContentColor = OwnerMuted)
            ) {
                Text("ENABLE MAINTENANCE")
            }
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, detail: String, modifier: Modifier = Modifier) {
    Surface(
        color = OwnerPanel,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, color = OwnerMuted, fontSize = 9.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold)
            Text(value, color = OwnerText, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = OwnerMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SectionPage(page: OwnerPage) {
    Surface(color = OwnerPanel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.Start) {
            Text(page.title.uppercase(), color = OwnerMuted, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Text("Backend connection required", color = OwnerText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(
                "This section is prepared in the Owner App layout. Live records and actions will be enabled only after owner authentication, database rules and API deployment are configured.",
                color = OwnerMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            if (page == OwnerPage.SERVER) {
                Divider(color = OwnerEdge)
                Text("GLOBAL MAINTENANCE", color = OwnerText, fontWeight = FontWeight.Bold)
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(disabledContainerColor = OwnerRaised, disabledContentColor = OwnerMuted)
                ) { Text("SHUT DOWN VYROX SERVICES") }
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(disabledContainerColor = OwnerRaised, disabledContentColor = OwnerMuted)
                ) { Text("RESTORE SERVICES") }
            }
        }
    }
}
