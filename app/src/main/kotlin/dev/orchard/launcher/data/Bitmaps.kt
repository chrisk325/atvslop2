package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A new [width] x [height] bitmap filled with [src], cropping what does not fit. [focusY] says which part of a tall image
 * to keep: 0 = top, 0.5 = middle. Halves large images step by step, since one big bilinear step would alias.
 */
internal fun crop(src: Bitmap, width: Int, height: Int, focusY: Float = 0.5f): Bitmap {
    var step = src
    while (step.width >= width * 2 && step.height >= height * 2) {
        val half = Bitmap.createScaledBitmap(step, step.width / 2, step.height / 2, true)
        if (step !== src) step.recycle()
        step = half
    }
    val scale = max(width / step.width.toFloat(), height / step.height.toFloat())
    val w = (width / scale).roundToInt().coerceIn(1, step.width)
    val h = (height / scale).roundToInt().coerceIn(1, step.height)
    val x = (step.width - w) / 2
    val y = ((step.height - h) * focusY).roundToInt()
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(step, Rect(x, y, x + w, y + h), Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
    if (step !== src) step.recycle()
    return out
}

/** Draws this into a new bitmap; large bitmaps are reduced cleanly. */
internal fun Drawable.render(width: Int, height: Int): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val source = (this as? android.graphics.drawable.BitmapDrawable)?.bitmap
    if (source != null && source.width >= width * 2 && source.height >= height * 2) {
        val small = crop(source, width, (width * source.height / source.width.toFloat()).roundToInt().coerceAtLeast(1))
        Canvas(out).drawBitmap(small, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        small.recycle()
    } else {
        setBounds(0, 0, width, height)
        draw(Canvas(out))
    }
    return out
}
