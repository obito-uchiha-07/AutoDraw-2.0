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
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class VyroxFloatingService : Service() {
    private lateinit var wm: WindowManager
    private var root: View? = null
    private var expanded = false
    private var params: WindowManager.LayoutParams? = null
    private val neon = Color.rgb(0, 255, 102)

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
            orientation = LinearLayout.VERTICAL; background = bg(); setPadding(dp(7), dp(5), dp(7), dp(5))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val dragTitle = label("VYROX", 12f)
        header.addView(dragTitle, LinearLayout.LayoutParams(0, dp(30), 1f))
        val collapse = label("□", 18f)
        collapse.setOnClickListener { showBubble() }
        header.addView(collapse, LinearLayout.LayoutParams(dp(38), dp(34)))
        panel.addView(header)
        panel.addView(label("DRAWING CONTROLS", 9f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pause = label("PAUSE", 10f); pause.setOnClickListener { Toast.makeText(this@VyroxFloatingService, "Drawing engine connection is not active yet", Toast.LENGTH_SHORT).show() }
        val stop = label("STOP", 10f); stop.setOnClickListener { stopSelf() }
        row.addView(pause, LinearLayout.LayoutParams(0, dp(36), 1f))
        row.addView(stop, LinearLayout.LayoutParams(0, dp(36), 1f))
        panel.addView(row)
        addView(panel, dp(174), dp(116), dragTitle)
    }

    private fun removeCurrent() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onDestroy() { removeCurrent(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.obito.autodraw.STOP_FLOAT"
    }
}
