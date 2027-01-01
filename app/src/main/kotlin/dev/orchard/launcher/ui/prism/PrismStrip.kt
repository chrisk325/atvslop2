package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.IconShape
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.TvLine
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.input.FocusHint
import dev.orchard.launcher.ui.overlay.drawTileShadow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Something that belongs on the strip. [slot] counts places from the left; the groups stand a little apart. */
@Immutable
internal data class StripSpec(val key: String, val label: String, val image: ImageBitmap?, val slot: Float, val kind: Kind) {
    enum class Kind { Pinned, Recent, AllApps }
}

@Stable
internal class StripTile(spec: StripSpec) {
    val key = spec.key
    var spec by mutableStateOf(spec)
    val slot = Moving(spec.slot)
    val presence = Moving(0f)
    val press = Moving(0f)
}

/**
 * The strip of apps at the top, as on a PlayStation: small cards in a line, and the one with focus grows out of it with
 * its name beside it.
 *
 * One number, [lens], says where along the line that is. The size and the place of every icon follow from it while
 * drawing, so running along the strip animates a single spring however many icons there are, and composes nothing.
 */
@Stable
internal class StripState(private val scope: CoroutineScope, private val hint: FocusHint) {
    val tiles = mutableStateListOf<StripTile>()
    val lens = Moving(0f)

    /** Follows [lens]; while the two are apart the ring spans both and the icons lean. */
    private val trail = Moving(0f)

    /** A swelling of the large icon on each step, which settles again. */
    private val bloom = Moving(0f)

    /** 1 while the strip has focus: the ring around the large icon. */
    val hover = Moving(0f)
    val arrival = Moving(0f)

    /** Leans against an edge focus cannot cross. */
    val nudge = Moving(0f)
    private val span = Moving(1f)
    private var specs: List<StripSpec> = emptyList()

    var index = 0
        private set
    val focused: StripSpec? get() = specs.getOrNull(index)

    fun arrange(next: List<StripSpec>) {
        val before = focused?.key
        val first = tiles.isEmpty()
        specs = next
        for (spec in next) {
            val tile = tiles.firstOrNull { it.key == spec.key } ?: StripTile(spec).also { tiles += it }
            tile.spec = spec
            if (tile.slot.targetValue != spec.slot) tile.slot.moveTo(spec.slot, Motion.reflow(), scope)
            if (tile.presence.targetValue != 1f) {
                if (first) tile.presence.snapTo(1f) else tile.presence.moveTo(1f, Motion.pop(), scope)
            }
        }
        for (tile in tiles.toList()) if (next.none { it.key == tile.key }) scope.launch {
            tile.presence.animateTo(0f, Motion.panelOut())
            if (specs.none { it.key == tile.key }) tiles -= tile
        }
        val slots = (next.lastOrNull()?.slot ?: 0f) + 1f
        if (first) span.snapTo(slots) else span.moveTo(slots, Motion.reflow(), scope)
        val at = next.indexOfFirst { it.key == before }
        index = if (at >= 0) at else index.coerceIn(0, (next.size - 1).coerceAtLeast(0))
        follow(snap = first)
    }

    fun focus(to: Int): Boolean {
        if (to !in specs.indices) {
            nudge.moveTo(0f, Motion.tilt(), scope, initialVelocity = hint.dx * 260f)
            return false
        }
        index = to
        follow(snap = false)
        return true
    }

    fun indexOf(key: String): Int = specs.indexOfFirst { it.key == key }

    /** The app at [step] places from the one with focus. */
    fun beside(step: Int): StripSpec? = specs.getOrNull(index + step)

    private fun follow(snap: Boolean) {
        val to = focused?.slot ?: return
        if (snap) {
            lens.snapTo(to)
            trail.snapTo(to)
        } else if (lens.targetValue != to) {
            lens.moveTo(to, Motion.lead(), scope)
            trail.moveTo(to, Motion.trail(), scope)
            bloom.moveTo(0f, Motion.jelly(), scope, initialVelocity = 0.7f)
        }
    }

