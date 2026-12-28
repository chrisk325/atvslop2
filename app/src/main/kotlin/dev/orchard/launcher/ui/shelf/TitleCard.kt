package dev.orchard.launcher.ui.shelf

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.FocusTile
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.model.ShelfItem

/** A title: artwork with what is left to watch on it, and its name below. */
@Composable
internal fun TitleCard(launcher: LauncherState, slot: Swap.Slot<ShelfPage>, row: RowState, card: CardState) {
    val shelf = launcher.shelf
    val focused by remember(card) { derivedStateOf { shelf.focusedCard === card } }
    val item = card.item
    val width = card.width.dp
    val height = row.height.dp
    val colors = slot.value.app.art

    val artwork = launcher.services.artwork
    val scale = LocalDensity.current.density * ShelfMetrics.CardScale
    val pixelWidth = (card.width * scale).toInt()
    val pixelHeight = (row.height * scale).toInt()
    val loaded = remember(item.artUri, pixelWidth, pixelHeight) { card.peek(artwork, pixelWidth, pixelHeight) }
    if (!loaded) {
        LaunchedEffect(item.artUri, pixelWidth, pixelHeight) {
            card.load(artwork, pixelWidth, pixelHeight, settled = { slot.enter.value > 0.4f })
        }
    }
    val art = card.art
    val picture = remember(art) { art?.let(::PictureBrush) }
    val placeholder = remember(colors) {
        Brush.verticalGradient(listOf(lerp(colors.accent, TvColors.Panel, 0.75f), lerp(colors.accentDeep, TvColors.Panel, 0.6f)))
    }

    Box(
        Modifier
            .graphicsLayer {
                translationX = card.x.value.dp.toPx()
                compositingStrategy = CompositingStrategy.ModulateAlpha
                val here = card.presence.value
                alpha = here
                scaleX = lerp(0.82f, 1f, here)
                scaleY = lerp(0.82f, 1f, here)
            }
            .arriving(slot) { ((card.left - row.scroll.value) / (card.width + ShelfMetrics.CardGap)).coerceIn(0f, 4f) + 1f }
            .size(width, height)
    ) {
        FocusTile(
            focused = focused,
            width = width,
            height = height,
            corner = ShelfMetrics.CardCorner.dp,
            description = listOfNotNull(item.title, item.subtitle, item.remaining).joinToString(", "),
            pressed = focused && shelf.pressed,
            focusScale = ShelfMetrics.CardScale,
            motion = card.motion,
            overlay = { Badges(item) },
        ) {
            val corner = CornerRadius(ShelfMetrics.CardCorner.dp.toPx())
            val reveal = card.reveal.value
            if (picture == null || reveal < 1f) drawRoundRect(placeholder, cornerRadius = corner)
            if (picture != null) drawRoundRect(picture, cornerRadius = corner, alpha = reveal)
            if (item.progress != null) drawRoundRect(BadgeShade, cornerRadius = corner)
            val hairline = 1.5.dp.toPx()
            drawRoundRect(
                Edge, Offset(hairline / 2, hairline / 2), Size(size.width - hairline, size.height - hairline),
                CornerRadius(corner.x - hairline / 2), style = Stroke(hairline),
            )
        }
        Column(
            Modifier
                .offset(y = height + ShelfMetrics.CaptionGap.dp)
                .width(width)
                .graphicsLayer {
                    val focus = card.motion.focus.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = lerp(0.9f, 1f, focus.coerceIn(0f, 1f))
                    translationY = focus * (row.height * (ShelfMetrics.CardScale - 1f) / 2).dp.toPx()
                }
        ) {
            TvText(item.title, TvType.Caption1.copy(fontWeight = FontWeight.SemiBold))
            item.subtitle?.let { TvText(it, TvType.Caption2, color = { Color(0xC4FFFFFF) }) }
        }
    }
}

@Composable
private fun BoxScope.Badges(item: ShelfItem) {
    if (item.artUri == null) {
        TvText(item.title, TvType.Callout, Modifier.align(Alignment.Center).padding(horizontal = 28.dp), maxLines = 3, align = TextAlign.Center)
    }
    if (item.isLive) {
        TvText(
            "LIVE", TvType.Caption2.copy(fontWeight = FontWeight.Bold),
            Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
                .drawBehind { drawRoundRect(TvColors.Red, cornerRadius = CornerRadius(10.dp.toPx())) }
                .padding(horizontal = 12.dp, vertical = 3.dp),
        )
    }
    if (item.progress != null) {
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 18.dp, bottom = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(20.dp).drawBehind { drawPlay(TvColors.Label) })
            ProgressBar(item.progress, 84.dp)
            item.remaining?.let { TvText(it, TvType.Caption2) }
        }
    }
}

/** The slim tvOS playback bar. New progress slides in. */
@Composable
internal fun ProgressBar(progress: Float, width: Dp) {
    val shown = animateFloatAsState(progress.coerceIn(0f, 1f), Motion.scroll(), label = "progress")
    Spacer(Modifier.size(width, 6.dp).drawBehind {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(Color.White, alpha = 0.34f, cornerRadius = round)
        drawRoundRect(Color.White, size = Size((size.width * shown.value).coerceAtLeast(size.height), size.height), cornerRadius = round)
    })
}

/** Artwork filling whatever is drawn with it, cropped at the centre: rounded corners without a clip. */
private class PictureBrush(private val image: ImageBitmap) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val scale = maxOf(size.width / image.width, size.height / image.height)
        val matrix = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate((size.width - image.width * scale) / 2, (size.height - image.height * scale) / 2)
        }
        return ImageShader(image).also { it.setLocalMatrix(matrix) }
    }
}

private val BadgeShade = Brush.verticalGradient(0.52f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))
private val Edge = Color.White.copy(alpha = 0.10f)
