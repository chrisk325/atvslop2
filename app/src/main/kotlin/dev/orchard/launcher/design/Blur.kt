package dev.orchard.launcher.design

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.pow

/**
 * All blur in the launcher is baked once, on a background thread, into a [WIDTH] x [HEIGHT] image and then stretched
 * over the screen. The stretch is a single textured quad, so glass costs the same on a Mali-G31 as a wallpaper does;
 * a live full-screen blur on every frame does not fit into 16 ms there.
 */
object Blur {
    const val WIDTH = 240
    const val HEIGHT = 135

    /** Blurs a copy of [src]. [radius] is in pixels of the small image: 1 px is 8 tvOS points. */
    fun bake(src: Bitmap, radius: Int = 9, saturation: Float = 1.35f): Bitmap {
        val soft = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (saturation != 1f) paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(saturation) })
        // Halve repeatedly first: one big bilinear step would skip most source pixels and shimmer.
        var step = soft
        while (step.width / 2 >= WIDTH * 2) {
            val half = Bitmap.createScaledBitmap(step, step.width / 2, step.height / 2, true)
            if (step !== soft) step.recycle()
            step = half
        }
        Canvas(out).drawBitmap(step, null, Rect(0, 0, WIDTH, HEIGHT), paint)
        if (step !== soft) step.recycle()
        if (soft !== src) soft.recycle()

        val a = IntArray(WIDTH * HEIGHT)
        val b = IntArray(WIDTH * HEIGHT)
        out.getPixels(a, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        // Three box passes are visually indistinguishable from a Gaussian.
        repeat(3) {
            boxPass(a, b, WIDTH, HEIGHT, radius)
            boxPass(b, a, HEIGHT, WIDTH, radius)
        }
        out.setPixels(a, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        // Lets the GPU skip blending, and whatever lies below.
        out.setHasAlpha(false)
        return out
    }

    /**
     * A wallpaper out of focus for an app's logo to stand on: soft enough to rest behind it, clear enough to tell which
     * wallpaper it is, and never so bright that a white logo is lost.
     */
    fun backdrop(wallpaper: Bitmap): Bitmap {
        val out = bake(wallpaper, radius = 3, saturation = 1.15f)
        val behind = IntArray(WIDTH / 2 * (HEIGHT / 3))
        out.getPixels(behind, 0, WIDTH / 2, WIDTH / 4, HEIGHT / 6, WIDTH / 2, HEIGHT / 3)
        val light = behind.sumOf { Color.luminance(it).toDouble() } / behind.size
        // Black over a picture dims it in gamma space; luminance is linear.
        if (light > BRIGHTEST) Canvas(out).drawColor(Color.argb(((1 - (BRIGHTEST / light).pow(1 / 2.2)) * 255).toInt(), 0, 0, 0))
        return out
    }

    /** Against this a white logo has a contrast of 4.5 : 1. */
    private const val BRIGHTEST = 0.18

    /** Turns a black silhouette into a soft shadow in place; only alpha is blurred. */
    fun soften(bitmap: Bitmap, radius: Int) {
        val w = bitmap.width
        val h = bitmap.height
        val a = IntArray(w * h)
        bitmap.getPixels(a, 0, w, 0, 0, w, h)
        // boxPass works on RGB, so carry alpha in the blue channel.
        for (i in a.indices) a[i] = a[i] ushr 24
        val b = IntArray(w * h)
        repeat(3) {
            boxPass(a, b, w, h, radius)
            boxPass(b, a, h, w, radius)
        }
        for (i in a.indices) a[i] = (a[i] and 0xFF) shl 24
        bitmap.setPixels(a, 0, w, 0, 0, w, h)
    }

    /** Blurs each row of [src] and writes the result transposed, so running it twice blurs both axes. */
    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val span = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var r = 0
            var g = 0
            var b = 0
            for (i in -radius..radius) {
                val c = src[row + i.coerceIn(0, w - 1)]
                r += c shr 16 and 0xFF
                g += c shr 8 and 0xFF
                b += c and 0xFF
            }
            for (x in 0 until w) {
                dst[x * h + y] = (0xFF shl 24) or
                    ((r + radius) / span shl 16) or ((g + radius) / span shl 8) or ((b + radius) / span)
                val add = src[row + (x + radius + 1).coerceAtMost(w - 1)]
                val sub = src[row + (x - radius).coerceAtLeast(0)]
                r += (add shr 16 and 0xFF) - (sub shr 16 and 0xFF)
                g += (add shr 8 and 0xFF) - (sub shr 8 and 0xFF)
                b += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }
}
