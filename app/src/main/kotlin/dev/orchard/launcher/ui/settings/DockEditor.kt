package dev.orchard.launcher.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.AppTile
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.canvasSize
import dev.orchard.launcher.design.drawBlurred
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.UiSound
import kotlinx.coroutines.launch

/** An app in the preview, gliding to whichever slot it belongs in. */
@Stable
class DockIcon(val id: String, slot: Int) {
    val slot = Animatable(slot.toFloat())
    val shown = Animatable(0f)
}

/** The live Dock above the list of "Top Row Apps": move along it, pick an app up, carry it, put it down. */
@Stable
class DockEditor(private val launcher: LauncherState) : KeyTarget {
    val icons = mutableStateListOf<DockIcon>()

    /** The app focus is on, or null while the list below has it. */
    var focusedId by mutableStateOf<String?>(null)
        private set
    var lifted by mutableStateOf(false)
        private set
    var pressed by mutableStateOf(false)
        private set

    /** Sideways lean, in points, when there is no room for another app. */
    val shake = Animatable(0f)

    private val dock get() = launcher.layout.dock
    val focused: Boolean get() = focusedId != null

    fun reset() {
        focusedId = null
        lifted = false
        pressed = false
    }

    /** Moves focus up from the list, to the icon above it. */
    fun enter(): Boolean {
        focusedId = dock.lastOrNull() ?: return false
        return true
    }

    fun refuse() {
        launcher.scope.launch { shake.animateTo(0f, Motion.tilt(), initialVelocity = 520f) }
    }

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        val id = focusedId ?: return false
        if (phase == KeyPhase.Release) pressed = false
        return when {
            isMove(key, phase) -> when (key) {
                TvKey.Left -> step(id, -1)
                TvKey.Right -> step(id, 1)
                TvKey.Down -> {
                    if (lifted) lifted = false else reset()
                    true
                }
                else -> false
            }
            key == TvKey.Select -> {
                if (phase == KeyPhase.Press) pressed = true
                if (phase == KeyPhase.Click) {
                    lifted = !lifted
                    launcher.services.system.playSound(UiSound.Select)
                }
                true
            }
            key == TvKey.Back && lifted -> {
                if (phase == KeyPhase.Click) lifted = false
                true
            }
            else -> false
        }
    }

    private fun step(id: String, by: Int): Boolean {
        if (!lifted) {
            focusedId = dock.getOrNull(dock.indexOf(id) + by) ?: return false
            return true
        }
        if (launcher.layout.moveInDock(id, by) === launcher.layout) return false
        launcher.services.layout.update { it.moveInDock(id, by) }
        return true
    }

    /** Sends every icon to its slot; new ones grow in and removed ones shrink away. */
    internal fun arrange(ids: List<String>) {
        val scope = launcher.scope
        val first = icons.isEmpty()
        ids.forEachIndexed { slot, id ->
            val icon = icons.firstOrNull { it.id == id } ?: DockIcon(id, slot).also { icons += it }
            scope.launch { icon.slot.animateTo(slot.toFloat(), Motion.reflow()) }
            scope.launch { if (first) icon.shown.snapTo(1f) else icon.shown.animateTo(1f, Motion.focusIn()) }
        }
        icons.filter { it.id !in ids }.forEach { icon ->
            scope.launch {
                icon.shown.animateTo(0f, Motion.panelOut())
                if (icon.id !in launcher.layout.dock) icons -= icon
            }
        }
        if (focusedId != null && focusedId !in ids) reset()
    }
}

/** Slot sizes for a Dock of [capacity] apps that is always as wide as this page likes it. */
private class DockMetrics(capacity: Int) {
    val gap = 26f
    val padding = 28f
    val iconWidth = (WIDTH - padding * 2 - gap * (capacity - 1)) / capacity
    val iconHeight = iconWidth / Tv.IconAspect
    val height = iconHeight + padding * 2
    val left = (Tv.CanvasWidth - WIDTH) / 2
    val top = 178f + (HEIGHT_AT_5 - height) / 2
    fun x(slot: Float) = left + padding + slot * (iconWidth + gap)
    val y = top + padding

    private companion object {
        const val WIDTH = 1160f
        const val HEIGHT_AT_5 = 176f
    }
}

/** The wallpaper behind the preview. Always the same object, because glass redraws for state read in here but not for a new source. */
@Stable
private class PreviewScene : GlassSource {
    var picture by mutableStateOf<ImageBitmap?>(null)
    val reveal = Animatable(0f)

    override fun DrawScope.drawScene() {
        drawRect(TvColors.Panel, size = canvasSize())
        picture?.let { drawBlurred(it, reveal.value) }
    }
}

@Composable
fun DockPreview(launcher: LauncherState, editor: DockEditor) {
    val capacity = launcher.dockCapacity
    val metrics = remember(capacity) { DockMetrics(capacity) }
    val dock = launcher.layout.dock
    LaunchedEffect(dock) { editor.arrange(dock) }
    val behind = remember { PreviewScene() }
    val wallpaper = rememberWallpaper(launcher, launcher.settings.wallpaper)
    LaunchedEffect(wallpaper) {
        behind.picture = wallpaper?.blurred ?: return@LaunchedEffect
        behind.reveal.animateTo(1f, Motion.dissolve())
    }

    val density = LocalDensity.current.density
    Box(Modifier.fillMaxSize().graphicsLayer { translationX = editor.shake.value * density }) {
        Box(
            Modifier
                .offset(metrics.left.dp, metrics.top.dp)
                .size((Tv.CanvasWidth - metrics.left * 2).dp, metrics.height.dp)
                .glass(48.dp, origin = { Offset(metrics.left * density, metrics.top * density) }, source = behind)
                .drawBehind {
                    val icon = Size(metrics.iconWidth.dp.toPx(), metrics.iconHeight.dp.toPx())
                    for (slot in 0 until capacity) drawRoundRect(
                        TvColors.Fill,
                        topLeft = Offset((metrics.x(slot.toFloat()) - metrics.left).dp.toPx(), metrics.padding.dp.toPx()),
                        size = icon,
                        cornerRadius = CornerRadius(icon.height * Tv.IconCorner),
                    )
                }
        )
        editor.icons.forEach { icon ->
            key(icon.id) {
                val app = launcher.app(icon.id)
                val focused = editor.focusedId == icon.id
                if (app != null) AppTile(
                    art = app.art.tile,
                    label = null,
                    focused = focused,
                    width = metrics.iconWidth.dp,
                    height = metrics.iconHeight.dp,
                    pressed = focused && editor.pressed,
                    lifted = focused && editor.lifted,
                    modifier = Modifier
                        .zIndex(if (focused) 1f else 0f)
                        .graphicsLayer {
                            translationX = metrics.x(icon.slot.value) * density
                            translationY = metrics.y * density
                            val s = 0.6f + 0.4f * icon.shown.value
                            scaleX = s
                            scaleY = s
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            alpha = icon.shown.value.coerceIn(0f, 1f)
                        },
                )
            }
        }
    }
}
