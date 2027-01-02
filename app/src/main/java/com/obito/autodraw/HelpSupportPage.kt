package com.obito.autodraw

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color

@Composable
fun HelpSupportPageV2(uid: String, nickname: String, charm: String, photoUrl: String) {
    val context = LocalContext.current
    val ownerId = "384969427"
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val cardColor = MaterialTheme.colorScheme.surface
    val edgeColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .62f)
    val accentColor = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("HELP & SUPPORT", color = textColor, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = .8.sp)
            Text("Need assistance? Reach the VYROX owner through WePlay.", color = mutedColor, fontSize = 12.sp)
        }

        Column(
            modifier = Modifier.fillMaxWidth()
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(cardColor, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .92f), cardColor)
                    ), shape
                )
                .border(1.dp, edgeColor, shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(
                    painter = painterResource(id = R.drawable.owner_weplay_mascot),
                    contentDescription = "VYROX owner WePlay mascot",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(62.dp).clip(RoundedCornerShape(15.dp))
                        .border(1.5.dp, accentColor, RoundedCornerShape(15.dp))
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("OBITO UCHIHA", color = textColor, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .45.sp)
                    Text("VYROX OWNER", color = mutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("WePlay Profile", color = mutedColor, fontSize = 11.sp)
                }
                Text(
                    "OWNER", color = textColor, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(accentColor.copy(alpha = .16f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
            HorizontalDivider(color = edgeColor)
            Text("OFFICIAL OWNER · WEPLAY ID", color = mutedColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
            Row(
                Modifier.fillMaxWidth()
                    .background(Color.Black.copy(alpha = .22f), RoundedCornerShape(9.dp))
                    .border(1.dp, edgeColor, RoundedCornerShape(9.dp))
                    .padding(start = 12.dp, end = 7.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(ownerId, color = textColor, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("VYROX Owner WePlay ID", ownerId))
                    Toast.makeText(context, "Owner WePlay ID copied", Toast.LENGTH_SHORT).show()
                }) { Text("COPY ID", color = textColor, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold) }
            }
            Text("OFFICIAL WEPLAY OWNER CONTACT", color = mutedColor, fontSize = 11.sp)
        }

        Column(
            Modifier.fillMaxWidth().background(cardColor, shape)
                .border(1.dp, edgeColor, shape).padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("CONTACT THE OWNER ON WEPLAY", color = textColor, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .35.sp)
            Text("For app support, questions, or assistance, contact the VYROX owner directly on WePlay.", color = mutedColor, fontSize = 11.sp)
            listOf(
                "1. Tap COPY ID above.",
                "2. Open the WePlay app.",
                "3. Search for WePlay ID 384969427.",
                "4. Search for Obito Uchiha and send a message on WePlay."
            ).forEach { step ->
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 4.dp).size(5.dp).background(mutedColor, RoundedCornerShape(50)))
                    Text(step, color = textColor, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(9.dp))
                .border(1.dp, edgeColor, RoundedCornerShape(9.dp)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top
        ) {
            Text("i", color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(
                "Please include your VYROX app version and a short description of the issue when contacting support. Never share your password or verification codes.",
                color = mutedColor, fontSize = 10.sp, lineHeight = 15.sp
            )
        }
        Text(
            "VYROX · OWNER SUPPORT", color = mutedColor, fontSize = 8.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.7.sp, modifier = Modifier.fillMaxWidth().padding(top = 2.dp), textAlign = TextAlign.Center
        )

        HorizontalDivider(color = edgeColor, modifier = Modifier.padding(vertical = 2.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("MY WEPLAY ACCOUNT", color = textColor, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp)
            Spacer(Modifier.weight(1f))
            Text(
                if (uid.isNotBlank() && nickname.isNotBlank()) "VERIFIED" else "NOT LINKED",
                color = if (uid.isNotBlank() && nickname.isNotBlank()) Color(0xFF8FD5AE) else mutedColor,
                fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            )
        }
        Column(
            Modifier.fillMaxWidth().background(cardColor, shape).border(1.dp, edgeColor, shape).padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (photoUrl.isNotBlank()) {
                    coil.compose.AsyncImage(
                        model = photoUrl, contentDescription = "Verified WePlay profile photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(66.dp).clip(RoundedCornerShape(14.dp))
                            .border(1.dp, edgeColor, RoundedCornerShape(14.dp))
                    )
                } else {
                    Box(Modifier.size(66.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                        Text("W", color = textColor, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(nickname.ifBlank { "No WePlay account linked" }, color = textColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(if (uid.isBlank()) "Verify your WePlay ID during setup" else "WEPLAY ID · $uid", color = mutedColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            HorizontalDivider(color = edgeColor)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("CHARMS", color = mutedColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(charm.ifBlank { "Not available" }, color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("ACCOUNT STATUS", color = mutedColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (uid.isNotBlank() && nickname.isNotBlank()) "VERIFIED · LOCKED" else "NOT VERIFIED",
                    color = if (uid.isNotBlank() && nickname.isNotBlank()) Color(0xFF8FD5AE) else mutedColor,
                    fontSize = 10.sp, fontWeight = FontWeight.Bold
                )
            }
            Text(
                if (uid.isNotBlank()) "This confirmed WePlay ID is saved on this device and cannot be changed from the app."
                else "Your verified WePlay profile will appear here after registration.",
                color = mutedColor, fontSize = 10.sp, lineHeight = 15.sp
            )
        }
    }
}
