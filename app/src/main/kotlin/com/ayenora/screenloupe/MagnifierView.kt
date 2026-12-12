package com.ayenora.screenloupe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

class MagnifierView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val MIN_ZOOM = 1f
        private const val MAX_ZOOM = 10f
        private const val DEFAULT_ZOOM = 3f
        private const val GRID_SPAN_PX = 8f
    }

    private var frame: Bitmap? = null
    private var screenWidth = 1080
    private var screenHeight = 1920
    private var windowOriginX = 0
    private var windowOriginY = 0
    private var zoom: Float = DEFAULT_ZOOM
    private var frozen: Boolean = false
    private var centerX = 540f
    private var centerY = 960f

    private val zoomPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 69, 58)
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(60, 255, 255, 255)
        strokeWidth = 1f
    }
    private val frozenPaint = Paint().apply { color = Color.argb(90, 0, 0, 0) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 32f
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    private val srcRect = Rect()
    private val dstRect = RectF()

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomBy(detector.scaleFactor)
                return true
            }
        }
    )
    private val tapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                moveTo(event.x, event.y)
                return true
            }
        }
    )

    fun setScreenSize(width: Int, height: Int) {
        screenWidth = max(1, width)
        screenHeight = max(1, height)
        centerX = screenWidth / 2f
        centerY = screenHeight / 2f
        invalidate()
    }

    fun setWindowOrigin(x: Int, y: Int) {
        windowOriginX = x
        windowOriginY = y
        invalidate()
    }

    fun updateFrame(bitmap: Bitmap) {
        frame = bitmap
        invalidate()
    }

    fun zoomBy(factor: Float) {
        zoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        invalidate()
    }

    fun toggleFreeze(): Boolean {
        frozen = !frozen
        invalidate()
        return frozen
    }

    private fun moveTo(viewX: Float, viewY: Float) {
        if (frozen) return
        val frame = frame ?: return
        val scaleX = frame.width.toFloat() / screenWidth
        val scaleY = frame.height.toFloat() / screenHeight
        val targetX = (windowOriginX + viewX / zoom) * scaleX
        val targetY = (windowOriginY + viewY / zoom) * scaleY
        centerX = targetX.coerceIn(0f, frame.width.toFloat() - 1f)
        centerY = targetY.coerceIn(0f, frame.height.toFloat() - 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val frame = frame
        if (frame == null || width == 0 || height == 0) {
            canvas.drawColor(Color.argb(40, 0, 0, 0))
            return
        }
        dstRect.set(0f, 0f, width.toFloat(), height.toFloat())

        val scaleX = frame.width.toFloat() / screenWidth
        val scaleY = frame.height.toFloat() / screenHeight
        val srcWidth = (width / zoom * scaleX).coerceAtMost(frame.width.toFloat())
        val srcHeight = (height / zoom * scaleY).coerceAtMost(frame.height.toFloat())
        val left = centerX - srcWidth / 2f
        val top = centerY - srcHeight / 2f
        srcRect.set(
            left.roundToInt().coerceAtLeast(0),
            top.roundToInt().coerceAtLeast(0),
            (left + srcWidth).roundToInt().coerceAtMost(frame.width),
            (top + srcHeight).roundToInt().coerceAtMost(frame.height)
        )
        if (srcRect.isEmpty) return

        canvas.drawBitmap(frame, srcRect, dstRect, zoomPaint)

        val step = GRID_SPAN_PX * zoom
        var gridX = 0f
        while (gridX < width) {
            canvas.drawLine(gridX, 0f, gridX, height.toFloat(), gridPaint)
            gridX += step
        }
        var gridY = 0f
        while (gridY < height) {
            canvas.drawLine(0f, gridY, width.toFloat(), gridY, gridPaint)
            gridY += step
        }

        val midX = width / 2f
        val midY = height / 2f
        val arm = 24f
        canvas.drawLine(midX - arm, midY, midX + arm, midY, crosshairPaint)
        canvas.drawLine(midX, midY - arm, midX, midY + arm, crosshairPaint)

        canvas.drawText(String.format("%.1fx", zoom), 16f, labelPaint.textSize + 8f, labelPaint)

        if (frozen) {
            canvas.drawRect(dstRect, frozenPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        tapDetector.onTouchEvent(event)
        scaleDetector.onTouchEvent(event)
        return true
    }
}
