package com.obito.autodraw

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import android.graphics.Path
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.min
import android.widget.Toast
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.obito.autodraw.overlay.SmartDrawingFrameService

object VyroxDrawingSession {
    @Volatile var plan: VyroxStrokePlan? = null
    @Volatile var referenceBitmap: Bitmap? = null
    @Volatile var mode: String = "OUTLINE"
    var completed by mutableIntStateOf(0)
        private set
    var estimatedRemainingSeconds by mutableLongStateOf(0L)
        private set
    private var activeElapsedMs = 0L
    private var lastResumeAtMs = 0L
    var running by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    var awaitingColor by mutableStateOf(false)
        private set
    var requiredColorIndex by mutableIntStateOf(-1)
        private set
    var status by mutableStateOf("ENGINE IDLE")
        internal set
    @Volatile internal var service: VyroxAccessibilityService? = null
    @Volatile internal var inFlight = false
    @Volatile internal var generation = 0L
    private var selectedColorIndex = -1

    fun setPlan(value: VyroxStrokePlan?, selectedMode: String) {
        val wasRunning = running
        val wasInFlight = inFlight
        generation += 1
        running = false
        paused = false
        if (wasRunning && !wasInFlight) service?.showFrameOverlay()
        plan = value
        mode = selectedMode
        completed = 0
        awaitingColor = false
        requiredColorIndex = -1
        selectedColorIndex = -1
        if (!wasInFlight) inFlight = false
        status = if (value == null) "NO STROKE PLAN" else "PLAN READY · ${value.strokes.size} STROKES"
    }

    @Synchronized
    fun savePlan(context: Context) {
        val current = plan ?: return
        val target = File(context.filesDir, "vyrox-stroke-plan.bin")
        val temp = File(context.filesDir, "vyrox-stroke-plan.tmp")
        runCatching {
            DataOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { out ->
                out.writeInt(0x5659525C) // VYR5 normalized path-plan format marker
                out.writeInt(current.width)
                out.writeInt(current.height)
                out.writeUTF(mode)
                out.writeInt(current.strokes.size)
                current.strokes.forEach { stroke ->
                    out.writeFloat(stroke.x1)
                    out.writeFloat(stroke.y)
                    out.writeFloat(stroke.x2)
                    out.writeInt(stroke.color)
                    out.writeFloat(stroke.y2)
                    out.writeInt(stroke.pathPoints.size / 2)
                    stroke.pathPoints.forEach(out::writeFloat)
                }
            }
            // Replace the previous checkpoint only after the new file is complete.
            // Atomic move keeps the last known-good plan if the replacement fails.
            try {
                java.nio.file.Files.move(
                    temp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
            context.getSharedPreferences("vyrox_session", Context.MODE_PRIVATE).edit()
                .putInt("completed", completed).putString("mode", mode).apply()
        }.onFailure { Log.e("VYROX", "Unable to save drawing checkpoint", it) }
    }

    @Synchronized
    fun restorePlan(context: Context): Boolean {
        if (plan != null) return true
        val file = File(context.filesDir, "vyrox-stroke-plan.bin")
        if (!file.exists() || file.length() !in 1L..(64L * 1024L * 1024L)) return false
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                val first = input.readInt()
                // Only restore VYR5 plans. Older formats use the row-run planner and
                // must be regenerated so preview and execution share the new route.
                require(first == 0x5659525C) {
                    "Saved route uses an older planner; regenerate the drawing plan"
                }
                val isPathPlan = true
                val isVectorPlan = true
                val width = if (isVectorPlan) input.readInt() else first
                val height = input.readInt()
                val savedMode = input.readUTF()
                require(savedMode in setOf("OUTLINE", "COLOR", "SHADING", "BLACK & WHITE", "12-SHADE", "SKETCH", "COMIC", "PIXEL ART")) {
                    "Saved drawing mode is not supported"
                }
                val count = input.readInt()
                require(width in 1..4096 && height in 1..4096 &&
                    width.toLong() * height.toLong() <= 1_100_000L && count in 1..450000)
                val strokes = ArrayList<VyroxStroke>(count)
                repeat(count) {
                    val x1 = input.readFloat()
                    val y1 = input.readFloat()
                    val x2 = input.readFloat()
                    val color = input.readInt()
                    val y2 = if (isVectorPlan) input.readFloat() else y1
                    require(x1.isFinite() && y1.isFinite() && x2.isFinite() && y2.isFinite())
                    require(x1 in 0f..1f && x2 in 0f..1f && y1 in 0f..1f && y2 in 0f..1f) {
                        "Saved stroke coordinates are outside the normalized drawing frame"
                    }
                    val pathPoints = if (isPathPlan) {
                        val pointCount = input.readInt()
                        // VYR5 stores normalized path points after each stroke's endpoint fields.
                        val maxPoints = 4096
                        require(pointCount in 0..maxPoints)
                        FloatArray(pointCount * 2) { input.readFloat() }.also { points ->
                            require(points.all { it.isFinite() && it in 0f..1f }) {
                                "Saved polyline contains invalid frame coordinates"
                            }
                        }
                    } else floatArrayOf()
                    strokes.add(VyroxStroke(x1, y1, x2, color, y2, pathPoints))
                }
                require(input.read() == -1) { "Saved drawing plan contains unexpected trailing data" }
                plan = VyroxStrokePlan(width, height, strokes)
                mode = savedMode
                val prefs = context.getSharedPreferences("vyrox_session", Context.MODE_PRIVATE)
                completed = prefs.getInt("completed", 0).coerceIn(0, count)
                running = false
                paused = false
                awaitingColor = false
                requiredColorIndex = -1
                selectedColorIndex = -1
                inFlight = false
                status = "RECOVERED · READY TO RESUME · $completed/$count"
                true
            }
        }.onFailure { Log.e("VYROX", "Unable to restore drawing checkpoint", it) }.getOrDefault(false)
    }

