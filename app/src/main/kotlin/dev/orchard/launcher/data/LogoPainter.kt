package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lifts an app's logo off its banner or icon, so that it can stand on the wallpaper by itself. Most TV banners are a logo
 * on one plain colour; that colour is made transparent again. Null when there is no such colour, or when what is left
 * would be too dark to read on a wallpaper: then the whole icon is the better picture. So it is for every icon that
 * [belongsOnLight].
 */
internal object LogoPainter {
    const val WIDTH = 640
    const val HEIGHT = 240

    /** Small banners look worse the more they are blown up. */
    private const val MAX_ENLARGE = 2.5f

    /** How far from the background a pixel must be before it counts at all, and before it counts fully. 0..1 */
    private const val NOISE = 0.05f
    private const val SOLID = 0.32f

    /** How far, in pixels, a soft edge reaches at the size worked at. */
    private const val EDGE = 3

    /** Whether [tile] is a logo on white or nearly so, like Google Play's: made for that, it looks torn off without it. */
    fun belongsOnLight(tile: Bitmap): Boolean {
        val readable = if (tile.config == Bitmap.Config.HARDWARE) tile.copy(Bitmap.Config.ARGB_8888, false) else tile
        val rim = listOf(0.06f to 0.5f, 0.94f to 0.5f, 0.5f to 0.08f, 0.5f to 0.92f)
        val light = rim.all { (x, y) -> Color.luminance(readable.getPixel((x * readable.width).toInt(), (y * readable.height).toInt())) > 0.6f }
        if (readable !== tile) readable.recycle()
        return light
    }

    fun lift(art: Drawable): Bitmap? {
        val source = if (art is AdaptiveIconDrawable) art.foreground ?: return null else art
        val native = if (source.intrinsicWidth > 0) source.intrinsicWidth else WORK
        // Enough pixels to work with, without inventing any for a small banner.
        val width = native.coerceIn(320, WORK)
        val ratio = if (source.intrinsicWidth > 0 && source.intrinsicHeight > 0) source.intrinsicHeight / source.intrinsicWidth.toFloat() else 0.6f
        val sheet = source.render(width, (width * ratio).roundToInt().coerceIn(1, WORK * 2))
        try {
            val pixels = IntArray(sheet.width * sheet.height)
            sheet.getPixels(pixels, 0, sheet.width, 0, 0, sheet.width, sheet.height)
            val opaque = pixels.count { Color.alpha(it) > 200 } / pixels.size.toFloat()
            if (opaque > 0.8f && !clearBackground(pixels, sheet.width, sheet.height)) return null
            val box = inkBox(pixels, sheet.width, sheet.height) ?: return null
            // Still filling the picture from edge to edge: it was never a logo on a background.
            if (box.width() > sheet.width * 0.97f && box.height() > sheet.height * 0.97f) return null
            if (!legible(pixels)) return null
            sheet.setPixels(pixels, 0, sheet.width, 0, 0, sheet.width, sheet.height)
            return fit(sheet, box, native / width.toFloat())
        } finally {
            sheet.recycle()
        }
    }

    /** Makes the colour along the rim transparent throughout [pixels]. False if the rim is not one colour. */
    private fun clearBackground(pixels: IntArray, w: Int, h: Int): Boolean {
        val insetX = (w * 0.05f).roundToInt()
        val insetY = (h * 0.07f).roundToInt()
        fun at(x: Int, y: Int) = pixels[y * w + x]
        val across = (0..24).map { insetX + (w - 1 - 2 * insetX) * it / 24 }.filter { it in (w * 0.14f).toInt()..(w * 0.86f).toInt() }
        val down = (0..24).map { insetY + (h - 1 - 2 * insetY) * it / 24 }.filter { it in (h * 0.2f).toInt()..(h * 0.8f).toInt() }
        val top = mean(across.map { at(it, insetY) })
        val bottom = mean(across.map { at(it, h - 1 - insetY) })
        val behind = IntArray(h) { y -> ColorUtils.blendARGB(top, bottom, ((y - insetY) / (h - 1f - 2 * insetY)).coerceIn(0f, 1f)) }
        val rim = across.flatMap { listOf(off(at(it, insetY), top), off(at(it, h - 1 - insetY), bottom)) } +
            down.flatMap { listOf(off(at(insetX, it), behind[it]), off(at(w - 1 - insetX, it), behind[it])) }
        if (rim.average() > 0.035 || rim.max() > 0.16f) return false

        // Rounded corners baked into the banner are not part of the logo either.
        val offs = FloatArray(w * h) { i -> if (i % w < insetX || i % w >= w - insetX || i / w < insetY || i / w >= h - insetY) 0f else off(pixels[i], behind[i / w]) }
        val source = pixels.copyOf()
        for (y in 0 until h) {
            val back = behind[y]
            for (x in 0 until w) {
                val i = y * w + x
                pixels[i] = if (offs[i] <= NOISE) 0 else cut(source, offs, x, y, w, h, back)
            }
        }
        return true
    }

