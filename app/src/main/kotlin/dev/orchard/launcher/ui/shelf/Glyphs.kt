package dev.orchard.launcher.ui.shelf

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import dev.orchard.launcher.design.TvColors

/** `play.fill`: a triangle with softly rounded corners, optically centred. */
@Composable
internal fun PlayGlyph(side: Dp) {
    // Cached: a card's light moving across it draws its badges again as well.
    Spacer(Modifier.size(side).drawWithCache {
        val path = Path().apply {
            moveTo(size.width * 0.24f, size.height * 0.18f)
            lineTo(size.width * 0.86f, size.height * 0.5f)
            lineTo(size.width * 0.24f, size.height * 0.82f)
            close()
        }
        val outline = Stroke(size.minDimension * 0.16f, join = StrokeJoin.Round)
        onDrawBehind {
            drawPath(path, TvColors.Label)
            drawPath(path, TvColors.Label, style = outline)
        }
    })
}

/** `play.rectangle.on.rectangle`: a stack of titles. */
internal fun DrawScope.drawTitles(color: Color) {
    val w = size.width
    val stroke = Stroke(w * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val corner = CornerRadius(w * 0.13f)
    drawRoundRect(color, Offset(w * 0.2f, w * 0.32f), Size(w * 0.76f, w * 0.54f), corner, style = stroke)
    val behind = Path().apply {
        moveTo(w * 0.06f, w * 0.66f)
        lineTo(w * 0.06f, w * 0.32f)
        arcTo(Rect(w * 0.06f, w * 0.14f, w * 0.34f, w * 0.42f), 180f, 90f, false)
        lineTo(w * 0.78f, w * 0.14f)
    }
    drawPath(behind, color, style = stroke)
    val play = Path().apply {
        moveTo(w * 0.51f, w * 0.48f)
        lineTo(w * 0.7f, w * 0.59f)
        lineTo(w * 0.51f, w * 0.7f)
        close()
    }
    drawPath(play, color)
    drawPath(play, color, style = Stroke(w * 0.05f, join = StrokeJoin.Round))
}

/** `wifi.slash`. */
internal fun DrawScope.drawOffline(color: Color) {
    val w = size.width
    val width = w * 0.1f
    val centre = Offset(w * 0.5f, w * 0.8f)
    val from = Offset(w * 0.12f, w * 0.14f)
    val to = Offset(w * 0.88f, w * 0.9f)
    // The waves stop short of the slash, as in SF Symbols.
    val gap = Path().apply {
        val d = width * 1.15f
        moveTo(from.x - d, from.y + d)
        lineTo(from.x + d, from.y - d)
        lineTo(to.x + d, to.y - d)
        lineTo(to.x - d, to.y + d)
        close()
    }
    clipPath(gap, ClipOp.Difference) {
        for (radius in floatArrayOf(0.62f, 0.4f, 0.18f)) {
            val r = w * radius
            drawArc(color, 225f, 90f, false, centre - Offset(r, r), Size(r * 2, r * 2), style = Stroke(width, cap = StrokeCap.Round))
        }
        drawCircle(color, width * 0.75f, centre)
    }
    drawLine(color, from, to, width, StrokeCap.Round)
}