    fun hover(on: Boolean) {
        val to = if (on) 1f else 0f
        if (hover.targetValue != to) hover.moveTo(to, if (on) Motion.focusIn() else Motion.focusOut(), scope)
    }

    fun press(on: Boolean) {
        for (tile in tiles) {
            val to = if (on && tile.key == focused?.key) 1f else 0f
            if (tile.press.targetValue != to) tile.press.moveTo(to, if (on) Motion.press() else Motion.release(), scope)
        }
    }

    // region Where everything is, in points

    private fun swell(away: Float): Float = if (abs(away) >= 1f) 0f else SWELL * (1f + cos(PI.toFloat() * away)) / 2f

    /** The room the large icon takes up left of a point [away] slots from it: the integral of [swell]. */
    private fun room(away: Float): Float {
        val u = away.coerceIn(-1f, 1f)
        return SWELL * (u + sin(PI.toFloat() * u) / PI.toFloat()) / 2f
    }

    private fun along(slot: Float): Float = (slot + 0.5f) * PITCH + PrismMetrics.STRIP_ICON * (room(slot - lens.value) - room(-0.5f - lens.value))

    /** A strip longer than the screen moves along, keeping the large icon and its name in view. */
    private fun shift(): Float {
        val most = (along(span.value - 0.5f) - PrismMetrics.VIEW).coerceAtLeast(0f)
        return (along(lens.value) - PrismMetrics.VIEW * 0.6f).coerceIn(0f, most)
    }

    fun centre(slot: Float): Float = PrismMetrics.EDGE - LEAD + along(slot) - shift()
    fun width(slot: Float): Float = PrismMetrics.STRIP_ICON * (1f + swell(slot - lens.value)) * (1f + bloom.value * light(slot))

    /** How far icons lean into the direction of travel, in degrees. */
    fun lean(slot: Float): Float = ((lens.value - trail.value) * 15f).coerceIn(-11f, 11f) * light(slot)

    /** The ring, from where its back still is to where its front is already. */
    fun ring(press: Float): Rect {
        fun edges(at: Float): Pair<Float, Float> = (centre(at) to width(at) * (1f - 0.07f * press) / 2f).let { (c, half) -> c - half to c + half }
        val (l1, r1) = edges(lens.value)
        // Never far behind: a ring that has left its icon looks lost.
        val (l2, r2) = edges(lens.value + (trail.value - lens.value).coerceIn(-0.16f, 0.16f))
        val height = width(lens.value) * (1f - 0.07f * press) / IconShape.Plate.aspect
        val top = PrismMetrics.STRIP_TOP + width(lens.value) * 0.02f * press
        return Rect(minOf(l1, l2), top, maxOf(r1, r2), top + height)
    }
    val pressed: Float get() = tiles.firstOrNull { it.key == focused?.key }?.press?.value ?: 0f

    /** How much of the focus an icon has, 0..1. It hands over from one to the next as the lens passes. */
    fun light(slot: Float): Float = (1f - abs(slot - lens.value) * 1.8f).coerceIn(0f, 1f)

    /** The icon [key] as large as it is on screen, or null if it is not there. */
    fun rectOf(key: String): Rect? {
        val tile = tiles.firstOrNull { it.key == key && it.presence.targetValue > 0f } ?: return null
        val w = width(tile.slot.value)
        return Rect(Offset(centre(tile.slot.value) - w / 2f, PrismMetrics.STRIP_TOP), Size(w, w / IconShape.Plate.aspect))
    }

    // endregion

    companion object {
        const val GROUP_GAP = 0.24f
        private const val PITCH = PrismMetrics.STRIP_ICON + 18f
        private const val SWELL = PrismMetrics.STRIP_FOCUSED / PrismMetrics.STRIP_ICON - 1f

        /** Lines the first icon up with the margin. */
        private const val LEAD = 6f
    }
}

private val StripRest = Size(PrismMetrics.STRIP_FOCUSED, PrismMetrics.STRIP_FOCUSED / IconShape.Plate.aspect)

