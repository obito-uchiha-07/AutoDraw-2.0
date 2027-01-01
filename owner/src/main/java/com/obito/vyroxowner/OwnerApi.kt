package com.obito.vyroxowner

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class OwnerDashboardData(
    val totalUsers: Int,
    val onlineFiveMinutes: Int,
    val blockedUsers: Int,
    val events: Int,
    val maintenance: Boolean,
    val activeDaily: Int = 0,
    val activeWeekly: Int = 0,
    val activeMonthly: Int = 0
)

data class OwnerUserData(
    val id: String,
    val createdAt: String,
    val lastSeen: String,
    val appVersion: String,
    val androidVersion: String,
    val deviceModel: String,
    val blocked: Boolean
)

data class OwnerEventData(
    val id: Long,
    val installationId: String,
    val type: String,
    val createdAt: String,
    val appVersion: String,
    val detail: String
)

data class OwnerReleaseData(
    val tag: String,
    val name: String,
    val publishedAt: String,
    val notes: String,
    val assets: List<String>,
    val htmlUrl: String
)

object OwnerApi {
    suspend fun login(baseUrl: String, ownerKey: String): String = request(
        baseUrl, "/v1/owner/session", "POST",
        body = JSONObject().put("owner_key", ownerKey)
    ).getString("token")

    suspend fun dashboard(baseUrl: String, token: String): OwnerDashboardData {
        val j = request(baseUrl, "/v1/owner/dashboard", token = token)
        return OwnerDashboardData(
            j.optInt("total_users"), j.optInt("online_5m"),
            j.optInt("blocked_users"), j.optInt("events"), j.optBoolean("maintenance"),
            j.optInt("active_daily"), j.optInt("active_weekly"), j.optInt("active_monthly")
        )
    }

    suspend fun users(baseUrl: String, token: String, query: String = ""): List<OwnerUserData> {
        val encodedQuery = java.net.URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val path = if (encodedQuery.isBlank()) "/v1/owner/users" else "/v1/owner/users?q=$encodedQuery"
        val rows = request(baseUrl, path, token = token).optJSONArray("users") ?: JSONArray()
        return (0 until rows.length()).map { i ->
            val j = rows.getJSONObject(i)
            OwnerUserData(
                j.optString("installation_id"), j.optString("created_at"),
                j.optString("last_seen"), j.optString("app_version"),
                j.optString("android_version"), j.optString("device_model"),
                j.optInt("blocked") == 1
            )
        }
    }

    suspend fun releases(): List<OwnerReleaseData> = withContext(Dispatchers.IO) {
        val connection = (URL("https://api.github.com/repos/obito-uchiha-07/VYROX-DRAW/releases?per_page=10").openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 20000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "VYROX-OWNER-Android")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Release service returned HTTP $code")
            val rows = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            (0 until rows.length()).map { i ->
                val j = rows.getJSONObject(i)
                val assets = j.optJSONArray("assets") ?: JSONArray()
                OwnerReleaseData(
                    j.optString("tag_name"), j.optString("name"), j.optString("published_at"),
                    j.optString("body").take(1200),
                    (0 until assets.length()).map { assets.getJSONObject(it).optString("name") },
                    j.optString("html_url")
                )
            }
        } finally { connection.disconnect() }
    }

    suspend fun activity(baseUrl: String, token: String): List<OwnerEventData> {
        val rows = request(baseUrl, "/v1/owner/activity", token = token).optJSONArray("events") ?: JSONArray()
        return (0 until rows.length()).map { i ->
            val j = rows.getJSONObject(i)
            OwnerEventData(
                j.optLong("event_id"), j.optString("installation_id"),
                j.optString("event_type"), j.optString("created_at"),
                j.optString("app_version"), j.optString("detail")
            )
        }
    }

    suspend fun setMaintenance(baseUrl: String, token: String, enabled: Boolean) {
        request(
            baseUrl, "/v1/owner/maintenance", "PUT", token,
            JSONObject().put("enabled", enabled)
        )
    }

    suspend fun setBlocked(baseUrl: String, token: String, installationId: String, blocked: Boolean) {
        val action = if (blocked) "block" else "unblock"
        request(baseUrl, "/v1/owner/users/$installationId/$action", "POST", token, JSONObject())
    }

    private suspend fun request(
        baseUrl: String,
        path: String,
        method: String = "GET",
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        require(baseUrl.startsWith("https://")) { "Use a secure HTTPS Worker URL." }
        val connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12000
            readTimeout = 15000
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val result = if (text.isBlank()) JSONObject() else JSONObject(text)
            if (code !in 200..299) throw IllegalStateException(result.optString("error", "HTTP $code"))
            result
        } finally {
            connection.disconnect()
        }
    }
}
