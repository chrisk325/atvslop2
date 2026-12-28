package dev.orchard.launcher.ui.overlay

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.model.ArtworkLoader
import dev.orchard.launcher.ui.shelf.LocalWallClock
import java.text.SimpleDateFormat
import java.time.LocalTime
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The canvas in points. Overlays lay out in points and convert only at the edges, where anchors arrive in px. */
internal val Canvas = Rect(0f, 0f, Tv.CanvasWidth, Tv.CanvasHeight)

internal operator fun Rect.times(factor: Float) = Rect(left * factor, top * factor, right * factor, bottom * factor)

internal fun Rect.scaledBy(factor: Float): Rect {
    val w = width * factor / 2
    val h = height * factor / 2
    return Rect(center.x - w, center.y - h, center.x + w, center.y + h)
}

/** Icons and folders are anchored at their resting size (HomeState.rectOf), but whatever opens something has focus. */
internal fun Rect.focused(): Rect = scaledBy(Tv.FocusScale)

/** 0 at [from], 1 at [to], clamped. */
internal fun ramp(value: Float, from: Float, to: Float): Float = ((value - from) / (to - from)).coerceIn(0f, 1f)

internal fun mix(from: Float, to: Float, amount: Float): Float = from + (to - from) * amount

/** Fixed place on the canvas, in points. */
internal fun Modifier.at(rect: Rect): Modifier = offset(rect.left.dp, rect.top.dp).size(rect.width.dp, rect.height.dp)

/**
 * A pane that morphs between shapes. Its rectangle (in points) is read while laying out, so a frame re-measures this
 * one node and nothing else: content inside must have a size of its own. Scaling a layer instead would distort the
 * corners and the light on the rim.
 */
internal fun Modifier.morphingPane(rect: () -> Rect): Modifier = this
    .offset { rect().let { IntOffset((it.left * density).roundToInt(), (it.top * density).roundToInt()) } }
    .layout { measurable, _ ->
        val r = rect()
        val placeable = measurable.measure(Constraints.fixed((r.width * density).roundToInt(), (r.height * density).roundToInt()))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

/** [image] as a rounded rectangle filling the element: a single textured quad, no clip. */
internal class RoundedImage(private val image: ImageBitmap) {
    private val brush = ShaderBrush(ImageShader(image))

    fun DrawScope.draw(radius: Float, alpha: Float = 1f, target: Size = size) {
        val sx = target.width / image.width
        val sy = target.height / image.height
        scale(sx, sy, Offset.Zero) {
            drawRoundRect(brush, size = Size(image.width.toFloat(), image.height.toFloat()), cornerRadius = CornerRadius(radius / sx, radius / sy), alpha = alpha)
        }
    }
}

/** Artwork at [size] px: at once when it is in memory, otherwise as soon as it is decoded. */
@Composable
internal fun rememberThumbnail(artwork: ArtworkLoader, uri: String?, size: IntSize): ImageBitmap? {
    var image by remember(uri, size) { mutableStateOf(uri?.let { artwork.cachedThumbnail(it, size.width, size.height) }) }
    LaunchedEffect(uri, size) { if (image == null && uri != null) image = artwork.thumbnail(uri, size.width, size.height) }
    return image
}

/** The current time, renewed on every full minute. */
@Composable
internal fun rememberMinute(): State<LocalTime> {
    val clock = LocalWallClock.current
    return produceState(clock.now(), clock) {
        while (true) {
            delay(max(500L, 60_000L - System.currentTimeMillis() % 60_000L))
            value = clock.now()
        }
    }
}

internal fun dateText(): String = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date())

/** The light on a focused tile of [size], as FocusTile paints it once the tile has come to rest. */
internal class Gloss(private val size: Size) {
    private val brush = ShaderBrush(
        RadialGradientShader(
            Offset(size.width / 2, size.height * -0.12f), size.width * 0.62f,
            listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.10f), Color.Transparent), listOf(0f, 0.5f, 1f),
        )
    )

    fun DrawScope.draw(radius: Float, alpha: Float = 1f) = drawRoundRect(brush, size = this@Gloss.size, cornerRadius = CornerRadius(radius), alpha = alpha)
}
