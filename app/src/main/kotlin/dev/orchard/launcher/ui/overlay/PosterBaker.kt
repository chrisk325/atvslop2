package dev.orchard.launcher.ui.overlay

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.orchard.launcher.design.toGpu
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.ArtworkLoader
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRowKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * Paints what an app would be showing: no launcher may photograph another app's screen, so the App Switcher's cards are
 * composed from the titles the app publishes, or from its icon. One bitmap per card, so a card is one textured quad.
 */
internal class PosterBaker(private val artwork: ArtworkLoader, private val font: Typeface) {

    suspend fun bake(app: AppInfo, content: ShelfContent?): ImageBitmap {
        val rows = content?.rows.orEmpty().filter { row -> row.items.any { it.artUri != null } }
        val row = rows.firstOrNull { it.kind == ShelfRowKind.ContinueWatching } ?: rows.firstOrNull()
        val hero = row?.items?.firstOrNull { it.artUri != null }
        val art = hero?.artUri?.let { artwork.thumbnail(it, WIDTH, HEIGHT) }
        if (hero == null || art == null) {
            val scene = artwork.appScene(app).sharp
            return paint { canvas -> icon(canvas, scene, app.art.tile) }
        }
        val others = row.items.filter { it.artUri != null && it != hero }.take(THUMBS)
        val thumbs = others.mapNotNull { artwork.thumbnail(it.artUri!!, THUMB_WIDTH, THUMB_HEIGHT) }
        return paint { canvas -> screen(canvas, art, hero, row.title, thumbs) }
    }

    private suspend fun paint(face: (Canvas) -> Unit): ImageBitmap = withContext(Dispatchers.Default) {
        Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).also { face(Canvas(it)) }.toGpu()
    }

    private fun icon(canvas: Canvas, scene: ImageBitmap, tile: ImageBitmap) {
        canvas.picture(scene, RectF(0f, 0f, W, H), 0f)
        val w = W * 0.4f
        val h = w * tile.height / tile.width
        canvas.picture(tile, RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), 0f)
    }

    private fun screen(canvas: Canvas, art: ImageBitmap, hero: ShelfItem, rowTitle: String, thumbs: List<ImageBitmap>) {
        canvas.picture(art, RectF(0f, 0f, W, H), 0f)
        canvas.drawRect(0f, 0f, W, H, Paint().apply {
            shader = LinearGradient(0f, 0f, W * 0.72f, 0f, 0xB8000000.toInt(), 0, Shader.TileMode.CLAMP)
        })
        canvas.drawRect(0f, H * 0.45f, W, H, Paint().apply {
            shader = LinearGradient(0f, H * 0.45f, 0f, H, 0, 0xD9000000.toInt(), Shader.TileMode.CLAMP)
        })
        val shelf = if (thumbs.isEmpty()) 0f else THUMB_HEIGHT + 62f
        var y = H - 64f - shelf

        // Resume button.
        val button = RectF(LEFT, y - 58, LEFT + 214, y)
        canvas.drawRoundRect(button, 29f, 29f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF7F7F8.toInt() })
        val label = text(25f, 600, 0xFF111114)
        val triangle = Path().apply { moveTo(LEFT + 44, y - 40); lineTo(LEFT + 62, y - 29); lineTo(LEFT + 44, y - 18); close() }
        canvas.drawPath(triangle, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111114.toInt() })
        canvas.drawText(if (hero.progress != null) "Resume" else "Play", LEFT + 80, y - 20, label)
        hero.progress?.let { progress ->
            val left = button.right + 28
            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF }
            canvas.drawRoundRect(RectF(left, y - 32, left + 150, y - 26), 3f, 3f, track)
            canvas.drawRoundRect(RectF(left, y - 32, left + 150 * progress, y - 26), 3f, 3f, track.apply { color = -1 })
            hero.remaining?.let { canvas.drawText(it, left + 172, y - 20, text(22f, 500, 0xCCFFFFFF)) }
        }
        y -= 58 + 28

        listOfNotNull(hero.metadata, hero.subtitle?.takeIf { it != hero.metadata }).forEach { line ->
            canvas.drawText(fit(line, text(23f, 500, 0xCCFFFFFF), W * 0.55f), LEFT, y, text(23f, 500, 0xCCFFFFFF))
            y -= 36
        }
        val title = text(66f, 700, 0xFFFFFFFF)
        while (title.measureText(hero.title) > W * 0.66f && title.textSize > 44f) title.textSize *= 0.94f
        canvas.drawText(fit(hero.title, title, W * 0.66f), LEFT, y - 6, title)

        if (thumbs.isNotEmpty()) {
            canvas.drawText(rowTitle, LEFT, H - 40 - THUMB_HEIGHT - 18, text(22f, 600, 0xE6FFFFFF))
            thumbs.forEachIndexed { i, image ->
                val x = LEFT + i * (THUMB_WIDTH + 20f)
                canvas.picture(image, RectF(x, H - 40 - THUMB_HEIGHT, x + THUMB_WIDTH, H - 40), 14f)
            }
        }
    }

    private fun fit(text: String, paint: TextPaint, width: Float) = TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString()

    private fun text(size: Float, weight: Int, color: Long) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = font
        fontVariationSettings = "'wght' $weight, 'opsz' ${if (size > 30) 32 else 18}"
        textSize = size
        letterSpacing = if (size > 30) -0.02f else -0.005f
        this.color = color.toInt()
    }

    /** Fills [bounds] with [image], cropping what does not fit. */
    private fun Canvas.picture(image: ImageBitmap, bounds: RectF, radius: Float) {
        val source = image.asAndroidBitmap()
        // Graphics-memory bitmaps cannot be drawn by the CPU.
        val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        val scale = max(bounds.width() / soft.width, bounds.height() / soft.height)
        val shader = BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(bounds.centerX() - soft.width * scale / 2, bounds.centerY() - soft.height * scale / 2)
            })
        }
        drawRoundRect(bounds, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
        if (soft !== source) soft.recycle()
    }

    companion object {
        const val WIDTH = 1100
        const val HEIGHT = 619
        private const val W = WIDTH.toFloat()
        private const val H = HEIGHT.toFloat()
        private const val LEFT = 60f
        private const val THUMBS = 4
        private const val THUMB_WIDTH = 224
        private const val THUMB_HEIGHT = 126
    }
}
