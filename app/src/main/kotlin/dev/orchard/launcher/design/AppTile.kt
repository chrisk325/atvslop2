package dev.orchard.launcher.design

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.input.LocalFocusHint
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** User-tunable parts of the focus effect. */
class TileStyle(val tilt: Boolean = true, val scale: Float = Tv.FocusScale)

val LocalTileStyle = staticCompositionLocalOf { TileStyle() }

/** The animated state of one focusable tile. Everything is read while drawing or placing layers, never in composition. */
@Stable
class TileMotion {
    /** 0 = resting, 1 = focused; may overshoot slightly. */
    val focus = Animatable(0f)
    val press = Animatable(0f)
    val lift = Animatable(0f)
    val tiltX = Animatable(0f)
    val tiltY = Animatable(0f)
}

/**
 * The tvOS focus effect: the tile springs up, casts a shadow, tilts away from where focus came from and settles while
 * light slides across it. Its label fades in below. Layout size never changes, so neighbours never re-measure.
 *
 * [face] paints the tile's content at its layout size. It must bring its own rounded corners (see [TileBaker]).
 */
@Composable
fun FocusTile(
    focused: Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = height * Tv.IconCorner,
    label: String? = null,
    /** Spoken description when it differs from [label]. */
    description: String? = label,
    labelStyle: TextStyle = TvType.Body,
    pressed: Boolean = false,
    /** Picked up in edit mode: bigger, with a deeper shadow. */
    lifted: Boolean = false,
    /** Seconds since edit mode began while icons wobble, else null. */
    jiggle: State<Float>? = null,
    /** Desynchronises neighbours' wobble. */
    jiggleSeed: Int = 0,
    focusScale: Float = LocalTileStyle.current.scale,
    motion: TileMotion = remember { TileMotion() },
    /** Drawn over the face inside the same tilted layer, e.g. a progress bar or badge. */
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    face: DrawScope.() -> Unit,
) {
    val hint = LocalFocusHint.current
    val style = LocalTileStyle.current

    LaunchedEffect(focused) {
        if (focused) {
            if (style.tilt && motion.focus.value < 0.5f) {
                motion.tiltY.snapTo(hint.dx * -9f)
                motion.tiltX.snapTo(hint.dy * 7f)
                launch { motion.tiltY.animateTo(0f, Motion.tilt()) }
                launch { motion.tiltX.animateTo(0f, Motion.tilt()) }
            }
            motion.focus.animateTo(1f, Motion.focusIn())
        } else {
            launch { motion.tiltY.animateTo(0f, Motion.focusOut()) }
            launch { motion.tiltX.animateTo(0f, Motion.focusOut()) }
            motion.focus.animateTo(0f, Motion.focusOut())
        }
    }
    LaunchedEffect(pressed) { motion.press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    LaunchedEffect(lifted) { motion.lift.animateTo(if (lifted) 1f else 0f, Motion.focusIn()) }
    if (focused && style.tilt) {
        val bumps = hint.edgeBumps
        val initial = remember { bumps }
        LaunchedEffect(bumps) {
            if (bumps == initial) return@LaunchedEffect
            launch { motion.tiltY.animateTo(0f, Motion.tilt(), initialVelocity = hint.dx * 95f) }
            launch { motion.tiltX.animateTo(0f, Motion.tilt(), initialVelocity = hint.dy * -75f) }
        }
    }

    fun scale(): Float = (1f + (focusScale - 1f) * motion.focus.value) * (1f - 0.07f * motion.press.value) * (1f + 0.07f * motion.lift.value)
    val seed = jiggleSeed * 1.7f

    Box(
        modifier
            .size(width, height)
            .semantics {
                if (description != null) contentDescription = description
                selected = focused
            }
    ) {
        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val f = motion.focus.value.coerceIn(0f, 1f)
                    // Auto would render into a buffer the size of the tile and cut the shadow off at its edge.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = f * (0.62f - 0.24f * motion.press.value) + 0.2f * motion.lift.value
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
                .drawBehind {
                    face()
                    drawGloss(motion, corner.toPx())
                }
        ) {
            overlay?.invoke(this)
        }
        if (label != null) {
            // Compose the text only once it has been needed, so resting tiles stay a single quad.
            var shown by remember { mutableStateOf(false) }
            if (focused) shown = true
            if (shown) {
                TvText(
                    text = label,
                    style = labelStyle,
                    align = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = 58.dp)
                        .requiredWidth(width + 32.dp)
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

/** A light source above the tile whose reflection follows the tilt. */
private fun DrawScope.drawGloss(motion: TileMotion, corner: Float) {
    val f = motion.focus.value.coerceIn(0f, 1f)
    if (f < 0.01f) return
    val center = Offset(
        size.width * (0.5f - motion.tiltY.value * 0.085f),
        size.height * (-0.12f + motion.tiltX.value * 0.07f),
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.34f),
            0.5f to Color.White.copy(alpha = 0.10f),
            1f to Color.Transparent,
            center = center,
            radius = size.width * 0.62f,
        ),
        cornerRadius = CornerRadius(corner * 1.12f),
        alpha = f,
    )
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
    pressed: Boolean = false,
    lifted: Boolean = false,
    jiggle: State<Float>? = null,
    jiggleSeed: Int = 0,
    motion: TileMotion = remember { TileMotion() },
) {
    FocusTile(
        focused = focused, width = width, height = height, modifier = modifier, label = label, pressed = pressed,
        lifted = lifted, jiggle = jiggle, jiggleSeed = jiggleSeed, motion = motion,
    ) { drawTile(art) }
}

/** Draws a baked bitmap over the full element. */
fun DrawScope.drawTile(image: ImageBitmap, alpha: Float = 1f) {
    drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = alpha, filterQuality = FilterQuality.Low)
}
