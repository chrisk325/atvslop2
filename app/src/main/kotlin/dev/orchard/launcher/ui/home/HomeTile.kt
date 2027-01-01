package dev.orchard.launcher.ui.home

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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.FocusTile
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.MovingOffset
import dev.orchard.launcher.design.TileMotion
import dev.orchard.launcher.design.IconShape
import dev.orchard.launcher.design.drawTile
import kotlin.math.PI
import kotlin.math.sin

/**
 * One icon or folder on Home. It exists for every tile of the layout, but only those near the screen are composed.
 * Changing [focused], [pressed] or [lifted] composes nothing; everything animated is read while drawing.
 */
@Stable
internal class HomeTile(val key: String, start: Offset, presence: Float, size: Float) {
    var label by mutableStateOf("")
    var isFolder by mutableStateOf(false)

    /** Null for a folder until its picture is baked. */
    var image by mutableStateOf<ImageBitmap?>(null)

    /** A folder's previous picture, dissolving into [image] as [swap] goes from 0 to 1. */
    var outgoing by mutableStateOf<ImageBitmap?>(null)
    val swap = Moving(1f)

    var focused by mutableStateOf(false)
    var pressed by mutableStateOf(false)
    var lifted by mutableStateOf(false)

    /** Held over another tile. Its name would be too small to read. */
    var hovering by mutableStateOf(false)

    /** On its way to another row. It passes below the icons in between. */
    var crossing by mutableStateOf(false)

    /** On its way into a folder. */
    var leaving by mutableStateOf(false)

    /** An app is hovering over this tile, about to share a folder with it. */
    var wrapped by mutableStateOf(false)

    /** Top left on the page, in points. */
    val position = MovingOffset(start)

    /** Where [position] is heading. Known at once, while the animation itself starts with the next dispatch. */
    var target = start

    /** 0 = not there, 1 = there. */
    val presence = Moving(presence)

    /** How far a folder has formed around this tile: at 1 the folder is there, at 2 the tile is one of its icons. */
    val wrap = Moving(0f)

    /** 1 = as large as any tile. Smaller while hovering over another one, and in or out of a folder. */
    val size = Moving(size)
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
        focused = { tile.focused && !home.away },
        width = icons.iconWidth.dp,
        height = icons.iconHeight.dp,
        corner = (icons.iconHeight * icons.shape.corner).dp,
        modifier = Modifier
            .stacked { tile.depth }
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                val at = tile.position.value
                translationX = at.x * density
                translationY = at.y * density
                val shown = tile.presence.value
                alpha = (shown * 1.5f).coerceIn(0f, 1f) * home.inPlace(tile)
                val s = tile.size.value * if (tile.leaving) 1f else 0.6f + 0.4f * shown
                scaleX = s
                scaleY = s
                wobble(home, tile)
            }
            .then(if (tile.wrapped) Modifier.wrap(tile, icons.shape) else Modifier),
        label = tile.label.takeIf { !tile.hovering },
        pressed = { tile.pressed },
        lifted = { tile.lifted },
        motion = tile.motion,
    ) {
        if (tile.isFolder) drawFolder(tile, icons.shape) else tile.image?.let { drawTile(it) }
    }
}

/** Like `zIndex`, but a change neither composes nor measures anything. */
private fun Modifier.stacked(depth: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(0, 0, depth()) }
}

private val HomeTile.depth: Float
    get() = when {
        leaving -> 4f
        lifted -> 3f
        focused -> 2f
        wrapped -> 1f
        crossing -> -1f
        else -> 0f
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

/** What dropping the hovering app here would do: a folder forms around an app, a folder makes itself bigger. */
private fun Modifier.wrap(tile: HomeTile, shape: IconShape): Modifier = this
    .drawBehind {
        // Once the tile is on its way into a folder, that folder stands where the outline was.
        if (tile.isFolder || tile.leaving) return@drawBehind
        val w = tile.wrap.value.coerceIn(0f, 1f)
        val grow = 0.94f + (WRAP_SIZE - 0.94f) * w
        val pane = Size(size.width * grow, size.height * grow)
        val at = Offset((size.width - pane.width) / 2f, (size.height - pane.height) / 2f)
        drawRoundRect(
            Color.White, at, pane, CornerRadius(pane.height * shape.corner * FillCorner),
            alpha = FOLDER_FILL * w,
        )
    }
    .graphicsLayer {
        val w = tile.wrap.value
        val formed = w.coerceAtMost(1f)
        val tucked = (w - 1f).coerceAtLeast(0f)
        val s = if (tile.isFolder) 1f + (WRAP_SIZE - 1f) * formed else 1f - 0.58f * formed - (0.42f - FolderArt.SCALE) * tucked
        scaleX = s
        scaleY = s
        if (!tile.isFolder) {
            val first = FolderArt.of(shape).offset(0)
            translationX = (-0.21f * formed + (first.x + 0.21f) * tucked) * size.width
            translationY = (-0.17f * formed + (first.y + 0.17f) * tucked) * size.height
        }
    }

/** Folder glass turns solid under focus, which also keeps the shadow below from showing through it. */
private fun DrawScope.drawFolder(tile: HomeTile, shape: IconShape) {
    val corner = CornerRadius(size.height * shape.corner * FillCorner)
    val focus = tile.motion.focus.value.coerceIn(0f, 1f)
    if (focus > 0f) drawRoundRect(FolderFocused, cornerRadius = corner, alpha = 0.7f * focus)
    val shown = if (tile.image == null) 0f else tile.swap.value
    if (shown < 1f) {
        val outgoing = tile.outgoing
        if (outgoing != null) drawTile(outgoing, alpha = 1f - shown)
        else drawRoundRect(Color.White, cornerRadius = corner, alpha = FOLDER_FILL * (1f - shown))
    }
    tile.image?.let { drawTile(it, alpha = shown) }
}

/** Size of the outline a folder forms with, and of a folder about to take in one more app. */
internal const val WRAP_SIZE = 1.08f

/** Opacity of a folder's glass before its picture is there. */
private const val FOLDER_FILL = 0.25f

/** A plain round corner that lies just inside the baked continuous one. */
private const val FillCorner = 1.03f
private val FolderFocused = Color(0xFFB9B9C0)
