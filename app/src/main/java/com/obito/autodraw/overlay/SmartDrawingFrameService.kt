package com.obito.autodraw.overlay

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
    private var closeHandle: View? = null
    private val edgeHandles = mutableListOf<View>()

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
                ACTION_HIDE -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                    setFrameVisible(false)
                    cancelFrameNotification()
                }
                ACTION_SAVE_AND_OFF, ACTION_SAVE_EXIT -> {
                    saveFrameBounds()
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                    removeFrame()
                    cancelFrameNotification()
                    stopSelf()
                }
                ACTION_STOP -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                    removeFrame()
                    cancelFrameNotification()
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
            // Restore the frame, single resize cursor and draggable border strips together.
            setFrameVisible(true)
            existing.invalidate()
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
            showFrameNotification()
            return
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        prefs.edit().putBoolean("enabled", true).apply()
        val density = resources.displayMetrics.density
        val displayMetrics = DisplayMetrics().also { manager.defaultDisplay.getRealMetrics(it) }
        val screenW = displayMetrics.widthPixels
        val screenH = displayMetrics.heightPixels
        val width = prefs.getInt("width", (screenW * .72f).toInt()).coerceIn((72 * density).toInt(), screenW)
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
        // Keep the drawing area pass-through. Thin edge strips move the frame;
        // one compact corner cursor resizes it.
        addFrameEdgeHandles()
        addFrameGrip(isMove = false)
        addCloseGrip()
        showFrameNotification()
    }

    private fun setFrameVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        frame?.visibility = visibility
        moveHandle?.visibility = View.GONE
        resizeHandle?.visibility = visibility
        edgeHandles.forEach { it.visibility = visibility }
        closeHandle?.visibility = visibility
    }

    private fun addFrameGrip(isMove: Boolean) {
        val density = resources.displayMetrics.density
        val size = (getSharedPreferences(PREFS, MODE_PRIVATE).getInt("cursor_size_dp", 34).coerceIn(22, 58) * density).toInt()
        val grip = android.widget.TextView(this).apply {
            text = "◈"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(0xFFE0E5EA.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                colors = intArrayOf(0xEE303943.toInt(), 0xEE090C10.toInt())
                cornerRadius = 7f * density
                setStroke((2f * density).toInt(), 0xFFBFC7D0.toInt())
            }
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
                    val minSize = min((72f * density).toInt(), min(sw, sh)).coerceAtLeast(1)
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
                    val closeLp = closeHandle?.layoutParams as? WindowManager.LayoutParams
                    closeLp?.let { closeParams ->
                        closeParams.x = frameLp.x + frameLp.width - (34f * density).toInt()
                        closeParams.y = frameLp.y
                        closeHandle?.let { target -> runCatching { manager.updateViewLayout(target, closeParams) } }
                    }
                    syncEdgePositions()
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

    private fun addFrameEdgeHandles() {
        val type = if (android.os.Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val thickness = (14f * resources.displayMetrics.density).toInt().coerceAtLeast(8)
        repeat(4) { edge ->
            val view = View(this).apply {
                setBackgroundColor(0x2600CFFF)
                contentDescription = "Drag Smart Drawing Frame border to move"
            }
            val p = params ?: return
            val horizontal = edge < 2
            val lp = WindowManager.LayoutParams(
                if (horizontal) p.width else thickness,
                if (horizontal) thickness else p.height,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = if (edge == 3) p.x + p.width - thickness else p.x
                y = if (edge == 1) p.y + p.height - thickness else p.y
            }
            var downX = 0f
            var downY = 0f
            var startX = 0
            var startY = 0
            view.setOnTouchListener { _, event ->
                val frameLp = params ?: return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        startX = frameLp.x
                        startY = frameLp.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val metrics = DisplayMetrics().also { manager.defaultDisplay.getRealMetrics(it) }
                        frameLp.x = (startX + (event.rawX - downX).toInt()).coerceIn(0, max(0, metrics.widthPixels - frameLp.width))
                        frameLp.y = (startY + (event.rawY - downY).toInt()).coerceIn(0, max(0, metrics.heightPixels - frameLp.height))
                        frame?.let { runCatching { manager.updateViewLayout(it, frameLp) } }
                        syncGripPositions()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putInt("x", frameLp.x).putInt("y", frameLp.y).apply()
                        true
                    }
                    else -> true
                }
            }
            edgeHandles.add(view)
            manager.addView(view, lp)
        }
        syncEdgePositions()
    }

    private fun syncEdgePositions() {
        val p = params ?: return
        val thickness = (14f * resources.displayMetrics.density).toInt().coerceAtLeast(8)
        edgeHandles.forEachIndexed { edge, view ->
            val lp = view.layoutParams as? WindowManager.LayoutParams ?: return@forEachIndexed
            val horizontal = edge < 2
            lp.width = if (horizontal) p.width else thickness
            lp.height = if (horizontal) thickness else p.height
            lp.x = if (edge == 3) p.x + p.width - thickness else p.x
            lp.y = if (edge == 1) p.y + p.height - thickness else p.y
            runCatching { manager.updateViewLayout(view, lp) }
        }
    }

    private fun saveFrameBounds() {
        val lp = params ?: return
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putInt("x", lp.x).putInt("y", lp.y)
            .putInt("width", lp.width).putInt("height", lp.height)
            .putBoolean("has_bounds", true).apply()
    }

    @Suppress("DEPRECATION")
    private fun showFrameNotification() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "vyrox_smart_frame"
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                channelId, "VYROX Smart Frame", NotificationManager.IMPORTANCE_LOW
            ))
        }
        val actionIntent = Intent(this, SmartDrawingFrameService::class.java).setAction(ACTION_SAVE_AND_OFF)
        val pending = PendingIntent.getService(
            this, 7402, actionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val builder = if (android.os.Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId)
            else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_menu_crop)
            .setContentTitle("VYROX · SMART FRAME")
            .setContentText("Smart Drawing Frame is active.")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "SAVE AND OFF", pending).build())
            .build()
        manager.notify(FRAME_NOTIFICATION_ID, notification)
    }

    private fun cancelFrameNotification() {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(FRAME_NOTIFICATION_ID)
    }

    private fun addCloseGrip() {
        val density = resources.displayMetrics.density
        val size = (34f * density).toInt()
        val grip = android.widget.TextView(this).apply {
            text = "×"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(0xFFE0E5EA.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                colors = intArrayOf(0xEE303943.toInt(), 0xEE090C10.toInt())
                cornerRadius = 6f * density
                setStroke((2f * density).toInt(), 0xFFBFC7D0.toInt())
            }
            contentDescription = "Hide Smart Drawing Frame"
            setOnClickListener {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                setFrameVisible(false)
                cancelFrameNotification()
            }
        }
        val type = if (android.os.Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val p = params
            x = if (p == null) 0 else p.x + p.width - size
            y = if (p == null) 0 else p.y
        }
        closeHandle = grip
        try { manager.addView(grip, lp) } catch (error: Exception) {
            closeHandle = null
            throw error
        }
    }

    private fun removeFrame() {
        closeHandle?.let { runCatching { manager.removeView(it) } }
        closeHandle = null
        edgeHandles.forEach { runCatching { manager.removeView(it) } }
        edgeHandles.clear()
        moveHandle?.let { runCatching { manager.removeView(it) } }
        resizeHandle?.let { runCatching { manager.removeView(it) } }
        moveHandle = null
        resizeHandle = null
        frame?.let { runCatching { manager.removeView(it) } }
        frame = null
        params = null
    }

    private inner class FrameView : View(this@SmartDrawingFrameService) {
        init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }
        private val density = resources.displayMetrics.density
        private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("frame_color", 0xFFB8C1CA.toInt())
            style = Paint.Style.STROKE
            strokeWidth = 4.5f * density
        }
        private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("accent_color", 0xFF77838F.toInt())
            style = Paint.Style.STROKE
            strokeWidth = 3.2f * density
        }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA9AA4AE.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
        }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCCBD2D9.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE1E6EB.toInt()
            style = Paint.Style.FILL
        }
        private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE1E6EB.toInt()
            textSize = 10f * density
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        private val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA929DA8.toInt()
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

        private var sweepProgress = 0f
        private var sweepAnimator: android.animation.ValueAnimator? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            val scale = runCatching {
                Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            }.getOrDefault(1f)
            if (scale > 0f && sweepAnimator == null) {
                sweepAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = (3200L * scale).toLong().coerceAtLeast(800L)
                    repeatCount = android.animation.ValueAnimator.INFINITE
                    interpolator = android.view.animation.LinearInterpolator()
                    addUpdateListener {
                        sweepProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        }

        override fun onDetachedFromWindow() {
            sweepAnimator?.cancel()
            sweepAnimator = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val inset = 5.5f * density
            val right = width - inset
            val bottom = height - inset
            val cyan = 0xFFBFC7D0.toInt()
            val bright = 0xFFE0E5EA.toInt()
            val soft = 0xAABFC7D0.toInt()
            val muted = 0x667E8995

            // Transparent centre: never paint a tint over the user's drawing/image.
            val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cyan
                style = Paint.Style.STROKE
                strokeWidth = 3.2f * density
                setShadowLayer(8f * density, 0f, 0f, 0x99BFC7D0.toInt())
            }
            val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = soft
                style = Paint.Style.STROKE
                strokeWidth = 1.15f * density
            }
            val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bright
                style = Paint.Style.STROKE
                strokeWidth = 1.65f * density
                setShadowLayer(6f * density, 0f, 0f, 0xCC00CFFF.toInt())
            }
            val fine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = muted
                style = Paint.Style.STROKE
                strokeWidth = 1f * density
            }
            val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bright
                textSize = 8.5f * density
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                letterSpacing = .08f
            }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xAA7EDFFF.toInt()
                textSize = 6.5f * density
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            }

            canvas.drawRect(inset, inset, right, bottom, outer)
            val gap = 4.5f * density
            canvas.drawRect(inset + gap, inset + gap, right - gap, bottom - gap, inner)

            val corner = min(27f * density, min(width, height) * .13f)
            // Four reinforced HUD corner brackets with a soft cyan glow.
            canvas.drawLine(inset, inset + corner, inset, inset, detail)
            canvas.drawLine(inset, inset, inset + corner, inset, detail)
            canvas.drawLine(right - corner, inset, right, inset, detail)
            canvas.drawLine(right, inset, right, inset + corner, detail)
            canvas.drawLine(inset, bottom - corner, inset, bottom, detail)
            canvas.drawLine(inset, bottom, inset + corner, bottom, detail)
            canvas.drawLine(right - corner, bottom, right, bottom, detail)
            canvas.drawLine(right, bottom - corner, right, bottom, detail)

            // Calibration crosshair ticks remain on the frame perimeter only.
            val midX = width / 2f
            val midY = height / 2f
            val tick = 7f * density
            canvas.drawLine(midX, inset, midX, inset + tick, detail)
            canvas.drawLine(midX, bottom - tick, midX, bottom, detail)
            canvas.drawLine(inset, midY, inset + tick, midY, fine)
            canvas.drawLine(right - tick, midY, right, midY, fine)
            val shortTick = 3f * density
            for (step in 1..5) {
                val x = inset + (right - inset) * step / 6f
                canvas.drawLine(x, inset, x, inset + shortTick, fine)
                canvas.drawLine(x, bottom - shortTick, x, bottom, fine)
            }

            // Moving highlight is constrained to the top frame rail, not the canvas.
            val sweepX = inset + (right - inset) * sweepProgress
            val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f * density
                shader = android.graphics.LinearGradient(
                    sweepX - 24f * density, inset, sweepX + 24f * density, inset,
                    intArrayOf(0x0000CFFF, bright, 0x0000CFFF),
                    null, android.graphics.Shader.TileMode.CLAMP
                )
                setShadowLayer(7f * density, 0f, 0f, cyan)
            }
            canvas.drawLine(
                (sweepX - 24f * density).coerceIn(inset, right),
                inset,
                (sweepX + 24f * density).coerceIn(inset, right),
                inset,
                sweepPaint
            )

            // Brand marks stay in the border safe area.
            canvas.drawText("VYROX", inset + 11f * density, inset + 15f * density, label)
            val signature = "OBITO"
            val sigWidth = label.measureText(signature)
            val sigX = (right - 12f * density - sigWidth).coerceAtLeast(inset + 8f * density)
            val sigY = bottom - 10f * density
            canvas.drawText(signature, sigX, sigY, label)
            canvas.drawLine(sigX, sigY + 3f * density, right - 10f * density, sigY + 3f * density, small)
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
                    val minSize = min((72 * density).toInt(), min(sw, sh)).coerceAtLeast(1)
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
        val size = (getSharedPreferences(PREFS, MODE_PRIVATE).getInt("cursor_size_dp", 34).coerceIn(22, 58) * resources.displayMetrics.density).toInt()
        val closeSize = (34f * resources.displayMetrics.density).toInt()
        val closeParams = closeHandle?.layoutParams as? WindowManager.LayoutParams
        closeParams?.let {
            it.x = frameParams.x + frameParams.width - closeSize
            it.y = frameParams.y
            closeHandle?.let { view -> runCatching { manager.updateViewLayout(view, it) } }
        }
        val resizeParams = resizeHandle?.layoutParams as? WindowManager.LayoutParams
        resizeParams?.let {
            it.x = frameParams.x + frameParams.width - size
            it.y = frameParams.y + frameParams.height - size
            resizeHandle?.let { view -> runCatching { manager.updateViewLayout(view, it) } }
        }
        syncEdgePositions()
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
        cancelFrameNotification()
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
        const val ACTION_SAVE_AND_OFF = "com.obito.autodraw.FRAME_SAVE_AND_OFF"
        const val ACTION_SAVE_EXIT = "com.obito.autodraw.FRAME_SAVE_EXIT"
        private const val FRAME_NOTIFICATION_ID = 7402
        const val PREFS = "vyrox_frame_bounds"
    }
}