    /**
     * One pixel of the logo. On an edge it is part logo, part background: the background's part is taken back out, by
     * comparing it with the clean logo colour next to it.
     */
    private fun cut(source: IntArray, offs: FloatArray, x: Int, y: Int, w: Int, h: Int, back: Int): Int {
        val i = y * w + x
        val c = source[i]
        var clean = i
        var atEdge = false
        for (ny in max(0, y - EDGE)..min(h - 1, y + EDGE)) for (nx in max(0, x - EDGE)..min(w - 1, x + EDGE)) {
            val n = ny * w + nx
            if (offs[n] <= NOISE) atEdge = true else if (offs[n] > offs[clean]) clean = n
        }
        if (!atEdge) return c
        val a = offs[i] / offs[clean]
        // Only if it really is a mixture of the two; next to a second logo colour it is not.
        if (offs[clean] > SOLID && off(c, ColorUtils.blendARGB(back, source[clean], a)) < 0.06f) return ColorUtils.setAlphaComponent(source[clean], (a * 255).roundToInt())
        val rough = ((offs[i] - NOISE) / (SOLID - NOISE)).coerceIn(0.01f, 1f)
        return if (rough >= 1f) c else Color.argb((rough * 255).roundToInt(), unmix(Color.red(c), Color.red(back), rough), unmix(Color.green(c), Color.green(back), rough), unmix(Color.blue(c), Color.blue(back), rough))
    }

    private fun unmix(mixed: Int, back: Int, a: Float) = ((mixed - (1 - a) * back) / a).roundToInt().coerceIn(0, 255)

    /** 0..1, by the channel that differs most. */
    private fun off(a: Int, b: Int): Float =
        max(abs(Color.red(a) - Color.red(b)), max(abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))) / 255f

    private fun mean(colors: List<Int>) = Color.rgb(colors.sumOf { Color.red(it) } / colors.size, colors.sumOf { Color.green(it) } / colors.size, colors.sumOf { Color.blue(it) } / colors.size)

    private fun inkBox(pixels: IntArray, w: Int, h: Int): Rect? {
        val box = Rect(w, h, 0, 0)
        for (y in 0 until h) for (x in 0 until w) if (pixels[y * w + x] ushr 24 > 60) {
            box.left = min(box.left, x); box.right = max(box.right, x + 1)
            box.top = min(box.top, y); box.bottom = max(box.bottom, y + 1)
        }
        return box.takeIf { it.width() > w * 0.08f && it.height() > h * 0.05f }
    }

    /** Wallpapers are shaded, so a logo must be bright, with next to nothing in it that would disappear. */
    private fun legible(pixels: IntArray): Boolean {
        val lab = DoubleArray(3)
        var solid = 0
        var dark = 0
        var light = 0.0
        for (i in pixels.indices step 3) {
            if (pixels[i] ushr 24 < 160) continue
            ColorUtils.colorToLAB(pixels[i], lab)
            solid++
            light += lab[0]
            if (lab[0] < 28) dark++
        }
        return solid > 0 && light / solid > 44 && dark < solid * 0.08
    }

    /** The logo alone, as large as [WIDTH] x [HEIGHT] and its own sharpness allow. */
    private fun fit(sheet: Bitmap, box: Rect, sharpness: Float): Bitmap {
        val scale = min(min(WIDTH / box.width().toFloat(), HEIGHT / box.height().toFloat()), MAX_ENLARGE * sharpness.coerceAtLeast(0.5f))
        val out = Bitmap.createBitmap((box.width() * scale).roundToInt().coerceAtLeast(1), (box.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val logo = Bitmap.createBitmap(sheet, box.left, box.top, box.width(), box.height())
        var step = logo
        while (step.width >= out.width * 2 && step.height >= out.height * 2) {
            val half = Bitmap.createScaledBitmap(step, step.width / 2, step.height / 2, true)
            if (step !== sheet) step.recycle()
            step = half
        }
        Canvas(out).drawBitmap(step, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        if (step !== sheet) step.recycle()
        return out
    }

    private const val WORK = 960
}