    fun clearSavedPlan(context: Context) {
        File(context.filesDir, "vyrox-stroke-plan.bin").delete()
        File(context.filesDir, "vyrox-stroke-plan.tmp").delete()
        context.getSharedPreferences("vyrox_session", Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun persistProgress(context: Context) {
        context.getSharedPreferences("vyrox_session", Context.MODE_PRIVATE).edit()
            .putInt("completed", completed).putString("mode", mode).apply()
    }

    fun start(): Boolean {
        if (Build.VERSION.SDK_INT < 30) {
            status = "ANDROID 11 OR NEWER REQUIRED"
            return false
        }
        val currentPlan = plan
        if (currentPlan == null) {
            status = "SELECT AN IMAGE FIRST"
            return false
        }
        if (mode in setOf("COLOR", "12-SHADE") && !ColorPalette.isLoaded) {
            status = "LOAD EXACT 120-COLOUR PALETTE FIRST"
            return false
        }
        val connected = service
        if (connected == null) {
            status = "ENABLE VYROX ACCESSIBILITY SERVICE"
            return false
        }
        // Refresh from Android's focused application window at the moment
        // START is pressed. Window-state events alone are not reliable in every
        // game/single-activity drawing app, and our own overlay must be ignored.
        connected.refreshForegroundPackage()
        val foreground = connected.foregroundPackage
        if (foreground == null || foreground == connected.packageName ||
            foreground.startsWith("com.android.") || foreground.startsWith("com.google.android.")) {
            status = "OPEN YOUR DRAWING APP FIRST · THEN START FROM FLOATING CONTROLLER"
            return false
        }
        connected.targetPackage = foreground
        if (!connected.hasFrameBounds()) {
            status = "TURN SMART DRAWING FRAME ON FIRST"
            return false
        }
        if (inFlight) {
            status = "CURRENT STROKE FINISHING · WAIT BEFORE STARTING AGAIN"
            return false
        }
        if (completed >= currentPlan.strokes.size) completed = 0
        if (completed == 0 || lastResumeAtMs == 0L && activeElapsedMs == 0L) {
            activeElapsedMs = 0L
            estimatedRemainingSeconds = 0L
        }
        lastResumeAtMs = SystemClock.elapsedRealtime()
        running = true
        paused = false
        selectedColorIndex = -1
        if (mode in setOf("COLOR", "12-SHADE")) {
            requestColorForCurrentStroke()
            connected.hideFrameOverlay()
            Toast.makeText(connected, status, Toast.LENGTH_LONG).show()
            return true
        }
        awaitingColor = false
        requiredColorIndex = -1
        status = "SENDING SINGLE-TOUCH DRAWING STROKES"
        connected.hideFrameOverlay()
        connected.dispatchNextStroke()
        return true
    }

    private fun requestColorForCurrentStroke() {
        val stroke = plan?.strokes?.getOrNull(completed) ?: return
        // Manual palette selection is waiting time, not drawing time. Stop the
        // active clock here so the live ETA is based only on dispatched strokes.
        if (lastResumeAtMs > 0L) {
            activeElapsedMs += (SystemClock.elapsedRealtime() - lastResumeAtMs).coerceAtLeast(0L)
            lastResumeAtMs = 0L
        }
        requiredColorIndex = ColorPalette.indexOfColor(stroke.color)
        awaitingColor = true
        paused = true
        status = colorPrompt(requiredColorIndex)
    }

    private fun colorPrompt(index: Int): String {
        if (index !in 0 until ColorPalette.SLOT_COUNT) return "PALETTE COLOUR NOT FOUND · STOPPED"
        return "SELECT ${ColorPalette.slotLabel(index)} ${ColorPalette.hexAt(index)} IN YOUR DRAWING APP · THEN CONTINUE"
    }

    fun pause() {
        if (running) {
            if (!paused && lastResumeAtMs > 0L) {
                activeElapsedMs += (SystemClock.elapsedRealtime() - lastResumeAtMs).coerceAtLeast(0L)
                lastResumeAtMs = 0L
            }
            paused = true
            if (!awaitingColor) {
                status = "DRAWING PAUSED · $completed COMPLETED"
                if (!inFlight) service?.showFrameOverlay()
            }
            service?.persistSessionProgress()
        }
    }

    fun resume() {
        if (plan == null) return
        val connected = service
        if (connected == null) {
            status = "ACCESSIBILITY SERVICE DISCONNECTED"
            return
        }
        if (connected.targetPackage != null && connected.foregroundPackage != connected.targetPackage) {
            status = "RETURN TO YOUR DRAWING APP BEFORE CONTINUING"
            return
        }
        if (awaitingColor) {
            selectedColorIndex = requiredColorIndex
            awaitingColor = false
        }
        lastResumeAtMs = SystemClock.elapsedRealtime()
        running = true
        paused = false
        status = if (mode in setOf("COLOR", "12-SHADE")) "PALETTE COLOUR CONFIRMED · SENDING SINGLE-TOUCH STROKES" else "SENDING SINGLE-TOUCH DRAWING STROKES"
        connected.hideFrameOverlay()
        connected.dispatchNextStroke()
    }

    // Return to the immediately preceding colour run in the exact planned route.
    // Repeated presses walk backwards one colour run at a time, all the way to
    // the first stroke, without deleting the drawing plan.
    fun backToPreviousColor() {
        val currentPlan = plan ?: return
        if (mode !in setOf("COLOR", "12-SHADE") || !awaitingColor) return
        if (completed <= 0) {
            status = "ALREADY AT THE FIRST COLOUR"
            return
        }
        var previousStart = completed - 1
        val previousColor = ColorPalette.indexOfColor(currentPlan.strokes[previousStart].color)
        if (previousColor !in 0 until ColorPalette.SLOT_COUNT) {
            status = "PREVIOUS COLOUR IS NOT IN THE 120-SWATCH PALETTE"
            return
        }
        while (previousStart > 0 &&
            ColorPalette.indexOfColor(currentPlan.strokes[previousStart - 1].color) == previousColor
        ) previousStart--

        completed = previousStart
        selectedColorIndex = -1
        requiredColorIndex = previousColor
        awaitingColor = true
        paused = true
        running = true
        status = "BACK · " + colorPrompt(previousColor)
        service?.persistSessionProgress()
    }

    fun skipCurrentColor() {
        val currentPlan = plan ?: return
        if (mode !in setOf("COLOR", "12-SHADE") || requiredColorIndex !in 0 until ColorPalette.SLOT_COUNT) return
        val skipped = requiredColorIndex
        while (completed < currentPlan.strokes.size &&
            ColorPalette.indexOfColor(currentPlan.strokes[completed].color) == skipped) completed++
        selectedColorIndex = -1
        if (completed >= currentPlan.strokes.size) {
            running = false
            paused = false
            awaitingColor = false
            status = "COLOUR WORKFLOW COMPLETE"
            service?.hideFrameOverlay()
            service?.persistSessionProgress()
        } else {
            requestColorForCurrentStroke()
            service?.persistSessionProgress()
            service?.hideFrameOverlay()
        }
    }

    fun stop() {
        if (!paused && lastResumeAtMs > 0L) {
            activeElapsedMs += (SystemClock.elapsedRealtime() - lastResumeAtMs).coerceAtLeast(0L)
        }
        lastResumeAtMs = 0L
        running = false
        paused = false
        awaitingColor = false
        status = "DRAWING STOPPED · $completed COMPLETED"
        if (!inFlight) service?.showFrameOverlay()
        service?.persistSessionProgress()
    }

    internal fun strokeCompleted() = strokeBatchCompleted(1)

    internal fun strokeBatchCompleted(batchSize: Int) {
        // A pause/stop can arrive while Android is executing a batch. If
        // onCompleted confirms that batch, advance the checkpoint even though
        // the session is no longer running; otherwise Resume repeats strokes
        // that were already drawn and darkens the same area.
        val wasRunning = running
        completed = (completed + batchSize.coerceAtLeast(1)).coerceAtMost(plan?.strokes?.size ?: completed)
        val total = plan?.strokes?.size ?: 0
        val activeNow = activeElapsedMs + if (lastResumeAtMs > 0L) (SystemClock.elapsedRealtime() - lastResumeAtMs).coerceAtLeast(0L) else 0L
        if (completed > 0 && total >= completed) {
            val averageMs = (activeNow / completed).coerceAtLeast(1L)
            estimatedRemainingSeconds = ((total - completed).coerceAtLeast(0) * averageMs) / 1000L
        }
        if (completed >= total) {
            estimatedRemainingSeconds = 0L
            if (lastResumeAtMs > 0L) activeElapsedMs = activeNow
            lastResumeAtMs = 0L
            running = false
            paused = false
            awaitingColor = false
            status = "ANDROID GESTURES SENT · $total STROKES · VERIFY CANVAS"
            service?.showFrameOverlay()
            service?.persistSessionProgress()
        } else {
            if (!wasRunning || paused) {
                if (paused && !awaitingColor) {
                    status = "DRAWING PAUSED · $completed COMPLETED"
                }
                service?.showFrameOverlay()
            }
            // Persist every Android-confirmed batch, including one that
            // finishes just after the user presses Pause or Stop.
            service?.persistSessionProgress()
        }
    }

    internal fun needsColorSelection(stroke: VyroxStroke): Boolean {
        if (mode !in setOf("COLOR", "12-SHADE")) return false
        val index = ColorPalette.indexOfColor(stroke.color)
        if (index < 0) {
            running = false
            paused = false
            status = "STROKE COLOUR NOT IN EXACT PALETTE"
            return true
        }
        if (selectedColorIndex != index) {
            requiredColorIndex = index
            awaitingColor = true
            paused = true
            status = colorPrompt(index)
            return true
        }
        return false
    }
}

class VyroxAccessibilityService : AccessibilityService() {
    // Unique token per dispatched batch. A delayed callback from a timed-out
    // gesture must never advance the checkpoint for a newer retry batch.
    @Volatile private var dispatchSequence = 0L
    @Volatile var foregroundPackage: String? = null
        private set
    @Volatile var targetPackage: String? = null
        internal set

    override fun onServiceConnected() {
        super.onServiceConnected()
        VyroxDrawingSession.service = this
        ColorPalette.restore(this)
        if (VyroxDrawingSession.restorePlan(this)) {
            VyroxDrawingSession.status = "PLAN RECOVERED · READY TO RESUME"
        } else {
            VyroxDrawingSession.status = "ACCESSIBILITY SERVICE CONNECTED"
        }
    }

    /**
     * Resolve the focused application window rather than trusting overlay
     * window events. This also handles drawing apps that do not emit a fresh
     * TYPE_WINDOW_STATE_CHANGED event when their canvas/activity is resumed.
     */
    internal fun refreshForegroundPackage(fallbackPackage: String? = null) {
        val focusedApp = runCatching {
            windows.firstOrNull { window ->
                window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    window.isFocused
            }?.root?.packageName?.toString()
        }.getOrNull()
        val candidate = focusedApp ?: fallbackPackage
        if (candidate.isNullOrBlank() || candidate == packageName ||
            candidate.startsWith("com.android.systemui") ||
            candidate.startsWith("com.android.") ||
            candidate.startsWith("com.google.android.")) return
        foregroundPackage = candidate
        val target = targetPackage
        if (VyroxDrawingSession.running && target != null && candidate != target) {
            VyroxDrawingSession.pause()
            VyroxDrawingSession.status = "TARGET APP CHANGED · PAUSED · RETURN TO DRAWING APP"
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return
        // Never use the event package as fallback for our own floating/frame
        // overlay. Resolve the focused TYPE_APPLICATION window instead.
        val eventPackage = event.packageName?.toString()
        val fallback = eventPackage?.takeIf {
            it != packageName && !it.startsWith("com.android.systemui")
        }
        refreshForegroundPackage(fallback)
    }

    override fun onInterrupt() {
        // Accessibility interruptions should preserve the plan and checkpoint.
        VyroxDrawingSession.pause()
    }

    internal fun markDashboardForeground() {
        foregroundPackage = packageName
    }

    internal fun hasFrameBounds(): Boolean =
        getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE).getBoolean("has_bounds", false)

    internal fun persistSessionProgress() {
        VyroxDrawingSession.persistProgress(this)
        val total = VyroxDrawingSession.plan?.strokes?.size ?: 0
    }

    internal fun hideFrameOverlay() {
        // Overlay visibility must never abort START/RESUME. Android may reject a
        // background service start on some OEM builds; keep drawing session alive
        // and record the precise platform error for diagnostics.
        runCatching {
            startService(Intent(this, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_HIDE))
        }.onFailure { error ->
            Log.e("VYROX", "Unable to hide Smart Drawing Frame", error)
        }
    }

    internal fun showFrameOverlay() {
        val enabled = getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE).getBoolean("enabled", false)
        if (enabled && !VyroxDrawingSession.awaitingColor) {
            runCatching {
                startService(Intent(this, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_SHOW))
            }.onFailure { error ->
                Log.e("VYROX", "Unable to show Smart Drawing Frame", error)
            }
        }
    }

    fun dispatchNextStroke() {
        if (!VyroxDrawingSession.running || VyroxDrawingSession.paused || VyroxDrawingSession.inFlight) return
        val plan = VyroxDrawingSession.plan ?: return
        // Re-check the foreground target before every dispatch, not only at
        // START. This prevents a delayed callback/resume from drawing over a
        // different app after the user has switched screens.
        val expectedTarget = targetPackage
        if (expectedTarget == null || foregroundPackage != expectedTarget) {
            VyroxDrawingSession.pause()
            VyroxDrawingSession.status = "TARGET APP CHANGED · PAUSED · RETURN TO DRAWING APP"
            return
        }
        val stroke = plan.strokes.getOrNull(VyroxDrawingSession.completed) ?: run {
            VyroxDrawingSession.stop()
            return
        }
        if (VyroxDrawingSession.needsColorSelection(stroke)) {
            if (VyroxDrawingSession.awaitingColor) {
                // Colour selection happens in the target app. Keep the Smart
                // Frame hidden while prompting so it never reopens over the
                // palette or intercepts the user's colour tap.
                hideFrameOverlay()
                Toast.makeText(this, VyroxDrawingSession.status, Toast.LENGTH_LONG).show()
            }
            return
        }
        val prefs = getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE)
        if (!prefs.getBoolean("has_bounds", false)) {
            VyroxDrawingSession.stop()
            VyroxDrawingSession.status = "TURN SMART DRAWING FRAME ON FIRST"
            return
        }
        // Clamp persisted frame bounds to the current display. Rotation,
        // display cutouts and stale saved dimensions must never create
        // negative, zero-sized or off-screen gesture coordinates.
        // GestureDescription uses physical display coordinates. Use the same
        // real-display coordinate space as the Smart Frame overlay, not the
        // app-content metrics that may exclude system bars.
        val physicalMetrics = android.util.DisplayMetrics().also {
            (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(it)
        }
        val displayW = physicalMetrics.widthPixels.coerceAtLeast(1).toFloat()
        val displayH = physicalMetrics.heightPixels.coerceAtLeast(1).toFloat()
        val frameX = prefs.getInt("x", 0).toFloat().coerceIn(0f, displayW - 1f)
        val frameY = prefs.getInt("y", 0).toFloat().coerceIn(0f, displayH - 1f)
        val frameW = prefs.getInt("width", displayW.toInt()).toFloat()
            .coerceIn(1f, displayW - frameX)
        val frameH = prefs.getInt("height", displayH.toInt()).toFloat()
            .coerceIn(1f, displayH - frameY)
        val scale = min(frameW / plan.width.toFloat(), frameH / plan.height.toFloat()).coerceAtLeast(0.0001f)
        val contentW = plan.width * scale
        val contentH = plan.height * scale
        val offsetX = frameX + (frameW - contentW) / 2f
        val offsetY = frameY + (frameH - contentH) / 2f
        // A GestureDescription can contain at most 20 sequential stroke
        // contacts. Keep each contact non-overlapping in time and wait for the
        // completion callback before dispatching the next batch.
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        val thermalStatus = runCatching { powerManager.currentThermalStatus }
            .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        if (thermalStatus >= PowerManager.THERMAL_STATUS_CRITICAL) {
            VyroxDrawingSession.pause()
            VyroxDrawingSession.status = "DEVICE TOO HOT · DRAWING PAUSED TO PROTECT PHONE"
            persistSessionProgress()
            return
        }
        // Batch multiple strokes only while the selected physical pen colour
        // remains unchanged. This removes a dispatch/callback round-trip per
        // tiny run without ever drawing with the wrong palette swatch.
        val remainingStrokes = (plan.strokes.size - VyroxDrawingSession.completed).coerceAtLeast(0)
        val paletteMode = VyroxDrawingSession.mode in setOf("COLOR", "12-SHADE")
        val firstColour = stroke.color
        val sameColourRun = if (paletteMode) {
            (0 until minOf(20, remainingStrokes)).takeWhile { offset ->
                plan.strokes[VyroxDrawingSession.completed + offset].color == firstColour
            }.size
        } else 0
        // Keep every GestureDescription below Android's 20-stroke ceiling.
        // Non-palette modes can batch 20 consecutive strokes; palette modes
        // additionally stop at the first colour change so the physical pen
        // colour is never assumed to change mid-gesture.
        val batchSize = if (paletteMode) sameColourRun.coerceAtLeast(1) else minOf(20, remainingStrokes)
        if (batchSize <= 0) {
            VyroxDrawingSession.stop()
            return
        }
        // Fast sequential dispatch: remove artificial idle gaps and shorten
        // the minimum hold, while scaling duration with path length so long
        // lines still receive enough contact time to be registered.
        // Actual throughput remains dependent on Android and the target app.
        // A tiny inter-stroke lift gives the target app a clear pen-up boundary.
        // Keep the planned stroke order and geometry unchanged.
        val interStrokeGap = 4L
        var nextStrokeStart = 0L
        val builder = GestureDescription.Builder()
        for (index in 0 until batchSize) {
            val item = plan.strokes[VyroxDrawingSession.completed + index]
            val pathLengthPx = if (item.pathPoints.size >= 4) {
                var length = 0f
                var point = 2
                var previousX = item.pathPoints[0] * contentW
                var previousY = item.pathPoints[1] * contentH
                while (point + 1 < item.pathPoints.size) {
                    val nextX = item.pathPoints[point] * contentW
                    val nextY = item.pathPoints[point + 1] * contentH
                    val dx = nextX - previousX
                    val dy = nextY - previousY
                    length += kotlin.math.sqrt(dx * dx + dy * dy)
                    previousX = nextX
                    previousY = nextY
                    point += 2
                }
                length
            } else {
                kotlin.math.abs(item.x2 - item.x1) * contentW
            }
            // The old distance-only formula could reduce short strokes to 12 ms.
            // Some drawing apps sample touch input too slowly at that duration and
            // render a moving line as isolated dots. Include point count as well as
            // physical path length, with a safer floor and generous long-path ceiling.
            val pointCount = if (item.pathPoints.size >= 4) item.pathPoints.size / 2 else 2
            val pointDrivenDuration = pointCount.toLong() * 2L
            val distanceDrivenDuration = 12L + (pathLengthPx * 0.08f).toLong()
            val gestureDuration = maxOf(24L, pointDrivenDuration, distanceDrivenDuration)
                .coerceIn(24L, 2500L)
            val path = Path().apply {
                if (item.pathPoints.size >= 4) {
                    moveTo(
                        offsetX + item.pathPoints[0] * contentW,
                        offsetY + item.pathPoints[1] * contentH
                    )
                    var point = 2
                    while (point + 1 < item.pathPoints.size) {
                        lineTo(
                            offsetX + item.pathPoints[point] * contentW,
                            offsetY + item.pathPoints[point + 1] * contentH
                        )
                        point += 2
                    }
                } else {
                    val startX = offsetX + item.x1 * contentW
                    val startY = offsetY + item.y * contentH
                    val endX = offsetX + item.x2 * contentW
                    val endY = offsetY + item.y2 * contentH
                    moveTo(startX, startY)
                    if (item.x1 == item.x2 && item.y == item.y2) {
                        // A one-pixel exact-colour run is a dot. Android rejects
                        // zero-length gesture paths, so give it a tiny in-frame
                        // horizontal travel while keeping the visible mark local.
                        val pixelStep = (contentW / plan.width.toFloat()).coerceAtLeast(1f)
                        val rightEdge = offsetX + contentW
                        val dotEndX = if (startX + pixelStep <= rightEdge) {
                            startX + pixelStep
                        } else {
                            (startX - pixelStep).coerceAtLeast(offsetX)
                        }
                        lineTo(dotEndX, startY)
                    } else {
                        lineTo(endX, endY)
                    }
                }
            }
            // Sequential intervals ensure the previous pen stroke lifts before the next begins.
            builder.addStroke(
                GestureDescription.StrokeDescription(path, nextStrokeStart, gestureDuration)
            )
            nextStrokeStart += gestureDuration + interStrokeGap
        }
        val gesture = builder.build()
        val planGeneration = VyroxDrawingSession.generation
        val dispatchToken = ++dispatchSequence
        VyroxDrawingSession.inFlight = true
        // Accessibility callbacks can occasionally be lost or delayed by OEM
        // gesture dispatch. A watchdog prevents the session remaining forever
        // inFlight with a frozen floating controller. The current batch is not
        // marked complete unless Android actually calls onCompleted.
        val callbackHandler = Handler(Looper.getMainLooper())
        val gestureWatchdog = Runnable {
            if (dispatchToken == dispatchSequence && VyroxDrawingSession.inFlight) {
                VyroxDrawingSession.inFlight = false
                if (planGeneration == VyroxDrawingSession.generation) {
                    VyroxDrawingSession.pause()
                    VyroxDrawingSession.status =
                        "GESTURE CALLBACK TIMEOUT · CHECK DRAWING APP · RESUME TO RETRY CURRENT BATCH"
                    persistSessionProgress()
                    Log.w("VYROX", "Gesture callback timeout; batch=$batchSize checkpoint=${VyroxDrawingSession.completed}")
                } else {
                    // The plan changed while this Android gesture was still active.
                    // Release the old dispatch lock, but never count its strokes
                    // against the replacement plan.
                    Log.w("VYROX", "Stale gesture timed out after plan replacement")
                }
                showFrameOverlay()
            }
        }
        val accepted = runCatching { dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                callbackHandler.removeCallbacks(gestureWatchdog)
                if (dispatchToken != dispatchSequence) return
                if (planGeneration != VyroxDrawingSession.generation) {
                    // Finish the old dispatch lock without applying its progress
                    // to a plan that replaced it while the gesture was in flight.
                    VyroxDrawingSession.inFlight = false
                    VyroxDrawingSession.service?.showFrameOverlay()
                    return
                }
                VyroxDrawingSession.inFlight = false
                // Always checkpoint an Android-confirmed batch, even if the
                // user paused/stopped while that batch was still in progress.
                VyroxDrawingSession.strokeBatchCompleted(batchSize)
                if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) {
                    dispatchNextStroke()
                } else {
                    VyroxDrawingSession.service?.showFrameOverlay()
                }
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                callbackHandler.removeCallbacks(gestureWatchdog)
                if (dispatchToken != dispatchSequence) return
                if (planGeneration != VyroxDrawingSession.generation) {
                    // Cancellation of a superseded gesture only releases the lock.
                    VyroxDrawingSession.inFlight = false
                    VyroxDrawingSession.service?.showFrameOverlay()
                    return
                }
                VyroxDrawingSession.inFlight = false
                // The batch is checkpointed only after onCompleted. Keep the
                // last confirmed index and pause so Resume retries this batch;
                // never silently mark a cancelled gesture as successful.
                VyroxDrawingSession.pause()
                VyroxDrawingSession.status =
                    "GESTURE CANCELLED · CHECK TARGET APP/FRAME · RESUME TO RETRY UNCONFIRMED BATCH"
                persistSessionProgress()
            }
        }, null) }.getOrDefault(false)
        if (accepted) {
            // Leave generous headroom over the planned sequential stroke time;
            // slow OEMs get time to finish, but a lost callback cannot deadlock.
            callbackHandler.postDelayed(gestureWatchdog, (nextStrokeStart + 12_000L).coerceAtLeast(18_000L))
        }
        if (!accepted) {
            callbackHandler.removeCallbacks(gestureWatchdog)
            VyroxDrawingSession.inFlight = false
            // Android did not accept this dispatch, so keep the current
            // checkpoint and allow a safe manual retry from the controller.
            VyroxDrawingSession.pause()
            VyroxDrawingSession.status = "ANDROID REJECTED GESTURE · CHECK APP/FRAME · RESUME TO RETRY"
            persistSessionProgress()
        }
    }

    override fun onDestroy() {
        // A disconnected accessibility service must pause at the last confirmed
        // checkpoint, not leave the session marked as actively drawing.
        if (VyroxDrawingSession.service === this) {
            VyroxDrawingSession.pause()
            VyroxDrawingSession.persistProgress(this)
            VyroxDrawingSession.service = null
        }
        foregroundPackage = null
        targetPackage = null
        super.onDestroy()
    }
}