package com.obito.autodraw

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal data class VyroxSavedProject(
    val id: String,
    val name: String,
    val imagePath: String,
    val mode: String,
    val subMode: String,
    val detail: Float,
    val brightness: Int,
    val contrast: Float,
    val rotation: Int,
    val flipHorizontal: Boolean,
    val flipVertical: Boolean,
    val cropInsetPercent: Int,
    val invert: Boolean,
    val sharpen: Float,
    val savedAt: Long
) {
    val imageUri: Uri get() = Uri.fromFile(File(imagePath))
}

internal object VyroxProjectStore {
    private const val PREFS = "vyrox_projects"
    private const val KEY_PROJECTS = "items"
    private const val KEY_NEXT_PROJECT_NUMBER = "next_project_number"

    fun list(context: Context): List<VyroxSavedProject> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PROJECTS, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val project = runCatching {
                    VyroxSavedProject(
                        id = item.getString("id"),
                        name = item.getString("name"),
                        imagePath = item.getString("imagePath"),
                        mode = item.optString("mode", "OUTLINE"),
                        subMode = item.optString("subMode", "FULL"),
                        detail = item.optDouble("detail", 70.0).toFloat(),
                        brightness = item.optInt("brightness", 0),
                        contrast = item.optDouble("contrast", 1.0).toFloat(),
                        rotation = item.optInt("rotation", 0),
                        flipHorizontal = item.optBoolean("flipHorizontal", false),
                        flipVertical = item.optBoolean("flipVertical", false),
                        cropInsetPercent = item.optInt("cropInsetPercent", 0),
                        invert = item.optBoolean("invert", false),
                        sharpen = item.optDouble("sharpen", 0.0).toFloat(),
                        savedAt = item.optLong("savedAt", 0L)
                    )
                }.getOrNull()
                if (project != null && File(project.imagePath).isFile) add(project)
            }
        }.sortedByDescending { it.savedAt }
    }

    fun save(
        context: Context,
        source: Uri,
        name: String,
        mode: String,
        subMode: String,
        detail: Float,
        brightness: Int,
        contrast: Float,
        rotation: Int,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        cropInsetPercent: Int,
        invert: Boolean,
        sharpen: Float
    ): VyroxSavedProject {
        val directory = File(context.filesDir, "vyrox-projects").apply { mkdirs() }
        val id = "project-" + UUID.randomUUID().toString()
        val image = File(directory, "$id.img")
        val input = context.contentResolver.openInputStream(source)
            ?: error("Selected image could not be opened")
        try {
            input.use { stream ->
                image.outputStream().use { output -> stream.copyTo(output) }
            }
        } catch (error: Exception) {
            image.delete()
            throw error
        }
        val project = VyroxSavedProject(
            id, name.trim().ifBlank { "Untitled drawing" }, image.absolutePath,
            mode, subMode, detail, brightness, contrast, rotation,
            flipHorizontal, flipVertical, cropInsetPercent.coerceIn(0, 20), invert, sharpen.coerceIn(0f, 2f), System.currentTimeMillis()
        )
        val all = list(context).toMutableList()
        all.add(project)
        try {
            write(context, all)
            return project
        } catch (error: Exception) {
            image.delete()
            throw error
        }
    }

    fun nextProjectName(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val number = prefs.getInt(KEY_NEXT_PROJECT_NUMBER, list(context).size + 1).coerceAtLeast(1)
        check(prefs.edit().putInt(KEY_NEXT_PROJECT_NUMBER, number + 1).commit()) {
            "Could not reserve the next project number"
        }
        return "Project $number"
    }

    fun deleteAll(context: Context) {
        val existing = list(context)
        write(context, emptyList())
        existing.forEach { File(it.imagePath).delete() }
    }

    fun rename(context: Context, project: VyroxSavedProject, newName: String) {
        val cleanName = newName.trim().take(64).ifBlank { project.name }
        write(context, list(context).map { if (it.id == project.id) it.copy(name = cleanName) else it })
    }

    fun duplicate(context: Context, project: VyroxSavedProject): VyroxSavedProject {
        val source = File(project.imagePath)
        require(source.isFile) { "Project image is missing" }
        val directory = File(context.filesDir, "vyrox-projects").apply { mkdirs() }
        val id = "project-" + UUID.randomUUID().toString() + "-copy"
        val image = File(directory, "$id.img")
        try {
            source.copyTo(image, overwrite = false)
            val copy = project.copy(id = id, name = (project.name + " copy").take(64),
                imagePath = image.absolutePath, savedAt = System.currentTimeMillis())
            write(context, list(context) + copy)
            return copy
        } catch (error: Exception) {
            image.delete()
            throw error
        }
    }

    fun delete(context: Context, project: VyroxSavedProject) {
        deleteMany(context, setOf(project.id))
    }

    // Commit the metadata change once for a multi-select operation, then remove
    // only the image files belonging to the successfully removed records.
    fun deleteMany(context: Context, projectIds: Set<String>) {
        if (projectIds.isEmpty()) return
        val existing = list(context)
        val removed = existing.filter { it.id in projectIds }
        if (removed.isEmpty()) return
        val remaining = existing.filterNot { it.id in projectIds }
        write(context, remaining)
        removed.forEach { project -> runCatching { File(project.imagePath).delete() } }
    }

    private fun write(context: Context, projects: List<VyroxSavedProject>) {
        val array = JSONArray()
        projects.forEach { p ->
            array.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("imagePath", p.imagePath)
                put("mode", p.mode)
                put("subMode", p.subMode)
                put("detail", p.detail.toDouble())
                put("brightness", p.brightness)
                put("contrast", p.contrast.toDouble())
                put("rotation", p.rotation)
                put("flipHorizontal", p.flipHorizontal)
                put("flipVertical", p.flipVertical)
                put("cropInsetPercent", p.cropInsetPercent)
                put("invert", p.invert)
                put("sharpen", p.sharpen.toDouble())
                put("savedAt", p.savedAt)
            })
        }
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_PROJECTS, array.toString()).commit()
        ) { "Could not save project metadata" }
    }

    fun suggestedName(): String =
        "Drawing " + SimpleDateFormat("yyyy-MM-dd HHmm", Locale.getDefault()).format(Date())
}
