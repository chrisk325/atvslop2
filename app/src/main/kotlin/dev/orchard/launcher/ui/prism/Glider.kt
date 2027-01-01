package dev.orchard.launcher.ui.prism

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.MovingRect
import dev.orchard.launcher.design.TileBaker
import kotlinx.coroutines.CoroutineScope

/**
 * The one highlight of a group of options. It does not jump from the old one to the new one but flows there: its front
 * sets out first and its back follows, so it stretches on the way and draws itself together as it arrives.
 *
 * In points, in whatever coordinates the options are laid out in. Options ask [cover] how far it lies over them and
 * colour their text by that, so text turns as the highlight passes and nothing is composed for it.
 */
@Stable
internal class Glider {
    private val front = MovingRect(Rect.Zero)
    private val back = MovingRect(Rect.Zero)

    /** A swelling on each step, which settles again. */
    private val swell = Moving(0f)
    private var placed = false

    /** As large as it is once it has arrived. */
    val rest: Size get() = front.targetValue.size

    val rect: Rect get() {
        val a = front.value
        val b = back.value
        val all = Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
        val grow = swell.value * minOf(all.width, all.height)
        return Rect(all.left - grow, all.top - grow, all.right + grow, all.bottom + grow)
    }

    fun moveTo(to: Rect, scope: CoroutineScope, calm: Boolean = false) {
        if (!placed || calm) {
            placed = true
            front.snapTo(to)
            back.snapTo(to)
            return
        }
        if (front.targetValue == to) return
        front.moveTo(to, Motion.lead(), scope)
        back.moveTo(to, Motion.trail(), scope)
        swell.moveTo(0f, Motion.jelly(), scope, initialVelocity = 0.55f)
    }

    /** How much of [option] lies under the highlight, 0..1. */
    fun cover(option: Rect): Float {
        val r = rect
        val w = (minOf(r.right, option.right) - maxOf(r.left, option.left)).coerceAtLeast(0f)
        val h = (minOf(r.bottom, option.bottom) - maxOf(r.top, option.top)).coerceAtLeast(0f)
        return ((w * h / (option.width * option.height) - 0.2f) / 0.6f).coerceIn(0f, 1f)
    }
}

/** Draws [glider] as a white plate with a ring of light; [press] 0..1 pushes it in. */
internal fun DrawScope.drawGlide(glider: Glider, radius: Float, accent: Color, press: Float = 0f, alpha: Float = 1f) {
    val r = glider.rect
    if (r.isEmpty || alpha <= 0f) return
    val dip = press * 0.04f
    val at = Offset((r.left + r.width * dip).dp.toPx(), (r.top + r.height * dip).dp.toPx())
    val size = Size((r.width * (1 - 2 * dip)).dp.toPx(), (r.height * (1 - 2 * dip)).dp.toPx())
    drawRoundRect(Color(0xFFF7F7F8), at, size, CornerRadius(radius.dp.toPx()), alpha = alpha)
    drawRing(at, size, Size(glider.rest.width.dp.toPx(), glider.rest.height.dp.toPx()), radius.dp.toPx(), accent, alpha)
}

/**
 * A white line around a rectangle, with a glow outside of it. The glow is painted once, for the size at [rest], and only
 * stretched on the way there: painting one takes longer than a frame has time for.
 */
internal fun DrawScope.drawRing(at: Offset, size: Size, rest: Size, corner: Float, accent: Color, alpha: Float) {
    val w = rest.width.toInt().coerceAtLeast(1)
    val h = rest.height.toInt().coerceAtLeast(1)
    val pad = h * TileBaker.SHADOW_PAD
    drawImage(
        TileBaker.glow(w, h, corner),
        dstOffset = IntOffset((at.x - pad * size.width / w).toInt(), (at.y - pad * size.height / h).toInt()),
        dstSize = IntSize(((w + 2 * pad) * size.width / w).toInt(), ((h + 2 * pad) * size.height / h).toInt()),
        alpha = 0.9f * alpha, colorFilter = ColorFilter.tint(accent), filterQuality = FilterQuality.Low,
    )
    val line = 4.dp.toPx()
    val out = line / 2 + 4.dp.toPx()
    drawRoundRect(
        Color.White, Offset(at.x - out, at.y - out), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(corner * 1.12f + out),
        style = Stroke(line), alpha = alpha,
    )
}
