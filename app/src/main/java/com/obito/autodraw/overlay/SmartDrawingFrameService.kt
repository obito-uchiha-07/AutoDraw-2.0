package com.obito.autodraw.overlay

import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.util.DisplayMetrics
import com.obito.autodraw.VyroxDrawingSession
import com.obito.autodraw.ColorPalette
import kotlin.math.max
import kotlin.math.min

class SmartDrawingFrameService : Service() {
    private lateinit var manager: WindowManager
    private var frame: FrameView? = null
    private var params: WindowManager.LayoutParams? = null
    private var moveHandle: View? = null
    private var resizeHandle: View? = null

    override fun onCreate() {
        super.onCreate()
        manager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            when (intent?.action ?: ACTION_SHOW) {
                ACTION_SHOW, ACTION_TOGGLE -> showFrame()
                ACTION_REFRESH -> {
                    removeFrame()
                    showFrame()
                    val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                    val metrics = DisplayMetrics().also { manager.defaultDisplay.getRealMetrics(it) }
                    params?.let { lp ->
                        lp.width = prefs.getInt("width", lp.width).coerceIn(1, metrics.widthPixels)
                        lp.height = prefs.getInt("height", lp.height).coerceIn(1, metrics.heightPixels)
                        lp.alpha = prefs.getFloat("opacity", 0.88f).coerceIn(0.2f, 1f)
                        lp.x = prefs.getInt("x", lp.x).coerceIn(0, max(0, metrics.widthPixels - lp.width))
                        lp.y = prefs.getInt("y", lp.y).coerceIn(0, max(0, metrics.heightPixels - lp.height))
                        frame?.let { runCatching { manager.updateViewLayout(it, lp) } }
                        syncGripPositions()
                    }
                    frame?.invalidate()
                }
                ACTION_HIDE -> setFrameVisible(false)
                ACTION_STOP -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                    removeFrame()
                    stopSelf()
                }
            }
        } catch (error: Exception) {
            Log.e("VYROX", "Smart frame overlay failed", error)
            removeFrame()
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun showFrame() {
        val existing = frame
        if (existing != null) {
            // Restore the frame and both touchable grips together after drawing
            // temporarily hides the overlay; otherwise the frame can reappear
            // without its move/resize handles.
            setFrameVisible(true)
            existing.invalidate()
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
            return
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        prefs.edit().putBoolean("enabled", true).apply()
        val density = resources.displayMetrics.density
        val displayMetrics = DisplayMetrics().also { manager.defaultDisplay.getRealMetrics(it) }
        val screenW = displayMetrics.widthPixels
        val screenH = displayMetrics.heightPixels
        val width = prefs.getInt("width", (screenW * .72f).toInt()).coerceIn((140 * density).toInt(), screenW)
        val height = prefs.getInt("height", (screenH * .48f).toInt()).coerceIn((140 * density).toInt(), screenH)
        val x = prefs.getInt("x", (screenW - width) / 2).coerceIn(0, max(0, screenW - width))
        val y = prefs.getInt("y", (screenH - height) / 3).coerceIn(0, max(0, screenH - height))
        val lp = WindowManager.LayoutParams(
            width, height,
            if (android.os.Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y; alpha = prefs.getFloat("opacity", 0.88f).coerceIn(0.2f, 1f) }
        val view = FrameView()
        params = lp
        frame = view
        prefs.edit().putInt("x", x).putInt("y", y).putInt("width", width).putInt("height", height).putBoolean("has_bounds", true).apply()
        try { manager.addView(view, lp) } catch (error: Exception) {
            frame = null; params = null
            throw error
        }
        // The large transparent frame must never consume drawing touches.
        // Only two small grips are touchable: top-left moves, bottom-right resizes.
        addFrameGrip(isMove = true)
        addFrameGrip(isMove = false)
    }

    private fun setFrameVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        frame?.visibility = visibility
        moveHandle?.visibility = visibility
        resizeHandle?.visibility = visibility
    }

    private fun addFrameGrip(isMove: Boolean) {
        val density = resources.displayMetrics.density
        val size = (40f * density).toInt()
        val grip = android.widget.TextView(this).apply {
            text = if (isMove) "✥" else "↘"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(0xFF62DDF5.toInt())
            setBackgroundColor(0xEE12212B.toInt())
            contentDescription = if (isMove) "Move Smart Drawing Frame" else "Resize Smart Drawing Frame"
        }
        val type = if (android.os.Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val p = params
            x = if (p == null) 0 else if (isMove) p.x else p.x + p.width - size
            y = if (p == null) 0 else if (isMove) p.y else p.y + p.height - size
        }
        if (isMove) moveHandle = grip else resizeHandle = grip
        try { manager.addView(grip, lp) } catch (error: Exception) {
            if (isMove) moveHandle = null else resizeHandle = null
            throw error
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var startW = 0
        var startH = 0
        grip.setOnTouchListener { _, event ->
            val frameLp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = frameLp.x; startY = frameLp.y
                    startW = frameLp.width; startH = frameLp.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    val displayMetrics = DisplayMetrics().also { manager.defaultDisplay.getRealMetrics(it) }
                    val sw = displayMetrics.widthPixels
                    val sh = displayMetrics.heightPixels
                    val minSize = min((140f * density).toInt(), min(sw, sh)).coerceAtLeast(1)
                    if (isMove) {
                        frameLp.x = (startX + dx).coerceIn(0, max(0, sw - frameLp.width))
                        frameLp.y = (startY + dy).coerceIn(0, max(0, sh - frameLp.height))
                    } else {
                        frameLp.width = (startW + dx).coerceIn(minSize, max(minSize, sw - startX))
                        frameLp.height = (startH + dy).coerceIn(minSize, max(minSize, sh - startY))
                    }
                    frame?.let { target -> runCatching { manager.updateViewLayout(target, frameLp) } }
                    val moveLp = (moveHandle?.layoutParams as? WindowManager.LayoutParams)
                    moveLp?.let { moveParams -> moveParams.x = frameLp.x; moveParams.y = frameLp.y; moveHandle?.let { target -> runCatching { manager.updateViewLayout(target, moveParams) } } }
                    val resizeLp = (resizeHandle?.layoutParams as? WindowManager.LayoutParams)
                    resizeLp?.let { resizeParams -> resizeParams.x = frameLp.x + frameLp.width - size; resizeParams.y = frameLp.y + frameLp.height - size; resizeHandle?.let { target -> runCatching { manager.updateViewLayout(target, resizeParams) } } }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putInt("x", frameLp.x).putInt("y", frameLp.y)
                        .putInt("width", frameLp.width).putInt("height", frameLp.height).apply()
                    true
                }
                else -> true
            }
        }
    }

    private fun removeFrame() {
        moveHandle?.let { runCatching { manager.removeView(it) } }
        resizeHandle?.let { runCatching { manager.removeView(it) } }
        moveHandle = null
        resizeHandle = null
        frame?.let { runCatching { manager.removeView(it) } }
        frame = null
        params = null
    }

    private inner class FrameView : View(this@SmartDrawingFrameService) {
        private val density = resources.displayMetrics.density
        private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("frame_color", 0xFF12D6C5.toInt())
            style = Paint.Style.STROKE
            strokeWidth = 4.5f * density
        }
        private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("accent_color", 0xFF62DDF5.toInt())
            style = Paint.Style.STROKE
            strokeWidth = 3.2f * density
        }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA12D6C5.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
        }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCC62DDF5.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEE62DDF5.toInt()
            style = Paint.Style.FILL
        }
        private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE662DDF5.toInt()
            textSize = 10f * density
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        private val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA8DA1C7.toInt()
            textSize = 7f * density
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var startW = 0
        private var startH = 0
        private var resizing = false

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // Read the persisted colour on every redraw so the Settings picker
            // updates the complete frame, not only its outer perimeter.
            val selectedColor = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt("frame_color", 0xFF12D6C5.toInt())
            outerPaint.color = selectedColor
            accentPaint.color = selectedColor
            innerPaint.color = (selectedColor and 0x00FFFFFF) or (0x66000000)
            tickPaint.color = (selectedColor and 0x00FFFFFF) or (0xCC000000.toInt() and 0xFF000000.toInt())
            val inset = 5f * density
            val right = width - inset
            val bottom = height - inset
            val corner = 40f * density
            val gap = 6f * density
            // Full four-sided perimeter replaces the faint corner-only border.
            canvas.drawRect(inset, inset, right, bottom, outerPaint)
            canvas.drawRect(inset + gap, inset + gap, right - gap, bottom - gap, accentPaint)
            canvas.drawRect(inset + 8f * density, inset + 8f * density, right - 8f * density, bottom - 8f * density, innerPaint)
            // Strong corner brackets and calibration ticks on every edge.
            canvas.drawLine(inset, inset, inset + corner, inset, accentPaint)
            canvas.drawLine(inset, inset, inset, inset + corner, accentPaint)
            canvas.drawLine(right - corner, inset, right, inset, accentPaint)
            canvas.drawLine(right, inset, right, inset + corner, accentPaint)
            canvas.drawLine(inset, bottom - corner, inset, bottom, accentPaint)
            canvas.drawLine(inset, bottom, inset + corner, bottom, accentPaint)
            canvas.drawLine(right - corner, bottom, right, bottom, accentPaint)
            canvas.drawLine(right, bottom - corner, right, bottom, accentPaint)
            val tick = 11f * density
            val step = 24f * density
            var x = inset + corner + step
            while (x < right - corner) { canvas.drawLine(x, inset, x, inset + tick, tickPaint); canvas.drawLine(x, bottom - tick, x, bottom, tickPaint); x += step }
            var y = inset + corner + step
            while (y < bottom - corner) { canvas.drawLine(inset, y, inset + tick, y, tickPaint); canvas.drawLine(right - tick, y, right, y, tickPaint); y += step }
            val midX = width / 2f
            val midY = height / 2f
            val target = 10f * density
            canvas.drawLine(midX - target, midY, midX + target, midY, tickPaint)
            canvas.drawLine(midX, midY - target, midX, midY + target, tickPaint)
            canvas.drawCircle(midX, midY, 3f * density, handlePaint)
            canvas.drawText("VYROX  /  SMART DRAWING FRAME", inset + 12f * density, inset + 19f * density, namePaint)
            canvas.drawText("ACTIVE DRAW BOUNDARY", inset + 12f * density, inset + 31f * density, metaPaint)
            val sizeLabel = "${width} × ${height}"
            canvas.drawText(sizeLabel, right - namePaint.measureText(sizeLabel) - 12f * density, bottom - 13f * density, metaPaint)
            canvas.drawCircle(right, bottom, 8f * density, handlePaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val lp = params ?: return false
            val handle = 40f * density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    startW = lp.width
                    startH = lp.height
                    resizing = event.x >= width - handle && event.y >= height - handle
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    val displayMetrics = DisplayMetrics().also { manager.defaultDisplay.getRealMetrics(it) }
                    val sw = displayMetrics.widthPixels
                    val sh = displayMetrics.heightPixels
                    val minSize = min((140 * density).toInt(), min(sw, sh)).coerceAtLeast(1)
                    if (resizing) {
                        lp.width = (startW + dx).coerceIn(minSize, max(minSize, sw - startX))
                        lp.height = (startH + dy).coerceIn(minSize, max(minSize, sh - startY))
                    } else {
                        lp.x = (startX + dx).coerceIn(0, max(0, sw - lp.width))
                        lp.y = (startY + dy).coerceIn(0, max(0, sh - lp.height))
                    }
                    runCatching { manager.updateViewLayout(this, lp) }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putInt("x", lp.x).putInt("y", lp.y)
                        .putInt("width", lp.width).putInt("height", lp.height).apply()
                    return true
                }
            }
            return true
        }
    }

    private fun syncGripPositions() {
        val frameParams = params ?: return
        val size = (40f * resources.displayMetrics.density).toInt()
        val moveParams = moveHandle?.layoutParams as? WindowManager.LayoutParams
        moveParams?.let {
            it.x = frameParams.x
            it.y = frameParams.y
            moveHandle?.let { view -> runCatching { manager.updateViewLayout(view, it) } }
        }
        val resizeParams = resizeHandle?.layoutParams as? WindowManager.LayoutParams
        resizeParams?.let {
            it.x = frameParams.x + frameParams.width - size
            it.y = frameParams.y + frameParams.height - size
            resizeHandle?.let { view -> runCatching { manager.updateViewLayout(view, it) } }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val frameParams = params ?: return
        val metrics = DisplayMetrics().also { manager.defaultDisplay.getRealMetrics(it) }
        val screenW = metrics.widthPixels.coerceAtLeast(1)
        val screenH = metrics.heightPixels.coerceAtLeast(1)
        val requestedMin = (140f * metrics.density).toInt()
        val minW = requestedMin.coerceAtMost(screenW).coerceAtLeast(1)
        val minH = requestedMin.coerceAtMost(screenH).coerceAtLeast(1)
        frameParams.width = frameParams.width.coerceIn(minW, screenW)
        frameParams.height = frameParams.height.coerceIn(minH, screenH)
        frameParams.x = frameParams.x.coerceIn(0, (screenW - frameParams.width).coerceAtLeast(0))
        frameParams.y = frameParams.y.coerceIn(0, (screenH - frameParams.height).coerceAtLeast(0))
        frame?.let { runCatching { manager.updateViewLayout(it, frameParams) } }
        syncGripPositions()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putInt("x", frameParams.x).putInt("y", frameParams.y)
            .putInt("width", frameParams.width).putInt("height", frameParams.height).apply()
        frame?.invalidate()
    }

    override fun onDestroy() {
        removeFrame()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SHOW = "com.obito.autodraw.FRAME_SHOW"
        const val ACTION_HIDE = "com.obito.autodraw.FRAME_HIDE"
        const val ACTION_TOGGLE = "com.obito.autodraw.FRAME_TOGGLE"
        const val ACTION_STOP = "com.obito.autodraw.FRAME_STOP"
        const val ACTION_REFRESH = "com.obito.autodraw.FRAME_REFRESH"
        const val PREFS = "vyrox_frame_bounds"
    }
}
