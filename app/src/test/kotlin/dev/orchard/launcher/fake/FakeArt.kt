package dev.orchard.launcher.fake

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.ImageBitmap
import dev.orchard.launcher.R
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.model.TileArt
import org.robolectric.RuntimeEnvironment
import kotlin.math.sin
import kotlin.random.Random

/** Paints the demo apps' icons and artwork. Nothing here ships in the app. */
object FakeArt {
    private val font: Typeface by lazy { RuntimeEnvironment.getApplication().resources.getFont(R.font.inter_variable) }

    fun text(size: Float, color: Int, weight: Int = 700) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font
        fontVariationSettings = "'wght' $weight, 'opsz' 32"
        textSize = size
        this.color = color
        textAlign = Paint.Align.CENTER
        letterSpacing = -0.03f
    }

    private val faces = java.util.IdentityHashMap<ImageBitmap, (Canvas) -> Unit>()

    /** The banner behind a [tile], in the size apps ship for 4K TVs. */
    fun banner(tile: ImageBitmap): Bitmap? = faces[tile]?.let { face ->
        Bitmap.createBitmap(TileBaker.WIDTH * 2, TileBaker.HEIGHT * 2, Bitmap.Config.ARGB_8888).also { face(Canvas(it).apply { scale(2f, 2f) }) }
    }

    fun tile(top: Long, bottom: Long, icon: ((Canvas) -> Unit)? = null, glyph: Canvas.(w: Float, h: Float) -> Unit): TileArt {
        val face = { canvas: Canvas ->
            val w = TileBaker.WIDTH.toFloat()
            val h = TileBaker.HEIGHT.toFloat()
            canvas.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP) })
            canvas.glyph(w, h)
        }
        return TileBaker.bake(icon = icon, face = face).also { faces[it.tile] = face }
    }

    fun wordmark(top: Long, bottom: Long, word: String, color: Long = 0xFFFFFFFF, size: Float = 74f, weight: Int = 750): TileArt =
        tile(top, bottom, icon = { canvas ->
            // What an app would have as its square icon: a short name, or only its first letter.
            val side = TileBaker.SIDE.toFloat()
            canvas.drawRect(0f, 0f, side, side, Paint().apply { shader = LinearGradient(0f, 0f, 0f, side, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP) })
            val mark = if (word.length <= 5) word else word.take(1)
            val paint = text(if (mark.length == 1) 150f else 88f, color.toInt(), weight)
            while (paint.measureText(mark) > side * 0.74f) paint.textSize *= 0.95f
            canvas.drawText(mark, side / 2, side / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        }) { w, h ->
            val paint = text(size, color.toInt(), weight)
            while (paint.measureText(word) > w * 0.8f) paint.textSize *= 0.94f
            drawText(word, w / 2, h / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        }

    /** `art:<name>` : a JPEG from test resources if present, else a painted landscape seeded by the name. */
    fun scene(uri: String, w: Int = 1280, h: Int = 720): Bitmap {
        val name = uri.substringAfter("art:")
        FakeArt::class.java.getResourceAsStream("/art/$name.jpg")?.use { return BitmapFactory.decodeStream(it) }
        return landscape(name.hashCode(), w, h)
    }

    private val palettes = listOf(
        listOf(0xFF1B1446, 0xFFB5476B, 0xFFFFB26B),
        listOf(0xFF07253F, 0xFF2C7DA0, 0xFFA9D6E5),
        listOf(0xFF10131F, 0xFF3D405B, 0xFFE07A5F),
        listOf(0xFF0B3A3B, 0xFF2A9D8F, 0xFFE9C46A),
        listOf(0xFF1A0B2E, 0xFF7B2CBF, 0xFFFF9E9E),
        listOf(0xFF0D1B2A, 0xFF415A77, 0xFFE0E1DD),
    )

    fun landscape(seed: Int, w: Int, h: Int): Bitmap {
        val rnd = Random(seed)
        val p = palettes[rnd.nextInt(palettes.size)].map { it.toInt() }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h * 0.8f, p.toIntArray(), null, Shader.TileMode.CLAMP) })
        val sx = w * (0.55f + rnd.nextFloat() * 0.3f)
        val sy = h * (0.3f + rnd.nextFloat() * 0.2f)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = RadialGradient(sx, sy, w * 0.4f, intArrayOf(0xCCFFFFFF.toInt(), 0x33FFFFFF, 0), floatArrayOf(0f, 0.18f, 1f), Shader.TileMode.CLAMP) })
        for (layer in 0 until 4) {
            val base = h * (0.56f + layer * 0.12f)
            val f1 = 1.5f + rnd.nextFloat() * 2
            val f2 = 5f + rnd.nextFloat() * 5
            val o = rnd.nextFloat() * 6
            val path = Path().apply {
                moveTo(0f, h.toFloat())
                var x = 0
                while (x <= w) {
                    val t = x / w.toFloat()
                    lineTo(x.toFloat(), base + h * (0.07f * sin(t * f1 * 6.28f + o) + 0.025f * sin(t * f2 * 6.28f + o * 2)))
                    x += 6
                }
                lineTo(w.toFloat(), h.toFloat())
                close()
            }
            val shade = 1f - layer * 0.24f
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb((Color.red(p[1]) * shade * 0.7f).toInt(), (Color.green(p[1]) * shade * 0.7f).toInt(), (Color.blue(p[1]) * shade * 0.7f).toInt())
            })
        }
        return bmp
    }

    fun crop(src: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scale = maxOf(w / src.width.toFloat(), h / src.height.toFloat())
        val cw = (w / scale).toInt()
        val ch = (h / scale).toInt()
        val x = (src.width - cw) / 2
        val y = (src.height - ch) / 2
        Canvas(out).drawBitmap(src, Rect(x, y, x + cw, y + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
