package dev.orchard.launcher.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.design.FocusTile
import dev.orchard.launcher.design.TileMotion
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.drawTile
import kotlin.math.PI
import kotlin.math.sin

/**
 * One icon or folder on Home. It exists for every tile of the layout, but only those near the screen are composed.
 * Changing [focused], [pressed] or [lifted] recomposes this tile alone; everything animated is read while drawing.
 */
@Stable
internal class HomeTile(val key: String, start: Offset, presence: Float) {
    var label by mutableStateOf("")
    var isFolder by mutableStateOf(false)

    /** Null for a folder until its picture is baked. */
    var image by mutableStateOf<ImageBitmap?>(null)

    var focused by mutableStateOf(false)
    var pressed by mutableStateOf(false)
    var lifted by mutableStateOf(false)

    /** Held over another tile. Its name would be too small to read. */
    var hovering by mutableStateOf(false)

    /** An app is hovering over this tile, about to share a folder with it. */
    var wrapped by mutableStateOf(false)

    /** Top left on the page, in points. */
    val position = Animatable(start, Offset.VectorConverter)

    /** Where [position] is heading. Known at once, while the animation itself starts with the next dispatch. */
    var target = start

    /** 0 = not there, 1 = there. */
    val presence = Animatable(presence)

    /** How far a folder has formed around this tile. */
    val wrap = Animatable(0f)

    /** How far this tile has shrunk to fit over another one. */
    val hover = Animatable(0f)
    val motion = TileMotion()

    /** Icons that [image] was baked from. */
    var baked: List<ImageBitmap>? = null

    /** Desynchronises neighbours' wobble. */
    val phase = (key.hashCode() and 0xFF) / 255f * 2f * PI.toFloat()
}

@Composable
internal fun HomeTile(home: HomeState, tile: HomeTile) {
    val icons = home.icons
    FocusTile(
        focused = tile.focused,
        width = icons.iconWidth.dp,
        height = icons.iconHeight.dp,
        modifier = Modifier
            .zIndex(if (tile.lifted) 3f else if (tile.focused) 2f else if (tile.wrapped) 1f else 0f)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                val at = tile.position.value
                translationX = at.x * density
                translationY = at.y * density
                val shown = tile.presence.value
                alpha = (shown * 1.5f).coerceIn(0f, 1f) * home.inPlace(tile)
                val s = (0.6f + 0.4f * shown) * (1f - 0.46f * tile.hover.value)
                scaleX = s
                scaleY = s
                wobble(home, tile)
            }
            .then(if (tile.wrapped) Modifier.wrap(tile) else Modifier),
        label = tile.label.takeIf { !tile.hovering },
        pressed = tile.pressed,
        lifted = tile.lifted,
        motion = tile.motion,
    ) {
        if (tile.isFolder) drawFolderGlass(tile.motion.focus.value, baked = tile.image != null)
        tile.image?.let { drawTile(it) }
    }
}

/** Edit mode's nervous icons. The amplitude is animated, so they start and settle without a jump. */
private fun GraphicsLayerScope.wobble(home: HomeState, tile: HomeTile) {
    val amount = home.wobble.value * (1f - tile.motion.lift.value.coerceIn(0f, 1f))
    if (amount <= 0f) return
    val turn = home.clock.floatValue * 2f * PI.toFloat()
    rotationZ = sin(turn * 3.4f + tile.phase) * 0.95f * amount
    translationX += sin(turn * 2.9f + tile.phase * 1.3f) * 1.1f * density * amount
    translationY += sin(turn * 3.1f + tile.phase * 0.7f) * 1.1f * density * amount
}

/** The folder that would form if the hovering app were dropped here; the tile itself moves into its first place. */
private fun Modifier.wrap(tile: HomeTile): Modifier = this
    .drawBehind {
        val grow = 0.94f + 0.14f * tile.wrap.value
        val pane = Size(size.width * grow, size.height * grow)
        val at = Offset((size.width - pane.width) / 2f, (size.height - pane.height) / 2f)
        drawRoundRect(
            Color.White, at, pane, CornerRadius(pane.height * Tv.IconCorner * 1.03f),
            alpha = 0.3f * tile.wrap.value.coerceIn(0f, 1f),
        )
    }
    .graphicsLayer {
        val w = if (tile.isFolder) 0f else tile.wrap.value
        scaleX = 1f - 0.58f * w
        scaleY = 1f - 0.58f * w
        translationX = -0.21f * size.width * w
        translationY = -0.17f * size.height * w
    }

/** Folder glass turns solid under focus, which also keeps the shadow below from showing through it. */
private fun DrawScope.drawFolderGlass(focus: Float, baked: Boolean) {
    val corner = CornerRadius(size.height * Tv.IconCorner * 1.03f)
    if (!baked) drawRoundRect(Color.White, cornerRadius = corner, alpha = 0.25f)
    val f = focus.coerceIn(0f, 1f)
    if (f > 0f) drawRoundRect(FolderFocused, cornerRadius = corner, alpha = 0.7f * f)
}

private val FolderFocused = Color(0xFFB9B9C0)
