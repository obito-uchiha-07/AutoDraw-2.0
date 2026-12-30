package com.obito.autodraw.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.obito.autodraw.VyroxDrawingSession
import com.obito.autodraw.ColorPalette
import kotlin.math.max

class VyroxFloatingService : Service() {
    private lateinit var wm: WindowManager
    private var root: View? = null
    private var expanded = false
    private var params: WindowManager.LayoutParams? = null
    private val neon = Color.rgb(0, 217, 255)
    private val cyan = Color.rgb(0, 217, 255)
    private var pauseButton: TextView? = null
    private var controllerTouchThrough = false
    private val touchSyncHandler = Handler(Looper.getMainLooper())
    private val touchSyncRunnable = object : Runnable {
        override fun run() {
            if (root != null) syncControllerTouchThrough()
            touchSyncHandler.postDelayed(this, 8L)
        }
    }
    private var shutdownWithoutPausing = false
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
            touchSyncHandler.post(touchSyncRunnable)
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
        val floatingOffIntent = PendingIntent.getService(
            this, 42, Intent(this, VyroxFloatingService::class.java).setAction(ACTION_DISABLE_FLOATING),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val closeAppIntent = PendingIntent.getActivity(
            this, 43,
            Intent(this, com.obito.autodraw.MainActivity::class.java).setAction(ACTION_CLOSE_APP)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId)
            else Notification.Builder(this)
        val notification = builder.setContentTitle("VYROX drawing controls")
            .setContentText("Floating controller is active")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Floating OFF", floatingOffIntent)
            .addAction(android.R.drawable.ic_lock_power_off, "Close app", closeAppIntent)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(41, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(41, notification)
    }

    private fun panelBackground() = GradientDrawable().apply {
        colors = intArrayOf(Color.rgb(3, 14, 20), Color.rgb(0, 0, 0))
        cornerRadius = dp(5).toFloat()
        setStroke(dp(1), neon)
    }

    private fun buttonBackground(pressed: Boolean = false) = GradientDrawable().apply {
        setColor(if (pressed) Color.rgb(0, 40, 50) else Color.rgb(5, 12, 18))
        cornerRadius = dp(4).toFloat()
        setStroke(dp(if (pressed) 2 else 1), if (pressed) cyan else neon)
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
        // Keep the controller touchable between Android gesture dispatches so
        // PAUSE remains available. Pass touches through only during the active
        // gesture itself, when injected drawing coordinates must reach the canvas.
        val shouldPassTouches = force ?: (VyroxDrawingSession.inFlight &&
            VyroxDrawingSession.running && !VyroxDrawingSession.paused && !VyroxDrawingSession.awaitingColor)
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
        lp.alpha = if (shouldPassTouches) 0.79f else 1f
        root?.let { view -> runCatching { wm.updateViewLayout(view, lp) } }
        controllerTouchThrough = shouldPassTouches
    }

    private fun addOverlay(view: View, width: Int, height: Int, dragHandle: View, compact: Boolean = false) {
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val minW = if (compact) dp(30) else dp(190)
        val minH = if (compact) dp(30) else dp(150)
        val w = width.coerceAtMost((screenW * 0.94f).toInt()).coerceAtLeast(minW)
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
        ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }
        params = lp
        root = view
        controllerTouchThrough = false
        wm.addView(view, lp)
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
                    if (!moved && event.actionMasked == MotionEvent.ACTION_UP && !expanded) showExpanded()
                    true
                }
                else -> false
            }
        }
    }

    private fun showBubble() {
        removeCurrent()
        expanded = false
        val bubble = TextView(this).apply {
            text = "O"
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(3, 18, 26))
                setStroke(dp(2), neon)
            }
            elevation = dp(10).toFloat()
            contentDescription = "Open VYROX drawing controls"
        }
        addOverlay(bubble, dp(30), dp(30), bubble, compact = true)
        bubble.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bubble.setTag( intArrayOf(lp.x, lp.y, event.rawX.toInt(), event.rawY.toInt()))
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val a = bubble.getTag() as? IntArray ?: return@setOnTouchListener true
                    lp.x = (a[0] + event.rawX.toInt() - a[2]).coerceIn(0, max(0, resources.displayMetrics.widthPixels - lp.width))
                    lp.y = (a[1] + event.rawY.toInt() - a[3]).coerceIn(0, max(0, resources.displayMetrics.heightPixels - lp.height))
                    runCatching { wm.updateViewLayout(bubble, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val a = bubble.getTag() as? IntArray
                    val moved = a != null && kotlin.math.abs(event.rawX.toInt() - a[2]) + kotlin.math.abs(event.rawY.toInt() - a[3]) > dp(6)
                    prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    if (!moved) showExpanded()
                    true
                }
                else -> true
            }
        }
    }

    private fun showExpanded() {
        removeCurrent()
        expanded = true
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = label("VYROX  ·  OBITO", 10f)
        title.typeface = android.graphics.Typeface.DEFAULT_BOLD
        header.addView(title, LinearLayout.LayoutParams(0, dp(30), 1f))
        val shrink = label("−", 16f)
        shrink.setOnClickListener {
            prefs.edit().putFloat("scale", (prefs.getFloat("scale", 1f) - 0.1f).coerceAtLeast(0.75f)).apply()
            showExpanded()
        }
        header.addView(shrink, LinearLayout.LayoutParams(dp(30), dp(32)))
        val grow = label("+", 16f)
        grow.setOnClickListener {
            prefs.edit().putFloat("scale", (prefs.getFloat("scale", 1f) + 0.1f).coerceAtMost(1.5f)).apply()
            showExpanded()
        }
        header.addView(grow, LinearLayout.LayoutParams(dp(30), dp(32)))
        val collapse = label("—", 18f)
        collapse.setOnClickListener { showBubble() }
        header.addView(collapse, LinearLayout.LayoutParams(dp(38), dp(32)))
        panel.addView(header)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val stats = label(progressText(), 10f)
        val statusLine = label(VyroxDrawingSession.status, 8.5f).apply {
            maxLines = 2
            setTextColor(Color.WHITE)
        }
        val toggle = controlButton(
            if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) "PAUSE" else if (VyroxDrawingSession.completed > 0) "RESUME" else "START"
        )
        pauseButton = toggle
        toggle.setOnClickListener {
            // Pass the next injected gesture through this overlay before START/RESUME
            // dispatches it. The controller remains visible for live progress.
            if (!(VyroxDrawingSession.running && !VyroxDrawingSession.paused)) {
                syncControllerTouchThrough(true)
            }
            when {
                VyroxDrawingSession.running && !VyroxDrawingSession.paused -> VyroxDrawingSession.pause()
                VyroxDrawingSession.paused -> VyroxDrawingSession.resume()
                else -> VyroxDrawingSession.start()
            }
            syncControllerTouchThrough()
            toggle.text = if (VyroxDrawingSession.awaitingColor) "SELECT COLOUR" else if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) "PAUSE" else if (VyroxDrawingSession.completed > 0) "RESUME" else "START"
            stats.text = progressText()
            statusLine.text = VyroxDrawingSession.status
            if (!VyroxDrawingSession.running && !VyroxDrawingSession.awaitingColor) {
                Toast.makeText(this@VyroxFloatingService, VyroxDrawingSession.status, Toast.LENGTH_LONG).show()
            }
        }
        controls.addView(toggle, LinearLayout.LayoutParams(-1, dp(40)))
        panel.addView(controls, LinearLayout.LayoutParams(-1, dp(44)))

        panel.addView(stats, LinearLayout.LayoutParams(-1, dp(20)))
        panel.addView(statusLine, LinearLayout.LayoutParams(-1, dp(24)))

        // Colour-only manual palette prompt. The target app's own swatch must
        // still be tapped by the user; this popup identifies the matching cell.
        val colourPrompt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (VyroxDrawingSession.awaitingColor) View.VISIBLE else View.GONE
            setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        val colourHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val colourIndex = VyroxDrawingSession.requiredColorIndex
        val swatch = TextView(this).apply {
            text = "   "
            background = GradientDrawable().apply {
                setColor(ColorPalette.swatchAt(colourIndex) ?: Color.BLACK)
                cornerRadius = dp(2).toFloat()
                setStroke(dp(2), Color.WHITE)
            }
        }
        colourHeader.addView(swatch, LinearLayout.LayoutParams(dp(32), dp(28)))
        // A visible cyan guide-line sits directly beside the required swatch,
        // so the next colour is easy to locate at a glance.
        val colourGuideLine = View(this).apply {
            setBackgroundColor(cyan)
            contentDescription = "Required colour guide line"
        }
        colourHeader.addView(colourGuideLine, LinearLayout.LayoutParams(dp(18), dp(2)).apply {
            setMargins(dp(5), 0, dp(5), 0)
        })
        val colourName = label(
            if (colourIndex >= 0) "${ColorPalette.slotLabel(colourIndex)} · ${ColorPalette.colorNameAt(colourIndex) ?: "COLOUR"}  ${ColorPalette.hexAt(colourIndex) ?: ""}"
            else "WAITING FOR COLOUR", 8.5f
        )
        colourHeader.addView(colourName, LinearLayout.LayoutParams(0, dp(30), 1f))
        val manualHint = label("MATCH THIS SWATCH IN TARGET APP · THEN CONTINUE", 8f)
        manualHint.setTextColor(Color.WHITE)
        colourPrompt.addView(manualHint, LinearLayout.LayoutParams(-1, dp(22)))
        val showPalette = controlButton("SHOW COLOUR")
        colourHeader.addView(showPalette, LinearLayout.LayoutParams(dp(104), dp(32)))
        colourPrompt.addView(colourHeader)
        val paletteGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(2))
        }
        // Black is the first drawing colour and comes from the separate
        // grayscale-strip sample; the 12x10 source grid below contributes 119 chromatic cells, for 120 total including black.
        val paletteCells = ArrayList<Pair<Int, View>>(119)
        // Match the supplied artwork exactly: grayscale strip first (white to
        // black, 12 cells), then nine chromatic rows of twelve cells.
        for (row in 0 until 10) {
            val swatchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0 until 12) {
                val index = if (row == 0) {
                    if (col == 11) ColorPalette.BLACK_FIRST_INDEX else 1 + col
                } else {
                    12 + (row - 1) * 12 + col
                }
                val cell = View(this).apply {
                    background = GradientDrawable().apply {
                        setColor(ColorPalette.swatchAt(index) ?: Color.DKGRAY)
                        cornerRadius = dp(1).toFloat()
                        setStroke(dp(if (index == colourIndex) 3 else 1), if (index == colourIndex) Color.WHITE else 0x66000000)
                    }
                    contentDescription = "Palette colour ${index + 1}, ${ColorPalette.colorNameAt(index) ?: "unknown"}, ${ColorPalette.hexAt(index) ?: "unknown"}"
                    setOnClickListener { paletteGrid.visibility = View.GONE }
                }
                paletteCells.add(index to cell)
                swatchRow.addView(cell, LinearLayout.LayoutParams(0, dp(8), 1f).apply {
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                })
            }
            paletteGrid.addView(swatchRow, LinearLayout.LayoutParams(-1, dp(10)))
        }
        colourPrompt.addView(paletteGrid)
        showPalette.setOnClickListener {
            paletteGrid.visibility = if (paletteGrid.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            val lp = params
            if (lp != null) {
                val maxH = (resources.displayMetrics.heightPixels - dp(48)).coerceAtLeast(dp(180))
                panel.measure(
                    View.MeasureSpec.makeMeasureSpec(lp.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
                )
                lp.height = panel.measuredHeight.coerceAtLeast(dp(150)).coerceAtMost(maxH)
                lp.y = lp.y.coerceAtMost((resources.displayMetrics.heightPixels - lp.height).coerceAtLeast(0))
                runCatching { wm.updateViewLayout(panel, lp) }
            }
        }
        // The main START/RESUME control above is the only Continue action.
        val colourActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val backColour = controlButton("BACK COLOUR").apply {
            setOnClickListener {
                VyroxDrawingSession.backToPreviousColor()
                stats.text = progressText()
                statusLine.text = VyroxDrawingSession.status
            }
        }
        val skipColour = controlButton("SKIP COLOUR").apply {
            setOnClickListener {
                VyroxDrawingSession.skipCurrentColor()
                stats.text = progressText()
                statusLine.text = VyroxDrawingSession.status
            }
        }
        colourActions.addView(backColour, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
            setMargins(0, 0, dp(4), 0)
        })
        colourActions.addView(skipColour, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
            setMargins(dp(4), 0, 0, 0)
        })
        colourPrompt.addView(colourActions, LinearLayout.LayoutParams(-1, dp(36)))
        panel.addView(colourPrompt, LinearLayout.LayoutParams(-1, -2))

        val refresh = android.os.Handler(android.os.Looper.getMainLooper())
        val refreshTask = object : Runnable {
            override fun run() {
                if (root === panel) {
                    syncControllerTouchThrough()
                    stats.text = progressText()
                    statusLine.text = VyroxDrawingSession.status
                    toggle.text = if (VyroxDrawingSession.awaitingColor) "CONTINUE DRAWING" else if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) "PAUSE" else if (VyroxDrawingSession.completed > 0) "RESUME" else "START"
                    colourPrompt.visibility = if (VyroxDrawingSession.awaitingColor) View.VISIBLE else View.GONE
                    val liveIndex = VyroxDrawingSession.requiredColorIndex
                    colourName.text = if (liveIndex >= 0) ColorPalette.slotLabel(liveIndex) + " · " + (ColorPalette.colorNameAt(liveIndex) ?: "COLOUR") + "  " + (ColorPalette.hexAt(liveIndex) ?: "") else "WAITING FOR COLOUR"
                    swatch.background = GradientDrawable().apply {
                        setColor(ColorPalette.swatchAt(liveIndex) ?: Color.BLACK)
                        cornerRadius = dp(2).toFloat()
                        setStroke(dp(2), Color.WHITE)
                    }
                    paletteCells.forEach { (index, cell) ->
                        cell.background = GradientDrawable().apply {
                            setColor(ColorPalette.swatchAt(index) ?: Color.DKGRAY)
                            cornerRadius = dp(1).toFloat()
                            setStroke(dp(if (index == liveIndex) 3 else 1), if (index == liveIndex) Color.WHITE else 0x66000000)
                        }
                    }
                    val lp = params
                    if (lp != null) {
                        val screenHeight = (resources.displayMetrics.heightPixels - dp(48)).coerceAtLeast(dp(180))
                        panel.measure(
                            View.MeasureSpec.makeMeasureSpec(lp.width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(screenHeight, View.MeasureSpec.AT_MOST)
                        )
                        val safeHeight = panel.measuredHeight.coerceAtLeast(dp(150)).coerceAtMost(screenHeight)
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

        val resize = label("↘", 13f)
        resize.gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
        panel.addView(resize, LinearLayout.LayoutParams(-1, dp(20)))
        resize.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resize.setTag( intArrayOf(lp.width, lp.height, event.rawX.toInt(), event.rawY.toInt()))
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val a = resize.getTag() as? IntArray ?: return@setOnTouchListener true
                    val sw = resources.displayMetrics.widthPixels
                    val sh = resources.displayMetrics.heightPixels
                    lp.width = (a[0] + event.rawX.toInt() - a[2]).coerceIn(dp(190), max(dp(190), sw - lp.x))
                    lp.height = (a[1] + event.rawY.toInt() - a[3]).coerceIn(dp(110), max(dp(110), sh - lp.y))
                    runCatching { wm.updateViewLayout(panel, lp) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putInt("panel_width", lp.width).putInt("panel_height", lp.height).putInt("x", lp.x).putInt("y", lp.y).apply()
                    true
                }
                else -> true
            }
        }

        val screenW = resources.displayMetrics.widthPixels
        val w = prefs.getInt("panel_width", (screenW * 0.94f).toInt()).coerceIn(dp(190), (screenW * 0.94f).toInt())
        val h = -2 // Measure the expanded controller from its actual content.
        addOverlay(panel, w, h, header)
        header.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    header.setTag( intArrayOf(lp.x, lp.y, event.rawX.toInt(), event.rawY.toInt()))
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
                    true
                }
                else -> true
            }
        }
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
                MotionEvent.ACTION_DOWN -> { view.background = buttonBackground(true); view.elevation = dp(12).toFloat() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { view.background = buttonBackground(false); view.elevation = dp(2).toFloat() }
            }
            false
        }
    }

    private fun removeCurrent() {
        pauseButton = null
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        params = null
        controllerTouchThrough = false
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density *
        prefs.getFloat("scale", 1f).coerceIn(0.75f, 1.5f)).toInt()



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
        when (intent?.action) {
            ACTION_REFRESH_SIZE -> {
                val wasExpanded = expanded
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                    stopSelf(startId)
                } else if (wasExpanded) showExpanded() else showBubble()
                return START_NOT_STICKY
            }
            ACTION_STOP, ACTION_DISABLE_FLOATING -> {
                shutdownWithoutPausing = true
                VyroxDrawingSession.persistProgress(this)
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_CLOSE_APP -> {
                VyroxDrawingSession.pause()
                VyroxDrawingSession.persistProgress(this)
                stopSelf(startId)
                // This is an explicit user action from the persistent notification.
                // Android still controls process lifetime and may restart other components.
                android.os.Handler(mainLooper).postDelayed({
                    android.os.Process.killProcess(android.os.Process.myPid())
                }, 250L)
                return START_NOT_STICKY
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // When the app is swiped from Recents, turn the floating UI off but
        // keep the saved drawing checkpoint and project files intact.
        VyroxDrawingSession.pause()
        VyroxDrawingSession.persistProgress(this)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // Floating OFF only removes the controller. Other shutdown paths pause
        // and checkpoint the drawing before releasing the foreground service.
        if (!shutdownWithoutPausing) {
            VyroxDrawingSession.pause()
            VyroxDrawingSession.persistProgress(this)
        }
        touchSyncHandler.removeCallbacks(touchSyncRunnable)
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
        const val ACTION_STOP = "com.obito.autodraw.STOP_FLOAT"
        const val ACTION_DISABLE_FLOATING = "com.obito.autodraw.DISABLE_FLOATING"
        const val ACTION_CLOSE_APP = "com.obito.autodraw.CLOSE_APP"
        const val ACTION_REFRESH_SIZE = "com.obito.autodraw.REFRESH_FLOATING_SIZE"
        private const val PREFS = "vyrox_floating_position"
    }
}
