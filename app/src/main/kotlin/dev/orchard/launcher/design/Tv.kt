package dev.orchard.launcher.design

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * tvOS lays everything out on a fixed 1920 x 1080 point canvas. [TvCanvas] reproduces that: inside it `1.dp` is
 * exactly one tvOS point (and `1.sp` one text point) whatever density or resolution the TV box reports.
 */
@Composable
fun TvCanvas(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val width = constraints.maxWidth
        val density = remember(width) { Density(density = width / Tv.CanvasWidth, fontScale = 1f) }
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}

/** Metrics, in tvOS points. Grid numbers are from Apple's HIG ("Layout > tvOS"). */
object Tv {
    const val CanvasWidth = 1920f
    const val CanvasHeight = 1080f

    val SafeX = 80.dp
    val SafeY = 60.dp

    /** Horizontal gap between grid columns. */
    val ColumnGap = 40.dp

    /** Vertical gap between unfocused rows. */
    val RowGap = 100.dp

    /** tvOS app icons are 5:3. */
    const val IconAspect = 5f / 3f

    /** Corner radius of an icon, as a fraction of its height. */
    const val IconCorner = 0.215f

    /** How far a focused icon grows. */
    const val FocusScale = 1.15f
}

/** What icons look like: Apple TV's tiles, or cards in the shape of the screen. [corner] is a fraction of the height. */
enum class IconShape(val aspect: Float, val corner: Float) { Wide(Tv.IconAspect, Tv.IconCorner), Plate(16f / 9f, 0.16f) }

/** Icon metrics for a given number of columns; HIG: 5 columns -> 320pt, 6 columns -> 260pt. */
class IconGrid(val columns: Int, val shape: IconShape = IconShape.Wide) {
    val iconWidth: Float = (WIDTH - GAP * (columns - 1)) / columns
    val iconHeight: Float = iconWidth / shape.aspect
    val columnGap: Float = GAP
    val rowGap: Float = 100f
    val columnPitch: Float = iconWidth + columnGap
    val rowPitch: Float = iconHeight + rowGap
    val startX: Float = (Tv.CanvasWidth - (iconWidth * columns + columnGap * (columns - 1))) / 2f
    fun x(column: Int): Float = startX + column * columnPitch

    private companion object {
        /** Whatever the number of columns, they fill the width between the safe margins. */
        const val WIDTH = 1760f
        const val GAP = 40f
    }
}

object TvColors {
    val Label = Color.White
    val SecondaryLabel = Color(0x99FFFFFF)
    val TertiaryLabel = Color(0x59FFFFFF)

    /** Text on a focused (white) control. */
    val OnFocus = Color(0xFF111114)
    val OnFocusSecondary = Color(0x99111114)
    val Focus = Color(0xFFF7F7F8)

    val Panel = Color(0xFF1C1C1F)
    val Hairline = Color(0x24FFFFFF)
    val Fill = Color(0x1FFFFFFF)
    val FillStrong = Color(0x33FFFFFF)

    val Red = Color(0xFFFF453A)
    val Green = Color(0xFF30D158)
    val Blue = Color(0xFF0A84FF)
    val Orange = Color(0xFFFF9F0A)
    val Indigo = Color(0xFF5E5CE6)
    val Teal = Color(0xFF40C8E0)
    val Yellow = Color(0xFFFFD60A)
}
