package dev.orchard.launcher.ui.shelf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastForEach
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.Blur
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.canvasSize

/** Full-screen artwork, sharp behind the Dock and dissolving to blur as the grid scrolls in. Bottom layer of Home. */
@Composable
fun ShelfBackground(launcher: LauncherState) {
    val stage = launcher.shelf.stage
    // Its own layer, so a dissolve re-records these few quads and nothing else on Home.
    Spacer(Modifier.fillMaxSize().graphicsLayer {}.drawBehind {
        val veil = launcher.home.veil
        if (veil < 1f) {
            stage.layers.fastForEach { layer ->
                scale(1f + DRIFT * (1f - layer.drift.value)) { drawFull(layer.art.sharp, layer.alpha.value) }
            }
            drawScrims(launcher)
        }
        if (veil > 0f) stage.layers.fastForEach { drawFull(it.art.behindApps, it.alpha.value * veil, Dimmed) }
    })
}

/**
 * The blurred counterpart of [ShelfBackground], for the glass above it. With a [fixed] veil it stands still while the
 * page scrolls, so glass that shows it need not be drawn again.
 */
@Stable
internal class ShelfGlass(private val launcher: LauncherState, private val stage: SceneStage, private val fixed: Float? = null) : GlassSource {
    override fun DrawScope.drawScene() {
        val veil = fixed ?: launcher.home.veil
        if (stage.layers.firstOrNull()?.let { it.alpha.value < 1f } != false) drawRect(TvColors.Panel, size = canvasSize())
        if (veil < 1f) {
            stage.layers.fastForEach { drawFull(it.art.blurred, it.alpha.value) }
            drawScrims(launcher, open = if (fixed != null) 0f else launcher.home.immersion.value.coerceIn(0f, 1f))
        }
        if (veil > 0f) stage.layers.fastForEach { drawFull(it.art.blurred, it.alpha.value * veil, Dimmed) }
    }
}

private fun DrawScope.drawFull(image: ImageBitmap, alpha: Float, filter: ColorFilter? = null) {
    val canvas = canvasSize()
    drawImage(
        image = image,
        dstSize = IntSize(canvas.width.toInt() + 1, canvas.height.toInt() + 1),
        alpha = alpha.coerceIn(0f, 1f),
        colorFilter = filter,
        filterQuality = FilterQuality.Low,
    )
}

private fun DrawScope.drawScrims(launcher: LauncherState, open: Float = launcher.home.immersion.value.coerceIn(0f, 1f)) {
    val titles = launcher.shelf.titlesShade.value
    if (titles < 1f) drawFull(Scrim.plain, 1f - titles)
    if (titles * (1f - open) > 0f) drawFull(Scrim.titles, titles * (1f - open))
    if (titles * open > 0f) drawFull(Scrim.hero, titles * open)
}

/** How much larger than the screen artwork arrives. */
private const val DRIFT = 0.045f

/** Behind the grid the blurred artwork is a little darker, so icons and their names stand out. */
private val Dimmed = ColorFilter.lighting(multiply = Color(0.74f, 0.74f, 0.74f), add = Color.Black)

/**
 * The shade that keeps text legible over any artwork. All of its gradients are baked into one small image, so on screen
 * it is a single quad however many gradients there are.
 */
private object Scrim {
    /** Under the clock and the Dock. */
    val plain: ImageBitmap by lazy {
        bake {
            vertical(0f, 0.17f, from = 0.30f, to = 0f)
            vertical(0.30f, 0.90f, from = 0f, to = 0.30f)
        }
    }

    /** Also under a row of titles above the Dock. */
    val titles: ImageBitmap by lazy {
        bake {
            vertical(0f, 0.17f, from = 0.36f, to = 0f)
            horizontal(0f, 0.42f, from = 0.28f, to = 0f)
            vertical(0.20f, 0.56f, from = 0f, to = 0.34f)
            vertical(0.42f, 0.56f, from = 0f, to = 0.26f, until = 0.60f, fade = 0.72f)
        }
    }

    /** Under the title at the left and the row at the bottom of the screen. */
    val hero: ImageBitmap by lazy {
        bake {
            vertical(0f, 0.17f, from = 0.36f, to = 0f)
            horizontal(0f, 0.74f, from = 0.68f, to = 0f)
            vertical(0.40f, 0.94f, from = 0f, to = 0.74f)
        }
    }

    private fun bake(paint: Canvas.() -> Unit): ImageBitmap {
        val bitmap = Bitmap.createBitmap(Blur.WIDTH, Blur.HEIGHT, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).paint()
        return bitmap.asImageBitmap().also { it.prepareToDraw() }
    }

    private fun Canvas.vertical(start: Float, end: Float, from: Float, to: Float) =
        drawRect(0f, 0f, width.toFloat(), height.toFloat(), eased(0f, start * height, 0f, end * height, from, to))

    /** A band that is darkest between [end] and [until] and gone at [fade]. */
    private fun Canvas.vertical(start: Float, end: Float, from: Float, to: Float, until: Float, fade: Float) {
        val middle = (end + until) / 2 * height
        drawRect(0f, 0f, width.toFloat(), middle, eased(0f, start * height, 0f, end * height, from, to))
        drawRect(0f, middle, width.toFloat(), height.toFloat(), eased(0f, until * height, 0f, fade * height, to, from))
    }

    private fun Canvas.horizontal(start: Float, end: Float, from: Float, to: Float) =
        drawRect(0f, 0f, width.toFloat(), height.toFloat(), eased(start * width, 0f, end * width, 0f, from, to))

    /** A smoothstep ramp: a plain linear one shows a visible line where it begins. */
    private fun eased(x0: Float, y0: Float, x1: Float, y1: Float, from: Float, to: Float): Paint {
        val stops = FloatArray(9) { it / 8f }
        val colors = IntArray(9) {
            val t = stops[it]
            val a = from + (to - from) * t * t * (3 - 2 * t)
            (a * 255).toInt() shl 24
        }
        return Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(x0, y0, x1, y1, colors, stops, Shader.TileMode.CLAMP) }
    }
}
