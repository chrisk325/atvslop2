package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.ColorUtils
import dev.orchard.launcher.design.Blur
import dev.orchard.launcher.design.Squircle
import dev.orchard.launcher.design.TileBaker
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Paints the face of a 5:3 tile from whatever artwork an app ships: a TV banner, an adaptive icon or an old square one. */
internal object IconPainter {
    private const val W = TileBaker.WIDTH.toFloat()
    private const val H = TileBaker.HEIGHT.toFloat()

    /** Glyphs on tvOS icons fill about this much of the height and width. */
    private const val GLYPH_HEIGHT = 0.6f
    private const val GLYPH_WIDTH = 0.64f

    /** Narrower than this and it is an icon, not a banner. */
    private const val SQUARISH = 1.3f

    /** An adaptive icon layer is 108 units wide, of which a launcher shows the middle 72. */
    private const val LAYER = 108
    private const val VIEWPORT = 72

    /** [art] is a banner or an icon; which one shows in its shape. */
    fun paint(canvas: Canvas, art: Drawable) {
        val square = art.intrinsicWidth > 0 && art.intrinsicWidth < art.intrinsicHeight * SQUARISH
        when {
            art is AdaptiveIconDrawable -> paintAdaptive(canvas, art)
            // Some apps put their square icon in the banner slot.
            square -> paintSquare(canvas, art)
            else -> paintBanner(canvas, art)
        }
    }

    /** An app's icon as a square of [side] px, filled to its edges and corners. */
    fun paintIcon(canvas: Canvas, side: Int, icon: Drawable) {
        val whole = RectF(0f, 0f, side.toFloat(), side.toFloat())
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        if (icon is AdaptiveIconDrawable) {
            val front: Drawable? = icon.foreground
            val back: Drawable? = icon.background
            if (back == null || Ink(back.render(LAYER, LAYER)).coverage < 0.98f) front?.let { paintPlate(canvas, Ink(it.render(LAYER, LAYER))) }
            val layer = side * LAYER / VIEWPORT
            val inset = (side - layer) / 2
            for (drawable in listOfNotNull(back, front)) {
                drawable.setBounds(inset, inset, inset + layer, inset + layer)
                drawable.draw(canvas)
            }
            return
        }
        val ratio = if (icon.intrinsicWidth > 0 && icon.intrinsicHeight > 0) icon.intrinsicWidth / icon.intrinsicHeight.toFloat() else 1f
        val art = if (ratio >= 1f) icon.render(side, (side / ratio).roundToInt().coerceAtLeast(1)) else icon.render((side * ratio).roundToInt().coerceAtLeast(1), side)
        val box = requireNotNull(opaqueBox(art, 160)) { "Empty icon" }
        fun fitted(share: Float): RectF {
            val scale = side * share / max(box.width(), box.height())
            val w = box.width() * scale / 2
            val h = box.height() * scale / 2
            return RectF(side / 2f - w, side / 2f - h, side / 2f + w, side / 2f + h)
        }
        val inner = inset(box)
        val solid = listOf(inner.left, inner.right - 1).all { x -> listOf(inner.top, inner.bottom - 1).all { y -> Color.alpha(art.getPixel(x, y)) > 200 } }
        when {
            // A banner for an icon: whole, on its own colour.
            solid && box.width() >= box.height() * SQUARISH -> {
                val rim = edge(art, box)
                fill(canvas, rim.top, rim.bottom)
                canvas.drawBitmap(art, inner, fitted(1f), smooth)
            }
            // A loose glyph gets a plate to stand on.
            !isPlate(art, box) -> {
                paintPlate(canvas, Ink(art))
                canvas.drawBitmap(art, box, fitted(0.68f), smooth)
            }
            else -> canvas.drawBitmap(art, inner, whole, smooth)
        }
        art.recycle()
    }

    fun paintBlank(canvas: Canvas) = fill(canvas, 0xFF48484D.toInt(), 0xFF2A2A2E.toInt())

