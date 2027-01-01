package dev.orchard.launcher.ui.shelf

import android.graphics.Paint
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.util.fastForEach
import dev.orchard.launcher.LauncherState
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
            Backcloth.shade(launcher.shelf.titlesShade.value, launcher.home.immersion.value)
            stage.layers.fastForEach { layer ->
                scale(1f + DRIFT * (1f - layer.drift.value)) { with(Backcloth) { draw(layer.art.sharp, layer.alpha.value) } }
            }
        }
        if (veil > 0f) {
            Backcloth.dim()
            stage.layers.fastForEach { with(Backcloth) { draw(it.art.behindApps, it.alpha.value * veil) } }
        }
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
            Backcloth.shade(launcher.shelf.titlesShade.value, if (fixed != null) 0f else launcher.home.immersion.value)
            stage.layers.fastForEach { with(Backcloth) { draw(it.art.blurred, it.alpha.value) } }
        }
        if (veil > 0f) {
            Backcloth.dim()
            stage.layers.fastForEach { with(Backcloth) { draw(it.art.blurred, it.alpha.value * veil) } }
        }
    }
}

/** How much larger than the screen artwork arrives. */
private const val DRIFT = 0.045f

/**
 * Draws a picture over the whole screen together with the shade that keeps text on it legible. The shade is in the
 * colours of a mesh the picture is stretched over, so the GPU paints every pixel of the screen once, however many
 * gradients there are; laid on top of the picture they would each cost as much as the picture itself.
 *
 * Main thread only: [shade] or [dim] first, then [draw].
 */
internal object Backcloth {
    private const val COLUMNS = 16
    private const val ROWS = 27
    private const val POINTS = (COLUMNS + 1) * (ROWS + 1)

    /** Behind the grid the blurred artwork is a little darker, so icons and their names stand out. */
    private const val DIMMED = 0.74f

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val places = FloatArray(POINTS * 2)
    private val colors = IntArray(POINTS)

    /** How much of the picture's light is left at each point. */
    private val light = FloatArray(POINTS)
    private var laidOut = Size.Unspecified

    /** Under the clock and the Dock. */
    private val plain = light { x, y ->
        shadow(y, 0f, 0.17f, from = 0.30f, to = 0f) * shadow(y, 0.30f, 0.90f, from = 0f, to = 0.30f)
    }

    /** Also under a row of titles above the Dock. */
    private val titles = light { x, y ->
        shadow(y, 0f, 0.17f, from = 0.36f, to = 0f) * shadow(x, 0f, 0.42f, from = 0.28f, to = 0f) *
            shadow(y, 0.20f, 0.56f, from = 0f, to = 0.34f) *
            if (y < 0.58f) shadow(y, 0.42f, 0.56f, from = 0f, to = 0.26f) else shadow(y, 0.60f, 0.72f, from = 0.26f, to = 0f)
    }

    /** Under the title at the left and the row at the bottom of the screen. */
    private val hero = light { x, y ->
        shadow(y, 0f, 0.17f, from = 0.36f, to = 0f) * shadow(x, 0f, 0.74f, from = 0.68f, to = 0f) * shadow(y, 0.40f, 0.94f, from = 0f, to = 0.74f)
    }

    private inline fun light(at: (x: Float, y: Float) -> Float) = FloatArray(POINTS) { i -> at((i % (COLUMNS + 1)) / COLUMNS.toFloat(), (i / (COLUMNS + 1)) / ROWS.toFloat()) }

    /** The light left by a shade that goes from [from] at [start] to [to] at [end]. Eased: where a linear one begins, a line shows. */
    private fun shadow(at: Float, start: Float, end: Float, from: Float, to: Float): Float {
        val t = ((at - start) / (end - start)).coerceIn(0f, 1f)
        return 1f - (from + (to - from) * t * t * (3 - 2 * t))
    }

    /** For artwork behind the Dock: [titled] 0..1 with a row of titles above it, [open] 0..1 with those filling the screen. */
    fun shade(titled: Float, open: Float) {
        val hero = titled * open.coerceIn(0f, 1f)
        val row = titled - hero
        val none = 1f - titled
        for (i in light.indices) {
            light[i] = (1f - none * (1f - plain[i])) * (1f - row * (1f - titles[i])) * (1f - hero * (1f - this.hero[i]))
        }
    }

    /** Prism: under its top bar and Dock. */
    private val prismHome = light { x, y ->
        shadow(y, 0f, 0.36f, from = 0.62f, to = 0f) * shadow(x, 0f, 0.62f, from = 0.62f, to = 0f) * shadow(y, 0.56f, 0.94f, from = 0f, to = 0.72f)
    }

    /** Prism: under what is said about a title at the left, and the feed below it. */
    private val prismTitle = light { x, y ->
        shadow(y, 0f, 0.16f, from = 0.50f, to = 0f) * shadow(x, 0f, 0.66f, from = 0.74f, to = 0f) * shadow(y, 0.46f, 0.80f, from = 0f, to = 0.80f)
    }

    /** For Prism: [titled] 0..1 with a title in focus. */
    fun shadePrism(titled: Float) {
        for (i in light.indices) light[i] = prismHome[i] + (prismTitle[i] - prismHome[i]) * titled
    }

    /** For blurred artwork behind the grid. */
    fun dim(to: Float = DIMMED) = light.fill(to)

    fun DrawScope.draw(image: ImageBitmap, alpha: Float) {
        val shown = (alpha * 255 + 0.5f).toInt().coerceIn(0, 255)
        if (shown == 0) return
        layOut(canvasSize())
        for (i in colors.indices) {
            val level = (light[i] * 255 + 0.5f).toInt().coerceIn(0, 255)
            colors[i] = shown shl 24 or (level shl 16) or (level shl 8) or level
        }
        drawIntoCanvas { it.nativeCanvas.drawBitmapMesh(image.asAndroidBitmap(), COLUMNS, ROWS, places, 0, colors, 0, paint) }
    }

    private fun layOut(size: Size) {
        if (size == laidOut) return
        laidOut = size
        for (i in 0 until POINTS) {
            places[i * 2] = size.width * (i % (COLUMNS + 1)) / COLUMNS
            places[i * 2 + 1] = size.height * (i / (COLUMNS + 1)) / ROWS
        }
    }
}
