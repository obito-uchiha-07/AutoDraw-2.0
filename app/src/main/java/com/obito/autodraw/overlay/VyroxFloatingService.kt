package com.obito.autodraw.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.obito.autodraw.VyroxDrawingSession
import com.obito.autodraw.ColorPalette
import com.obito.autodraw.MainActivity

class VyroxFloatingService : Service() {
    private lateinit var wm: WindowManager
    private var root: View? = null
    private var expanded = false
    private var params: WindowManager.LayoutParams? = null
    private val neon = Color.rgb(0, 255, 102)
    private val handler = Handler(Looper.getMainLooper())
    private var statusText: TextView? = null
    private var progressText: TextView? = null
    private var colorText: TextView? = null
    private val refreshPanel = object : Runnable {
        override fun run() {
            statusText?.text = "STATUS: " + VyroxDrawingSession.status
            val total = VyroxDrawingSession.plan?.strokes?.size ?: 0
            val done = VyroxDrawingSession.completed
            val percent = if (total == 0) 0 else done * 100 / total
            progressText?.text = "STROKES: $done/$total · $percent%"
            val colorIndex = VyroxDrawingSession.requiredColorIndex
            if (VyroxDrawingSession.mode == "COLOR" && colorIndex in 0 until ColorPalette.SLOT_COUNT) {
                val swatch = ColorPalette.swatchAt(colorIndex) ?: Color.BLACK
                colorText?.text = "COLOUR: " + ColorPalette.slotLabel(colorIndex) + " · " + (ColorPalette.SLOT_COUNT - colorIndex) + " LEFT"
                colorText?.setBackgroundColor(swatch)
                val red = Color.red(swatch)
                val green = Color.green(swatch)
                val blue = Color.blue(swatch)
                val luminance = (red * 299 + green * 587 + blue * 114) / 1000
                colorText?.setTextColor(if (luminance > 150) Color.BLACK else Color.WHITE)
            } else {
                colorText?.text = "COLOUR: MODE-DEPENDENT"
                colorText?.setBackgroundColor(Color.TRANSPARENT)
                colorText?.setTextColor(neon)
            }
            if (expanded) handler.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
    }

    private fun startAsForeground() {
        val channelId = "vyrox_floating"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(channelId, "VYROX Floating Control", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
                .setContentTitle("VYROX floating controller")
                .setContentText("Tap the floating bubble to expand or collapse.")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setContentTitle("VYROX floating controller")
                .setContentText("Floating controller active")
                .setSmallIcon(android.R.drawable.ic_menu_view).setOngoing(true).build()
        }
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(41, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(41, notification)
        }
    }

    private fun bg() = GradientDrawable().apply {
        setColor(Color.rgb(5, 12, 8)); cornerRadius = 24f
        setStroke(2, neon)
    }

    private fun label(text: String, size: Float = 12f): TextView = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(neon)
        gravity = Gravity.CENTER; setPadding(10, 7, 10, 7)
    }

    private fun addView(view: View, width: Int, height: Int, dragHandle: View = view) {
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(width, height, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 24; y = 180
            }
        root = view
        wm.addView(view, params)
        makeDraggable(dragHandle)
    }

