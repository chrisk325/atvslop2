package dev.orchard.launcher.ui.shelf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.FocusTile
import dev.orchard.launcher.design.LocalTypesetter
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.Typesetter
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.TileArt

/** A title: artwork with what is left to watch on it, and its name below. All of it is painted or laid out ahead of time. */
@Composable
internal fun TitleCard(launcher: LauncherState, slot: Swap.Slot<ShelfPage>, row: RowState, card: CardState) {
    val shelf = launcher.shelf
    val item = card.item
    val width = card.width.dp
    val height = row.height.dp

    val artwork = launcher.services.artwork
    val density = LocalDensity.current.density
    val cut = remember(card.width, row.height, density, item.progress != null) { CardCut(card.width, row.height, density, shaded = item.progress != null) }
    val loaded = remember(item.artUri, cut) { card.peek(artwork, cut) }
    if (!loaded) {
        LaunchedEffect(item.artUri, cut) { card.load(artwork, cut, settled = { slot.enter.value > 0.4f }) }
    }
    DisposableEffect(card) { onDispose { card.release() } }
    val art = card.art
    val typesetter = LocalTypesetter.current
    val badges = remember(item, typesetter) { Badges(item, typesetter) }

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
            .arriving(slot, remember(slot, card) { Snapshot.withoutReadObservation { row.placeOf(card) } } + 1f)
            .size(width, height)
    ) {
        FocusTile(
            focused = { shelf.focusedCard === card },
            width = width,
            height = height,
            corner = ShelfMetrics.CardCorner.dp,
            description = remember(item) { listOfNotNull(item.title, item.subtitle, item.remaining).joinToString(", ") },
            pressed = { shelf.focusedCard === card && shelf.pressed },
            focusScale = ShelfMetrics.CardScale,
            motion = card.motion,
        ) {
            val reveal = card.reveal.value
            if (card.bare) {
                drawNameplate(slot.value.app.art)
            } else if (art == null || reveal < 1f) {
                drawRoundRect(Placeholder, cornerRadius = CornerRadius(ShelfMetrics.CardCorner.dp.toPx()))
            }
            if (art != null) drawTile(art, alpha = reveal)
            with(badges) { draw() }
        }
        if (card.bare) Nameplate(item)
        val name = remember(typesetter, item.title, card.width) { typesetter.line(item.title, NameStyle, card.width) }
        // What is left to watch is on the artwork already.
        val about = remember(typesetter, item, card.width) { item.caption?.let { typesetter.line(it, TvType.Caption2, card.width) } }
        Spacer(
            Modifier
                .offset(y = height + ShelfMetrics.CaptionGap.dp)
                .size(width, ShelfMetrics.CaptionHeight.dp)
                .graphicsLayer {
                    val focus = card.motion.focus.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = lerp(0.9f, 1f, focus.coerceIn(0f, 1f))
                    translationY = focus * (row.height * (ShelfMetrics.CardScale - 1f) / 2).dp.toPx()
                }
                .drawBehind {
                    drawText(name, Color.White)
                    if (about != null) drawText(about, Color(0xC4FFFFFF), Offset(0f, name.size.height.toFloat()))
                }
        )
    }
}

/** The size a card's artwork is painted at: sharp even while focused. */
internal data class CardCut(val width: Int, val height: Int, val corner: Int, val shaded: Boolean) {
    constructor(width: Float, height: Float, density: Float, shaded: Boolean, corner: Float = ShelfMetrics.CardCorner) :
        this(ShelfMetrics.pixels(width, density), ShelfMetrics.pixels(height, density), ShelfMetrics.pixels(corner, density), shaded)
}

/** The second line below a card. */
private val ShelfItem.caption: String? get() = subtitle?.takeIf { it != remaining } ?: metadata

/** Lays out everything [items] will say on their cards, so that showing them has nothing left to measure. */
internal fun prepareText(typesetter: Typesetter, items: List<ShelfItem>, height: Float) {
    for (item in items) {
        val width = ShelfMetrics.cardWidth(item, height)
        typesetter.line(item.title, NameStyle, width)
        item.caption?.let { typesetter.line(it, TvType.Caption2, width) }
        Badges(item, typesetter)
    }
}

/** What stands on a card's artwork: that it is live, or how far it has been watched. */
private class Badges(item: ShelfItem, typesetter: Typesetter) {
    private val live = if (item.isLive) typesetter.line("LIVE", LiveStyle, 200f) else null
    private val progress = item.progress?.coerceIn(0f, 1f)
    private val left = if (progress != null) item.remaining?.let { typesetter.line(it, TvType.Caption2, 240f) } else null

    fun DrawScope.draw() {
        if (live != null) {
            val at = Offset(14.dp.toPx(), 14.dp.toPx())
            val room = Offset(12.dp.toPx(), 3.dp.toPx())
            drawRoundRect(TvColors.Red, at, Size(live.size.width + room.x * 2, live.size.height + room.y * 2), CornerRadius(10.dp.toPx()))
            drawText(live, Color.White, at + room)
        }
        if (progress == null) return
        val line = left?.size?.height?.toFloat() ?: 30.dp.toPx()
        val middle = size.height - 13.dp.toPx() - line / 2
        val glyph = 20.dp.toPx()
        var x = 18.dp.toPx()
        translate(x, middle - glyph / 2) { drawPlay(glyph) }
        x += glyph + 12.dp.toPx()
        drawProgress(progress, Offset(x, middle - 3.dp.toPx()), Size(84.dp.toPx(), 6.dp.toPx()))
        x += 96.dp.toPx()
        if (left != null) drawText(left, Color.White, Offset(x, middle - line / 2))
    }
}

/** The slim tvOS playback bar. */
private fun DrawScope.drawProgress(progress: Float, at: Offset, size: Size) {
    val round = CornerRadius(size.height / 2)
    drawRoundRect(Color.White, at, size, round, alpha = 0.34f)
    drawRoundRect(Color.White, at, Size((size.width * progress).coerceAtLeast(size.height), size.height), round)
}

@Composable
internal fun ProgressBar(progress: Float, width: Dp) {
    Spacer(Modifier.size(width, 6.dp).drawBehind { drawProgress(progress.coerceIn(0f, 1f), Offset.Zero, size) })
}

/** Stands in for artwork that cannot be had. */
private fun DrawScope.drawNameplate(colors: TileArt) {
    val brush = Brush.verticalGradient(listOf(lerp(colors.accent, TvColors.Panel, 0.75f), lerp(colors.accentDeep, TvColors.Panel, 0.6f)))
    drawRoundRect(brush, cornerRadius = CornerRadius(ShelfMetrics.CardCorner.dp.toPx()))
}

@Composable
private fun BoxScope.Nameplate(item: ShelfItem) {
    TvText(item.title, TvType.Callout, Modifier.align(Alignment.Center).padding(horizontal = 28.dp), maxLines = 3, align = TextAlign.Center)
}

private val NameStyle = TvType.Caption1.copy(fontWeight = FontWeight.SemiBold)
private val LiveStyle = TvType.Caption2.copy(fontWeight = FontWeight.Bold)
private val Placeholder = Color(0x66787880)
