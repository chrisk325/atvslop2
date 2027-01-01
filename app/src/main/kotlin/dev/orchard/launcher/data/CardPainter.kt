package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

/**
 * Finishes a title's artwork: round corners, light along its edge and, with [shaded][finish], the shade its progress is
 * read on. Painted once, off the main thread, so that a card on screen is one plain picture.
 */
object CardPainter {
    /** Takes ownership of [art]. [corner] is in its pixels. */
    fun finish(art: Bitmap, corner: Float, shaded: Boolean): Bitmap {
        val w = art.width.toFloat()
        val h = art.height.toFloat()
        val out = Bitmap.createBitmap(art.width, art.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(0f, 0f, w, h, corner, corner, fill)
        if (shaded) {
            fill.shader = LinearGradient(0f, h * 0.52f, 0f, h, 0, 0xB8000000.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(0f, 0f, w, h, corner, corner, fill)
        }
        val line = corner * EDGE
        val inset = line / 2
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = line
            color = 0x1AFFFFFF
        }
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, corner - inset, corner - inset, edge)
        art.recycle()
        return out
    }

    /** Width of the light on the edge, as a fraction of the corner's radius. */
    private const val EDGE = 0.068f
}
