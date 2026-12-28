package dev.orchard.launcher.design

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import dev.orchard.launcher.R

@OptIn(ExperimentalTextApi::class)
private fun inter(weight: FontWeight, opticalSize: Float) = Font(
    resId = R.font.inter_variable,
    weight = weight,
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight.weight),
        FontVariation.Setting("opsz", opticalSize),
    ),
)

/** Inter at text optical size: the closest freely licensed match to SF Pro Text. */
val InterText = FontFamily(
    inter(FontWeight.Normal, 18f), inter(FontWeight.Medium, 18f), inter(FontWeight.SemiBold, 18f), inter(FontWeight.Bold, 18f),
)

/** Inter at display optical size (tighter, like SF Pro Display). */
val InterDisplay = FontFamily(
    inter(FontWeight.Normal, 32f), inter(FontWeight.Medium, 32f), inter(FontWeight.SemiBold, 32f), inter(FontWeight.Bold, 32f),
)

/** The tvOS text styles, sizes and leading verbatim from the HIG. */
object TvType {
    val Title1 = TextStyle(fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, fontSize = 76.sp, lineHeight = 88.sp, letterSpacing = (-0.8).sp)
    val Title2 = TextStyle(fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, fontSize = 57.sp, lineHeight = 66.sp, letterSpacing = (-0.5).sp)
    val Title3 = TextStyle(fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, fontSize = 48.sp, lineHeight = 56.sp, letterSpacing = (-0.4).sp)
    val Headline = TextStyle(fontFamily = InterDisplay, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 46.sp, letterSpacing = (-0.3).sp)
    val Subtitle = TextStyle(fontFamily = InterText, fontWeight = FontWeight.Normal, fontSize = 38.sp, lineHeight = 46.sp, letterSpacing = (-0.3).sp)
    val Callout = TextStyle(fontFamily = InterText, fontWeight = FontWeight.Medium, fontSize = 31.sp, lineHeight = 38.sp, letterSpacing = (-0.3).sp)
    val Body = TextStyle(fontFamily = InterText, fontWeight = FontWeight.Medium, fontSize = 29.sp, lineHeight = 36.sp, letterSpacing = (-0.2).sp)
    val Caption1 = TextStyle(fontFamily = InterText, fontWeight = FontWeight.Medium, fontSize = 25.sp, lineHeight = 32.sp, letterSpacing = (-0.1).sp)
    val Caption2 = TextStyle(fontFamily = InterText, fontWeight = FontWeight.Medium, fontSize = 23.sp, lineHeight = 30.sp, letterSpacing = (-0.1).sp)
}

/** Text whose [color] is read at draw time, so animating it never recomposes or re-lays out. */
@Composable
fun TvText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: ColorProducer = ColorProducer { Color.White },
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = if (align == TextAlign.Start) style else style.copy(textAlign = align),
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
