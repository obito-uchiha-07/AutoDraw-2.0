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
                out.writeInt(0x5659525A) // VYR3 long-stroke plan format marker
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
                // VYR2 and VYR3 both store polyline paths. VYR3 allows up to
                // 64 source pixels per stroke; VYR2 is the older 10-pixel format.
                val isPathPlan = first == 0x56595259 || first == 0x5659525A
                val isVectorPlan = isPathPlan || first == 0x56595258
                val width = if (isVectorPlan) input.readInt() else first
                val height = input.readInt()
                val savedMode = input.readUTF()
                require(savedMode in setOf("OUTLINE", "COLOR", "SHADING", "BLACK & WHITE", "SKETCH", "COMIC", "PIXEL ART")) {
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
                        // VYR3 stores longer polylines (up to 64 source pixels);
                        // VYR2 retains its original 10-point bound.
                        val maxPoints = if (first == 0x5659525A) 64 else 10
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
        if (mode == "COLOR" && !ColorPalette.isLoaded) {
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
        if (mode == "COLOR") {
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
        status = if (mode == "COLOR") "COLOUR CONFIRMED · SENDING SINGLE-TOUCH STROKES" else "SENDING SINGLE-TOUCH DRAWING STROKES"
        connected.hideFrameOverlay()
        connected.dispatchNextStroke()
    }

    fun retryCurrentColor() {
        val currentPlan = plan ?: return
        if (mode != "COLOR" || requiredColorIndex !in 0 until ColorPalette.SLOT_COUNT) return
        val first = currentPlan.strokes.indexOfFirst { ColorPalette.indexOfColor(it.color) == requiredColorIndex }
        if (first >= 0) {
            completed = first
            selectedColorIndex = -1
            awaitingColor = true
            paused = true
            running = true
            status = "RETRY · " + colorPrompt(requiredColorIndex)
            service?.persistSessionProgress()
        }
    }

    fun skipCurrentColor() {
        val currentPlan = plan ?: return
        if (mode != "COLOR" || requiredColorIndex !in 0 until ColorPalette.SLOT_COUNT) return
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
        if (!running) {
            service?.showFrameOverlay()
            return
        }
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
        if (mode != "COLOR") return false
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
    @Volatile private var calibrationInFlight = false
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
        val batchSize = 1
        val gestureDuration = 140L
        val interStrokeGap = 0L
        val builder = GestureDescription.Builder()
        for (index in 0 until batchSize) {
            val item = plan.strokes[VyroxDrawingSession.completed + index]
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
            // Non-overlapping touch intervals: exactly one finger is down at a time.
            val strokeStartTime = index.toLong() * (gestureDuration + interStrokeGap)
            builder.addStroke(
                GestureDescription.StrokeDescription(path, strokeStartTime, gestureDuration)
            )
        }
        val gesture = builder.build()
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
                if (!VyroxDrawingSession.running) {
                    VyroxDrawingSession.service?.showFrameOverlay()
                    return
                }
                VyroxDrawingSession.strokeBatchCompleted(batchSize)
                dispatchNextStroke()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (planGeneration != VyroxDrawingSession.generation) {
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
        if (!accepted) {
            VyroxDrawingSession.inFlight = false
            // Android did not accept this dispatch, so keep the current
            // checkpoint and allow a safe manual retry from the controller.
            VyroxDrawingSession.pause()
            VyroxDrawingSession.status = "ANDROID REJECTED GESTURE · CHECK APP/FRAME · RESUME TO RETRY"
            persistSessionProgress()
        }
    }

    /**
     * Draw one clearly visible calibration line without advancing the image plan.
     * This verifies whether Android's injected touch reaches the foreground canvas.
     */
    fun dispatchCalibrationTest(): Boolean {
        if (Build.VERSION.SDK_INT < 30) {
            VyroxDrawingSession.status = "CALIBRATION REQUIRES ANDROID 11+"
            return false
        }
        if (VyroxDrawingSession.running || VyroxDrawingSession.inFlight || calibrationInFlight) {
            VyroxDrawingSession.status = "PAUSE DRAWING BEFORE CALIBRATION"
            return false
        }
        refreshForegroundPackage()
        val foreground = foregroundPackage
        if (foreground.isNullOrBlank() || foreground == packageName ||
            foreground.startsWith("com.android.") || foreground.startsWith("com.google.android.")) {
            VyroxDrawingSession.status = "OPEN WEPLAY CANVAS FIRST · THEN TEST TOUCH"
            return false
        }
        val prefs = getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE)
        if (!prefs.getBoolean("has_bounds", false)) {
            VyroxDrawingSession.status = "TURN SMART DRAWING FRAME ON FIRST"
            return false
        }
        val metrics = android.util.DisplayMetrics().also {
            (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(it)
        }
        val screenW = metrics.widthPixels.coerceAtLeast(1).toFloat()
        val screenH = metrics.heightPixels.coerceAtLeast(1).toFloat()
        val left = prefs.getInt("x", 0).toFloat().coerceIn(0f, screenW - 1f)
        val top = prefs.getInt("y", 0).toFloat().coerceIn(0f, screenH - 1f)
        val width = prefs.getInt("width", screenW.toInt()).toFloat().coerceIn(1f, screenW - left)
        val height = prefs.getInt("height", screenH.toInt()).toFloat().coerceIn(1f, screenH - top)
        val startX = left + width * 0.2f
        val endX = left + width * 0.8f
        val centerY = top + height * 0.5f
        val path = Path().apply {
            moveTo(startX, centerY)
            lineTo(endX, centerY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 700L))
            .build()
        targetPackage = foreground
        calibrationInFlight = true
        hideFrameOverlay()
        VyroxDrawingSession.status = "CALIBRATION RUNNING · CHECK FOR ONE HORIZONTAL LINE"
        val accepted = runCatching {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    calibrationInFlight = false
                    VyroxDrawingSession.status = "CALIBRATION GESTURE SENT · DID A LINE APPEAR?"
                    showFrameOverlay()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    calibrationInFlight = false
                    VyroxDrawingSession.status = "CALIBRATION CANCELLED · CHECK ACCESSIBILITY/TARGET"
                    showFrameOverlay()
                }
            }, null)
        }.getOrDefault(false)
        if (!accepted) {
            calibrationInFlight = false
            VyroxDrawingSession.status = "ANDROID REJECTED CALIBRATION GESTURE"
            showFrameOverlay()
        }
        return accepted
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