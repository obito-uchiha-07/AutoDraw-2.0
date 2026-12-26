package com.obito.autodraw.overlay

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import android.widget.ImageView.ScaleType
import com.obito.autodraw.VyroxDrawingSession

class VyroxReferenceOverlayService : Service() {
    private lateinit var manager: WindowManager
    private var imageView: ImageView? = null

    override fun onCreate() {
        super.onCreate()
        manager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            when (intent?.action ?: ACTION_TOGGLE) {
                ACTION_SHOW -> showReference()
                ACTION_HIDE -> { hideReference(); stopSelf() }
                ACTION_TOGGLE -> if (imageView == null) showReference() else { hideReference(); stopSelf() }
            }
        } catch (error: Exception) {
            Log.e("VYROX", "Reference overlay failed", error)
            hideReference()
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun showReference() {
        if (imageView != null) return
        val bitmap = VyroxDrawingSession.referenceBitmap
        if (bitmap == null) {
            Toast.makeText(this, "Select an image and generate its preview first", Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = getSharedPreferences("vyrox_frame_bounds", MODE_PRIVATE)
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val width = prefs.getInt("width", (screenW * .72f).toInt()).coerceIn(120, screenW)
        val height = prefs.getInt("height", (screenH * .48f).toInt()).coerceIn(120, screenH)
        val x = prefs.getInt("x", (screenW - width) / 2).coerceIn(0, (screenW - width).coerceAtLeast(0))
        val y = prefs.getInt("y", (screenH - height) / 3).coerceIn(0, (screenH - height).coerceAtLeast(0))
        val view = ImageView(this).apply {
            setImageBitmap(bitmap)
            scaleType = ScaleType.FIT_CENTER
            alpha = 0.9f
            contentDescription = "VYROX semi-transparent drawing reference"
        }
        val params = WindowManager.LayoutParams(
            width, height,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y; alpha = 0.35f }
        try {
            manager.addView(view, params)
            imageView = view
        } catch (error: Exception) {
            imageView = null
            throw error
        }
    }

    private fun hideReference() {
        imageView?.let { runCatching { manager.removeView(it) } }
        imageView = null
    }

    override fun onDestroy() { hideReference(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SHOW = "com.obito.autodraw.REFERENCE_SHOW"
        const val ACTION_HIDE = "com.obito.autodraw.REFERENCE_HIDE"
        const val ACTION_TOGGLE = "com.obito.autodraw.REFERENCE_TOGGLE"
    }
}