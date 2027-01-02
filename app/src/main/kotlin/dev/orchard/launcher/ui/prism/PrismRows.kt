package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.FocusTile
import dev.orchard.launcher.design.LocalTypesetter
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvLine
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.ui.overlay.ramp
import dev.orchard.launcher.ui.shelf.CardCut
import dev.orchard.launcher.ui.shelf.CardState

/** The feed. Each row is a layer that rides on the page; only those near the screen exist. */
@Composable
internal fun PrismRows(launcher: LauncherState) {
    val prism = launcher.prism
    prism.composed.forEach { row -> key(row) { FeedRowView(launcher, row) } }
}

@Composable
private fun FeedRowView(launcher: LauncherState, row: FeedRow) {
    val prism = launcher.prism
    Box(Modifier.fillMaxSize().graphicsLayer {
        val top = PrismMetrics.rowTop(row.slot.value) - prism.scroll.value
        translationY = (top + (1f - prism.strip.arrival.value) * 140f) * density
        compositingStrategy = CompositingStrategy.ModulateAlpha
        // Rows above the focused one are gone before they would reach its title.
        alpha = ramp(top, PrismMetrics.FOCUS_TOP - 190f, PrismMetrics.FOCUS_TOP - 30f) * row.presence.value.coerceIn(0f, 1f) * prism.strip.arrival.value.coerceIn(0f, 1f)
    }) {
        Row(
            Modifier.offset(PrismMetrics.EDGE.dp, 0.dp).size(1200.dp, 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            row.feed.app?.let { AppBadge(launcher, it, 36f) }
            TvLine(row.feed.title, HeaderStyle, 760f)
            row.feed.app?.takeIf { it.label !in row.feed.title }?.let { TvText(it.label, TvType.Caption1, color = { TvColors.SecondaryLabel }) }
        }
        Box(Modifier.graphicsLayer {
            translationX = (PrismMetrics.EDGE - row.scroll.value) * density
            translationY = PrismMetrics.HEADER * density
        }) {
            // One more card per frame, so no single frame pays for a whole row.
            var ready by remember(row) { mutableIntStateOf(1) }
            LaunchedEffect(row) {
                while (ready < row.composed.size) {
                    withFrameNanos {}
                    ready++
                }
                ready = Int.MAX_VALUE
            }
            row.composed.take(ready).forEach { card ->
                key(card) {
                    val focused = { prism.focusedCard === card }
                    FeedCard(launcher, card, focused, pressed = { focused() && prism.pressed })
                }
            }
        }
    }
}

/** A title: its artwork [tall] points high, and below it what it is called and who it is from. */
@Composable
internal fun FeedCard(launcher: LauncherState, card: CardState, focused: () -> Boolean, pressed: () -> Boolean, tall: Float = PrismMetrics.CARD_HEIGHT) {
    val prism = launcher.prism
    val item = card.item
    val width = card.width.dp
    val height = tall.dp
    val artwork = launcher.services.artwork
    val density = LocalDensity.current.density
    val cut = remember(card.width, tall, density) { CardCut(card.width, tall, density, shaded = false, corner = PrismMetrics.CARD_CORNER) }
    val loaded = remember(item.artUri, cut) { card.peek(artwork, cut) }
    if (!loaded) LaunchedEffect(item.artUri, cut) { card.load(artwork, cut, settled = { true }) }
    DisposableEffect(card) { onDispose { card.release() } }
    val art = card.art
    val typesetter = LocalTypesetter.current
    val room = card.width - if (card.width > 200f) AVATAR + 14f else 0f
    val name = remember(typesetter, item.title, room) { typesetter.line(item.title, NameStyle, room) }
    val about = remember(typesetter, item, room) { item.about()?.let { typesetter.line(it, TvType.Caption2, room) } }
    // In the corner, as on YouTube: how long it is, or how much is left of it.
    val chip = remember(typesetter, item) { if (item.isLive) typesetter.line("LIVE", ChipStyle, 200f) else item.length()?.let { typesetter.line(it, ChipStyle, 220f) } }

    Box(
        Modifier
            .graphicsLayer {
                translationX = card.x.value * density
                compositingStrategy = CompositingStrategy.ModulateAlpha
                val here = card.presence.value
                alpha = here.coerceIn(0f, 1f)
                scaleX = lerp(0.8f, 1f, here)
                scaleY = lerp(0.8f, 1f, here)
            }
            .size(width, height)
    ) {
        FocusTile(
            focused = focused, width = width, height = height, corner = PrismMetrics.CARD_CORNER.dp,
            description = remember(item) { listOfNotNull(item.title, item.subtitle, item.remaining).joinToString(", ") },
            pressed = pressed, focusScale = PrismMetrics.CARD_SCALE, motion = card.motion,
        ) {
            val round = CornerRadius(PrismMetrics.CARD_CORNER.dp.toPx())
            val reveal = card.reveal.value
            if (card.bare) drawRoundRect(Nameplate, cornerRadius = round)
            else if (art == null || reveal < 1f) drawRoundRect(Placeholder, cornerRadius = round)
            if (art != null) drawTile(art, alpha = reveal)
            val progress = item.progress?.coerceIn(0f, 1f)
            if (chip != null) {
                val pad = 10.dp.toPx()
                val box = Size(chip.size.width + 2 * pad, chip.size.height + 4.dp.toPx())
                val at = Offset(size.width - box.width - 12.dp.toPx(), size.height - box.height - (if (progress != null) 20 else 12).dp.toPx())
                drawRoundRect(if (item.isLive) TvColors.Red else ChipFill, at, box, CornerRadius(8.dp.toPx()))
                drawText(chip, Color.White, at + Offset(pad, 2.dp.toPx()))
            }
            // Along the whole lower edge, following its round corners.
            if (progress != null) {
                val line = 8.dp.toPx()
                clipRect(top = size.height - line) { drawRoundRect(Track, cornerRadius = round) }
                clipRect(top = size.height - line, right = (size.width * progress).coerceAtLeast(round.x)) { drawRoundRect(ProgressRed, cornerRadius = round) }
            }
        }
        if (card.bare) TvText(item.title, TvType.Callout, Modifier.align(Alignment.Center).padding(horizontal = 26.dp), maxLines = 3, align = TextAlign.Center)
        Spacer(
            Modifier.offset(y = height + PrismMetrics.CAPTION_GAP.dp).size(width, PrismMetrics.CAPTION.dp).graphicsLayer {
                val focus = card.motion.focus.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = lerp(0.74f, 1f, focus.coerceIn(0f, 1f))
                translationY = focus * tall * (PrismMetrics.CARD_SCALE - 1f) / 2f * density
            }.drawBehind {
                val side = AVATAR.dp.toPx()
                val x = if (card.width > 200f) side + 14.dp.toPx() else 0f
                if (x > 0f) prism.badges[item.packageName]?.let {
                    drawImage(it, dstOffset = IntOffset(0, 6.dp.toPx().toInt()), dstSize = IntSize(side.toInt(), side.toInt()), filterQuality = FilterQuality.Low)
                }
                drawText(name, Color.White, Offset(x, 0f))
                if (about != null) drawText(about, Color(0xC4FFFFFF), Offset(x, name.size.height.toFloat()))
            }
        )
    }
}

/** What stands below a title. What is left of it is on the picture already. */
private fun ShelfItem.about(): String? = subtitle?.takeIf { it != remaining } ?: metadata

private val duration = Regex("""^(?:\d+ h(?: \d+ min)?|\d+ min)$""")

/** "18 min left", or how long it is if its app says so. */
private fun ShelfItem.length(): String? = remaining ?: metadata?.split(" · ")?.lastOrNull { duration.matches(it) }

private const val AVATAR = 46f
private val ChipStyle = TvType.Caption2.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp)
private val ChipFill = Color(0xD90A0A0E)
private val Track = Color(0x80FFFFFF)
private val ProgressRed = Color(0xFFFF2D46)
private val HeaderStyle = TvType.Callout.copy(fontWeight = FontWeight.Bold)
private val NameStyle = TvType.Caption1.copy(fontWeight = FontWeight.SemiBold)
private val Placeholder = Color(0x52788090)
private val Nameplate = Brush.linearGradient(listOf(Color(0xFF3B4466), Color(0xFF1B2036)))
