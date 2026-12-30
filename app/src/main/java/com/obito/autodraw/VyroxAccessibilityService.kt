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
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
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
    var speedMode by mutableStateOf("ULTRA")
        private set
    var speedPercent by mutableIntStateOf(100)
        private set
    var batchesPerSecond by mutableIntStateOf(13)
        private set
    var targetBatchesPerSecond by mutableStateOf(12.5f)
        private set
    var masterSpeedLevel by mutableIntStateOf(821)
        private set
    var completedBatches by mutableIntStateOf(0)
        private set
    var failedBatches by mutableIntStateOf(0)
        private set
    var actualBatchesPerSecond by mutableStateOf(0f)
        private set
    var actualStrokesPerSecond by mutableStateOf(0f)
        private set
    var lastBatchStrokeCount by mutableIntStateOf(0)
        private set
    var lastBatchDurationMs by mutableLongStateOf(0L)
        private set
    var lastSpeedFailure by mutableStateOf("")
        private set
    private var lastBatchStartAtMs = 0L

    fun updateMasterSpeed(value: Int) = updateMasterSpeed(value.toFloat())

    fun updateMasterSpeed(value: Float) {
        // The user-facing control is a 1.0–15.0 pace target. Map that range
        // onto the internal 0–1000 overdrive scale without pretending Android
        // can guarantee the requested number of completed gestures per second.
        targetBatchesPerSecond = value.coerceIn(1f, 15f)
        masterSpeedLevel = (((targetBatchesPerSecond - 1f) / 14f) * 1000f)
            .toInt().coerceIn(0, 1000)
        speedMode = "ULTRA"
        speedPercent = 100
        batchesPerSecond = kotlin.math.round(targetBatchesPerSecond).toInt().coerceIn(1, 15)
    }

    internal fun overdriveScale(): Float =
        (1f - (masterSpeedLevel / 1000f) * 0.55f).coerceIn(0.45f, 1f)

    fun overdriveScaleLabel(): String = "CONTACT SCALE " + (overdriveScale() * 100).toInt() + "%"

    fun recordBatchCompleted(startedAtMs: Long, batchSize: Int) {
        completedBatches += 1
        lastBatchStrokeCount = batchSize.coerceAtLeast(1)
        lastBatchDurationMs = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(1L)
        actualStrokesPerSecond = lastBatchStrokeCount * 1000f / lastBatchDurationMs.toFloat()
        if (lastBatchStartAtMs > 0L) {
            val interval = (startedAtMs - lastBatchStartAtMs).coerceAtLeast(1L)
            actualBatchesPerSecond = 1000f / interval.toFloat()
        }
        lastBatchStartAtMs = startedAtMs
    }

    fun recordBatchFailure(reason: String) {
        failedBatches += 1
        lastSpeedFailure = reason
    }

    fun speedTestReport(): String = buildString {
        appendLine("VYROX MASTER SPEED TEST")
        appendLine("Pace target: " + "%.1f".format(targetBatchesPerSecond) + "/15")
        appendLine("Mode: ULTRA")
        appendLine("Speed: 100%")
        appendLine("Requested pace target: " + "%.1f".format(targetBatchesPerSecond) + "/sec")
        appendLine("Measured batch rate: " + (if (actualBatchesPerSecond > 0f) "%.2f".format(actualBatchesPerSecond) else "not measured") + "/sec")
        appendLine("Measured strokes/sec (last batch): " + (if (actualStrokesPerSecond > 0f) "%.1f".format(actualStrokesPerSecond) else "not measured"))
        appendLine("Strokes in last confirmed batch: $lastBatchStrokeCount / 20 (Android limit)")
        appendLine("Contact scale: " + (overdriveScale() * 100).toInt() + "%")
        appendLine("Confirmed batches: $completedBatches")
        appendLine("Failed/cancelled batches: $failedBatches")
        appendLine("Last batch duration: $lastBatchDurationMs ms")
        appendLine("Confirmed strokes: $completed")
        appendLine("Last failure: " + lastSpeedFailure.ifBlank { "none" })
        appendLine("Engine status: $status")
    }

    fun updateSpeedMode(value: String) {
        if (value in setOf("SAFE", "FAST", "TURBO", "ULTRA")) {
            speedMode = value
            if (value != "ULTRA") updateMasterSpeed(0)
        }
    }

    fun updateSpeedPercent(value: Int) { speedPercent = value.coerceIn(1, 100) }
    fun updateBatchesPerSecond(value: Int) { updateMasterSpeed(value.coerceIn(1, 15).toFloat()) }

    /**
     * Execution-only timing: preserves the existing plan, coordinates, stroke order
     * and colour order. Point count protects detailed paths; distance protects long drags.
     */
    internal fun gestureDuration(pointCount: Int, pathLengthPx: Float): Long {
        val points = pointCount.coerceAtLeast(2)
        val length = pathLengthPx.coerceAtLeast(0f)
        val pointDriven = points.toLong() * 2L
        val distanceDriven = 12L + (length * 0.08f).toLong()
        val baseDuration = maxOf(24L, pointDriven, distanceDriven)

        // One master slider starts at the tested ULTRA/100% baseline.
        // Moving right shortens contact time gradually for controlled stress testing.
        val modeScale = if (speedMode == "ULTRA") 0.95f else 1.30f
        val minimumDuration = (24L - (masterSpeedLevel * 6L / 1000L)).coerceIn(18L, 24L)
        return (baseDuration * modeScale * 0.90f * overdriveScale())
            .toLong().coerceIn(minimumDuration, 2500L)
    }

    /** Back off the master slider after an Android cancellation/rejection. */
    internal fun applyQualityFallback(): String {
        updateMasterSpeed((targetBatchesPerSecond - 0.5f).coerceAtLeast(1f))
        return "AUTO FALLBACK · PACE " + "%.1f".format(targetBatchesPerSecond) + "/15"
    }

    // Keep older UI/service entry points source-compatible.
    fun resetSpeedToNormal() { updateSpeedMode("FAST") }
    fun enableSuperFastSpeed() { updateSpeedMode("ULTRA") }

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
                out.writeInt(0x5659525D) // VYR6 continuous orthogonal serpentine plan format marker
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
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
            context.getSharedPreferences("vyrox_session", Context.MODE_PRIVATE).edit()
                .putInt("completed", completed).putString("mode", mode).apply()
        }
    }

    @Synchronized
    fun restorePlan(context: Context): Boolean {
        if (plan != null) return true
        val file = File(context.filesDir, "vyrox-stroke-plan.bin")
        if (!file.exists() || file.length() !in 1L..(64L * 1024L * 1024L)) return false
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                val first = input.readInt()
                // Only restore VYR6 plans. Older formats use the row-run planner and
                // must be regenerated so preview and execution share the new route.
                require(first == 0x5659525D) {
                    "Saved route uses an older planner; regenerate the drawing plan"
                }
                val isPathPlan = true
                val isVectorPlan = true
                val width = if (isVectorPlan) input.readInt() else first
                val height = input.readInt()
                val savedMode = input.readUTF()
                require(savedMode in setOf("OUTLINE", "COLOR", "COLOR-QUANTIZATION", "SHADING", "BLACK & WHITE", "12-SHADE", "SKETCH", "COMIC", "PIXEL ART")) {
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
                        // VYR4 retains the existing path field for file-layout compatibility.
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
        }.getOrDefault(false)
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
        if (mode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE") && !ColorPalette.isLoaded) {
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
        if (mode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")) {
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
        status = if (mode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")) "PALETTE COLOUR CONFIRMED · SENDING SINGLE-TOUCH STROKES" else "SENDING SINGLE-TOUCH DRAWING STROKES"
        connected.hideFrameOverlay()
        connected.dispatchNextStroke()
    }

    // Return to the immediately preceding colour run in the exact planned route.
    // Repeated presses walk backwards one colour run at a time, all the way to
    // the first stroke, without deleting the drawing plan.
    fun backToPreviousColor() {
        val currentPlan = plan ?: return
        if (mode !in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE") || !awaitingColor) return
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
        if (mode !in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE") || requiredColorIndex !in 0 until ColorPalette.SLOT_COUNT) return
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
        // Only onCompleted calls this method. Checkpoint the confirmed batch even
        // if STOP was pressed while it was in flight; cancellation never reaches here.
        completed = (completed + batchSize.coerceAtLeast(1)).coerceAtMost(plan?.strokes?.size ?: completed)
        val total = plan?.strokes?.size ?: 0
        if (!running) {
            status = "DRAWING STOPPED · $completed COMPLETED"
            service?.showFrameOverlay()
            service?.persistSessionProgress()
            return
        }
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
            if (paused && !awaitingColor) {
                status = "DRAWING PAUSED · $completed COMPLETED"
                service?.showFrameOverlay()
            }
            // Persist every completed stroke so a process kill does not roll
            // the checkpoint back by a whole batch.
            service?.persistSessionProgress()
        }
    }

    internal fun needsColorSelection(stroke: VyroxStroke): Boolean {
        if (mode !in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")) return false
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

    private val foregroundCheckHandler = Handler(Looper.getMainLooper())
    @Volatile private var pendingForegroundPackage: String? = null
    private var pendingForegroundCheck: Runnable? = null

    /**
     * Resolve only a genuinely focused application window. Window-change events
     * can briefly report an accessibility/overlay window or no focused app while
     * the drawing canvas is still active. Debounce a different app for 900 ms
     * and confirm it from the focused application window before pausing.
     */
    internal fun refreshForegroundPackage(fallbackPackage: String? = null) {
        val focusedApp = runCatching {
            windows.firstOrNull { window ->
                window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    window.isFocused
            }?.root?.packageName?.toString()
        }.getOrNull()
        // Event package names are not reliable focus evidence (overlays emit them).
        val candidate = focusedApp ?: return
        if (candidate.isBlank() || candidate == packageName ||
            candidate.startsWith("com.android.systemui") ||
            candidate.startsWith("com.android.") ||
            candidate.startsWith("com.google.android.")) return

        val target = targetPackage
        if (target == null || !VyroxDrawingSession.running || candidate == target) {
            pendingForegroundCheck?.let(foregroundCheckHandler::removeCallbacks)
            pendingForegroundCheck = null
            pendingForegroundPackage = null
            foregroundPackage = candidate
            return
        }

        // Do not let one transient window event stop a long drawing run.
        if (pendingForegroundPackage == candidate && pendingForegroundCheck != null) return
        pendingForegroundCheck?.let(foregroundCheckHandler::removeCallbacks)
        pendingForegroundPackage = candidate
        val check = Runnable {
            pendingForegroundCheck = null
            pendingForegroundPackage = null
            val confirmed = runCatching {
                windows.firstOrNull { window ->
                    window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                        window.isFocused
                }?.root?.packageName?.toString()
            }.getOrNull()
            if (VyroxDrawingSession.running && targetPackage == target &&
                !confirmed.isNullOrBlank() && confirmed != target &&
                !confirmed.startsWith("com.android.") &&
                !confirmed.startsWith("com.google.android.")) {
                foregroundPackage = confirmed
                VyroxDrawingSession.pause()
                VyroxDrawingSession.status = "TARGET APP CHANGED · PAUSED · RETURN TO DRAWING APP"
            } else if (confirmed == target) {
                foregroundPackage = target
            }
        }
        pendingForegroundCheck = check
        foregroundCheckHandler.postDelayed(check, 900L)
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
        startService(Intent(this, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_HIDE))
    }

    internal fun showFrameOverlay() {
        val enabled = getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE).getBoolean("enabled", false)
        if (enabled && !VyroxDrawingSession.awaitingColor) {
            startService(Intent(this, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_SHOW))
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
        // Restore the first Android executor's reliable dispatch pattern:
        // exactly one continuous finger-drag per GestureDescription. Wait for
        // onCompleted before sending the next stroke; never batch contacts.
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
        val paletteMode = VyroxDrawingSession.mode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")
        val firstColour = stroke.color
        val sameColourRun = if (paletteMode) {
            (0 until minOf(20, remainingStrokes)).takeWhile { offset ->
                plan.strokes[VyroxDrawingSession.completed + offset].color == firstColour
            }.size
        } else 0
        // Android GestureDescription supports at most 20 StrokeDescription entries per gesture.
        val batchSize = if (paletteMode) sameColourRun.coerceAtLeast(1) else minOf(20, remainingStrokes)
        if (batchSize <= 0) {
            VyroxDrawingSession.stop()
            return
        }
        // User-selectable batch-start target from 60 to 120 per second.
        // Android completion still gates every next batch, so this is a maximum
        // pacing target, never a forced rate. Stroke order/checkpoints stay intact.
        val batchDispatchStartedAt = SystemClock.elapsedRealtime()
        val interStrokeGap = (4L - (VyroxDrawingSession.masterSpeedLevel * 3L / 1000L)).coerceIn(1L, 4L)
        // Primitive array avoids the temporary List/boxed Float allocations per batch.
        val batchPathLengths = FloatArray(batchSize) { index ->
            val item = plan.strokes[VyroxDrawingSession.completed + index]
            if (item.pathPoints.size >= 4) {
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
                val dx = kotlin.math.abs(item.x2 - item.x1) * contentW
                val dy = kotlin.math.abs(item.y2 - item.y) * contentH
                kotlin.math.sqrt(dx * dx + dy * dy)
            }
        }
        // Give short details a safer minimum touch window and scale longer
        // strokes with their real path length. The executor still checkpoints
        // only after Android confirms the complete gesture; no planned stroke
        // is skipped to meet a speed target.
        var nextStrokeStart = 0L
        val gesture = try {
            val builder = GestureDescription.Builder()
            for (index in 0 until batchSize) {
            val item = plan.strokes[VyroxDrawingSession.completed + index]
            val pathLengthPx = batchPathLengths[index]
            // Keep a real, registerable finger-down window even in fast mode.
            // The previous 8–12 ms fast gestures were too brief for some drawing
            // apps (including WePlay) and could be interpreted as isolated dots.
            // Speed is controlled by the batch-start interval below, not by
            // shortening the actual pen contact to a few milliseconds.
            val pointCount = if (item.pathPoints.size >= 4) item.pathPoints.size / 2 else 2
            val gestureDuration = VyroxDrawingSession.gestureDuration(pointCount, pathLengthPx)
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
                        val pixelStep = (contentW / plan.width.toFloat()).coerceAtLeast(0.5f)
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
            builder.build()
        } catch (error: RuntimeException) {
            VyroxDrawingSession.inFlight = false
            VyroxDrawingSession.pause()
            VyroxDrawingSession.status = "ANDROID GESTURE LIMIT/BUILD ERROR · CHECK PLAN · RESUME TO RETRY"
            persistSessionProgress()
            return
        }
        val planGeneration = VyroxDrawingSession.generation
        VyroxDrawingSession.inFlight = true
        val accepted = runCatching { dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                if (planGeneration != VyroxDrawingSession.generation) {
                    VyroxDrawingSession.inFlight = false
                    VyroxDrawingSession.service?.showFrameOverlay()
                    return
                }
                VyroxDrawingSession.inFlight = false
                // Android's completion callback is the authoritative success signal.
                // Commit only this confirmed batch, including STOP-during-flight.
                VyroxDrawingSession.strokeBatchCompleted(batchSize)
                VyroxDrawingSession.recordBatchCompleted(batchDispatchStartedAt, batchSize)
                if (!VyroxDrawingSession.running || VyroxDrawingSession.paused) {
                    VyroxDrawingSession.service?.showFrameOverlay()
                    return
                }
                // Selected batch starts/second is an upper target, not a forced rate:
                // Android completion always gates the next dispatch.
                val minimumBatchIntervalMs =
                    (1000f / VyroxDrawingSession.targetBatchesPerSecond.coerceIn(1f, 15f))
                        .toLong().coerceAtLeast(1L)
                val elapsedSinceDispatch = SystemClock.elapsedRealtime() - batchDispatchStartedAt
                val remainingPacingDelay = (minimumBatchIntervalMs - elapsedSinceDispatch).coerceAtLeast(0L)
                if (remainingPacingDelay > 0L) {
                    Handler(Looper.getMainLooper()).postDelayed({ dispatchNextStroke() }, remainingPacingDelay)
                } else {
                    dispatchNextStroke()
                }
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (planGeneration != VyroxDrawingSession.generation) {
                    VyroxDrawingSession.inFlight = false
                    VyroxDrawingSession.service?.showFrameOverlay()
                    return
                }
                VyroxDrawingSession.inFlight = false
                // Cancellation is not success. Keep the last confirmed checkpoint;
                // the current batch remains pending for an explicit safe retry.
                VyroxDrawingSession.recordBatchFailure("ANDROID_GESTURE_CANCELLED")
                val fallback = VyroxDrawingSession.applyQualityFallback()
                VyroxDrawingSession.pause()
                VyroxDrawingSession.status =
                    "GESTURE CANCELLED · $fallback · CHECK TARGET APP/FRAME · RESUME TO RETRY UNCONFIRMED BATCH"
                persistSessionProgress()
            }
        }, null) }.getOrDefault(false)
        if (!accepted) {
            VyroxDrawingSession.inFlight = false
            // Rejected dispatches are not counted. Keep the checkpoint and
            // downgrade the execution profile before the user retries.
            VyroxDrawingSession.recordBatchFailure("ANDROID_DISPATCH_REJECTED")
            val fallback = VyroxDrawingSession.applyQualityFallback()
            VyroxDrawingSession.pause()
            VyroxDrawingSession.status = "ANDROID REJECTED GESTURE · $fallback · CHECK APP/FRAME · RESUME TO RETRY"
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