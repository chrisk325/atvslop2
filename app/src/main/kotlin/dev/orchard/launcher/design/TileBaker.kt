package dev.orchard.launcher.design

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.collection.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import dev.orchard.launcher.model.TileArt

/** Bakes icons into GPU-resident bitmaps with continuous corners and a specular rim, so tiles are one plain quad each. */
object TileBaker {
    /** A 5-column icon at full focus scale is 368 px wide on a 1080p canvas. */
    const val WIDTH = 400
    const val HEIGHT = 240

    /**
     * [face] paints the full [WIDTH] x [HEIGHT] rectangle; corners and rim are added here. Call off the main thread.
     * [save] sees the finished pixels and their two accents before they move to graphics memory.
     */
    fun bake(save: ((tile: Bitmap, accent: Int, deep: Int) -> Unit)? = null, face: (Canvas) -> Unit): TileArt {
        val flat = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        face(Canvas(flat))
        val (accent, deep) = accents(flat)
        val rounded = round(flat)
        flat.recycle()
        save?.invoke(rounded, accent, deep)
        return TileArt(rounded.toGpu(), androidx.compose.ui.graphics.Color(accent), androidx.compose.ui.graphics.Color(deep))
    }

    /** A copy of [src] with continuous corners of [Tv.IconCorner] and light on its edges. */
    fun round(src: Bitmap): Bitmap {
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val radius = h * Tv.IconCorner
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawPath(Squircle.path(RectF(0f, 0f, w, h), radius), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        })
        val rim = h * 0.01f
        canvas.drawPath(Squircle.path(RectF(rim / 2, rim / 2, w - rim / 2, h - rim / 2), radius - rim / 2), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rim
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0x80FFFFFF.toInt(), 0x1FFFFFFF, 0x0FFFFFFF, 0x4DFFFFFF),
                floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP,
            )
        })
        return out
    }

    /** The most characteristic colour of an image, and a dark companion for backgrounds. */
    fun accents(bitmap: Bitmap): Pair<Int, Int> {
        val small = Bitmap.createScaledBitmap(bitmap, 20, 12, true)
        val pixels = IntArray(20 * 12)
        small.getPixels(pixels, 0, 20, 0, 0, 20, 12)
        if (small !== bitmap) small.recycle()
        val hsl = FloatArray(3)
        var r = 0.0
        var g = 0.0
        var b = 0.0
        var sum = 0.0
        for (c in pixels) {
            ColorUtils.colorToHSL(c, hsl)
            // Favour saturated mid-tones over black, white and grey.
            val weight = 0.02 + hsl[1] * (1f - kotlin.math.abs(hsl[2] - 0.5f) * 1.6f).coerceAtLeast(0f)
            r += Color.red(c) * weight
            g += Color.green(c) * weight
            b += Color.blue(c) * weight
            sum += weight
        }
        val accent = Color.rgb((r / sum).toInt(), (g / sum).toInt(), (b / sum).toInt())
        ColorUtils.colorToHSL(accent, hsl)
        hsl[2] = hsl[2].coerceIn(0.16f, 0.6f)
        val lit = ColorUtils.HSLToColor(hsl)
        hsl[1] *= 0.85f
        hsl[2] *= 0.32f
        return lit to ColorUtils.HSLToColor(hsl)
    }

    private val shadows = LruCache<Long, ImageBitmap>(8)

    /** Padding around a [shadow] bitmap, as a fraction of the tile's height. */
    const val SHADOW_PAD = 0.5f

    /** A soft drop shadow for a [width] x [height] tile, baked at quarter size. */
    fun shadow(width: Int, height: Int, corner: Float): ImageBitmap {
        val key = width.toLong() shl 40 or (height.toLong() shl 20) or corner.toLong()
        shadows[key]?.let { return it }
        val scale = 0.25f
        val pad = height * SHADOW_PAD * scale
        val w = width * scale
        val h = height * scale
        val bitmap = Bitmap.createBitmap((w + pad * 2).toInt(), (h + pad * 2).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRoundRect(RectF(pad, pad, pad + w, pad + h), corner * scale, corner * scale, Paint(Paint.ANTI_ALIAS_FLAG))
        Blur.soften(bitmap, radius = (pad * 0.27f).toInt().coerceAtLeast(1))
        return bitmap.asImageBitmap().also { shadows.put(key, it) }
    }

    private val masks = LruCache<Long, Bitmap>(6)

    /** The shape of a tile. Drawn with a shader, that is what shows through it: a rounded picture without a path or clip. */
    fun mask(width: Int, height: Int, corner: Float): Bitmap {
        val key = width.toLong() shl 40 or (height.toLong() shl 20) or corner.toLong()
        masks[key]?.let { return it }
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ALPHA_8)
        Canvas(bitmap).drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), corner, corner, Paint(Paint.ANTI_ALIAS_FLAG))
        bitmap.prepareToDraw()
        return bitmap.also { masks.put(key, it) }
    }

    /** A soft spot of light, transparent at its rim. */
    val light: Bitmap by lazy {
        val size = 96
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            val middle = size / 2f
            Canvas(it).drawCircle(middle, middle, middle - 1f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(middle, middle, middle - 1f, intArrayOf(0x57FFFFFF, 0x1AFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            })
            it.prepareToDraw()
        }
    }
}

/** Moves a finished bitmap to graphics memory: no Java-heap copy, and no upload hitch the first time it is drawn. */
fun Bitmap.toGpu(): ImageBitmap {
    if (Build.VERSION.SDK_INT >= 26 && config != Bitmap.Config.HARDWARE && !Hardware.disabled) {
        val hardware = runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (hardware != null) {
            recycle()
            return hardware.asImageBitmap()
        }
    }
    return asImageBitmap().also { it.prepareToDraw() }
}

object Hardware {
    /** Off in off-device rendering, where there is no graphics memory. */
    @Volatile
    var disabled = false
}