/** Icons are laid out at this size and only ever scaled. */
private const val FACE = 320f
private const val FACE_HEIGHT = 180f

@Composable
internal fun PrismStrip(prism: PrismState) {
    val strip = prism.strip
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val gone = (prism.scroll.value / 120f).coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = (1f - gone) * strip.arrival.value.coerceIn(0f, 1f)
            translationY = -prism.scroll.value * 0.8f * density
            translationX = (strip.nudge.value + (1f - strip.arrival.value) * 160f) * density
        }
    ) {
        strip.tiles.forEach { tile -> key(tile) { StripIcon(prism, tile) } }
        Spacer(Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = strip.hover.value.coerceIn(0f, 1f)
        }.drawBehind {
            val r = strip.ring(strip.pressed)
            drawRing(Offset(r.left * density, r.top * density), Size(r.width * density, r.height * density), StripRest * density, r.height * IconShape.Plate.corner * density, prism.accentColor(), 1f)
        })
    }
}

@Composable
private fun StripIcon(prism: PrismState, tile: StripTile) {
    val strip = prism.strip
    val spec = tile.spec
    Box(
        Modifier
            .size(FACE.dp, FACE_HEIGHT.dp)
            .graphicsLayer {
                val slot = tile.slot.value
                val s = strip.width(slot) / FACE * (1f - 0.07f * tile.press.value) * (0.5f + 0.5f * tile.presence.value)
                transformOrigin = TransformOrigin(0.5f, 0f)
                scaleX = s
                scaleY = s
                translationX = (strip.centre(slot) - FACE / 2f) * density
                translationY = (PrismMetrics.STRIP_TOP + strip.width(slot) * 0.02f * tile.press.value) * density
                cameraDistance = 16f
                rotationY = strip.lean(slot)
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = tile.presence.value.coerceIn(0f, 1f) * (0.8f + 0.2f * strip.light(slot))
            }
            .semantics { contentDescription = spec.label }
    ) {
        val corner = FACE_HEIGHT * IconShape.Plate.corner
        Spacer(Modifier.matchParentSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = 0.3f + 0.2f * strip.light(tile.slot.value)
            translationY = 8f * density
        }.drawBehind { drawTileShadow(corner.dp.toPx()) })
        Spacer(Modifier.matchParentSize().graphicsLayer {}.drawBehind {
            if (spec.kind == StripSpec.Kind.AllApps) drawLibrary(corner.dp.toPx()) else spec.image?.let { drawTile(it) }
        })
    }
    // The name stands to the right of the large icon, below its small neighbours.
    Box(Modifier.graphicsLayer {
        val slot = tile.slot.value
        val here = ((strip.light(slot) - 0.45f) / 0.55f).coerceIn(0f, 1f) * tile.presence.value.coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = here
        val s = 0.86f + 0.14f * here
        scaleX = s
        scaleY = s
        transformOrigin = TransformOrigin(0f, 0.5f)
        translationX = (strip.centre(slot) + strip.width(slot) / 2f + 26f - (1f - here) * 46f) * density
        translationY = (PrismMetrics.STRIP_TOP + PrismMetrics.STRIP_ICON / IconShape.Plate.aspect + 12f) * density
    }) { TvLine(spec.label, NameStyle, 700f) }
}

/** The way to all apps: a dark tile with a few books on a shelf would say "library"; four squares say it faster. */
private fun DrawScope.drawLibrary(corner: Float) {
    drawRoundRect(Color(0xCC20242E), cornerRadius = CornerRadius(corner))
    val side = size.height * 0.22f
    val gap = size.height * 0.07f
    val from = Offset((size.width - 2 * side - gap) / 2, (size.height - 2 * side - gap) / 2)
    for (row in 0..1) for (column in 0..1) drawRoundRect(
        Color.White, from + Offset(column * (side + gap), row * (side + gap)), Size(side, side), CornerRadius(side * 0.24f), alpha = if (row == 1 && column == 1) 0.45f else 1f,
    )
}

private val NameStyle = TvType.Headline.copy(fontWeight = FontWeight.SemiBold)