    private fun makeDraggable(view: View) {
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        var moved = false
        view.setOnTouchListener { _, event ->
            val p = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = p.x; sy = p.y; tx = event.rawX; ty = event.rawY; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - tx).toInt(); val dy = (event.rawY - ty).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 8) moved = true
                    p.x = sx + dx; p.y = sy + dy
                    runCatching { wm.updateViewLayout(view, p) }; true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (expanded) showBubble() else showExpanded()
                    }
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
            text = "V"; textSize = 18f; setTextColor(neon); gravity = Gravity.CENTER
            background = bg(); elevation = 10f
        }
        addView(bubble, dp(48), dp(48))
    }

    private fun showExpanded() {
        removeCurrent()
        expanded = true
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg()
            setPadding(dp(7), dp(5), dp(7), dp(5))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("VYROX · DRAW CONTROLLER", 10f), LinearLayout.LayoutParams(0, dp(32), 1f))
        val collapse = label("□", 18f)
        collapse.setOnClickListener { showBubble() }
        header.addView(collapse, LinearLayout.LayoutParams(dp(36), dp(34)))
        panel.addView(header)

        val status = label("STATUS: " + VyroxDrawingSession.status, 8f)
        statusText = status
        panel.addView(status, LinearLayout.LayoutParams(-1, dp(26)))
        val progress = label("STROKES: " + VyroxDrawingSession.completed, 8f)
        progressText = progress
        panel.addView(progress, LinearLayout.LayoutParams(-1, dp(24)))
        val color = label("COLOUR: MODE-DEPENDENT", 8f)
        colorText = color
        panel.addView(color, LinearLayout.LayoutParams(-1, dp(22)))

        val mainRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val start = label("START", 9f)
        start.setOnClickListener {
            val ok = VyroxDrawingSession.start()
            Toast.makeText(this@VyroxFloatingService, if (ok) "Drawing started" else VyroxDrawingSession.status, Toast.LENGTH_SHORT).show()
            status.text = "STATUS: " + VyroxDrawingSession.status
            if (ok) showBubble()
        }
        val pause = label("PAUSE", 9f)
        pause.setOnClickListener {
            if (VyroxDrawingSession.paused) VyroxDrawingSession.resume() else VyroxDrawingSession.pause()
            status.text = "STATUS: " + VyroxDrawingSession.status
        }
        val stop = label("STOP", 9f)
        stop.setOnClickListener {
            VyroxDrawingSession.stop()
            status.text = "STATUS: " + VyroxDrawingSession.status
            progress.text = "STROKES: " + VyroxDrawingSession.completed
        }
        mainRow.addView(start, LinearLayout.LayoutParams(0, dp(38), 1f))
        mainRow.addView(pause, LinearLayout.LayoutParams(0, dp(38), 1f))
        mainRow.addView(stop, LinearLayout.LayoutParams(0, dp(38), 1f))
        panel.addView(mainRow)

        val utilityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val frame = label("SHOW / HIDE FRAME", 8f)
        frame.setOnClickListener {
            startService(Intent(this@VyroxFloatingService, SmartDrawingFrameService::class.java).setAction(SmartDrawingFrameService.ACTION_TOGGLE))
            showBubble()
        }
        val reference = label("REFERENCE", 8f)
        reference.setOnClickListener {
            startService(Intent(this@VyroxFloatingService, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_TOGGLE))
            showBubble()
        }
        val mirror = label("LIVE MIRROR", 8f)
        mirror.setOnClickListener {
            startActivity(Intent(this@VyroxFloatingService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        utilityRow.addView(frame, LinearLayout.LayoutParams(0, dp(36), 1f))
        utilityRow.addView(reference, LinearLayout.LayoutParams(0, dp(36), 1f))
        utilityRow.addView(mirror, LinearLayout.LayoutParams(0, dp(36), 1f))
        panel.addView(utilityRow)

        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val continueColor = label("CONTINUE", 8f)
        continueColor.setOnClickListener { VyroxDrawingSession.resume(); showBubble() }
        val retryColor = label("RETRY COLOR", 8f)
        retryColor.setOnClickListener { VyroxDrawingSession.retryCurrentColor(); showBubble() }
        val skipColor = label("SKIP COLOR", 8f)
        skipColor.setOnClickListener { VyroxDrawingSession.skipCurrentColor(); showBubble() }
        colorRow.addView(continueColor, LinearLayout.LayoutParams(0, dp(34), 1f))
        colorRow.addView(retryColor, LinearLayout.LayoutParams(0, dp(34), 1f))
        colorRow.addView(skipColor, LinearLayout.LayoutParams(0, dp(34), 1f))
        panel.addView(colorRow)

        addView(panel, dp(232), dp(232))
        handler.removeCallbacks(refreshPanel)
        handler.post(refreshPanel)
    }

    private fun removeCurrent() {
        handler.removeCallbacks(refreshPanel)
        statusText = null
        progressText = null
        colorText = null
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onDestroy() {
        VyroxDrawingSession.stop()
        startService(Intent(this, VyroxReferenceOverlayService::class.java).setAction(VyroxReferenceOverlayService.ACTION_HIDE))
        removeCurrent()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.obito.autodraw.STOP_FLOAT"
    }
}
