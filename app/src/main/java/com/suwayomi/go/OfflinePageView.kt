package com.suwayomi.go

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.io.File

/** Render private files directly, even when WebView refuses network URLs in airplane mode. */
internal class OfflinePageView(context: Context) : View(context) {
    private var page: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var zoom = 1f
    private var leftPx = 0f
    private var topPx = 0f

    init { setBackgroundColor(Color.BLACK) }

    fun display(bitmap: Bitmap?) {
        page = bitmap
        zoom = 1f
        leftPx = 0f
        topPx = 0f
        invalidate()
    }

    private fun offset(value: Float, viewport: Int, length: Float): Float =
        if (length <= viewport) (viewport - length) / 2f else value.coerceIn(viewport - length, 0f)

    override fun onDraw(canvas: Canvas) {
        val image = page ?: return
        val scale = width.toFloat() / image.width * zoom
        leftPx = offset(leftPx, width, image.width * scale)
        topPx = offset(topPx, height, image.height * scale)
        canvas.save()
        canvas.translate(leftPx, topPx)
        canvas.scale(scale, scale)
        canvas.drawBitmap(image, 0f, 0f, paint)
        canvas.restore()
    }

    private fun scaleAt(factor: Float, x: Float, y: Float) {
        val next = (zoom * factor).coerceIn(1f, 5f)
        leftPx = x - (x - leftPx) * next / zoom
        topPx = y - (y - topPx) * next / zoom
        zoom = next
        invalidate()
    }

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            scaleAt(detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    private val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            scaleAt(if (zoom > 1f) 1f / zoom else 2f, e.x, e.y)
            return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (!pinch.isInProgress) {
                leftPx -= distanceX
                topPx -= distanceY
                invalidate()
            }
            return true
        }
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        gesture.onTouchEvent(event)
        return true
    }

    companion object {
        fun decode(file: File): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
            BitmapFactory.decodeFile(file.path, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            val maxPixels = minOf(8_000_000L, Runtime.getRuntime().maxMemory() / 32)
            while (options.outWidth.toLong() / options.inSampleSize * (options.outHeight / options.inSampleSize) > maxPixels ||
                maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 8192) {
                options.inSampleSize *= 2
            }
            options.inJustDecodeBounds = false
            return BitmapFactory.decodeFile(file.path, options)
        }
    }
}
