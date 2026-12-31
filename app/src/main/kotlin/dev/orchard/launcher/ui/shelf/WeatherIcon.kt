package dev.orchard.launcher.ui.shelf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Rect
import dev.orchard.launcher.model.Sky
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Sun = Color(0xFFFFD426)
private val Drops = Color(0xFF63C5FF)
private val Grey = Color(0xFFD9DEE8)

private val cloud: Path by lazy { PathParser().parsePathString("M9.6 23 A5.9 5.9 0 0 1 8.9 11.24 A7.9 7.9 0 0 1 23.9 9.9 A6.6 6.6 0 0 1 23.2 23 Z").toPath() }
private val bolt: Path by lazy { PathParser().parsePathString("M17.6 18.4 L12.4 25.2 H15.6 L14.2 30.6 L20.2 23 H16.8 L18.6 18.4 Z").toPath() }
private val moon: Path by lazy {
    fun disc(x: Float, y: Float, r: Float) = Path().apply { addOval(Rect(Offset(x, y), r)) }
    Path.combine(PathOperation.Difference, disc(16f, 16f, 10.5f), disc(21.2f, 11.6f, 9f))
}

/** The sky in the colours of iOS's weather symbols, filling the element. Everything is on a 32 x 32 grid. */
internal fun DrawScope.drawSky(sky: Sky, night: Boolean) {
    val unit = size.minDimension / 32f
    withTransform({ scale(unit, unit, Offset.Zero) }) {
        when (sky) {
            Sky.Clear -> if (night) moon() else sun(Offset(16f, 16f), 6.2f)
            Sky.PartlyCloudy -> {
                withTransform({ translate(if (night) 9f else 0f, if (night) -3f else 0f); scale(if (night) 0.72f else 1f, if (night) 0.72f else 1f, Offset(16f, 16f)) }) {
                    if (night) moon() else sun(Offset(21f, 10.4f), 5f)
                }
                at(-1.6f, 4.2f, 0.88f) { cloud(Color.White) }
            }
            Sky.Cloudy -> {
                at(5f, -3.4f, 0.7f) { cloud(Grey, alpha = 0.7f) }
                at(-1f, 3f, 0.92f) { cloud(Color.White) }
            }
            Sky.Fog -> {
                at(0f, -4.5f, 0.92f) { cloud(Color.White) }
                line(6f, 23f, 26f, 23f, Grey)
                line(9f, 27.4f, 23f, 27.4f, Grey)
            }
            Sky.Drizzle -> { above(); rain(1.6f) }
            Sky.Rain -> { above(); rain(3.6f) }
            Sky.HeavyRain -> { above(); rain(6f) }
            Sky.Sleet -> { above(); line(11f, 22.6f, 9.8f, 26.2f, Drops); flake(16f, 25.6f); line(21.6f, 22.6f, 20.4f, 26.2f, Drops) }
            Sky.Snow -> { above(); flake(10.4f, 23.8f); flake(16f, 27f); flake(21.6f, 23.8f) }
            Sky.Thunder -> { above(); drawPath(bolt, Sun, style = Fill) }
        }
    }
}

private inline fun DrawScope.at(x: Float, y: Float, scale: Float, crossinline draw: DrawScope.() -> Unit) =
    withTransform({ translate(x, y); scale(scale, scale, Offset(16f, 16f)) }) { draw() }

private fun DrawScope.cloud(color: Color, alpha: Float = 1f) = drawPath(cloud, color, alpha)

/** A cloud with room for what falls out of it. */
private fun DrawScope.above() = at(0f, -4f, 0.94f) { cloud(Color.White) }
private fun DrawScope.moon() = drawPath(moon, Color(0xFFF4EFD6))

private fun DrawScope.sun(middle: Offset, radius: Float) {
    drawCircle(Sun, radius, middle)
    for (i in 0 until 8) {
        val angle = i * PI.toFloat() / 4
        val way = Offset(cos(angle), sin(angle))
        drawLine(Sun, middle + way * (radius * 1.48f), middle + way * (radius * 1.95f), radius * 0.34f, StrokeCap.Round)
    }
}

private fun DrawScope.rain(length: Float) {
    for (i in 0..2) {
        val x = 11f + i * 5.6f
        val y = if (i == 1) 24f else 22.6f
        line(x, y, x - length * 0.34f, y + length, Drops)
    }
}

private fun DrawScope.flake(x: Float, y: Float) = drawCircle(Color.White, 1.5f, Offset(x, y))
private fun DrawScope.line(x0: Float, y0: Float, x1: Float, y1: Float, color: Color) = drawLine(color, Offset(x0, y0), Offset(x1, y1), 2f, StrokeCap.Round)
