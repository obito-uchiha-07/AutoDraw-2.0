package com.obito.autodraw

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.graphics.PixelFormat
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.obito.autodraw.overlay.SmartDrawingFrameService

object VyroxDrawingSession {
    @Volatile var plan: VyroxStrokePlan? = null
    @Volatile var mode: String = "OUTLINE"
    var completed by mutableIntStateOf(0)
        private set
    var running by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    var status by mutableStateOf("ENGINE IDLE")
        internal set
    @Volatile internal var service: VyroxAccessibilityService? = null
    @Volatile internal var inFlight = false

    fun setPlan(value: VyroxStrokePlan?, selectedMode: String) {
        plan = value
        mode = selectedMode
        completed = 0
        running = false
        paused = false
        inFlight = false
        status = if (value == null) "NO STROKE PLAN" else "PLAN READY · ${value.strokes.size} STROKES"
    }

    fun start(): Boolean {
        if (Build.VERSION.SDK_INT < 24) {
            status = "ANDROID 7.0 OR NEWER REQUIRED FOR GESTURES"
            return false
        }
        if (mode == "COLOR") {
            status = "COLOR MODE · MANUAL SWATCH WORKFLOW REQUIRED"
            return false
        }
        if (plan == null) {
            status = "SELECT AN IMAGE FIRST"
            return false
        }
        val connected = service
        if (connected == null) {
            status = "ENABLE VYROX ACCESSIBILITY SERVICE"
            return false
        }
        if (completed >= (plan?.strokes?.size ?: 0)) completed = 0
        running = true
        paused = false
        status = "DRAWING · STARTED"
        connected.hideFrameOverlay()
        connected.dispatchNextStroke()
        return true
    }

    fun pause() {
        if (running) {
            paused = true
            status = "DRAWING PAUSED · $completed COMPLETED"
            service?.showFrameOverlay()
        }
    }

    fun resume() {
        if (plan == null) return
        if (service == null) {
            status = "ACCESSIBILITY SERVICE DISCONNECTED"
            return
        }
        running = true
        paused = false
        status = "DRAWING RESUMED"
        service?.hideFrameOverlay()
        service?.dispatchNextStroke()
    }

    fun stop() {
        running = false
        paused = false
        status = "DRAWING STOPPED · $completed COMPLETED"
        service?.showFrameOverlay()
    }

    internal fun strokeCompleted() {
        completed += 1
        val total = plan?.strokes?.size ?: 0
        if (completed >= total) {
            running = false
            paused = false
            status = "DRAWING COMPLETE · $total STROKES"
            service?.showFrameOverlay()
        }
    }
}

class VyroxAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        VyroxDrawingSession.service = this
        VyroxDrawingSession.status = "ACCESSIBILITY SERVICE CONNECTED"
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        VyroxDrawingSession.stop()
    }

    internal fun hideFrameOverlay() {
        startService(Intent(this, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_HIDE))
    }

    internal fun showFrameOverlay() {
        val enabled = getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE).getBoolean("enabled", false)
        if (enabled) startService(Intent(this, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_SHOW))
    }

    fun dispatchNextStroke() {
        if (!VyroxDrawingSession.running || VyroxDrawingSession.paused || VyroxDrawingSession.inFlight) return
        val plan = VyroxDrawingSession.plan ?: return
        val stroke = plan.strokes.getOrNull(VyroxDrawingSession.completed) ?: run {
            VyroxDrawingSession.stop()
            return
        }
        val prefs = getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE)
        if (!prefs.getBoolean("has_bounds", false)) {
            VyroxDrawingSession.stop()
            VyroxDrawingSession.status = "TURN SMART DRAWING FRAME ON FIRST"
            return
        }
        val frameX = prefs.getInt("x", 0).toFloat()
        val frameY = prefs.getInt("y", 0).toFloat()
        val frameW = prefs.getInt("width", resources.displayMetrics.widthPixels).toFloat()
        val frameH = prefs.getInt("height", resources.displayMetrics.heightPixels).toFloat()
        val path = Path().apply {
            moveTo(frameX + stroke.x1 * frameW, frameY + stroke.y * frameH)
            lineTo(frameX + stroke.x2 * frameW, frameY + stroke.y * frameH)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 55))
            .build()
        VyroxDrawingSession.inFlight = true
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                VyroxDrawingSession.inFlight = false
                VyroxDrawingSession.strokeCompleted()
                dispatchNextStroke()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                VyroxDrawingSession.inFlight = false
                VyroxDrawingSession.stop()
                VyroxDrawingSession.status = "GESTURE CANCELLED · CHECK TARGET APP AND FRAME"
            }
        }, null)
        if (!accepted) {
            VyroxDrawingSession.inFlight = false
            VyroxDrawingSession.stop()
            VyroxDrawingSession.status = "ANDROID REJECTED DRAW GESTURE"
        }
    }

    override fun onDestroy() {
        if (VyroxDrawingSession.service === this) VyroxDrawingSession.service = null
        super.onDestroy()
    }
}