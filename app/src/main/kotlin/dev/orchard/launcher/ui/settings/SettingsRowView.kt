package dev.orchard.launcher.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.input.LocalFocusHint

private const val CORNER = 16f

/** One line of a list. Focus turns it white and lifts it slightly; everything animated is read while drawing. */
@Composable
fun SettingsRowView(row: SettingsRow, focused: Boolean, pressed: Boolean, width: Float, modifier: Modifier = Modifier) {
    val focus = remember { Animatable(if (focused) 1f else 0f) }
    val press = remember { Animatable(0f) }
    val check = remember { Animatable(if (row.checked == true) 1f else 0f) }
    val nudge = remember { Animatable(0f) }
    LaunchedEffect(focused) { focus.animateTo(if (focused) 1f else 0f, if (focused) Motion.focusIn() else Motion.focusOut()) }
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    LaunchedEffect(row.checked) { check.animateTo(if (row.checked == true) 1f else 0f, Motion.focusIn()) }
    if (focused) {
        val hint = LocalFocusHint.current
        val bumps = hint.edgeBumps
        val initial = remember { bumps }
        LaunchedEffect(bumps) { if (bumps != initial) nudge.animateTo(0f, Motion.tilt(), initialVelocity = 1f) }
    }
    val hint = LocalFocusHint.current

    val titleColor = remember(row.destructive) {
        ColorProducer {
            if (row.destructive) TvColors.Red else lerp(TvColors.Label, TvColors.OnFocus, focus.value.coerceIn(0f, 1f))
        }
    }
    val valueColor = remember { ColorProducer { lerp(TvColors.SecondaryLabel, TvColors.OnFocusSecondary, focus.value.coerceIn(0f, 1f)) } }

    Row(
        modifier
            .size(width.dp, ListLayout.ROW.dp)
            .graphicsLayer {
                val s = 1f + 0.035f * focus.value - 0.022f * press.value
                scaleX = s
                scaleY = s
                translationX = nudge.value * hint.dx * 130f * density
                translationY = nudge.value * hint.dy * 130f * density
            }
            .drawBehind {
                drawFocusPlate(focus.value.coerceIn(0f, 1f), press.value, CORNER.dp.toPx())
                if (row.opensPage) {
                    val side = 26.dp.toPx()
                    drawGlyph(Glyph.Chevron, Offset(size.width - 22.dp.toPx() - side, (size.height - side) / 2), side, valueColor())
                }
                if (check.value > 0f) {
                    val side = 34.dp.toPx() * (0.6f + 0.4f * check.value)
                    val centre = Offset(size.width - 42.dp.toPx(), size.height / 2)
                    drawGlyph(Glyph.Check, centre - Offset(side / 2, side / 2), side, titleColor(), alpha = check.value.coerceIn(0f, 1f))
                }
            }
            .padding(start = 28.dp, end = if (row.opensPage) 58.dp else 28.dp)
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(row.title, row.value).joinToString(", ")
                selected = focused
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvText(row.title, TvType.Body, Modifier.weight(1f), color = titleColor)
        if (row.value != null) {
            Spacer(Modifier.size(24.dp))
            Dissolve(row.value, Modifier.widthIn(max = 440.dp), Alignment.CenterEnd, inTurn = true) { TvText(it, TvType.Body, color = valueColor) }
        }
    }
}

/** The body of a list row or button: translucent at rest; white, with a shadow, when focused. */
fun DrawScope.drawFocusPlate(focus: Float, press: Float, corner: Float) {
    val radius = CornerRadius(corner)
    if (focus > 0f) {
        val shadow = TileBaker.shadow(size.width.toInt(), size.height.toInt(), radius.x)
        val pad = size.height * TileBaker.SHADOW_PAD
        drawImage(
            shadow,
            dstOffset = IntOffset(-pad.toInt(), (-pad + 12.dp.toPx() * (1f - 0.5f * press)).toInt()),
            dstSize = IntSize((size.width + pad * 2).toInt(), (size.height + pad * 2).toInt()),
            alpha = 0.55f * focus,
            filterQuality = FilterQuality.Low,
        )
    }
    if (focus < 1f) drawRoundRect(TvColors.Fill, cornerRadius = radius, alpha = 1f - focus)
    if (focus > 0f) drawRoundRect(TvColors.Focus, cornerRadius = radius, alpha = focus)
}
