package dev.orchard.launcher.design

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * Lays out text and remembers it. Laying out one line takes a slow TV a millisecond or two, and a row of titles has
 * fifteen of them; what is about to be shown is therefore laid out ahead of time, on another thread.
 */
@Stable
class Typesetter(context: Context, private val density: Density) {
    private data class Line(val text: String, val style: TextStyle, val width: Int)

    private val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr, cacheSize = 0)
    private val lines = LruCache<Line, TextLayoutResult>(240)

    /** [text] on one line of at most [width] points. From any thread. */
    fun line(text: String, style: TextStyle, width: Float): TextLayoutResult {
        val key = Line(text, style, (width * density.density).toInt())
        return lines[key] ?: measurer.measure(
            text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = key.width),
        ).also { lines.put(key, it) }
    }
}

val LocalTypesetter = staticCompositionLocalOf<Typesetter> { error("No Typesetter") }

/** One line of white text of at most [width] points, as wide as it needs to be. */
@Composable
fun TvLine(text: String, style: TextStyle, width: Float, modifier: Modifier = Modifier) {
    val typesetter = LocalTypesetter.current
    val line = remember(typesetter, text, style, width) { typesetter.line(text, style, width) }
    val density = LocalDensity.current
    Spacer(
        modifier
            // Whatever it stands in may be narrower.
            .requiredSize(with(density) { line.size.width.toDp() }, with(density) { line.size.height.toDp() })
            .semantics { this.text = AnnotatedString(text) }
            .drawBehind { drawText(line, Color.White) }
    )
}
