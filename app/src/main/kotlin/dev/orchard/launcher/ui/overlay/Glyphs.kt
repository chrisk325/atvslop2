package dev.orchard.launcher.ui.overlay

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.model.BluetoothState
import dev.orchard.launcher.model.SoundState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** An icon on a 32 x 32 grid, in the manner of SF Symbols: rounded [lines] of one weight, plus [solid] areas, and a green light if it is [lit]. */
@Immutable
internal class Glyph(lines: String = "", solid: String = "", private val mirrored: Boolean = false, private val lit: Boolean = false) {
    private val linePath by lazy(LazyThreadSafetyMode.NONE) { parse(lines) }
    private val solidPath by lazy(LazyThreadSafetyMode.NONE) { parse(solid) }

    private fun parse(data: String): Path = PathParser().parsePathString(data).toPath().apply {
        if (mirrored) transform(Matrix().apply { translate(GRID, 0f); scale(-1f, 1f) })
    }

    fun DrawScope.paint(color: Color) = scale(size.minDimension / GRID, Offset.Zero) {
        drawPath(linePath, color, style = LineStyle)
        drawPath(solidPath, color)
        if (lit) drawCircle(TvColors.Green, 4.4f, Offset(27f, 5.4f))
    }

    companion object {
        const val GRID = 32f
        private val LineStyle = Stroke(2.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
}

/** [color] is read while drawing, so a row passing under the focus highlight recolours without recomposing. */
@Composable
internal fun GlyphIcon(glyph: Glyph, size: Dp = 32.dp, modifier: Modifier = Modifier, color: ColorProducer = ColorProducer { Color.White }) {
    Spacer(modifier.size(size).drawBehind { with(glyph) { paint(color()) } })
}

internal object Glyphs {
    val Open = Glyph("M17 5.5 H10.5 A5 5 0 0 0 5.5 10.5 V21.5 A5 5 0 0 0 10.5 26.5 H21.5 A5 5 0 0 0 26.5 21.5 V15 M20 5.5 H26.5 V12 M26 6 L15.5 16.5")
    val Grid = Glyph(box(5f, 5f, 9f, 9f, 2.6f) + box(18f, 5f, 9f, 9f, 2.6f) + box(5f, 18f, 9f, 9f, 2.6f) + box(18f, 18f, 9f, 9f, 2.6f))
    val MoveTo = Glyph(box(5f, 5f, 22f, 22f, 6f) + "M10.8 16 H20.8 M16.6 11.6 L21 16 L16.6 20.4")
    private const val FOLDER = "M4.5 10 A3 3 0 0 1 7.5 7 H11.6 A2.4 2.4 0 0 1 13.4 7.8 L15.2 9.8 H24.5 A3 3 0 0 1 27.5 12.8 V22 A3 3 0 0 1 24.5 25 H7.5 A3 3 0 0 1 4.5 22 Z "
    val Folder = Glyph(FOLDER)
    val NewFolder = Glyph(FOLDER + "M16 13.8 V21 M12.4 17.4 H19.6")
    val TopRow = Glyph(box(4f, 6.5f, 24f, 19f, 4.8f), box(8f, 18.4f, 4.4f, 3.4f, 1f) + box(13.8f, 18.4f, 4.4f, 3.4f, 1f) + box(19.6f, 18.4f, 4.4f, 3.4f, 1f))
    val Home = Glyph("M4.8 15.4 L14.7 6.6 A2 2 0 0 1 17.3 6.6 L27.2 15.4 M8 13.4 V24 A2.4 2.4 0 0 0 10.4 26.4 H21.6 A2.4 2.4 0 0 0 24 24 V13.4 M13 26 V20.4 A1.2 1.2 0 0 1 14.2 19.2 H17.8 A1.2 1.2 0 0 1 19 20.4 V26")
    val Hide = Glyph("M12.4 8.6 C13.5 8.2 14.7 8 16 8 C20.8 8 25 10.5 28 16 C27 17.8 25.9 19.3 24.6 20.4 M20 23.3 C18.8 23.8 17.4 24 16 24 C11.2 24 7 21.5 4 16 C5.2 13.8 6.6 12.1 8.2 10.8 M12.6 13.8 A4 4 0 0 0 18.2 19.4 M6.4 5.6 L25.6 26.4")
    val Info = Glyph(ring(16f, 16f, 11.5f) + "M14 14.8 H16.2 V21.6 M13.6 21.8 H18.8", dot(16f, 10.2f, 1.75f))
    val Close = Glyph(ring(16f, 16f, 11.5f) + "M12 12 L20 20 M20 12 L12 20")
    val Trash = Glyph("M6 9 H26 M12.4 9 V7.2 A1.7 1.7 0 0 1 14.1 5.5 H17.9 A1.7 1.7 0 0 1 19.6 7.2 V9 M8.3 9 L9.4 24.2 A2.5 2.5 0 0 0 11.9 26.5 H20.1 A2.5 2.5 0 0 0 22.6 24.2 L23.7 9 M13.3 13.6 L13.7 21.8 M18.7 13.6 L18.3 21.8")
    val Remove = Glyph(ring(16f, 16f, 11.5f) + "M11 16 H21")
    val Rename = Glyph("M6 26 L7.6 20 L21.8 5.8 A2.2 2.2 0 0 1 24.9 5.8 L26.2 7.1 A2.2 2.2 0 0 1 26.2 10.2 L12 24.4 Z M19 8.7 L23.3 13")
    val Check = Glyph("M7 17 L13 23 L25 9.5")
    val ChevronRight = Glyph("M12.5 7.5 L20.5 16 L12.5 24.5")
    val ChevronLeft = Glyph("M12.5 7.5 L20.5 16 L12.5 24.5", mirrored = true)

    val Play = Glyph(solid = "M9.5 7.2 A1.9 1.9 0 0 1 12.4 5.6 L25.8 14.4 A1.9 1.9 0 0 1 25.8 17.6 L12.4 26.4 A1.9 1.9 0 0 1 9.5 24.8 Z")
    val Pause = Glyph(solid = box(8.6f, 6f, 5.4f, 20f, 1.9f) + box(18f, 6f, 5.4f, 20f, 1.9f))
    private const val SKIP = "M4 9.6 A1.4 1.4 0 0 1 6.2 8.4 L15.4 14.8 A1.4 1.4 0 0 1 15.4 17.2 L6.2 23.6 A1.4 1.4 0 0 1 4 22.4 Z " +
        "M16 9.6 A1.4 1.4 0 0 1 18.2 8.4 L27.4 14.8 A1.4 1.4 0 0 1 27.4 17.2 L18.2 23.6 A1.4 1.4 0 0 1 16 22.4 Z"
    val Next = Glyph(solid = SKIP)
    val Previous = Glyph(solid = SKIP, mirrored = true)

    val Power = Glyph("M16 4.8 V15 M10 8.2 A10.6 10.6 0 1 0 22 8.2")
    val Timer = Glyph(ring(16f, 17.6f, 10f) + "M16 17.6 V11.8 M13.2 3.8 H18.8 M24.6 8.6 L25.8 7.4")
    private const val WAVES = "M4.4 13.2 A16.6 16.6 0 0 1 27.6 13.2 M8.5 17.7 A10.8 10.8 0 0 1 23.5 17.7 M12.5 22 A5.1 5.1 0 0 1 19.5 22 "
    val Wifi = Glyph(WAVES, dot(16f, 25.6f, 1.9f))
    val WifiOff = Glyph(WAVES + "M6.4 5.4 L25.6 27.4")
    val Ethernet = Glyph(box(4.5f, 5.5f, 23f, 21f, 5f), "M10.2 21.6 V15.4 H12.7 V12.2 H19.3 V15.4 H21.8 V21.6 Z")
    private const val RUNE = "M9.5 10.4 L22 21.3 L16 26.8 V5.2 L22 10.7 L9.5 21.6 "
    val Bluetooth = Glyph(RUNE)

    /** Something is connected. */
    val BluetoothConnected = Glyph(RUNE, lit = true)

    /** One of its own strokes grows into the line that crosses it out. */
    val BluetoothOff = Glyph("M4.6 6.1 L27.2 25.8 M9.5 21.6 L16 16 V26.8 L21.6 21.6 M16 10.4 V5.2 L22 10.7 L19.2 13.1")
    private const val SPEAKER = "M4.4 13.2 A1.7 1.7 0 0 1 6.1 11.5 H9.6 L14.9 6.9 A1.1 1.1 0 0 1 16.7 7.7 V24.3 A1.1 1.1 0 0 1 14.9 25.1 L9.6 20.5 H6.1 A1.7 1.7 0 0 1 4.4 18.8 Z"
    val Sound = Glyph("M20.6 12.4 A5.2 5.2 0 0 1 20.6 19.6 M24 8.8 A10.4 10.4 0 0 1 24 23.2", SPEAKER)
    val Muted = Glyph("M21.2 12.4 L28.4 19.6 M28.4 12.4 L21.2 19.6", SPEAKER)
    val Search = Glyph(ring(14f, 14f, 8.6f) + "M20.4 20.4 L27 27")
    val Screensaver = Glyph(box(4f, 6f, 24f, 16.6f, 4.2f) + "M12 26.6 H20 M8.4 18.4 L12.8 13.2 L16.4 17.2 L19 14.6 L23.6 18.4")
    val Settings = Glyph(gear() + ring(16f, 16f, 4.2f))

    val Apps = Glyph(solid = buildString { for (y in 0..2) for (x in 0..2) append(dot(7.2f + x * 8.8f, 7.2f + y * 8.8f, 2.5f)) })
    val Recents = Glyph(box(4.5f, 10.5f, 17f, 16f, 4.4f) + "M10.5 6 H21.6 A5 5 0 0 1 26.6 11 V21.6")
    val Microphone = Glyph("M7.4 15.4 A8.6 8.6 0 0 0 24.6 15.4 M16 24 V28 M11.6 28 H20.4", box(11.6f, 3.6f, 8.8f, 16.4f, 4.4f))
    val Display = Glyph(box(3.8f, 6f, 24.4f, 16.6f, 4f) + "M11 27 H21")
    val Memory = Glyph(box(7.5f, 7.5f, 17f, 17f, 4f) + "M12 3.8 V7 M20 3.8 V7 M12 25 V28.2 M20 25 V28.2 M3.8 12 H7 M3.8 20 H7 M25 12 H28.2 M25 20 H28.2", box(12.6f, 12.6f, 6.8f, 6.8f, 1.6f))
    val Wallpaper = Glyph(box(4f, 6f, 24f, 20f, 5f) + "M5 22.4 L11.2 16.2 A1.6 1.6 0 0 1 13.4 16.2 L22 24.8 M18.6 21.4 L21.2 18.8 A1.6 1.6 0 0 1 23.4 18.8 L27.4 22.8", dot(20.6f, 12.4f, 2.1f))
    val Controls = Glyph(box(4f, 5.6f, 24f, 9f, 4.5f) + box(4f, 17.6f, 24f, 9f, 4.5f), dot(23.4f, 10.1f, 2.5f) + dot(8.6f, 22.1f, 2.5f))
    val Move = Glyph("M16 4.6 V27.4 M4.6 16 H27.4 M12.4 8 L16 4.4 L19.6 8 M12.4 24 L16 27.6 L19.6 24 M8 12.4 L4.4 16 L8 19.6 M24 12.4 L27.6 16 L24 19.6")
    val Add = Glyph(ring(16f, 16f, 11.5f) + "M16 11 V21 M11 16 H21")
    val Style = Glyph("M16 4.6 A11.4 11.4 0 1 0 16 27.4 A11.4 11.4 0 1 0 16 4.6 Z", "M16 4.6 A11.4 11.4 0 0 1 16 27.4 Z")

    /** Bluetooth and sound look different depending on how things stand. */
    fun of(bluetooth: BluetoothState): Glyph = if (!bluetooth.on) BluetoothOff else if (bluetooth.connected) BluetoothConnected else Bluetooth
    fun of(sound: SoundState): Glyph = if (sound.muted) Muted else Sound

    private fun box(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} $y H${x + w - r} A$r $r 0 0 1 ${x + w} ${y + r} V${y + h - r} A$r $r 0 0 1 ${x + w - r} ${y + h} H${x + r} A$r $r 0 0 1 $x ${y + h - r} V${y + r} A$r $r 0 0 1 ${x + r} $y Z "

    private fun ring(cx: Float, cy: Float, r: Float) = "M${cx - r} $cy A$r $r 0 1 1 ${cx + r} $cy A$r $r 0 1 1 ${cx - r} $cy Z "
    private fun dot(cx: Float, cy: Float, r: Float) = ring(cx, cy, r)

    private fun gear(): String = buildString {
        val teeth = 8
        fun point(degrees: Double, r: Double) {
            val a = degrees * PI / 180
            append(if (isEmpty()) "M" else "L").append((16 + r * cos(a)).toFloat()).append(' ').append((16 + r * sin(a)).toFloat()).append(' ')
        }
        for (i in 0 until teeth) {
            val middle = i * 360.0 / teeth
            point(middle - 13.5, 8.9)
            point(middle - 9, 11.7)
            point(middle + 9, 11.7)
            point(middle + 13.5, 8.9)
        }
        append("Z ")
    }
}
