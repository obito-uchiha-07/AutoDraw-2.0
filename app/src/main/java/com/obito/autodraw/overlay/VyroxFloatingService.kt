package com.obito.autodraw.overlay

import android.app.Notification
import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.obito.autodraw.VyroxDrawingSession
import com.obito.autodraw.ColorPalette
import kotlin.math.max

private class DragTrailView(context: android.content.Context) : View(context) {
    private val points = ArrayDeque<PointF>()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(185, 220, 228, 236)
        style = Paint.Style.STROKE
        strokeWidth = 5f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        setShadowLayer(7f * resources.displayMetrics.density, 0f, 0f, Color.WHITE)
    }

    fun addPoint(x: Float, y: Float) {
        points.addLast(PointF(x, y))
        while (points.size > 14) points.removeFirst()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.size < 2) return
        val path = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        canvas.drawPath(path, trailPaint)
    }
}

class VyroxFloatingService : Service() {
    private lateinit var wm: WindowManager
    private var root: View? = null
    private var expanded = false
    private var params: WindowManager.LayoutParams? = null
    private val neon: Int get() = Color.rgb(191, 199, 208)
    private val cyan = Color.rgb(191, 199, 208)
    private val accentBlue = Color.rgb(133, 143, 154)
    private val controllerOpacity: Float
        get() = prefs.getFloat("controller_opacity", 0.94f).coerceIn(0.70f, 1f)
    private var pauseButton: TextView? = null
    private var lastLiveColorIndex: Int = Int.MIN_VALUE
    private var bubblePulseAnimator: ValueAnimator? = null
    private var dragTrailView: DragTrailView? = null
    private var controllerTouchThrough = false
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        try {
            // Overlay permission can be revoked while VYROX is stopped or in
            // the background. Never let WindowManager throw out of service startup.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                stopSelf()
                return
            }
            startAsForeground()
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            showBubble()
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
        } catch (error: Exception) {
            Log.e("VYROX", "Floating controller startup failed", error)
            runCatching { root?.let { wm.removeView(it) } }
            root = null
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
        }
    }

    private fun startAsForeground() {
        val channelId = "vyrox_floating"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(channelId, "VYROX Floating Control", NotificationManager.IMPORTANCE_LOW)
        )
        val toggleIntent = Intent(this, VyroxFloatingService::class.java).setAction(ACTION_TOGGLE_VISIBILITY)
        val togglePending = PendingIntent.getService(
            this, 4101, toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val exitIntent = Intent(this, VyroxFloatingService::class.java).setAction(ACTION_EXIT_APP)
        val exitPending = PendingIntent.getService(
            this, 4102, exitIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val visible = prefs.getBoolean("controller_visible", true)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        val notification = builder.setColor(Color.rgb(132, 143, 154))
            .setContentTitle("VYROX Drawing Controls")
            .setContentText(if (visible) "Floating controller is ON" else "Floating controller is OFF")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, if (visible) "FLOATING · OFF" else "FLOATING · ON", togglePending).build())
            .addAction(Notification.Action.Builder(null, "EXIT APP", exitPending).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(41, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(41, notification)
    }

    private fun panelBackground() = GradientDrawable().apply {
        colors = intArrayOf(Color.rgb(34, 41, 50), Color.rgb(9, 12, 16))
        cornerRadius = dp(5).toFloat()
        setStroke(dp(1), cyan)
    }

    private fun buttonBackground(pressed: Boolean = false) = GradientDrawable().apply {
        colors = if (pressed) intArrayOf(Color.rgb(48, 57, 67), Color.rgb(34, 41, 50)) else intArrayOf(Color.rgb(23, 28, 34), Color.rgb(15, 20, 26))
        cornerRadius = dp(6).toFloat()
        setStroke(dp(if (pressed) 2 else 1), if (pressed) Color.WHITE else accentBlue)
    }

    private fun label(text: String, size: Float = 12f): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(neon)
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }

    /**
     * Accessibility gestures are injected at screen coordinates. A touchable
     * floating controller window above the target canvas receives those touches
     * instead of WePlay. Keep the controller visible, but make its window
     * touch-through while automated drawing is actively dispatching.
     */
    private fun syncControllerTouchThrough(force: Boolean? = null) {
        val shouldPassTouches = force ?: (VyroxDrawingSession.running &&
            !VyroxDrawingSession.paused && !VyroxDrawingSession.awaitingColor)
        if (controllerTouchThrough == shouldPassTouches) return
        val lp = params ?: return
        lp.flags = if (shouldPassTouches) {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        // Android 12+ blocks touches passing through an opaque application
        // overlay. Keep combined obscuring opacity safely below 0.8 while
        // drawing; restore the normal opacity when the controller is touchable.
        // Keep the controller clearly visible while remaining under Android 12+'s 0.8 obscuring-opacity threshold.
        lp.alpha = if (shouldPassTouches) minOf(controllerOpacity, 0.79f) else controllerOpacity
        root?.let { view -> runCatching { wm.updateViewLayout(view, lp) } }
        controllerTouchThrough = shouldPassTouches
    }

    private fun addOverlay(view: View, width: Int, height: Int, dragHandle: View, compact: Boolean = false) {
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val minW = if (compact) dp(30) else dp(164)
        val minH = if (compact) dp(30) else dp(132)
        val w = width.coerceAtMost((screenW * 0.88f).toInt()).coerceAtLeast(minW)
        val usableH = (screenH - dp(48)).coerceAtLeast(dp(180))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(usableH, View.MeasureSpec.AT_MOST)
        )
        val measuredH = view.measuredHeight.coerceAtLeast(minH)
        val h = if (compact) height.coerceAtLeast(minH).coerceAtMost(usableH)
            else if (height <= 0) measuredH.coerceAtMost(usableH)
            else max(height.coerceAtMost(usableH), measuredH.coerceAtMost(usableH))
        val x = prefs.getInt("x", (screenW - w) / 2).coerceIn(0, max(0, screenW - w))
        val y = prefs.getInt("y", dp(180)).coerceIn(0, max(0, usableH - h))
        val lp = WindowManager.LayoutParams(
            w, h, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            alpha = controllerOpacity
        }
        params = lp
        root = view
        controllerTouchThrough = false
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        view.alpha = 0f
        wm.addView(view, lp)
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()
        makeDraggable(dragHandle)
        syncControllerTouchThrough()
    }

    private fun makeDraggable(handle: View) {
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        var moved = false
        handle.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x; startY = lp.y
                    downX = event.rawX; downY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(5)) moved = true
                    val sw = resources.displayMetrics.widthPixels
                    val sh = resources.displayMetrics.heightPixels
                    lp.x = (startX + dx).coerceIn(0, max(0, sw - lp.width))
                    lp.y = (startY + dy).coerceIn(0, max(0, sh - lp.height))
                    root?.let { runCatching { wm.updateViewLayout(it, lp) } }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    if (moved) springRelease(handle)
                    else if (event.actionMasked == MotionEvent.ACTION_UP && !expanded) showExpanded()
                    true
                }
                else -> false
            }
        }
    }

    private fun showBubble() {
        removeCurrent()
        expanded = false
        // Compact launcher: show only the user's DP inside a small neon
        // rectangular frame. The image itself is the tap/drag target.
        val bubble = FrameLayout(this).apply {
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7).toFloat()
                setColor(Color.rgb(9, 12, 16))
                setStroke(dp(2), cyan)
            }
            elevation = dp(12).toFloat()
            contentDescription = "Open VYROX floating drawing controller"
            clipChildren = true
            clipToPadding = true
            val avatar = ImageView(this@VyroxFloatingService).apply {
                setImageResource(com.obito.autodraw.R.drawable.vyrox_dp)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(5).toFloat()
                    setColor(Color.rgb(9, 12, 16))
                }
                clipToOutline = true
                contentDescription = "VYROX profile picture"
            }
            addView(avatar, FrameLayout.LayoutParams(-1, -1))
        }
        val bubbleSize = 44
        addOverlay(bubble, dp(bubbleSize), dp(bubbleSize), bubble, compact = true)
        animateOverlayEntrance(bubble, 190L)
        animateBubblePulse(bubble)
        bubble.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bubblePulseAnimator?.cancel()
                    bubble.scaleX = 1f
                    bubble.scaleY = 1f
                    bubble.setTag(intArrayOf(lp.x, lp.y, event.rawX.toInt(), event.rawY.toInt()))
                    beginDragTrail(event.rawX, event.rawY)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val a = bubble.getTag() as? IntArray ?: return@setOnTouchListener true
                    lp.x = (a[0] + event.rawX.toInt() - a[2]).coerceIn(0, max(0, resources.displayMetrics.widthPixels - lp.width))
                    lp.y = (a[1] + event.rawY.toInt() - a[3]).coerceIn(0, max(0, resources.displayMetrics.heightPixels - lp.height))
                    updateDragTrail(event.rawX, event.rawY)
                    runCatching { wm.updateViewLayout(bubble, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val a = bubble.getTag() as? IntArray
                    val moved = a != null && kotlin.math.abs(event.rawX.toInt() - a[2]) + kotlin.math.abs(event.rawY.toInt() - a[3]) > dp(6)
                    prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    finishDragTrail()
                    if (moved) magneticSnap(bubble)
                    else showExpanded()
                    true
                }
                else -> true
            }
        }
    }

    private fun showExpanded() {
        removeCurrent()
        expanded = true
        val paletteMode = VyroxDrawingSession.mode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(5), dp(3), dp(5), dp(3))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = label("VYROX DRAW", 10f).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(22), 1f))
        val collapse = label("—", 16f)
        collapse.setOnClickListener { animateCollapseToBubble(panel) }
        header.addView(collapse, LinearLayout.LayoutParams(dp(26), dp(23)))
        panel.addView(header)

        val stats = label(progressText(), 8f).apply {
            setTextColor(Color.rgb(224, 230, 236))
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(3), 0, dp(3), 0)
        }
        panel.addView(stats, LinearLayout.LayoutParams(-1, dp(16)))

        // Compact live progress track. Scale only the fill from the left edge
        // so the controller reflects completed strokes without changing drawing execution.
        val progressTrack = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.rgb(34, 41, 50))
                cornerRadius = dp(3).toFloat()
            }
            clipToOutline = true
        }
        val progressFill = View(this).apply {
            background = GradientDrawable().apply {
                colors = intArrayOf(Color.rgb(191, 199, 208), Color.rgb(133, 143, 154))
                cornerRadius = dp(3).toFloat()
            }
            pivotX = 0f
            val total = VyroxDrawingSession.plan?.strokes?.size ?: 0
            val done = VyroxDrawingSession.completed.coerceIn(0, total)
            scaleX = if (total > 0) done.toFloat() / total else 0f
        }
        progressTrack.addView(progressFill, FrameLayout.LayoutParams(-1, -1))
        panel.addView(progressTrack, LinearLayout.LayoutParams(-1, dp(5)).apply {
            setMargins(dp(3), dp(1), dp(3), dp(3))
        })
        var lastProgressFraction = -1f

        val statusLine = label(VyroxDrawingSession.status, 8f).apply {
            maxLines = 1
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.rgb(145, 155, 166))
            setPadding(dp(3), 0, dp(3), 0)
        }
        panel.addView(statusLine, LinearLayout.LayoutParams(-1, dp(14)))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val toggle = controlButton(
            if (VyroxDrawingSession.awaitingColor) "CONTINUE" else
                if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) "PAUSE" else
                    if (VyroxDrawingSession.completed > 0) "CONTINUE" else "START"
        )
        pauseButton = toggle
        toggle.setOnClickListener {
            if (!(VyroxDrawingSession.running && !VyroxDrawingSession.paused)) syncControllerTouchThrough(true)
            when {
                VyroxDrawingSession.running && !VyroxDrawingSession.paused -> VyroxDrawingSession.pause()
                VyroxDrawingSession.paused -> VyroxDrawingSession.resume()
                else -> VyroxDrawingSession.start()
            }
            syncControllerTouchThrough()
            animateTextUpdate(toggle, if (VyroxDrawingSession.awaitingColor) "CONTINUE" else
                if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) "PAUSE" else
                    if (VyroxDrawingSession.completed > 0) "CONTINUE" else "START")
            animateTextUpdate(stats, progressText())
            statusLine.text = VyroxDrawingSession.status
            if (!VyroxDrawingSession.running && !VyroxDrawingSession.awaitingColor) {
                Toast.makeText(this@VyroxFloatingService, VyroxDrawingSession.status, Toast.LENGTH_LONG).show()
            }
        }
        controls.addView(toggle, LinearLayout.LayoutParams(0, dp(30), 1.2f).apply {
            setMargins(0, 0, dp(4), 0)
        })

        val showPalette = controlButton("SHOW COLORS").apply {
            textSize = 8f
            visibility = if (paletteMode) View.VISIBLE else View.GONE
        }
        controls.addView(showPalette, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
            setMargins(0, 0, dp(4), 0)
        })

        panel.addView(controls, LinearLayout.LayoutParams(-1, dp(33)))

        val colourPrompt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (paletteMode) View.VISIBLE else View.GONE
            setPadding(dp(2), dp(1), dp(2), 0)
        }
        val colourHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatch = TextView(this).apply {
            text = " "
            background = GradientDrawable().apply {
                setColor(ColorPalette.swatchAt(VyroxDrawingSession.requiredColorIndex) ?: Color.BLACK)
                cornerRadius = dp(2).toFloat()
                setStroke(dp(1), Color.rgb(175, 185, 195))
            }
        }
        colourHeader.addView(swatch, LinearLayout.LayoutParams(dp(22), dp(22)).apply { setMargins(dp(2), 0, dp(7), 0) })
        val colourName = label("WAITING FOR COLOUR", 8f).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.rgb(225, 230, 235))
            setPadding(0, 0, dp(2), 0)
        }
        colourHeader.addView(colourName, LinearLayout.LayoutParams(0, dp(24), 1f))
        colourPrompt.addView(colourHeader)
        val manualHint = label("MATCH THE SHOWN SWATCH IN YOUR DRAWING APP", 7f).apply {
            setTextColor(Color.WHITE)
            visibility = if (VyroxDrawingSession.awaitingColor) View.VISIBLE else View.GONE
        }
        colourPrompt.addView(manualHint, LinearLayout.LayoutParams(-1, dp(13)))

        val paletteGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(3), 0, dp(2))
        }
        fun animatePaletteVisibility(show: Boolean) {
            if (show) {
                paletteGrid.animate().cancel()
                paletteGrid.visibility = View.VISIBLE
                paletteGrid.pivotY = 0f
                if (motionDuration(190L) == 0L) {
                    paletteGrid.alpha = 1f
                    paletteGrid.scaleY = 1f
                } else {
                    paletteGrid.alpha = 0f
                    paletteGrid.scaleY = .88f
                    paletteGrid.animate().alpha(1f).scaleY(1f).setDuration(motionDuration(190L)).start()
                }
            } else {
                paletteGrid.animate().cancel()
                if (motionDuration(140L) == 0L) {
                    paletteGrid.visibility = View.GONE
                    paletteGrid.alpha = 1f
                    paletteGrid.scaleY = 1f
                } else {
                    paletteGrid.animate().alpha(0f).scaleY(.92f).setDuration(motionDuration(140L)).withEndAction {
                        paletteGrid.visibility = View.GONE
                        paletteGrid.alpha = 1f
                        paletteGrid.scaleY = 1f
                    }.start()
                }
            }
        }
        val visiblePaletteCount = if (VyroxDrawingSession.mode == "12-SHADE") 12 else ColorPalette.SLOT_COUNT
        val paletteRows = (visiblePaletteCount + 11) / 12
        val paletteCells = ArrayList<Pair<Int, View>>(visiblePaletteCount)
        // Keep the source artwork order. 12-SHADE shows only its grayscale row;
        // normal COLOR modes show the complete 120-swatch palette.
        for (row in 0 until paletteRows) {
            val swatchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0 until 12) {
                val position = row * 12 + col
                if (position >= visiblePaletteCount) break
                val index = if (VyroxDrawingSession.mode == "12-SHADE") {
                    if (position == 11) ColorPalette.BLACK_FIRST_INDEX else position + 1
                } else if (row == 0) {
                    if (col == 11) ColorPalette.BLACK_FIRST_INDEX else 1 + col
                } else 12 + (row - 1) * 12 + col
                val cell = View(this).apply {
                    background = GradientDrawable().apply {
                        setColor(ColorPalette.swatchAt(index) ?: Color.DKGRAY)
                        cornerRadius = dp(1).toFloat()
                        setStroke(dp(if (index == VyroxDrawingSession.requiredColorIndex) 2 else 1),
                            if (index == VyroxDrawingSession.requiredColorIndex) Color.WHITE else 0x66000000)
                    }
                    contentDescription = "Palette colour ${index + 1}, ${ColorPalette.colorNameAt(index) ?: "unknown"}, ${ColorPalette.hexAt(index) ?: "unknown"}"
                    setOnClickListener { animatePaletteVisibility(false) }
                }
                paletteCells.add(index to cell)
                swatchRow.addView(cell, LinearLayout.LayoutParams(0, dp(10), 1f).apply {
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                })
            }
            paletteGrid.addView(swatchRow, LinearLayout.LayoutParams(-1, dp(12)))
        }
        colourPrompt.addView(paletteGrid)


        showPalette.setOnClickListener {
            animatePaletteVisibility(paletteGrid.visibility != View.VISIBLE)
            val lp = params ?: return@setOnClickListener
            val maxH = (resources.displayMetrics.heightPixels - dp(48)).coerceAtLeast(dp(160))
            panel.measure(
                View.MeasureSpec.makeMeasureSpec(lp.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
            )
            lp.height = panel.measuredHeight.coerceAtLeast(dp(120)).coerceAtMost(maxH)
            lp.y = lp.y.coerceAtMost((resources.displayMetrics.heightPixels - lp.height).coerceAtLeast(0))
            runCatching { wm.updateViewLayout(panel, lp) }
        }

        val colourActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val backColour = controlButton("BACK COLOR").apply {
            textSize = 8f
            setOnClickListener {
                VyroxDrawingSession.backToPreviousColor()
                stats.text = progressText()
                statusLine.text = VyroxDrawingSession.status
            }
        }
        val nextColour = controlButton("NEXT COLOR").apply {
            textSize = 8f
            setOnClickListener {
                // Advance using the existing colour-run skip operation; do not
                // change the saved palette or the planned stroke colours.
                VyroxDrawingSession.skipCurrentColor()
                stats.text = progressText()
                statusLine.text = VyroxDrawingSession.status
            }
        }
        colourActions.addView(backColour, LinearLayout.LayoutParams(0, dp(25), 1f).apply { setMargins(0, 0, dp(3), 0) })
        colourActions.addView(nextColour, LinearLayout.LayoutParams(0, dp(25), 1f).apply { setMargins(dp(3), 0, 0, 0) })
        colourPrompt.addView(colourActions, LinearLayout.LayoutParams(-1, dp(27)))
        panel.addView(colourPrompt, LinearLayout.LayoutParams(-1, -2))

        val refresh = android.os.Handler(android.os.Looper.getMainLooper())
        val refreshTask = object : Runnable {
            override fun run() {
                if (root === panel) {
                    syncControllerTouchThrough()
                    animateTextUpdate(stats, progressText())
                    val totalStrokes = VyroxDrawingSession.plan?.strokes?.size ?: 0
                    val completedStrokes = VyroxDrawingSession.completed.coerceIn(0, totalStrokes)
                    val progressFraction = if (totalStrokes > 0) completedStrokes.toFloat() / totalStrokes else 0f
                    if (kotlin.math.abs(progressFraction - lastProgressFraction) >= 0.001f) {
                        lastProgressFraction = progressFraction
                        progressFill.animate().cancel()
                        val progressDuration = motionDuration(420L)
                        if (progressDuration == 0L) {
                            progressFill.scaleX = progressFraction
                        } else {
                            progressFill.animate().scaleX(progressFraction).setDuration(progressDuration)
                                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                        }
                    }
                    statusLine.text = VyroxDrawingSession.status
                    animateTextUpdate(toggle, if (VyroxDrawingSession.awaitingColor) "CONTINUE" else
                        if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) "PAUSE" else
                            if (VyroxDrawingSession.completed > 0) "CONTINUE" else "START")
                    colourPrompt.visibility = if (VyroxDrawingSession.mode in setOf("COLOR", "COLOR-QUANTIZATION", "12-SHADE")) View.VISIBLE else View.GONE
                    manualHint.visibility = if (VyroxDrawingSession.awaitingColor) View.VISIBLE else View.GONE
                    val liveIndex = VyroxDrawingSession.requiredColorIndex
                    if (liveIndex != lastLiveColorIndex) {
                        lastLiveColorIndex = liveIndex
                        swatch.animate().cancel()
                        swatch.alpha = .58f
                        swatch.animate().alpha(1f).setDuration(220L).start()
                        colourName.animate().cancel()
                        colourName.alpha = .62f
                        colourName.animate().alpha(1f).setDuration(180L).start()
                    }
                    colourName.text = if (liveIndex >= 0) {
                        ColorPalette.slotLabel(liveIndex) + " · " +
                            (ColorPalette.colorNameAt(liveIndex) ?: "COLOUR") + "  " +
                            (ColorPalette.hexAt(liveIndex) ?: "")
                    } else "PALETTE READY · ORIGINAL 120 COLORS"
                    val nextSwatch = GradientDrawable().apply {
                        setColor(ColorPalette.swatchAt(liveIndex) ?: Color.BLACK)
                        cornerRadius = dp(3).toFloat()
                        setStroke(dp(1), Color.WHITE)
                    }
                    val crossfadeDuration = motionDuration(220L)
                    if (crossfadeDuration > 0L && swatch.background != null) {
                        val previous = swatch.background.constantState?.newDrawable()?.mutate() ?: nextSwatch
                        val crossfade = android.graphics.drawable.TransitionDrawable(arrayOf(previous, nextSwatch))
                        swatch.background = crossfade
                        crossfade.startTransition(crossfadeDuration.toInt())
                    } else {
                        swatch.background = nextSwatch
                    }
                    paletteCells.forEach { (index, cell) ->
                        cell.background = GradientDrawable().apply {
                            setColor(ColorPalette.swatchAt(index) ?: Color.DKGRAY)
                            cornerRadius = dp(1).toFloat()
                            setStroke(dp(if (index == liveIndex) 2 else 1), if (index == liveIndex) Color.WHITE else 0x66000000)
                        }
                    }
                    val lp = params
                    if (lp != null) {
                        val screenHeight = (resources.displayMetrics.heightPixels - dp(48)).coerceAtLeast(dp(160))
                        panel.measure(
                            View.MeasureSpec.makeMeasureSpec(lp.width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(screenHeight, View.MeasureSpec.AT_MOST)
                        )
                        val safeHeight = panel.measuredHeight.coerceAtLeast(dp(120)).coerceAtMost(screenHeight)
                        if (lp.height != safeHeight) {
                            lp.height = safeHeight
                            lp.y = lp.y.coerceAtMost((screenHeight - safeHeight).coerceAtLeast(0))
                            runCatching { wm.updateViewLayout(panel, lp) }
                        }
                    }
                    refresh.postDelayed(this, 400L)
                }
            }
        }
        refresh.post(refreshTask)

        val screenW = resources.displayMetrics.widthPixels
        val maxWidth = (screenW * 0.76f).toInt()
        val w = (screenW * 0.72f).toInt().coerceIn(dp(164), maxWidth)
        addOverlay(panel, w, -2, header)
        animateOverlayEntrance(panel, 210L)
        header.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    header.setTag(intArrayOf(lp.x, lp.y, event.rawX.toInt(), event.rawY.toInt()))
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val a = header.getTag() as? IntArray ?: return@setOnTouchListener true
                    lp.x = (a[0] + event.rawX.toInt() - a[2]).coerceIn(0, max(0, resources.displayMetrics.widthPixels - lp.width))
                    lp.y = (a[1] + event.rawY.toInt() - a[3]).coerceIn(0, max(0, resources.displayMetrics.heightPixels - lp.height))
                    runCatching { wm.updateViewLayout(panel, lp) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    magneticSnap(header)
                    true
                }
                else -> true
            }
        }
    }

    // A lightweight non-touchable overlay paints a short silver trail behind the
    // floating bubble while it is dragged, then fades away without intercepting taps.
    private fun beginDragTrail(x: Float, y: Float) {
        finishDragTrail(immediate = true)
        val trail = DragTrailView(this).apply { addPoint(x, y) }
        val trailParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        runCatching { wm.addView(trail, trailParams); dragTrailView = trail }
    }

    private fun updateDragTrail(x: Float, y: Float) {
        dragTrailView?.addPoint(x, y)
    }

    private fun finishDragTrail(immediate: Boolean = false) {
        val trail = dragTrailView ?: return
        dragTrailView = null
        if (immediate || motionDuration(170L) == 0L) {
            runCatching { wm.removeView(trail) }
            return
        }
        trail.animate().alpha(0f).setDuration(motionDuration(170L)).withEndAction {
            runCatching { wm.removeView(trail) }
        }.start()
    }

    private fun animateCollapseToBubble(panel: View) {
        if (root !== panel) return
        panel.isEnabled = false
        val duration = motionDuration(165L)
        if (duration == 0L) {
            showBubble()
            return
        }
        panel.animate().cancel()
        panel.animate()
            .alpha(0f)
            .scaleX(.88f)
            .scaleY(.88f)
            .setDuration(duration)
            .setInterpolator(android.view.animation.AccelerateInterpolator(1.4f))
            .withEndAction {
                if (root === panel) showBubble()
            }
            .start()
    }

    private fun motionDuration(baseMillis: Long): Long {
        val scale = runCatching {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f).coerceAtLeast(0f)
        return (baseMillis * scale).toLong().coerceAtLeast(0L)
    }

    private fun animateOverlayEntrance(view: View, baseMillis: Long) {
        val duration = motionDuration(baseMillis.toLong())
        view.animate().cancel()
        if (duration == 0L) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        view.alpha = 0f
        view.scaleX = .88f
        view.scaleY = .88f
        view.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(duration).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
    }

    private fun animateBubblePulse(view: View) {
        bubblePulseAnimator?.cancel()
        if (motionDuration(900L) == 0L) return
        val animator = ValueAnimator.ofFloat(1f, 1.045f).apply {
            duration = motionDuration(950L)
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener {
                val scale = it.animatedValue as Float
                view.scaleX = scale
                view.scaleY = scale
            }
        }
        bubblePulseAnimator = animator
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                animator.cancel()
                if (bubblePulseAnimator === animator) bubblePulseAnimator = null
                v.removeOnAttachStateChangeListener(this)
            }
        })
        animator.start()
    }

    // Magnetic edge snap keeps the controller reachable and stores its final position.
    private fun magneticSnap(view: View) {
        val lp = params ?: return
        val host = root ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val maxX = (screenWidth - lp.width).coerceAtLeast(0)
        val targetX = if (lp.x + lp.width / 2 < screenWidth / 2) 0 else maxX
        val duration = motionDuration(280L)
        if (duration == 0L || lp.x == targetX) {
            lp.x = targetX
            runCatching { wm.updateViewLayout(host, lp) }
            prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
            springRelease(view)
            return
        }
        ValueAnimator.ofInt(lp.x, targetX).apply {
            this.duration = duration
            interpolator = OvershootInterpolator(.72f)
            addUpdateListener {
                lp.x = it.animatedValue as Int
                runCatching { wm.updateViewLayout(host, lp) }
            }
            addListener(object : android.animation.Animator.AnimatorListener {
                override fun onAnimationStart(animation: android.animation.Animator) = Unit
                override fun onAnimationCancel(animation: android.animation.Animator) = Unit
                override fun onAnimationRepeat(animation: android.animation.Animator) = Unit
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    springRelease(view)
                }
            })
            start()
        }
    }
    private fun springRelease(view: View) {
        if (motionDuration(260L) == 0L) {
            view.animate().cancel()
            view.translationX = 0f
            view.translationY = 0f
            return
        }
        view.animate().cancel()
        view.translationX = 0f
        view.translationY = 0f
        view.animate()
            .translationX(dp(2).toFloat())
            .translationY(-dp(2).toFloat())
            .setDuration(motionDuration(115L))
            .setInterpolator(OvershootInterpolator(1.15f))
            .withEndAction {
                view.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .setDuration(motionDuration(145L))
                    .setInterpolator(OvershootInterpolator(.65f))
                    .start()
            }
            .start()
    }

    private fun animateTextUpdate(view: TextView, nextText: String) {
        if (view.text.toString() == nextText) return
        view.animate().cancel()
        if (motionDuration(200L) == 0L) {
            view.text = nextText
            view.alpha = 1f
            view.scaleY = 1f
            return
        }
        view.animate().alpha(.35f).scaleY(.92f).setDuration(motionDuration(75L)).withEndAction {
            view.text = nextText
            view.animate().alpha(1f).scaleY(1f).setDuration(motionDuration(125L)).start()
        }.start()
    }

    private fun progressText(): String {
        val total = VyroxDrawingSession.plan?.strokes?.size ?: 0
        val done = VyroxDrawingSession.completed.coerceAtMost(total)
        val percent = if (total == 0) 0 else done * 100 / total
        val etaSeconds = VyroxDrawingSession.estimatedRemainingSeconds
        val eta = if (etaSeconds <= 0L || done >= total) "ETA --" else {
            val minutes = etaSeconds / 60L
            val seconds = etaSeconds % 60L
            if (minutes > 0L) "ETA ${minutes}m ${seconds}s" else "ETA ${seconds}s"
        }
        return "$percent%  ·  $done / $total STROKES  ·  $eta"
    }

    private fun controlButton(text: String): TextView = label(text, 11f).apply {
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        background = buttonBackground()
        elevation = dp(2).toFloat()
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { view.animate().scaleX(.96f).scaleY(.96f).setDuration(90L).start(); view.background = buttonBackground(true); view.elevation = dp(8).toFloat() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { view.animate().scaleX(1f).scaleY(1f).setDuration(150L).start(); view.background = buttonBackground(false); view.elevation = dp(2).toFloat() }
            }
            false
        }
    }

    private fun removeCurrent() {
        bubblePulseAnimator?.cancel()
        bubblePulseAnimator = null
        finishDragTrail(immediate = true)
        pauseButton = null
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        params = null
        controllerTouchThrough = false
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()



    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val view = root ?: return
        val lp = params ?: return
        val screenW = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        lp.width = lp.width.coerceAtMost(screenW).coerceAtLeast(1)
        lp.height = lp.height.coerceAtMost(screenH).coerceAtLeast(1)
        lp.x = lp.x.coerceIn(0, (screenW - lp.width).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(0, (screenH - lp.height).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(view, lp) }
        prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_REFRESH -> if (root != null) { if (expanded) showExpanded() else showBubble() }
            ACTION_TOGGLE_VISIBILITY -> {
                if (root != null) {
                    removeCurrent()
                    prefs.edit().putBoolean("controller_visible", false).apply()
                } else {
                    showBubble()
                    prefs.edit().putBoolean("controller_visible", true).apply()
                }
                startAsForeground()
            }
            ACTION_EXIT_APP -> {
                VyroxDrawingSession.pause()
                prefs.edit().putBoolean("enabled", false).putBoolean("controller_visible", false).apply()
                getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                runCatching { startService(Intent(this, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE)) }
                runCatching { stopService(Intent(this, SmartDrawingFrameService::class.java)) }
                runCatching { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).appTasks.forEach { it.finishAndRemoveTask() } }
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Preserve the drawing checkpoint when the overlay service is closed.
        VyroxDrawingSession.pause()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
        runCatching {
            startService(Intent(this, VyroxReferenceOverlayService::class.java)
                .setAction(VyroxReferenceOverlayService.ACTION_HIDE))
        }
        removeCurrent()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_REFRESH = "com.obito.autodraw.REFRESH_FLOAT"
        const val ACTION_TOGGLE_VISIBILITY = "com.obito.autodraw.TOGGLE_FLOAT_VISIBILITY"
        const val ACTION_EXIT_APP = "com.obito.autodraw.EXIT_APP"
        private const val PREFS = "vyrox_floating_position"
    }
}
