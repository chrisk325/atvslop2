package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import dev.orchard.launcher.R
import dev.orchard.launcher.design.Hardware
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.fake.FakeArt
import dev.orchard.launcher.model.TileArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
class IconPainterTest {
    private val resources = RuntimeEnvironment.getApplication().resources

    @Before fun offDevice() { Hardware.disabled = true }

    // region Artwork like apps ship it

    private fun drawable(w: Int, h: Int, paint: Canvas.() -> Unit): Drawable {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).paint()
        return BitmapDrawable(resources, bitmap)
    }

    private fun flat(color: Long) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toInt() }

    private fun Canvas.word(text: String, x: Float, y: Float, size: Float, color: Long) = drawText(text, x, y, FakeArt.text(size, color.toInt(), 800))

    private fun Canvas.play(cx: Float, cy: Float, r: Float, color: Long) = drawPath(Path().apply {
        moveTo(cx - r * 0.7f, cy - r); lineTo(cx + r, cy); lineTo(cx - r * 0.7f, cy + r); close()
    }, flat(color))

    private val banner = drawable(320, 180) { drawColor(0xFF141233.toInt()); play(95f, 90f, 32f, 0xFF7B5CFF); word("nuvio", 205f, 106f, 48f, 0xFFFFFFFF) }
    private val roundedBanner = drawable(320, 180) { drawRoundRect(RectF(4f, 4f, 316f, 176f), 14f, 14f, flat(0xFF0F79AF)); word("prime", 160f, 108f, 56f, 0xFFFFFFFF) }
    private val wordmark = drawable(320, 180) { word("jellyfin", 160f, 106f, 60f, 0xFFAA5CC3) }
    private val stripe = drawable(640, 160) { word("TWITCH", 320f, 120f, 120f, 0xFFFFFFFF) }

    private fun adaptive(background: Drawable, glyph: Canvas.() -> Unit): Drawable = AdaptiveIconDrawable(background, drawable(432, 432, glyph))
    private val adaptiveGlyph = adaptive(ColorDrawable(0xFF1DB954.toInt())) { drawCircle(216f, 216f, 100f, flat(0xFF0B1A10)); play(222f, 216f, 40f, 0xFF1DB954) }
    private val adaptiveGradient = adaptive(drawable(432, 432) {
        drawRect(0f, 0f, 432f, 432f, Paint().apply { shader = LinearGradient(0f, 0f, 432f, 432f, 0xFFFF7A18.toInt(), 0xFFAF002D.toInt(), Shader.TileMode.CLAMP) })
    }) { play(222f, 216f, 70f, 0xFFFFFFFF) }
    private val adaptiveFullBleed = adaptive(ColorDrawable(Color.WHITE)) { drawColor(0xFF20242C.toInt()); play(222f, 216f, 60f, 0xFFE5A00D) }

    private val plate = drawable(192, 192) { drawRoundRect(RectF(10f, 8f, 182f, 180f), 28f, 28f, flat(0xFFE62117)); play(100f, 94f, 34f, 0xFFFFFFFF) }
    private val square = drawable(144, 144) { drawColor(0xFF101418.toInt()); play(76f, 72f, 26f, 0xFF35C5F0) }
    private val freeform = drawable(192, 192) { drawPath(Path().apply { moveTo(96f, 14f); lineTo(178f, 178f); lineTo(14f, 178f); close() }, flat(0xFFF08A1C)); drawRect(60f, 96f, 132f, 118f, flat(0xFFFFFFFF)) }
    private val darkGlyph = drawable(192, 192) { drawCircle(96f, 96f, 80f, flat(0xFF16181D)); drawCircle(96f, 96f, 34f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }) }
    private val picture = BitmapDrawable(resources, FakeArt.crop(FakeArt.scene("art:redmesa"), 192, 192))

    // endregion

    private fun bake(banner: Drawable? = null, icon: Drawable? = null): TileArt = TileBaker.bake { IconPainter.paint(it, banner ?: icon!!) }

    private fun TileArt.at(x: Float, y: Float): Int = tile.asAndroidBitmap().getPixel((x * (TileBaker.WIDTH - 1)).toInt(), (y * (TileBaker.HEIGHT - 1)).toInt())

    private fun assertColor(what: String, expected: Long, actual: Int, tolerance: Int = 10) {
        val e = expected.toInt()
        val off = maxOf(abs(Color.red(e) - Color.red(actual)), abs(Color.green(e) - Color.green(actual)), abs(Color.blue(e) - Color.blue(actual)))
        assertTrue("$what: expected ${Integer.toHexString(e)}, was ${Integer.toHexString(actual)}", off <= tolerance)
    }

    private fun contrast(a: Int, b: Int) = ColorUtils.calculateContrast(ColorUtils.setAlphaComponent(a, 255), ColorUtils.setAlphaComponent(b, 255))

    @Test fun `a banner fills the tile edge to edge`() {
        val tile = bake(banner = banner, icon = plate)
        for (x in listOf(0.03f, 0.5f, 0.97f)) assertColor("bottom at $x", 0xFF141233, tile.at(x, if (x == 0.5f) 0.93f else 0.5f))
        assertEquals("corners are cut", 0, tile.at(0f, 0f) ushr 24)
    }

    @Test fun `a banner's own rounded corners disappear`() {
        val tile = bake(banner = roundedBanner)
        assertColor("near the corner", 0xFF0F79AF, tile.at(0.05f, 0.09f), tolerance = 22)
    }

    @Test fun `a transparent banner gets a background it can be read on`() {
        assertTrue(contrast(tileInk(bake(banner = wordmark)), bake(banner = wordmark).at(0.06f, 0.5f)) > 3)
        assertColor("white word", 0xFFFFFFFF, tileInk(bake(banner = stripe)))
    }

    /** The colour of the glyph: whatever differs most from the background around the middle. */
    private fun tileInk(tile: TileArt): Int {
        val back = tile.at(0.06f, 0.5f)
        return (0..200).map { tile.at(0.2f + it * 0.003f, 0.5f) }.maxBy { contrast(it, back).let { c -> if (c.isNaN()) 0.0 else c } }
    }

    @Test fun `an adaptive icon spreads its background and centres its glyph`() {
        val tile = bake(icon = adaptiveGlyph)
        assertColor("left", 0xFF1DB954, tile.at(0.03f, 0.5f))
        assertColor("right", 0xFF1DB954, tile.at(0.96f, 0.5f))
        val row = (0 until TileBaker.WIDTH).filter { abs(Color.green(tile.tile.asAndroidBitmap().getPixel(it, 80)) - 0x1A) < 12 }
        assertEquals("glyph is centred", TileBaker.WIDTH / 2f, (row.first() + row.last()) / 2f, 3f)
        val height = (0 until TileBaker.HEIGHT).filter { abs(Color.green(tile.tile.asAndroidBitmap().getPixel(170, it)) - 0x1A) < 12 }.let { it.last() - it.first() }
        assertTrue("glyph is $height px tall", height in 115..165)
        assertColor("full-bleed foreground reaches the sides", 0xFF20242C, bake(icon = adaptiveFullBleed).at(0.03f, 0.5f))
    }

    @Test fun `a square icon's plate runs out to the tile's edges without a seam`() {
        for ((icon, color) in listOf(plate to 0xFFE62117, square to 0xFF101418)) {
            val tile = bake(icon = icon)
            for (i in 2..98) for (y in listOf(0.06f, 0.94f)) {
                if (i in 12..88) assertColor("$i%", color, tile.at(i / 100f, y))
            }
        }
    }

    @Test fun `loose glyphs sit on a background they contrast with`() {
        for (icon in listOf(freeform, darkGlyph)) {
            val tile = bake(icon = icon)
            assertTrue(contrast(tile.at(0.06f, 0.5f), tile.at(0.5f, 0.72f)) > 2.5)
        }
    }

    // region Logos

    private val gradientBanner = drawable(640, 360) {
        drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 360f, 0xFF9146FF.toInt(), 0xFF5B1FC2.toInt(), Shader.TileMode.CLAMP) })
        word("twitch", 320f, 205f, 120f, 0xFFFFFFFF)
    }
    private val whiteBanner = drawable(320, 180) { drawColor(Color.WHITE); drawRoundRect(RectF(96f, 60f, 224f, 120f), 14f, 14f, flat(0xFFFF0033)); play(160f, 90f, 14f, 0xFFFFFFFF) }
    private val darkOnWhite = drawable(320, 180) { drawColor(Color.WHITE); word("tubi", 160f, 108f, 60f, 0xFF10131A) }
    private val photo = drawable(320, 180) { for (x in 0 until 320 step 8) drawRect(x.toFloat(), 0f, x + 8f, 180f, flat(0xFF000000 or (x * 73421L and 0xFFFFFF))) }

    @Test fun `a logo on a plain banner is lifted off it`() {
        for ((i, art) in listOf(banner, roundedBanner, gradientBanner, wordmark, stripe, square, adaptiveGradient, freeform).withIndex()) {
            val logo = LogoPainter.lift(art)
            assertNotNull("$i", logo)
            assertTrue(logo!!.width <= LogoPainter.WIDTH && logo.height <= LogoPainter.HEIGHT)
            val pixels = IntArray(logo.width * logo.height).also { logo.getPixels(it, 0, logo.width, 0, 0, logo.width, logo.height) }
            assertTrue("$i: its background is gone", pixels.count { Color.alpha(it) < 20 } > pixels.size * 0.004)
        }
        val fringe = LogoPainter.lift(banner)!!.let { logo -> (0 until logo.width).map { logo.getPixel(it, logo.height / 2) } }.filter { Color.alpha(it) > 128 }
        assertTrue("no rim of the old background", fringe.all { ColorUtils.calculateLuminance(it or (255 shl 24)) > 0.12 })
    }

    @Test fun `a logo that could not be read on a wallpaper stays on its icon`() {
        for (art in listOf(darkOnWhite, photo, darkGlyph, adaptiveGlyph)) assertNull(LogoPainter.lift(art))
    }

    @Test fun `a logo made for white keeps its white icon`() {
        for (tile in listOf(bake(banner = whiteBanner), bake(banner = darkOnWhite))) assertTrue(LogoPainter.belongsOnLight(tile.tile.asAndroidBitmap()))
        for (tile in listOf(bake(banner = banner), bake(banner = gradientBanner), bake(banner = stripe), bake(icon = adaptiveGlyph), bake(icon = square))) {
            assertFalse(LogoPainter.belongsOnLight(tile.tile.asAndroidBitmap()))
        }
    }

    @Test fun `logos stand on a wallpaper`() {
        val art = listOf(banner, roundedBanner, gradientBanner, wordmark, stripe, square, adaptiveGradient, freeform)
        val sheet = Bitmap.createBitmap(3 * 780, 3 * 320, Bitmap.Config.ARGB_8888)
        Canvas(sheet).apply {
            drawColor(0xFF5A6B80.toInt())
            art.forEachIndexed { i, it -> LogoPainter.lift(it)?.let { logo -> drawBitmap(logo, i % 3 * 780 + 390f - logo.width / 2, i / 3 * 320 + 160f - logo.height / 2, null) } }
        }
        val dir = File(System.getProperty("captures.dir") ?: "../captures").apply { mkdirs() }
        File(dir, "logos.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // endregion

    @Test fun `every kind of artwork makes a tile worth looking at`() {
        val tiles = listOf(
            bake(banner), bake(roundedBanner), bake(wordmark), bake(stripe),
            bake(icon = adaptiveGlyph), bake(icon = adaptiveGradient), bake(icon = adaptiveFullBleed), bake(icon = plate),
            bake(icon = square), bake(icon = freeform), bake(icon = darkGlyph), bake(icon = picture),
            bake(banner = plate), TileBaker.bake { IconPainter.paintLetter(it, "écran", "tv.ecran".hashCode(), resources.getFont(R.font.inter_variable)) }, TileBaker.bake { IconPainter.paintSettings(it) },
        )
        val sheet = Bitmap.createBitmap(4 * 440 + 40, (tiles.size + 3) / 4 * 290 + 40, Bitmap.Config.ARGB_8888)
        Canvas(sheet).apply {
            drawColor(0xFF3C4453.toInt())
            tiles.forEachIndexed { i, tile ->
                drawBitmap(tile.tile.asAndroidBitmap(), 40f + i % 4 * 440, 40f + i / 4 * 290, null)
                drawRect(40f + i % 4 * 440, 286f + i / 4 * 290, 240f + i % 4 * 440, 296f + i / 4 * 290, Paint().apply { color = tile.accent.toArgb() })
                drawRect(240f + i % 4 * 440, 286f + i / 4 * 290, 440f + i % 4 * 440, 296f + i / 4 * 290, Paint().apply { color = tile.accentDeep.toArgb() })
            }
        }
        val dir = File(System.getProperty("captures.dir") ?: "../captures").apply { mkdirs() }
        File(dir, "icons.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(tiles.all { it.accent.alpha == 1f })
    }

    /** The small square icon next to titles and names. It has to reach its corners, or a circle cut from it would show gaps. */
    @Test fun `every kind of icon fills a square`() {
        val icons = listOf(adaptiveGlyph, adaptiveGradient, adaptiveFullBleed, plate, square, freeform, darkGlyph, picture, banner, wordmark)
        val side = TileBaker.SIDE
        val sheet = Bitmap.createBitmap(icons.size * (side + 20) + 20, side + 40, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(0xFF3C4453.toInt()) }
        icons.forEachIndexed { i, icon ->
            val small = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            IconPainter.paintIcon(Canvas(small), side, icon)
            canvas.drawBitmap(small, 20f + i * (side + 20), 20f, null)
            for ((x, y) in listOf(0 to side / 2, side - 1 to side / 2, side / 2 to 0, side / 2 to side - 1)) {
                assertEquals("icon $i at $x, $y", 255, Color.alpha(small.getPixel(x, y)))
            }
        }
        val dir = File(System.getProperty("captures.dir") ?: "../captures").apply { mkdirs() }
        File(dir, "icons-square.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
