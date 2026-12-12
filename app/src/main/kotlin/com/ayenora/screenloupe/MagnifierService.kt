package com.ayenora.screenloupe

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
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
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout

class MagnifierService : Service() {

    companion object {
        const val ACTION_START = "com.ayenora.screenloupe.START"
        const val ACTION_STOP = "com.ayenora.screenloupe.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL_ID = "magnifier"
        private const val NOTIFICATION_ID = 1
        private const val FRAME_INTERVAL_MS = 66L
        private const val CAPTURE_MAX_WIDTH = 1440
        private const val CAPTURE_MAX_HEIGHT = 1440

        @Volatile
        var isRunning = false
            private set
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var floatingView: View? = null
    private var magnifierView: MagnifierView? = null
    private var windowManager: WindowManager? = null
    private var lastFrameAt = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> startMagnifier(intent)
            else -> if (isRunning) startMagnifierWindow() else stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startMagnifier(intent: Intent) {
        startForegroundWithNotification()

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Int.MIN_VALUE)
        @Suppress("DEPRECATION")
        val resultData = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        if (resultCode == Int.MIN_VALUE || resultData == null) {
            stopSelf()
            return
        }

        val manager = getSystemService(MediaProjectionManager::class.java)
        projection = manager.getMediaProjection(resultCode, resultData)?.also {
            it.registerCallback(projectionCallback, Handler(mainLooper))
        } ?: run {
            stopSelf()
            return
        }

        startCapture()
        startMagnifierWindow()
        isRunning = true
    }

    private fun startForegroundWithNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
        )

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification =
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_zoom)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun displayBounds(): Rect {
        val manager = getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return manager.currentWindowMetrics.bounds
        }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        manager.defaultDisplay.getRealMetrics(metrics)
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun startCapture() {
        val bounds = displayBounds()
        var width = bounds.width()
        var height = bounds.height()
        val scale = minOf(
            1f,
            minOf(CAPTURE_MAX_WIDTH.toFloat() / width, CAPTURE_MAX_HEIGHT.toFloat() / height)
        )
        width = (width * scale).toInt().coerceAtLeast(1)
        height = (height * scale).toInt().coerceAtLeast(1)

        captureThread = HandlerThread("screenloupe-capture").also { it.start() }
        captureHandler = Handler(captureThread!!.looper)

        val dpi = resources.displayMetrics.densityDpi
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ onImageAvailable(reader) }, captureHandler)

        val projection = projection ?: return
        virtualDisplay = projection.createVirtualDisplay(
            "screen-loupe",
            width,
            height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler
        )
        imageReader = reader
    }

    private fun onImageAvailable(reader: ImageReader) {
        val now = System.currentTimeMillis()
        if (now - lastFrameAt < FRAME_INTERVAL_MS) {
            reader.acquireLatestImage()?.close()
            return
        }
        lastFrameAt = now

        val image: Image = reader.acquireLatestImage() ?: return
        try {
            val bitmap = imageToBitmap(image) ?: return
            magnifierView?.post { magnifierView?.updateFrame(bitmap) }
        } finally {
            image.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val width = image.width
        val height = image.height
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (pixelStride == 4 && rowStride == width * 4) {
            buffer.rewind()
            out.copyPixelsFromBuffer(buffer)
            return out
        }

        val rowBytes = width * pixelStride
        val scratch = ByteArray(rowBytes)
        val pixels = IntArray(width)
        for (row in 0 until height) {
            buffer.position(row * rowStride)
            buffer.get(scratch, 0, rowBytes)
            for (col in 0 until width) {
                val i = col * pixelStride
                val r = scratch[i].toInt() and 0xFF
                val g = scratch[i + 1].toInt() and 0xFF
                val b = scratch[i + 2].toInt() and 0xFF
                val a = if (pixelStride == 4) scratch[i + 3].toInt() and 0xFF else 0xFF
                pixels[col] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            out.setPixels(pixels, 0, width, 0, row, width, 1)
        }
        return out
    }

    private fun startMagnifierWindow() {
        if (floatingView != null || !Settings.canDrawOverlays(this)) return
        windowManager = getSystemService(WindowManager::class.java)

        val displayBounds = displayBounds()
        val density = resources.displayMetrics.density
        val windowWidth = (280 * density).toInt()
        val windowHeight = (380 * density).toInt()
        val startX = (displayBounds.width() - windowWidth) / 2
        val startY = (displayBounds.height() - windowHeight) / 2

        val inflater = getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        val container = inflater.inflate(R.layout.window_magnifier, null) as LinearLayout
        val loupe = container.findViewById<MagnifierView>(R.id.loupe)
        magnifierView = loupe
        loupe.setScreenSize(displayBounds.width(), displayBounds.height())
        loupe.setWindowOrigin(startX, startY)

        container.findViewById<Button>(R.id.zoom_out).setOnClickListener { loupe.zoomBy(1f / 1.4f) }
        container.findViewById<Button>(R.id.zoom_in).setOnClickListener { loupe.zoomBy(1.4f) }
        val freezeButton = container.findViewById<Button>(R.id.freeze)
        freezeButton.setOnClickListener {
            val frozen = loupe.toggleFreeze()
            freezeButton.setText(if (frozen) R.string.unfreeze else R.string.freeze)
        }
        container.findViewById<Button>(R.id.close).setOnClickListener { stopSelf() }

        val handle = container.findViewById<View>(R.id.handle)
        handle.setOnTouchListener(makeDragListener(loupe))

        val params = WindowManager.LayoutParams(
            windowWidth,
            windowHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        windowManager!!.addView(container, params)
        floatingView = container
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeDragListener(loupe: MagnifierView): View.OnTouchListener {
        var lastRawX = 0f
        var lastRawY = 0f
        return View.OnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    moveWindow(dx, dy, loupe)
                    true
                }
                else -> false
            }
        }
    }

    private fun moveWindow(dx: Int, dy: Int, loupe: MagnifierView) {
        val view = floatingView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        params.x += dx
        params.y += dy
        runCatching { windowManager?.updateViewLayout(view, params) }
        loupe.setWindowOrigin(params.x, params.y)
    }

    override fun onDestroy() {
        isRunning = false
        floatingView?.let { runCatching { windowManager?.removeView(it) } }
        floatingView = null
        magnifierView = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { projection?.stop() }
        projection = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
