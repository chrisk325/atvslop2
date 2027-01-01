package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.fastForEach
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.canvasSize
import dev.orchard.launcher.design.drawBlurred
import dev.orchard.launcher.ui.shelf.Backcloth

/** How much of the blurred picture has replaced the sharp one. Two full screens on top of each other are dear, so it is brief. */
internal fun veilOf(sheet: Float): Float {
    val t = ((sheet - 0.04f) / 0.6f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** The wallpaper, or the artwork of the title in focus, and its blurred self behind the sheet. Bottom layer of Prism. */
@Composable
internal fun PrismBackdrop(prism: PrismState) {
    // Its own layer, so a dissolve re-records these few quads and nothing else.
    Spacer(Modifier.fillMaxSize().graphicsLayer {}.drawBehind {
        val veil = veilOf(prism.sheet.value)
        if (veil < 1f) {
            Backcloth.shadePrism(prism.titled.value.coerceIn(0f, 1f))
            prism.stage.layers.fastForEach { layer ->
                scale(1f + DRIFT * (1f - layer.drift.value)) { with(Backcloth) { draw(layer.art.sharp, layer.alpha.value) } }
            }
        }
        if (veil > 0f) {
            Backcloth.dim(PAGE_LIGHT)
            prism.stage.layers.fastForEach { with(Backcloth) { draw(it.art.light, it.alpha.value * veil) } }
        }
    })
}

private const val DRIFT = 0.05f

/** How much of the wallpaper's light is left behind the page of apps. */
private const val PAGE_LIGHT = 0.86f

/** What Prism's glass sees. It only changes when the background does, so glass is not drawn again for anything else. */
@Stable
internal class PrismGlass(private val prism: PrismState, private val sheet: Boolean) : GlassSource {
    private val light get() = if (sheet) 0.8f else 0.92f

    override fun DrawScope.drawScene() {
        drawRect(TvColors.Panel, size = canvasSize())
        prism.stage.layers.fastForEach { drawBlurred(it.art.blurred, it.alpha.value) }
        drawRect(Color.Black, size = canvasSize(), alpha = 1f - light)
    }

    override fun eachPicture(draw: (ImageBitmap, Float, Float) -> Unit): Boolean {
        val layers = prism.stage.layers
        if (layers.isEmpty()) return false
        layers.fastForEach { draw(it.art.blurred, it.alpha.value, light) }
        return true
    }
}
