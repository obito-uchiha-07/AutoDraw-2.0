package com.obito.autodraw

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject

data class VyroxHistoryEntry(
    val id: Long,
    val mode: String,
    val profile: String,
    val width: Int,
    val height: Int,
    val strokes: Int,
    val completed: Int,
    val status: String,
    val timestamp: Long
)

object VyroxDrawingHistory {
    private const val PREFS = "vyrox_drawing_history"
    private const val KEY = "entries"
    private const val LIMIT = 30

    fun record(context: Context, mode: String, profile: String, plan: VyroxStrokePlan) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
        val now = System.currentTimeMillis()
        val item = JSONObject().apply {
            put("id", now)
            put("mode", mode)
            put("profile", profile)
            put("width", plan.width)
            put("height", plan.height)
            put("strokes", plan.strokes.size)
            put("completed", 0)
            put("status", "READY")
            put("timestamp", now)
        }
        val updated = JSONArray().put(item)
        for (i in 0 until minOf(current.length(), LIMIT - 1)) updated.put(current.getJSONObject(i))
        prefs.edit().putString(KEY, updated.toString()).apply()
    }

    fun updateLatestProgress(context: Context, completed: Int, total: Int, status: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrDefault(JSONArray())
        if (current.length() == 0) return
        val latest = current.optJSONObject(0) ?: return
        latest.put("completed", completed.coerceIn(0, total.coerceAtLeast(0)))
        latest.put("status", status)
        latest.put("strokes", total)
        prefs.edit().putString(KEY, current.toString()).apply()
    }

    fun recent(context: Context): List<VyroxHistoryEntry> {
        val array = runCatching {
            JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"))
        }.getOrDefault(JSONArray())
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(
                    VyroxHistoryEntry(
                        item.optLong("id"),
                        item.optString("mode", "UNKNOWN"),
                        item.optString("profile", "BALANCED"),
                        item.optInt("width"),
                        item.optInt("height"),
                        item.optInt("strokes"),
                        item.optInt("completed"),
                        item.optString("status", "READY"),
                        item.optLong("timestamp")
                    )
                )
            }
        }
    }
}
