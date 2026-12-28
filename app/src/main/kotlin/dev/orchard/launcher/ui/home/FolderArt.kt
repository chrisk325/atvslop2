package dev.orchard.launcher.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.toGpu

/** Bakes a folder's tile, a pane of frosted glass with its first nine icons, into one bitmap: one quad to draw. */
internal object FolderArt {
    const val SHOWN = 9
    private const val COLUMNS = 3
    private const val GAP = 15f
    private const val PAD_Y = 23f

    /** Call off the main thread. */
    fun bake(icons: List<ImageBitmap>): ImageBitmap {
        val w = TileBaker.WIDTH.toFloat()
        val h = TileBaker.HEIGHT.toFloat()
        val flat = Bitmap.createBitmap(TileBaker.WIDTH, TileBaker.HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flat)
        canvas.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, Color.argb(0x4D, 255, 255, 255), Color.argb(0x33, 255, 255, 255), Shader.TileMode.CLAMP)
        })
        val iconH = (h - 2 * PAD_Y - 2 * GAP) / COLUMNS
        val iconW = iconH * Tv.IconAspect
        val left = (w - COLUMNS * iconW - (COLUMNS - 1) * GAP) / 2
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        icons.take(SHOWN).forEachIndexed { i, icon ->
            val x = left + i % COLUMNS * (iconW + GAP)
            val y = PAD_Y + i / COLUMNS * (iconH + GAP)
            val small = shrink(icon.asAndroidBitmap(), iconW)
            canvas.drawBitmap(small, null, RectF(x, y, x + iconW, y + iconH), paint)
            small.recycle()
        }
        return TileBaker.round(flat).also { flat.recycle() }.toGpu()
    }

    /** Halves a copy of [src] until it is less than twice [width]; one bilinear step of 4:1 would drop pixels. */
    private fun shrink(src: Bitmap, width: Float): Bitmap {
        var step = src.copy(Bitmap.Config.ARGB_8888, false)
        while (step.width / 2 >= width) {
            val half = Bitmap.createScaledBitmap(step, step.width / 2, step.height / 2, true)
            step.recycle()
            step = half
        }
        return step
    }
}
