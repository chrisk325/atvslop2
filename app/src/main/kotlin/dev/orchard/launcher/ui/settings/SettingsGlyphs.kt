package dev.orchard.launcher.ui.settings

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

/** Line icons on a 32 x 32 grid. [stroke] is drawn as a round pen line, [fill] as a solid shape. */
enum class Glyph(private val stroke: String = "", private val fill: String = "", val pen: Float = 2.4f) {
    House("M4.5 15.2 L16 5.5 L27.5 15.2 M8 12.6 V24.6 A2 2 0 0 0 10 26.6 H22 A2 2 0 0 0 24 24.6 V12.6 M13.2 26.4 V20.4 A1.2 1.2 0 0 1 14.4 19.2 H17.6 A1.2 1.2 0 0 1 18.8 20.4 V26.4"),
    HouseCheck("M4.5 15.2 L16 5.5 L27.5 15.2 M8 12.6 V24.6 A2 2 0 0 0 10 26.6 H22 A2 2 0 0 0 24 24.6 V12.6 M12 18.6 L15 21.6 L20.2 15.4"),
    PlayCard("M6.5 6 H25.5 A3 3 0 0 1 28.5 9 V19 A3 3 0 0 1 25.5 22 H6.5 A3 3 0 0 1 3.5 19 V9 A3 3 0 0 1 6.5 6 Z M5 26.8 H17", "M13.6 10 L20 14 L13.6 18 Z M20.6 25.4 A1.4 1.4 0 1 1 20.6 28.2 A1.4 1.4 0 1 1 20.6 25.4 Z"),
    Appearance("M16 4 A12 12 0 1 1 16 28 A12 12 0 1 1 16 4 Z", "M16 4 A12 12 0 0 1 16 28 Z"),
    Remote("M12.5 3 H19.5 A3.5 3.5 0 0 1 23 6.5 V25.5 A3.5 3.5 0 0 1 19.5 29 H12.5 A3.5 3.5 0 0 1 9 25.5 V6.5 A3.5 3.5 0 0 1 12.5 3 Z M16 7.2 A3.3 3.3 0 1 1 16 13.8 A3.3 3.3 0 1 1 16 7.2 Z", "M13.2 17 A1.3 1.3 0 1 1 13.2 19.6 A1.3 1.3 0 1 1 13.2 17 Z M18.8 17 A1.3 1.3 0 1 1 18.8 19.6 A1.3 1.3 0 1 1 18.8 17 Z M13.2 21.8 A1.3 1.3 0 1 1 13.2 24.4 A1.3 1.3 0 1 1 13.2 21.8 Z M18.8 21.8 A1.3 1.3 0 1 1 18.8 24.4 A1.3 1.3 0 1 1 18.8 21.8 Z"),
    Moon("M26.6 19.4 A11.4 11.4 0 1 1 12.6 5.4 A9.2 9.2 0 0 0 26.6 19.4 Z"),
    Gauge("M7.2 24.8 A12.2 12.2 0 1 1 24.8 24.8 M16 17.2 L21.4 11.2 M8.2 16 H9.4 M22.6 16 H23.8 M16 8.2 V9.4", "M16 15.2 A2 2 0 1 1 16 19.2 A2 2 0 1 1 16 15.2 Z"),
    Gear("M13.55 7.13 L14.09 3.75 L17.91 3.75 L18.45 7.13 A9.2 9.2 0 0 1 20.53 8.00 L20.53 8.00 L23.31 5.98 L26.02 8.69 L24.00 11.47 A9.2 9.2 0 0 1 24.87 13.55 L24.87 13.55 L28.25 14.09 L28.25 17.91 L24.87 18.45 A9.2 9.2 0 0 1 24.00 20.53 L24.00 20.53 L26.02 23.31 L23.31 26.02 L20.53 24.00 A9.2 9.2 0 0 1 18.45 24.87 L18.45 24.87 L17.91 28.25 L14.09 28.25 L13.55 24.87 A9.2 9.2 0 0 1 11.47 24.00 L11.47 24.00 L8.69 26.02 L5.98 23.31 L8.00 20.53 A9.2 9.2 0 0 1 7.13 18.45 L7.13 18.45 L3.75 17.91 L3.75 14.09 L7.13 13.55 A9.2 9.2 0 0 1 8.00 11.47 L8.00 11.47 L5.98 8.69 L8.69 5.98 L11.47 8.00 A9.2 9.2 0 0 1 13.55 7.13 Z M16 12 A4 4 0 1 1 16 20 A4 4 0 1 1 16 12 Z"),
    Info("M16 4 A12 12 0 1 1 16 28 A12 12 0 1 1 16 4 Z M16 15.4 V21.8", "M16 9 A1.6 1.6 0 1 1 16 12.2 A1.6 1.6 0 1 1 16 9 Z"),
    Dock("M6 5.5 H26 A3 3 0 0 1 29 8.5 V22.5 A3 3 0 0 1 26 25.5 H6 A3 3 0 0 1 3 22.5 V8.5 A3 3 0 0 1 6 5.5 Z", "M7.4 17.8 H10.6 A1 1 0 0 1 11.6 18.8 V20.8 A1 1 0 0 1 10.6 21.8 H7.4 A1 1 0 0 1 6.4 20.8 V18.8 A1 1 0 0 1 7.4 17.8 Z M14.4 17.8 H17.6 A1 1 0 0 1 18.6 18.8 V20.8 A1 1 0 0 1 17.6 21.8 H14.4 A1 1 0 0 1 13.4 20.8 V18.8 A1 1 0 0 1 14.4 17.8 Z M21.4 17.8 H24.6 A1 1 0 0 1 25.6 18.8 V20.8 A1 1 0 0 1 24.6 21.8 H21.4 A1 1 0 0 1 20.4 20.8 V18.8 A1 1 0 0 1 21.4 17.8 Z"),
    Arrange("M5.5 6 H11.5 A2 2 0 0 1 13.5 8 V11.5 A2 2 0 0 1 11.5 13.5 H5.5 A2 2 0 0 1 3.5 11.5 V8 A2 2 0 0 1 5.5 6 Z M5.5 18.5 H11.5 A2 2 0 0 1 13.5 20.5 V24 A2 2 0 0 1 11.5 26 H5.5 A2 2 0 0 1 3.5 24 V20.5 A2 2 0 0 1 5.5 18.5 Z M23.5 25.5 V7 M18.5 11.8 L23.5 6.6 L28.5 11.8 M18.5 20.4 L23.5 25.6 L28.5 20.4"),
    Resize("M7 6 H25 A3 3 0 0 1 28 9 V23 A3 3 0 0 1 25 26 H7 A3 3 0 0 1 4 23 V9 A3 3 0 0 1 7 6 Z M9 14.6 V11 H12.6 M23 17.4 V21 H19.4 M9.4 11.4 L13.6 15.4 M22.6 20.6 L18.4 16.6"),
    Hidden("M3.5 16 C6 10.8 10.6 7.8 16 7.8 C21.4 7.8 26 10.8 28.5 16 C26 21.2 21.4 24.2 16 24.2 C10.6 24.2 6 21.2 3.5 16 Z M16 12 A4 4 0 1 1 16 20 A4 4 0 1 1 16 12 Z M6 27 L26 5"),
    Reset("M6.2 11.4 A11 11 0 1 1 5 16.6 M5.6 5.4 V11.8 H12"),
    Photo("M6.5 6 H25.5 A3 3 0 0 1 28.5 9 V23 A3 3 0 0 1 25.5 26 H6.5 A3 3 0 0 1 3.5 23 V9 A3 3 0 0 1 6.5 6 Z M4 22 L10.6 15.4 A1.4 1.4 0 0 1 12.6 15.4 L22.4 25.4 M18.2 21 L21 18.2 A1.4 1.4 0 0 1 23 18.2 L28 23", "M21.4 9.6 A2.1 2.1 0 1 1 21.4 13.8 A2.1 2.1 0 1 1 21.4 9.6 Z"),
    Match("M10.5 4.5 H25.5 A3 3 0 0 1 28.5 7.5 V17.5 A3 3 0 0 1 25.5 20.5 H10.5 A3 3 0 0 1 7.5 17.5 V7.5 A3 3 0 0 1 10.5 4.5 Z M3.5 11 V22.5 A4 4 0 0 0 7.5 26.5 H23", "M15.6 8.8 L21.6 12.5 L15.6 16.2 Z"),
    Tilt("M9.4 8.8 L24 6.2 A2 2 0 0 1 26.4 8.2 V23.8 A2 2 0 0 1 24 25.8 L9.4 23.2 A2.2 2.2 0 0 1 7.6 21 V11 A2.2 2.2 0 0 1 9.4 8.8 Z M3.6 13 V19 M12 12.6 L18.4 11.6"),
    Clock("M16 4 A12 12 0 1 1 16 28 A12 12 0 1 1 16 4 Z M16 9 V16.4 L20.8 19"),
    Clock24("M4.6 12.4 A4.6 4.6 0 0 1 13.8 12.4 C13.8 16 4.8 19 4.8 23.4 H14 M23.8 8 L17.8 19 H27.6 M24.2 14.6 V23.4"),
    Motion("M20.4 9.4 A6.6 6.6 0 1 1 20.4 22.6 A6.6 6.6 0 1 1 20.4 9.4 Z M3.6 11 H10.4 M5.8 16 H10 M3.6 21 H10.4"),
    Speaker("M5 12.4 H9 L15 7.2 V24.8 L9 19.6 H5 A1.2 1.2 0 0 1 3.8 18.4 V13.6 A1.2 1.2 0 0 1 5 12.4 Z M19.4 12 A6 6 0 0 1 19.4 20 M23.2 8.6 A11 11 0 0 1 23.2 23.4"),
    Shield("M16 4 L25.6 7.4 V15 C25.6 21 21.8 25.6 16 28 C10.2 25.6 6.4 21 6.4 15 V7.4 Z M11.6 15.8 L14.8 19 L20.6 12.6"),
    Rows("M5 4.8 H19 M6 9.8 H26 A2.6 2.6 0 0 1 28.6 12.4 V24.4 A2.6 2.6 0 0 1 26 27 H6 A2.6 2.6 0 0 1 3.4 24.4 V12.4 A2.6 2.6 0 0 1 6 9.8 Z M12.4 10 V26.8 M20.6 10 V26.8"),
    Terminal("M6.5 5.5 H25.5 A3 3 0 0 1 28.5 8.5 V23.5 A3 3 0 0 1 25.5 26.5 H6.5 A3 3 0 0 1 3.5 23.5 V8.5 A3 3 0 0 1 6.5 5.5 Z M9 11.6 L13.4 15.4 L9 19.2 M16 19.8 H22"),
    HomeButton("M16 3.6 A12.4 12.4 0 1 1 16 28.4 A12.4 12.4 0 1 1 16 3.6 Z M10.4 15.6 L16 10.8 L21.6 15.6 M12.2 14.4 V20.4 A1 1 0 0 0 13.2 21.4 H18.8 A1 1 0 0 0 19.8 20.4 V14.4"),
    Chip("M10 7.5 H22 A2.5 2.5 0 0 1 24.5 10 V22 A2.5 2.5 0 0 1 22 24.5 H10 A2.5 2.5 0 0 1 7.5 22 V10 A2.5 2.5 0 0 1 10 7.5 Z M12.6 12.6 H19.4 V19.4 H12.6 Z M12 3.8 V7 M16 3.8 V7 M20 3.8 V7 M12 25 V28.2 M16 25 V28.2 M20 25 V28.2 M3.8 12 H7 M3.8 16 H7 M3.8 20 H7 M25 12 H28.2 M25 16 H28.2 M25 20 H28.2", pen = 2.1f),
    Sparkle(fill = "M13 5 C14 12 16 14 23 15 C16 16 14 18 13 25 C12 18 10 16 3 15 C10 14 12 12 13 5 Z M24.4 17.6 C24.9 21.2 25.8 22.1 29.4 22.6 C25.8 23.1 24.9 24 24.4 27.6 C23.9 24 23 23.1 19.4 22.6 C23 22.1 23.9 21.2 24.4 17.6 Z M23.4 3.6 C23.7 6 24.3 6.6 26.7 6.9 C24.3 7.2 23.7 7.8 23.4 10.2 C23.1 7.8 22.5 7.2 20.1 6.9 C22.5 6.6 23.1 6 23.4 3.6 Z"),
    Layers("M16 4.6 L28 10.8 L16 17 L4 10.8 Z M4 16.2 L16 22.4 L28 16.2 M4 21.4 L16 27.6 L28 21.4"),
    Tv("M6.5 5.5 H25.5 A3 3 0 0 1 28.5 8.5 V20 A3 3 0 0 1 25.5 23 H6.5 A3 3 0 0 1 3.5 20 V8.5 A3 3 0 0 1 6.5 5.5 Z M11 27 H21"),
    Document("M9 3.8 H18.4 L25 10.4 V25.4 A2.8 2.8 0 0 1 22.2 28.2 H9.8 A2.8 2.8 0 0 1 7 25.4 V6.6 A2.8 2.8 0 0 1 9 3.8 Z M18 4.4 V10.8 H24.4 M11.6 16.4 H20.4 M11.6 21.4 H20.4"),
    Play(fill = "M10 6.4 C10 5 11.4 4.2 12.6 4.9 L26 14.6 C27 15.3 27 16.7 26 17.4 L12.6 27.1 C11.4 27.8 10 27 10 25.6 Z"),
    Undo("M11.6 7 L5.6 13 L11.6 19 M6 13 H19 A6.4 6.4 0 0 1 19 25.8 H12.6"),
    Menu("M7 9.5 H25 M7 16 H25 M7 22.5 H25"),
    PlayPause("M19.6 9 V23 M25.6 9 V23", "M5 9.6 C5 8.4 6.2 7.7 7.2 8.4 L15 14.8 C15.9 15.5 15.9 16.5 15 17.2 L7.2 23.6 C6.2 24.3 5 23.6 5 22.4 Z", pen = 3f),
    Check("M7 16.8 L13.2 23 L25.4 9.6", pen = 3.2f),
    Chevron("M12.4 7.4 L21 16 L12.4 24.6", pen = 3f);

    private val strokePath: Path? by lazy { parse(stroke) }
    private val fillPath: Path? by lazy { parse(fill) }

    /** Draws into the square of [side] px at [topLeft]. */
    fun DrawScope.draw(topLeft: Offset, side: Float, color: Color, alpha: Float = 1f) {
        val unit = side / 32f
        withTransform({
            translate(topLeft.x, topLeft.y)
            scale(unit, unit, Offset.Zero)
        }) {
            strokePath?.let { drawPath(it, color, alpha, Stroke(pen, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            fillPath?.let { drawPath(it, color, alpha) }
        }
    }

    private companion object {
        fun parse(data: String): Path? = data.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() }
    }
}

fun DrawScope.drawGlyph(glyph: Glyph, topLeft: Offset, side: Float, color: Color, alpha: Float = 1f) = with(glyph) { draw(topLeft, side, color, alpha) }