    /** For an app without any usable artwork: its initial, on a colour of its own. */
    fun paintLetter(canvas: Canvas, label: String, seed: Int, font: Typeface) {
        val hue = (seed and 0xFFFF) % 360f
        fill(canvas, ColorUtils.HSLToColor(floatArrayOf(hue, 0.42f, 0.46f)), ColorUtils.HSLToColor(floatArrayOf(hue, 0.5f, 0.27f)))
        val letter = label.trim().ifEmpty { "?" }.let { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            fontVariationSettings = "'wght' 600"
            textSize = H * 0.58f
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
        }
        val bounds = Rect().also { paint.getTextBounds(letter, 0, letter.length, it) }
        canvas.drawText(letter, W / 2, H / 2 - bounds.exactCenterY(), paint)
    }

    // region Banners

    private fun paintBanner(canvas: Canvas, banner: Drawable) {
        val sized = banner.intrinsicWidth > 0 && banner.intrinsicHeight > 0
        val ratio = if (sized) banner.intrinsicWidth / banner.intrinsicHeight.toFloat() else W / H
        if (ratio > 2.4f) return paintWordmark(canvas, banner.render(W.toInt(), (W / ratio).roundToInt()))

        val height = max(H, W / ratio)
        val art = banner.render((height * ratio).roundToInt(), height.roundToInt())
        val ink = Ink(art)
        when {
            ink.coverage > 0.985f -> Unit
            // Baked-in rounded corners or a thin transparent border: carry the edge colour on underneath.
            ink.coverage > 0.8f -> edge(art, Rect(0, 0, art.width, art.height)).let { fill(canvas, it.top, it.bottom) }
            else -> return paintWordmark(canvas, art)
        }
        canvas.drawBitmap(art, (W - art.width) / 2f, (H - art.height) / 2f, null)
        art.recycle()
    }

    /** A logo on nothing. */
    private fun paintWordmark(canvas: Canvas, art: Bitmap) {
        val ink = Ink(art)
        paintPlate(canvas, ink)
        val box = requireNotNull(opaqueBox(art, 24)) { "Empty banner" }
        val scale = min(W * 0.76f / box.width(), H * 0.56f / box.height())
        drawCentred(canvas, art, box, scale)
        art.recycle()
    }

    // endregion

    // region Adaptive icons

    private fun paintAdaptive(canvas: Canvas, icon: AdaptiveIconDrawable) {
        val front: Drawable? = icon.foreground
        val back: Drawable? = icon.background
        val probe = front?.render(LAYER, LAYER)
        val box = probe?.let { opaqueBox(it, 40) }
        val fullBleed = box != null && min(box.width(), box.height()) > LAYER * 0.92f
        if (box == null || fullBleed) {
            // The picture is in one flat layer, so there is no glyph to set on its own.
            val side = H.toInt()
            val layer = side * LAYER / VIEWPORT
            val flat = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val inset = (side - layer) / 2
            for (drawable in listOfNotNull(back, front)) {
                drawable.setBounds(inset, inset, inset + layer, inset + layer)
                drawable.draw(Canvas(flat))
            }
            return paintFlat(canvas, flat)
        }
        val solid = back != null && Ink(back.render(LAYER, LAYER)).coverage > 0.98f
        if (!solid) paintPlate(canvas, Ink(probe))
        back?.drawSquare(canvas, W)
        val side = min(H * GLYPH_HEIGHT / box.height(), W * GLYPH_WIDTH / box.width()) * LAYER
        front.drawSquare(canvas, side.coerceIn(H * 1.05f, W))
    }

    private fun Drawable.drawSquare(canvas: Canvas, side: Float) {
        setBounds(((W - side) / 2).roundToInt(), ((H - side) / 2).roundToInt(), ((W + side) / 2).roundToInt(), ((H + side) / 2).roundToInt())
        draw(canvas)
    }

    // endregion

