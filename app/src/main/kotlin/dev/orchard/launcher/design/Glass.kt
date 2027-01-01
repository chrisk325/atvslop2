package dev.orchard.launcher.design

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import dev.orchard.launcher.model.GlassQuality

/** What a pane of glass sees behind it: a blurred picture of the whole canvas. */
@Stable
interface GlassSource {
    /** Draws the blurred scene over the full canvas, at canvas coordinates. State read here re-draws the glass. */
    fun DrawScope.drawScene()

    /**
     * The same as pictures that each fill the canvas, bottom first, with how opaque and how bright (0..1) each is, for
     * glass that bends them. False, having drawn nothing, if the scene is made of anything else.
     */
    fun eachPicture(draw: (picture: ImageBitmap, alpha: Float, light: Float) -> Unit): Boolean = false
}

/** The blurred scene behind the current layer: the Home artwork, or the frozen screen under an overlay. */
val LocalGlassSource = compositionLocalOf<GlassSource> { SolidGlassSource(TvColors.Panel) }

class SolidGlassSource(private val color: Color) : GlassSource {
    override fun DrawScope.drawScene() = drawRect(color, size = canvasSize())
}

/** Stretches one [Blur]-baked image over the canvas. */
fun DrawScope.drawBlurred(image: ImageBitmap, alpha: Float = 1f) {
    val canvas = canvasSize()
    drawImage(
        image = image,
        dstSize = IntSize(canvas.width.toInt() + 1, canvas.height.toInt() + 1),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

/** The canvas in px, whatever the size of the element being drawn. */
fun DrawScope.canvasSize(): Size = Size(Tv.CanvasWidth.dp.toPx(), Tv.CanvasHeight.dp.toPx())

enum class GlassTier {
    Liquid,

    /** Bends light like [Liquid], on any Android since 10 and for next to nothing: see [FluidLens]. */
    Fluid,
    Frosted, Reduced,
}

val LocalGlassTier = staticCompositionLocalOf { GlassTier.Frosted }

fun GlassQuality.resolve(sdk: Int = Build.VERSION.SDK_INT, lowRam: Boolean): GlassTier = when (this) {
    GlassQuality.Liquid, GlassQuality.Auto -> when {
        sdk < Build.VERSION_CODES.TIRAMISU -> GlassTier.Frosted
        this == GlassQuality.Auto && lowRam -> GlassTier.Frosted
        else -> GlassTier.Liquid
    }
    GlassQuality.Frosted -> GlassTier.Frosted
    GlassQuality.Reduced -> GlassTier.Reduced
}

/** In Prism, whose glass needs no shader programs and therefore never has to step down. */
fun GlassQuality.inPrism(): GlassTier = when (this) {
    GlassQuality.Reduced -> GlassTier.Reduced
    GlassQuality.Frosted -> GlassTier.Frosted
    GlassQuality.Auto, GlassQuality.Liquid -> GlassTier.Fluid
}

/** Feeds a [GlassSource] to Kyant0's Backdrop. */
@Stable
private class SourceBackdrop(val source: GlassSource, val origin: () -> Offset) : Backdrop {
    override val isCoordinatesDependent: Boolean get() = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        val o = origin()
        translate(-o.x, -o.y) { with(source) { drawScene() } }
    }
}

/**
 * A pane of tvOS 26 glass: blurred scene, tint, bent light at the rim. Also clips content to [radius].
 *
 * [origin] is the pane's top-left on the canvas in px and is read while drawing, so a moving pane (the Dock scrolling
 * away) keeps sampling the right spot without recomposing: read the same animated value there that moves the pane.
 */
@Composable
fun Modifier.glass(
    radius: Dp,
    origin: () -> Offset,
    tint: Color = GlassTint.Regular,
    source: GlassSource = LocalGlassSource.current,
    tier: GlassTier = LocalGlassTier.current,
    /** How deep light bends at the edge; larger panes want more. */
    refraction: Dp = 22.dp,
): Modifier {
    val shape = remember(radius) { RoundedCornerShape(radius) }
    val currentOrigin = rememberUpdatedState(origin)
    return when (tier) {
        GlassTier.Liquid -> {
            val backdrop = remember(source) { SourceBackdrop(source) { currentOrigin.value() } }
            this.drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = { lens(refractionHeight = refraction.toPx(), refractionAmount = refraction.toPx() * 2f, depthEffect = true) },
                highlight = { LiquidHighlight },
                shadow = null,
                onDrawSurface = { drawRect(tint) },
            )
        }
        GlassTier.Fluid -> {
            val lens = remember { FluidLens() }
            this.clip(shape).drawWithContent {
                val o = currentOrigin.value()
                val bent = with(lens) { draw(source, o, radius.toPx(), refraction.toPx() * 1.5f, refraction.toPx() * 2.6f) }
                if (!bent) translate(-o.x, -o.y) { with(source) { drawScene() } }
                drawRect(tint)
                drawFluidLight(radius.toPx())
                drawContent()
            }
        }
        GlassTier.Frosted -> this.clip(shape).drawWithContent {
            val o = currentOrigin.value()
            translate(-o.x, -o.y) { with(source) { drawScene() } }
            drawRect(tint)
            drawContent()
            drawRim(radius.toPx())
        }
        GlassTier.Reduced -> this.clip(shape).drawWithContent {
            drawRect(ReducedFill)
            drawRect(tint)
            drawContent()
            drawRim(radius.toPx())
        }
    }
}

object GlassTint {
    /** Dock, folders. */
    val Regular = Color(0x2BFFFFFF)

    /** Menus and Control Center, which carry text. */
    val Thick = Color(0x8C1E1E22)

    /** Controls sitting on another pane. */
    val Thin = Color(0x1AFFFFFF)
}

private val ReducedFill = Color(0xD9303036)
private val LiquidHighlight = Highlight(width = 1.2.dp, blurRadius = 0.6.dp, alpha = 0.9f, style = HighlightStyle.Default(angle = 60f, falloff = 1.4f))

/** Light catching the top-left and bottom-right edges. */
fun DrawScope.drawRim(radius: Float, width: Float = 1.6.dp.toPx(), alpha: Float = 1f) {
    val inset = width / 2
    drawRoundRect(
        brush = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.46f * alpha),
            0.32f to Color.White.copy(alpha = 0.10f * alpha),
            0.68f to Color.White.copy(alpha = 0.06f * alpha),
            1f to Color.White.copy(alpha = 0.30f * alpha),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
        topLeft = Offset(inset, inset),
        size = Size(size.width - width, size.height - width),
        cornerRadius = CornerRadius(radius - inset),
        style = Stroke(width),
    )
}
