package dev.orchard.launcher.design

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.input.FocusHint
import dev.orchard.launcher.input.LocalFocusHint
import kotlinx.coroutines.CoroutineScope
import kotlin.math.PI
import kotlin.math.sin

/** User-tunable parts of the focus effect. */
class TileStyle(
    val tilt: Boolean = true,
    val scale: Float = Tv.FocusScale,
    /** Draws a ring of light around what has the focus, glowing in this colour; null = none. */
    val ring: (() -> Color)? = null,
    /** Light that slides across a focused tile. */
    val gloss: Boolean = true,
    /** Names stand below all tiles, not only the focused one. */
    val labels: Boolean = false,
)

val LocalTileStyle = staticCompositionLocalOf { TileStyle() }

/** The animated state of one focusable tile. Everything is read while drawing or placing layers, never in composition. */
@Stable
class TileMotion {
    /** 0 = resting, 1 = focused; may overshoot slightly. */
    val focus = Moving(0f)
    val press = Moving(0f)
    val lift = Moving(0f)
    val tiltX = Moving(0f)
    val tiltY = Moving(0f)

    /** The tile's name has been laid out. That happens with its first focus, or ahead of it. */
    var named by mutableStateOf(false)

    internal fun focus(on: Boolean, hint: FocusHint, tilts: Boolean, scope: CoroutineScope) {
        if (on) {
            named = true
            if (tilts && focus.value < 0.5f) {
                tiltY.snapTo(hint.dx * -9f)
                tiltX.snapTo(hint.dy * 7f)
                tiltY.moveTo(0f, Motion.tilt(), scope)
                tiltX.moveTo(0f, Motion.tilt(), scope)
            }
            focus.moveTo(1f, Motion.focusIn(), scope)
        } else {
            tiltY.moveTo(0f, Motion.focusOut(), scope)
            tiltX.moveTo(0f, Motion.focusOut(), scope)
            focus.moveTo(0f, Motion.focusOut(), scope)
        }
    }

    internal fun press(on: Boolean, scope: CoroutineScope) = press.moveTo(if (on) 1f else 0f, if (on) Motion.press() else Motion.release(), scope)

    internal fun lift(on: Boolean, scope: CoroutineScope) = lift.moveTo(if (on) 1f else 0f, Motion.focusIn(), scope)

    /** Focus cannot go where it was sent: the tile leans that way and springs back. */
    internal fun bump(hint: FocusHint, scope: CoroutineScope) {
        tiltY.moveTo(0f, Motion.tilt(), scope, initialVelocity = hint.dx * 95f)
        tiltX.moveTo(0f, Motion.tilt(), scope, initialVelocity = hint.dy * -75f)
    }
}

/** Sends a [TileMotion] wherever the tile's states say. Moving focus this way composes nothing. */
private data class FollowStates(
    val motion: TileMotion,
    val focused: () -> Boolean,
    val pressed: () -> Boolean,
    val lifted: () -> Boolean,
    val hint: FocusHint,
    val tilts: Boolean,
) : ModifierNodeElement<FollowStatesNode>() {
    override fun create() = FollowStatesNode(this)
    override fun update(node: FollowStatesNode) = node.take(this)
    override fun InspectorInfo.inspectableProperties() = Unit
}

private class FollowStatesNode(private var from: FollowStates) : Modifier.Node(), ObserverModifierNode {
    private var focused = false
    private var pressed = false
    private var lifted = false
    private var bumps = 0

    override fun onAttach() {
        focused = false
        pressed = false
        lifted = false
        bumps = from.hint.edgeBumps
        follow()
    }

    fun take(next: FollowStates) {
        val other = next.motion !== from.motion
        from = next
        if (other) onAttach() else follow()
    }

    override fun onObservedReadsChanged() = follow()

    private fun follow() {
        var focus = false
        var press = false
        var lift = false
        var bump = bumps
        observeReads {
            focus = from.focused()
            press = from.pressed()
            lift = from.lifted()
            if (focus) bump = from.hint.edgeBumps
        }
        val motion = from.motion
        val stays = focus && focused
        if (focus != focused || !focus && motion.focus.targetValue != 0f) motion.focus(focus, from.hint, from.tilts, coroutineScope)
        if (press != pressed || !press && motion.press.targetValue != 0f) motion.press(press, coroutineScope)
        if (lift != lifted || !lift && motion.lift.targetValue != 0f) motion.lift(lift, coroutineScope)
        if (stays && bump != bumps && from.tilts) motion.bump(from.hint, coroutineScope)
        focused = focus
        pressed = press
        lifted = lift
        bumps = from.hint.edgeBumps
    }
}