    // region Square icons

    private fun paintSquare(canvas: Canvas, icon: Drawable) = paintFlat(canvas, icon.render(H.toInt(), H.toInt()))

    private fun paintFlat(canvas: Canvas, art: Bitmap) {
        val box = opaqueBox(art, 160)
        when {
            // Entirely transparent.
            box == null -> throw IllegalArgumentException("Empty icon")
            !isPlate(art, box) -> {
                paintPlate(canvas, Ink(art))
                drawCentred(canvas, art, box, min(H * GLYPH_HEIGHT / box.height(), W * GLYPH_WIDTH / box.width()))
            }
            else -> {
                val edge = edge(art, box)
                if (edge.even) widen(canvas, art, box, edge) else frame(canvas, art, box)
            }
        }
        art.recycle()
    }

    /** The icon already sits on a single-colour square: let that colour run out to the tile's edges. */
    private fun widen(canvas: Canvas, art: Bitmap, box: Rect, edge: Edge) {
        fill(canvas, edge.top, edge.bottom)
        val inner = inset(box)
        val scale = H / inner.height()
        val width = inner.width() * scale
        val left = (W - width) / 2
        val layer = canvas.saveLayer(left, 0f, left + width, H, null)
        canvas.drawBitmap(art, inner, RectF(left, 0f, left + width, H), Paint(Paint.FILTER_BITMAP_FLAG))
        val feather = 14f / width
        canvas.drawRect(left, 0f, left + width, H, Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                left, 0f, left + width, 0f, intArrayOf(0, Color.BLACK, Color.BLACK, 0),
                floatArrayOf(0f, feather, 1 - feather, 1f), Shader.TileMode.CLAMP,
            )
        })
        canvas.restoreToCount(layer)
    }

    /** A picture up to its edges: show it whole, on a blurred copy of itself. */
    private fun frame(canvas: Canvas, art: Bitmap, box: Rect) {
        val square = Bitmap.createBitmap(art, box.left, box.top, box.width(), box.height())
        val wide = crop(square, W.toInt(), H.toInt())
        val soft = Blur.bake(wide, radius = 16, saturation = 1.5f)
        canvas.drawBitmap(soft, null, RectF(0f, 0f, W, H), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.drawColor(0x40000000)
        val side = H * 0.68f
        val rect = RectF((W - side) / 2, (H - side) / 2, (W + side) / 2, (H + side) / 2)
        val shadow = TileBaker.shadow(side.toInt(), side.toInt(), side * 0.22f).asAndroidBitmap()
        val pad = side * TileBaker.SHADOW_PAD
        canvas.drawBitmap(shadow, null, RectF(rect).apply { inset(-pad, -pad); offset(0f, side * 0.05f) }, Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 150 })
        val shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply { setRectToRect(RectF(0f, 0f, square.width.toFloat(), square.height.toFloat()), rect, Matrix.ScaleToFit.FILL) })
        canvas.drawPath(Squircle.path(rect, side * 0.2237f), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
        square.recycle()
        wide.recycle()
        soft.recycle()
    }

    private fun drawCentred(canvas: Canvas, art: Bitmap, box: Rect, scale: Float) {
        val w = box.width() * scale / 2
        val h = box.height() * scale / 2
        canvas.drawBitmap(art, box, RectF(W / 2 - w, H / 2 - h, W / 2 + w, H / 2 + h), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    // endregion

    // region Colour

    /** What a picture is made of. [coverage] is the opaque share; [color] its most characteristic colour. */
    private class Ink(art: Bitmap) {
        val coverage: Float
        val color: Int
        val saturation: Float

        /** Needs a dark background: bright, or carrying white details with nothing dark to hold them. */
        val isLight: Boolean

        init {
            val small = Bitmap.createScaledBitmap(art, 48, 48, true)
            val pixels = IntArray(48 * 48)
            small.getPixels(pixels, 0, 48, 0, 0, 48, 48)
            if (small !== art) small.recycle()
            val hsl = FloatArray(3)
            var opaque = 0
            var r = 0.0
            var g = 0.0
            var b = 0.0
            var sum = 0.0
            var light = 0.0
            var chroma = 0.0
            var white = 0
            var black = 0
            for (c in pixels) {
                if (Color.alpha(c) < 200) continue
                opaque++
                ColorUtils.colorToHSL(c, hsl)
                val vivid = hsl[1] * (1f - abs(2 * hsl[2] - 1f))
                val weight = 0.02 + vivid
                r += Color.red(c) * weight
                g += Color.green(c) * weight
                b += Color.blue(c) * weight
                sum += weight
                val luminance = ColorUtils.calculateLuminance(c)
                light += luminance
                if (luminance > 0.8) white++
                if (luminance < 0.04) black++
                chroma += vivid
            }
            val n = opaque.coerceAtLeast(1)
            coverage = opaque / pixels.size.toFloat()
            color = if (sum > 0) Color.rgb((r / sum).toInt(), (g / sum).toInt(), (b / sum).toInt()) else Color.GRAY
            saturation = (chroma / n).toFloat()
            isLight = light / n > 0.38 || (white > n * 0.06 && black < n * 0.1)
        }
    }

    /** A background a loose glyph reads well on, hinting at its colour. */
    private fun paintPlate(canvas: Canvas, ink: Ink) {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(ink.color, hsl)
        fun tone(saturation: Float, lightness: Float) = ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation, lightness))
        when {
            ink.isLight && ink.saturation < 0.08f -> fill(canvas, 0xFF4A4A50.toInt(), 0xFF26262A.toInt())
            ink.isLight -> fill(canvas, tone(0.32f, 0.24f), tone(0.38f, 0.1f))
            else -> fill(canvas, tone(hsl[1] * 0.25f, 0.985f), tone(hsl[1] * 0.3f, 0.9f))
        }
    }

    private fun fill(canvas: Canvas, top: Int, bottom: Int) {
        canvas.drawRect(0f, 0f, W, H, Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, H, top, bottom, Shader.TileMode.CLAMP) })
    }

    /** Colours just inside a picture's top and bottom edge. [even] when the whole rim is one smooth colour. */
    private class Edge(val top: Int, val bottom: Int, val even: Boolean)

    private fun edge(art: Bitmap, box: Rect): Edge {
        val inner = inset(box)
        val across = rim(inner.left, inner.right)
        val down = rim(inner.top, inner.bottom)
        val top = mean(across.map { art.getPixel(it, inner.top) })
        val bottom = mean(across.map { art.getPixel(it, inner.bottom - 1) })
        fun off(x: Int, y: Int): Int {
            val expected = ColorUtils.blendARGB(top, bottom, (y - inner.top) / inner.height().toFloat())
            val c = art.getPixel(x, y)
            return max(abs(Color.red(c) - Color.red(expected)), max(abs(Color.green(c) - Color.green(expected)), abs(Color.blue(c) - Color.blue(expected))))
        }
        val offs = across.flatMap { listOf(off(it, inner.top), off(it, inner.bottom - 1)) } + down.flatMap { listOf(off(inner.left, it), off(inner.right - 1, it)) }
        return Edge(top, bottom, even = offs.average() < 9 && offs.max() < 48)
    }

    private fun mean(colors: List<Int>): Int {
        val solid = colors.filter { Color.alpha(it) > 200 }
        if (solid.isEmpty()) return 0xFF1C1C1E.toInt()
        return Color.rgb(solid.sumOf { Color.red(it) } / solid.size, solid.sumOf { Color.green(it) } / solid.size, solid.sumOf { Color.blue(it) } / solid.size)
    }

    private fun inset(box: Rect) = Rect(box).apply { inset((box.width() * 0.07f).roundToInt(), (box.height() * 0.07f).roundToInt()) }

    /** Sample positions along a side, clear of rounded corners. */
    private fun rim(from: Int, to: Int): List<Int> = (0..20).map { from + ((to - 1 - from) * (0.16f + 0.68f * it / 20)).roundToInt() }

    /** Whether the opaque part of [art] is a (rounded) square rather than a free shape. */
    private fun isPlate(art: Bitmap, box: Rect): Boolean {
        if (abs(box.width() - box.height()) > box.width() * 0.12f || box.width() < art.width * 0.55f) return false
        val inner = inset(box)
        val samples = rim(inner.left, inner.right).flatMap { listOf(art.getPixel(it, inner.top), art.getPixel(it, inner.bottom - 1)) } +
            rim(inner.top, inner.bottom).flatMap { listOf(art.getPixel(inner.left, it), art.getPixel(inner.right - 1, it)) }
        return samples.count { Color.alpha(it) > 220 } >= samples.size * 0.97f
    }

    private fun opaqueBox(art: Bitmap, threshold: Int): Rect? {
        val pixels = IntArray(art.width * art.height)
        art.getPixels(pixels, 0, art.width, 0, 0, art.width, art.height)
        val box = Rect(art.width, art.height, 0, 0)
        for (y in 0 until art.height) for (x in 0 until art.width) {
            if (pixels[y * art.width + x] ushr 24 >= threshold) {
                if (x < box.left) box.left = x
                if (x >= box.right) box.right = x + 1
                if (y < box.top) box.top = y
                if (y >= box.bottom) box.bottom = y + 1
            }
        }
        return box.takeIf { it.width() > 0 && it.height() > 0 }
    }

    // endregion

    /** The gear of the built-in Settings app. */
    fun paintSettings(canvas: Canvas) {
        fill(canvas, 0xFFC2C2C8.toInt(), 0xFF7A7A82.toInt())
        val gear = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            cog(outer = 82f, root = 73f, teeth = 24)
            addCircle(W / 2, H / 2, 60f, Path.Direction.CW)
        }
        val spokes = Path().apply {
            for (i in 0 until 3) {
                val angle = PI / 6 + i * 2 * PI / 3
                val x = cos(angle).toFloat()
                val y = sin(angle).toFloat()
                moveTo(W / 2 + 14 * x - 6.5f * y, H / 2 + 14 * y + 6.5f * x)
                lineTo(W / 2 + 63 * x - 10f * y, H / 2 + 63 * y + 10f * x)
                lineTo(W / 2 + 63 * x + 10f * y, H / 2 + 63 * y - 10f * x)
                lineTo(W / 2 + 14 * x + 6.5f * y, H / 2 + 14 * y - 6.5f * x)
                close()
            }
        }
        val hub = Path().apply { fillType = Path.FillType.EVEN_ODD; cog(outer = 27f, root = 22.5f, teeth = 14); addCircle(W / 2, H / 2, 9f, Path.Direction.CW) }
        val shape = Path(gear).apply { op(spokes, Path.Op.UNION); op(hub, Path.Op.UNION) }
        canvas.save()
        canvas.translate(0f, 1.6f)
        canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73FFFFFF })
        canvas.restore()
        canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, H / 2 - 82, 0f, H / 2 + 82, 0xFF46464C.toInt(), 0xFF222226.toInt(), Shader.TileMode.CLAMP)
        })
    }

    private fun Path.cog(outer: Float, root: Float, teeth: Int) {
        val step = 2 * PI / teeth
        fun at(radius: Float, angle: Double) = W / 2 + radius * cos(angle).toFloat() to H / 2 + radius * sin(angle).toFloat()
        for (i in 0 until teeth) {
            val a = i * step
            for ((radius, share) in listOf(root to -0.30, outer to -0.17, outer to 0.17, root to 0.30)) {
                val (x, y) = at(radius, a + share * step)
                if (i == 0 && share == -0.30) moveTo(x, y) else lineTo(x, y)
            }
        }
        close()
    }
}
