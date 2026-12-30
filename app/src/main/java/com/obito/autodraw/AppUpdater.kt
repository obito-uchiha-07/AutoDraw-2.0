package com.obito.autodraw

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private data class VyroxUpdate(val versionCode: Int, val versionName: String, val apkUrl: String)

@Composable
fun AppUpdaterCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("Check for the latest VYROX-DRAW version") }
    var update by remember { mutableStateOf<VyroxUpdate?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun install(file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            message = "Allow VYROX-DRAW to install updates, then tap Install again"
            return
        }
        val apkUri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val installIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(apkUri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(installIntent)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(message)
        Button(
            onClick = {
                if (busy) return@Button
                busy = true
                message = "Checking for updates…"
                scope.launch {
                    try {
                        val latest = withContext(Dispatchers.IO) {
                            val connection = URL("https://api.github.com/repos/obito-uchiha-07/VYROX-DRAW/releases/latest")
                                .openConnection() as HttpURLConnection
                            connection.connectTimeout = 15000
                            connection.readTimeout = 20000
                            connection.setRequestProperty("Accept", "application/vnd.github+json")
                            connection.setRequestProperty("User-Agent", "VYROX-DRAW-Android")
                            try {
                                if (connection.responseCode !in 200..299) error("Update server returned HTTP ${connection.responseCode}")
                                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                                val assets = json.getJSONArray("assets")
                                var apkUrl: String? = null
                                for (index in 0 until assets.length()) {
                                    val asset = assets.getJSONObject(index)
                                    if (asset.optString("name") == "VYROX-DRAW-update.apk") {
                                        apkUrl = asset.optString("browser_download_url")
                                        break
                                    }
                                }
                                VyroxUpdate(
                                    versionCode = json.optInt("name", json.optString("tag_name").substringAfterLast('-').toIntOrNull() ?: 0),
                                    versionName = json.optString("tag_name"),
                                    apkUrl = apkUrl ?: error("Latest release has no update APK")
                                )
                            } finally { connection.disconnect() }
                        }
                        update = latest
                        val installed = BuildConfig.VERSION_CODE
                        if (latest.versionCode <= installed) {
                            message = "You're up to date · ${BuildConfig.VERSION_NAME}"
                        } else {
                            message = "Update available · ${latest.versionName}"
                        }
                    } catch (error: Exception) {
                        message = "Update check failed · ${error.message ?: "Try again"}"
                    } finally { busy = false }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Checking…" else "Check for Updates") }

        update?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }?.let { latest ->
            Button(
                onClick = {
                    if (busy) return@Button
                    busy = true
                    message = "Downloading update…"
                    scope.launch {
                        try {
                            val file = withContext(Dispatchers.IO) {
                                val targetDir = File(context.cacheDir, "apk").apply { mkdirs() }
                                val target = File(targetDir, "vyrox-update.apk")
                                val connection = URL(latest.apkUrl).openConnection() as HttpURLConnection
                                connection.connectTimeout = 20000
                                connection.readTimeout = 60000
                                try {
                                    if (connection.responseCode !in 200..299) error("APK download failed · HTTP ${connection.responseCode}")
                                    connection.inputStream.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                                } finally { connection.disconnect() }
                                if (!target.isFile || target.length() < 1024) error("Downloaded APK is incomplete")
                                target
                            }
                            downloadedApk = file
                            message = "Update downloaded · ready to install"
                        } catch (error: Exception) {
                            message = "Download failed · ${error.message ?: "Try again"}"
                        } finally { busy = false }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Download Update") }
        }

        downloadedApk?.let { file ->
            OutlinedButton(onClick = { install(file) }, modifier = Modifier.fillMaxWidth()) {
                Text("Install Update")
            }
        }
    }
}
