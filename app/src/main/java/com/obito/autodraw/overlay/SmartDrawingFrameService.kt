package com.obito.autodraw.overlay

import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min

class SmartDrawingFrameService : Service() {
    private lateinit var manager: WindowManager
    private var frame: FrameView? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        manager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_SHOW) {
            ACTION_SHOW -> showFrame()
            ACTION_HIDE -> frame?.visibility = View.GONE
            ACTION_TOGGLE -> {
                if (frame == null) showFrame()
                else frame?.visibility = if (frame?.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
            ACTION_STOP -> { getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply(); removeFrame(); stopSelf() }
        }
        return START_NOT_STICKY
    }

    private fun showFrame() {
        val existing = frame
        if (existing != null) {
            existing.visibility = View.VISIBLE
            return
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        prefs.edit().putBoolean("enabled", true).apply()
        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val width = prefs.getInt("width", (screenW * .72f).toInt()).coerceIn((140 * density).toInt(), screenW)
        val height = prefs.getInt("height", (screenH * .48f).toInt()).coerceIn((140 * density).toInt(), screenH)
        val x = prefs.getInt("x", (screenW - width) / 2).coerceIn(0, max(0, screenW - width))
        val y = prefs.getInt("y", (screenH - height) / 3).coerceIn(0, max(0, screenH - height))
        val lp = WindowManager.LayoutParams(
            width, height,
            if (android.os.Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }
        val view = FrameView()
        params = lp
        frame = view
        prefs.edit().putInt("x", x).putInt("y", y).putInt("width", width).putInt("height", height).putBoolean("has_bounds", true).apply()
        manager.addView(view, lp)
    }

    private fun removeFrame() {
        frame?.let { runCatching { manager.removeView(it) } }
        frame = null
        params = null
    }

    private inner class FrameView : View(this@SmartDrawingFrameService) {
        private val density = resources.displayMetrics.density
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00FF66.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.2f * density
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00FF66.toInt(); style = Paint.Style.FILL
        }
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var startW = 0
        private var startH = 0
        private var leftEdge = false
        private var topEdge = false
        private var rightEdge = false
        private var bottomEdge = false

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val inset = 7f * density
            canvas.drawRect(inset, inset, width - inset, height - inset, borderPaint)
            val radius = 5f * density
            val pts = arrayOf(
                0f to 0f, width.toFloat() to 0f, 0f to height.toFloat(), width.toFloat() to height.toFloat(),
                width / 2f to 0f, width / 2f to height.toFloat(), 0f to height / 2f, width.toFloat() to height / 2f
            )
            pts.forEach { canvas.drawCircle(it.first.coerceIn(inset, width - inset), it.second.coerceIn(inset, height - inset), radius, handlePaint) }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val lp = params ?: return false
            val edge = 28f * density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX; downRawY = event.rawY
                    startX = lp.x; startY = lp.y; startW = lp.width; startH = lp.height
                    leftEdge = event.x <= edge
                    rightEdge = event.x >= width - edge
                    topEdge = event.y <= edge
                    bottomEdge = event.y >= height - edge
                    if (!leftEdge && !rightEdge && !topEdge && !bottomEdge) {
                        // Interior drag moves the entire frame.
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    val minSize = (120 * density).toInt()
                    if (leftEdge) { lp.x = startX + dx; lp.width = max(minSize, startW - dx); if (lp.width == minSize) lp.x = startX + startW - minSize }
                    else if (rightEdge) lp.width = max(minSize, startW + dx)
                    else lp.x = startX + dx
                    if (topEdge) { lp.y = startY + dy; lp.height = max(minSize, startH - dy); if (lp.height == minSize) lp.y = startY + startH - minSize }
                    else if (bottomEdge) lp.height = max(minSize, startH + dy)
                    else if (!leftEdge && !rightEdge) lp.y = startY + dy
                    val sw = resources.displayMetrics.widthPixels
                    val sh = resources.displayMetrics.heightPixels
                    lp.width = min(lp.width, sw)
                    lp.height = min(lp.height, sh)
                    lp.x = lp.x.coerceIn(0, max(0, sw - lp.width))
                    lp.y = lp.y.coerceIn(0, max(0, sh - lp.height))
                    runCatching { manager.updateViewLayout(this, lp) }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putInt("x", lp.x).putInt("y", lp.y).putInt("width", lp.width).putInt("height", lp.height).apply()
                    return true
                }
            }
            return true
        }
    }

    override fun onDestroy() { removeFrame(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SHOW = "com.obito.autodraw.FRAME_SHOW"
        const val ACTION_HIDE = "com.obito.autodraw.FRAME_HIDE"
        const val ACTION_TOGGLE = "com.obito.autodraw.FRAME_TOGGLE"
        const val ACTION_STOP = "com.obito.autodraw.FRAME_STOP"
        private const val PREFS = "vyrox_frame_bounds"
    }
}