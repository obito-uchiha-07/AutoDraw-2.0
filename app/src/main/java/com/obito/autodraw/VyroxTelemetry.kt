package com.obito.autodraw

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object VyroxTelemetry {
    private const val PREFS = "vyrox_telemetry"

    fun saveApiUrl(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("api_url", value.trim().trimEnd('/')).apply()
    }

    fun apiUrl(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("api_url", "") ?: ""

    fun isBlocked(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("blocked", false)

    fun consent(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("consent", false)

    suspend fun setConsent(context: Context, enabled: Boolean) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!enabled) {
            val token = prefs.getString("token", "").orEmpty()
            val base = apiUrl(context)
            if (token.isNotBlank() && base.startsWith("https://")) {
                runCatching { request(base, "/v1/install/delete", token, JSONObject()) }
            }
            prefs.edit().putBoolean("consent", false).remove("token").remove("installation_id").apply()
        } else {
            prefs.edit().putBoolean("consent", true).apply()
            trackInternal(context, "app_open", "")
        }
    }

    suspend fun checkMaintenance(context: Context): Boolean? = withContext(Dispatchers.IO) {
        val base = apiUrl(context)
        if (!base.startsWith("https://")) return@withContext null
        val connection = runCatching { (URL(base.trimEnd('/') + "/v1/status").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 6000
        } }.getOrNull() ?: return@withContext null
        try {
            val code = connection.responseCode
            if (code !in 200..299) null
            else connection.inputStream.bufferedReader().use { JSONObject(it.readText()).optBoolean("maintenance") }
        } catch (_: Exception) { null } finally { connection.disconnect() }
    }

    suspend fun track(context: Context, eventType: String, detail: String = "") = withContext(Dispatchers.IO) {
        if (!consent(context)) return@withContext
        trackInternal(context, eventType, detail)
    }

    private fun trackInternal(context: Context, eventType: String, detail: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val base = apiUrl(context)
        if (!base.startsWith("https://")) return
        var id = prefs.getString("installation_id", null)
        if (id.isNullOrBlank()) {
            id = UUID.randomUUID().toString()
            prefs.edit().putString("installation_id", id).apply()
        }
        var token = prefs.getString("token", "").orEmpty()
        if (token.isBlank()) {
            val appVersion = runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
            }.getOrDefault("")
            val registration = JSONObject()
                .put("installation_id", id)
                .put("app_version", appVersion)
                .put("android_version", Build.VERSION.RELEASE ?: "")
                .put("device_model", (Build.MANUFACTURER + " " + Build.MODEL).take(80))
                .put("telemetry_consent", true)
            val registrationResult = request(base, "/v1/install/register", null, registration)
            if (registrationResult.optString("error") == "access_revoked") {
                prefs.edit().putBoolean("blocked", true).apply()
                return
            }
            token = registrationResult.optString("token")
            if (token.isBlank()) return
            prefs.edit().putString("token", token).putBoolean("blocked", false).apply()
        }
        val appVersion = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        }.getOrDefault("")
        val eventResult = request(base, "/v1/events", token, JSONObject()
            .put("event_type", eventType)
            .put("detail", detail.take(40))
            .put("app_version", appVersion))
        if (eventResult.optString("error") == "access_revoked") {
            prefs.edit().putBoolean("blocked", true).apply()
        }
    }

    private fun request(base: String, path: String, token: String?, body: JSONObject): JSONObject {
        val connection = (URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 7000
            readTimeout = 9000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
        }
        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) JSONObject().put("error", "http_$code")
            else if (response.isBlank()) JSONObject() else JSONObject(response)
        } finally {
            connection.disconnect()
        }
    }
}
