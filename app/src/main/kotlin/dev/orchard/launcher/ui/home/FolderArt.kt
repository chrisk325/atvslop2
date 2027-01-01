package dev.orchard.launcher.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.design.IconShape
import kotlin.math.roundToInt
import dev.orchard.launcher.design.toGpu

/** Bakes a folder's tile, a pane of frosted glass with its first nine icons, into one bitmap: one quad to draw. */
internal class FolderArt private constructor(private val shape: IconShape) {
    private val width = (TileBaker.HEIGHT * shape.aspect).roundToInt()
    private val iconWidth = ICON_H * shape.aspect
    private val left = (width - COLUMNS * iconWidth - (COLUMNS - 1) * GAP) / 2

    private fun x(index: Int) = left + index % COLUMNS * (iconWidth + GAP)
    private fun y(index: Int) = PAD_Y + index / COLUMNS * (ICON_H + GAP)

    /** From the folder's centre to that of its icon number [index], in fractions of the tile's width and height. */
    fun offset(index: Int): Offset = index.coerceIn(0, SHOWN - 1).let {
        Offset((x(it) + iconWidth / 2) / width - 0.5f, (y(it) + ICON_H / 2) / TileBaker.HEIGHT - 0.5f)
    }

    /** Call off the main thread. */
    fun bake(icons: List<ImageBitmap>): ImageBitmap {
        val w = width.toFloat()
        val h = TileBaker.HEIGHT.toFloat()
        val flat = Bitmap.createBitmap(width, TileBaker.HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flat)
        canvas.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, Color.argb(0x4D, 255, 255, 255), Color.argb(0x33, 255, 255, 255), Shader.TileMode.CLAMP)
        })
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        icons.take(SHOWN).forEachIndexed { i, icon ->
            val small = shrink(icon.asAndroidBitmap(), iconWidth)
            canvas.drawBitmap(small, null, RectF(x(i), y(i), x(i) + iconWidth, y(i) + ICON_H), paint)
            small.recycle()
        }
        return TileBaker.round(flat, shape.corner).also { flat.recycle() }.toGpu()
    }

    companion object {
        const val SHOWN = 9
        private const val COLUMNS = 3
        private const val GAP = 15f
        private const val PAD_Y = 23f
        private const val ICON_H = (TileBaker.HEIGHT - 2 * PAD_Y - (COLUMNS - 1) * GAP) / COLUMNS

        /** Size of an icon in the folder relative to the folder's own tile. */
        const val SCALE = ICON_H / TileBaker.HEIGHT
        private val all = IconShape.entries.map(::FolderArt)

        fun of(shape: IconShape): FolderArt = all[shape.ordinal]

        /** Halves a copy of [src] until it is less than twice [width]; one bilinear step of 4:1 would drop pixels. */
        fun shrink(src: Bitmap, width: Float): Bitmap {
            var step = src.copy(Bitmap.Config.ARGB_8888, false)
            while (step.width / 2 >= width) {
                val half = Bitmap.createScaledBitmap(step, step.width / 2, step.height / 2, true)
                step.recycle()
                step = half
            }
            return step
        }
    }
}