/**
 * The tvOS focus effect: the tile springs up, casts a shadow, tilts away from where focus came from and settles while
 * light slides across it. Its label fades in below. Layout size never changes, so neighbours never re-measure.
 *
 * [face] paints the tile's content at its layout size. It must bring its own rounded corners (see [TileBaker]).
 * [focused], [pressed] and [lifted] are read outside composition.
 */
@Composable
fun FocusTile(
    focused: () -> Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = height * Tv.IconCorner,
    label: String? = null,
    /** Spoken description when it differs from [label]. */
    description: String? = label,
    pressed: () -> Boolean = Never,
    /** Picked up in edit mode: bigger, with a deeper shadow. */
    lifted: () -> Boolean = Never,
    /** Seconds since edit mode began while icons wobble, else null. */
    jiggle: State<Float>? = null,
    /** Desynchronises neighbours' wobble. */
    jiggleSeed: Int = 0,
    focusScale: Float = LocalTileStyle.current.scale,
    motion: TileMotion = remember { TileMotion() },
    face: DrawScope.() -> Unit,
) {
    val hint = LocalFocusHint.current
    val style = LocalTileStyle.current

    fun scale(): Float = (1f + (focusScale - 1f) * motion.focus.value) * (1f - 0.07f * motion.press.value) * (1f + 0.07f * motion.lift.value)
    val seed = jiggleSeed * 1.7f

    Box(
        modifier
            .size(width, height)
            .then(FollowStates(motion, focused, pressed, lifted, hint, style.tilt))
            .semantics {
                if (description != null) contentDescription = description
                selected = focused()
            }
    ) {
        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val f = motion.focus.value.coerceIn(0f, 1f)
                    // Auto would render into a buffer the size of the tile and cut the shadow off at its edge.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = f * (0.42f - 0.16f * motion.press.value) + 0.2f * motion.lift.value
                    val s = scale()
                    scaleX = s
                    scaleY = s
                    translationY = (14f * f + 12f * motion.lift.value - 8f * motion.press.value) * density
                }
                .drawBehind {
                    val shadow = TileBaker.shadow(size.width.toInt(), size.height.toInt(), corner.toPx())
                    val pad = size.height * TileBaker.SHADOW_PAD
                    drawImage(
                        shadow,
                        dstOffset = IntOffset(-pad.toInt(), -pad.toInt()),
                        dstSize = IntSize((size.width + pad * 2).toInt(), (size.height + pad * 2).toInt()),
                        filterQuality = FilterQuality.Low,
                    )
                }
        )
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val s = scale()
                    scaleX = s
                    scaleY = s
                    cameraDistance = 14f
                    rotationX = motion.tiltX.value
                    rotationY = motion.tiltY.value
                    val t = jiggle?.value
                    if (t != null) {
                        val still = 1f - motion.lift.value
                        rotationZ = sin(t * 2f * PI.toFloat() * 3.4f + seed) * 0.95f * still
                        translationX = sin(t * 2f * PI.toFloat() * 2.9f + seed * 1.3f) * 1.1f * density * still
                        translationY = sin(t * 2f * PI.toFloat() * 3.1f + seed * 0.7f) * 1.1f * density * still
                    }
                }
                .drawBehind { face() }
        ) {
            // A layer of its own: the light moves with every frame, the face below it is painted once.
            if (style.gloss) Spacer(Modifier.matchParentSize().graphicsLayer {}.gloss(motion, corner))
            val ring = style.ring
            if (ring != null) Spacer(Modifier.matchParentSize().focusRing(corner, ring) { motion.focus.value.coerceIn(0f, 1f) })
        }
        if (label != null) {
            // Laid out only once it is needed, so tiles that never had the focus stay a single quad.
            if (style.labels) {
                TvLine(
                    text = label,
                    style = SmallLabelStyle,
                    width = width.value + 20f,
                    modifier = Modifier.align(Alignment.BottomCenter).offset(y = 50.dp).graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = 0.72f + 0.28f * motion.focus.value.coerceIn(0f, 1f)
                        translationY = (scale() - 1f) * height.toPx() * 0.5f
                    },
                )
            } else if (motion.named) {
                TvLine(
                    text = label,
                    style = LabelStyle,
                    width = width.value + LABEL_OVERHANG,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = 58.dp)
                        .graphicsLayer {
                            val f = motion.focus.value.coerceIn(0f, 1f)
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            alpha = f * f
                            translationY = (1f - f) * -14f * density + (scale() - focusScale) * size.height * 0.5f
                        },
                )
            }
        }
    }
}

