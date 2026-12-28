package dev.orchard.launcher.ui.shelf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType

/** The focused title, large, over its artwork while the shelf fills the screen. */
@Composable
internal fun ShelfHero(launcher: LauncherState, slot: Swap.Slot<CardState>) {
    val item = slot.value.item
    val rowHeight = remember(slot) { launcher.shelf.page?.row?.height ?: 0f }
    val bottom = ShelfMetrics.FullBottom - rowHeight - ShelfMetrics.HeaderRise - CLEARANCE
    Box(Modifier.fillMaxSize().graphicsLayer {
        val open = launcher.home.immersion.value.coerceIn(0f, 1f)
        val shown = ((open - 0.35f) / 0.65f).coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = shown * slot.stay.value
        val gone = (1f - slot.stay.value) * LEAVE_TRAVEL.dp.toPx()
        translationX = -slot.outX * gone
        translationY = -slot.outY * gone - (1f - open) * OPEN_TRAVEL.dp.toPx()
    }) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = Tv.SafeX, bottom = (Tv.CanvasHeight - bottom).dp).width(980.dp)) {
            TvText(item.title, TvType.Title1.copy(lineBreak = LineBreak.Heading), Modifier.arriving(slot, TRAVEL) { 0f }, maxLines = 2)
            // Films repeat their year here; it is in the metadata already.
            val subtitle = item.subtitle?.takeIf { item.metadata?.contains(it) != true }
            if (subtitle != null) {
                TvText(subtitle, TvType.Callout.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(top = 8.dp).arriving(slot, TRAVEL) { 0.8f })
            }
            item.metadata?.let {
                TvText(it, TvType.Caption1, Modifier.padding(top = 8.dp).arriving(slot, TRAVEL) { 1.6f }, color = { Color(0xC4FFFFFF) })
            }
            item.description?.let {
                TvText(
                    it, TvType.Body.copy(lineBreak = LineBreak.Heading), Modifier.padding(top = 18.dp).width(860.dp).arriving(slot, TRAVEL) { 2.4f },
                    color = { Color(0xEBFFFFFF) }, maxLines = 3,
                )
            }
            Row(
                Modifier.padding(top = 28.dp).arriving(slot, TRAVEL) { 3.2f },
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .drawBehind { drawRoundRect(TvColors.FillStrong, cornerRadius = CornerRadius(size.height / 2)) }
                        .height(56.dp)
                        .padding(start = 24.dp, end = 30.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.size(24.dp).drawBehind { drawPlay(TvColors.Label) })
                    val action = when {
                        item.isLive -> "Watch Live"
                        item.progress != null -> "Resume"
                        else -> "Play"
                    }
                    TvText(action, TvType.Caption1.copy(fontWeight = FontWeight.SemiBold))
                }
                item.progress?.let { ProgressBar(it, 180.dp) }
                item.remaining?.let { TvText(it, TvType.Caption1) }
            }
        }
    }
}

private const val CLEARANCE = 46f
private const val TRAVEL = 44f
private const val LEAVE_TRAVEL = 28f

/** The description comes down with the cards as the Dock leaves, staying clear of them all the way. */
private const val OPEN_TRAVEL = 310f
