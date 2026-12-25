package com.obito.autodraw

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

object VyroxScreenMirror {
    var active by androidx.compose.runtime.mutableStateOf(false)
        private set
    var latestFrame by androidx.compose.runtime.mutableStateOf<Bitmap?>(null)
        private set

    internal fun publish(frame: Bitmap) {
        val previous = latestFrame
        latestFrame = frame
        if (previous != null && previous !== frame && !previous.isRecycled) previous.recycle()
        active = true
    }

    internal fun clear() {
        active = false
        val previous = latestFrame
        latestFrame = null
        if (previous != null && !previous.isRecycled) previous.recycle()
    }
}

/**
 * User-consented screen capture for the LIVE MIRROR panel.
 * Capture is local-only; frames are never uploaded or persisted.
 */
class VyroxScreenMirrorService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val stopping = AtomicBoolean(false)
    private var lastFrameAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection != null) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode == 0 || resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        return try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
            startCapture()
            START_NOT_STICKY
        } catch (_: Exception) {
            stopCapture()
            stopSelf()
            START_NOT_STICKY
        }
    }

    private fun startCapture() {
        val mediaProjection = projection ?: return
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = max(1, metrics.widthPixels)
        val height = max(1, metrics.heightPixels)
        val density = max(1, metrics.densityDpi)

        worker = HandlerThread("VyroxScreenMirror").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        reader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2)
        reader!!.setOnImageAvailableListener({ source ->
            val image = try { source.acquireLatestImage() } catch (_: Exception) { null } ?: return@setOnImageAvailableListener
            image.use { captured ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrameAt < 180L || stopping.get()) return@use
                lastFrameAt = now
                val frame = imageToBitmap(captured) ?: return@use
                VyroxScreenMirror.publish(frame)
            }
        }, workerHandler)

        mediaProjection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopCapture()
                stopSelf()
            }
        }, workerHandler)
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "VYROX Live Mirror", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, workerHandler
        )
        VyroxScreenMirror.active = true
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + max(0, rowPadding / max(1, pixelStride))
        val padded = try {
            Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888).also {
                buffer.rewind()
                it.copyPixelsFromBuffer(buffer)
            }
        } catch (_: Exception) {
            return null
        }
        val cropped = try {
            Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        } catch (_: Exception) {
            padded
        }
        if (cropped !== padded) padded.recycle()

        val maxDimension = 900
        val scale = min(1f, maxDimension.toFloat() / max(cropped.width, cropped.height))
        if (scale >= 1f) return cropped
        val scaled = Bitmap.createScaledBitmap(
            cropped,
            max(1, (cropped.width * scale).toInt()),
            max(1, (cropped.height * scale).toInt()),
            true
        )
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    private fun stopCapture() {
        if (!stopping.compareAndSet(false, true)) return
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { reader?.setOnImageAvailableListener(null, null) }
        runCatching { reader?.close() }
        reader = null
        runCatching { projection?.stop() }
        projection = null
        runCatching { worker?.quitSafely() }
        worker = null
        workerHandler = null
        VyroxScreenMirror.clear()
        stopping.set(false)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "VYROX screen mirror", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("VYROX Live Mirror")
            .setContentText("Screen is being mirrored locally")
            .setOngoing(true)
            .build()

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.obito.autodraw.action.STOP_SCREEN_MIRROR"
        const val EXTRA_RESULT_CODE = "screen_result_code"
        const val EXTRA_RESULT_DATA = "screen_result_data"
        private const val CHANNEL_ID = "vyrox_screen_mirror"
        private const val NOTIFICATION_ID = 7312
    }
}