/**
 * A white line around the element with a glow of [color] outside it. Painted once per colour; [shown] only changes how
 * opaque its layer is, so handing the ring from tile to tile re-records nothing.
 */
internal fun Modifier.focusRing(corner: Dp, color: () -> Color, shown: () -> Float): Modifier = this
    .graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        val here = shown()
        alpha = here
        // Closes in from a little outside.
        scaleX = 1f + 24.dp.toPx() * (1f - here) / size.width.coerceAtLeast(1f)
        scaleY = 1f + 24.dp.toPx() * (1f - here) / size.height.coerceAtLeast(1f)
    }
    .drawBehind {
        val glow = TileBaker.glow(size.width.toInt(), size.height.toInt(), corner.toPx())
        val pad = size.height * TileBaker.SHADOW_PAD
        drawImage(
            glow,
            dstOffset = IntOffset(-pad.toInt(), -pad.toInt()),
            dstSize = IntSize((size.width + pad * 2).toInt(), (size.height + pad * 2).toInt()),
            alpha = 0.9f, colorFilter = ColorFilter.tint(color()), filterQuality = FilterQuality.Low,
        )
        val line = 4.dp.toPx()
        val out = line / 2 + 4.dp.toPx()
        drawRoundRect(
            Color.White, Offset(-out, -out), Size(size.width + out * 2, size.height + out * 2), CornerRadius(corner.toPx() * 1.12f + out), style = Stroke(line),
        )
    }

/** The name under a focused tile, and how much wider than the tile it may be, in points. */
internal val LabelStyle = TvType.Body
internal const val LABEL_OVERHANG = 32f
private val SmallLabelStyle = TvType.Caption2

private val Never = { false }

/**
 * A light source above the tile whose reflection follows the tilt. It is one quad: a painted light, seen through a mask
 * in the shape of the tile.
 */
private fun Modifier.gloss(motion: TileMotion, corner: Dp): Modifier = drawWithCache {
    val mask = TileBaker.mask(size.width.toInt(), size.height.toInt(), corner.toPx() * 1.12f)
    val light = BitmapShader(TileBaker.light, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val place = Matrix()
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    val radius = size.width * 0.62f
    onDrawBehind {
        val f = motion.focus.value.coerceIn(0f, 1f)
        if (f < 0.01f) return@onDrawBehind
        val x = size.width * (0.5f - motion.tiltY.value * 0.085f)
        val y = size.height * (-0.12f + motion.tiltX.value * 0.07f)
        place.setScale(radius * 2f / TileBaker.light.width, radius * 2f / TileBaker.light.height)
        place.postTranslate(x - radius, y - radius)
        light.setLocalMatrix(place)
        paint.shader = light
        paint.alpha = (f * 255f).toInt()
        drawIntoCanvas { it.nativeCanvas.drawBitmap(mask, 0f, 0f, paint) }
    }
}

/** An app icon. */
@Composable
fun AppTile(
    art: ImageBitmap,
    label: String?,
    focused: Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = height * Tv.IconCorner,
    pressed: Boolean = false,
    lifted: Boolean = false,
    jiggle: State<Float>? = null,
    jiggleSeed: Int = 0,
    motion: TileMotion = remember { TileMotion() },
) {
    FocusTile(
        focused = { focused }, width = width, height = height, modifier = modifier, corner = corner, label = label, pressed = { pressed },
        lifted = { lifted }, jiggle = jiggle, jiggleSeed = jiggleSeed, motion = motion,
    ) { drawTile(art) }
}

/** Draws a baked bitmap over the full element. */
fun DrawScope.drawTile(image: ImageBitmap, alpha: Float = 1f) {
    drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = alpha, filterQuality = FilterQuality.Low)
}
