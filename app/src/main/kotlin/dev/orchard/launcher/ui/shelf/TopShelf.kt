package dev.orchard.launcher.ui.shelf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.TvLine
import dev.orchard.launcher.design.TvType

/** The highlighted app's titles. Drawn above [ShelfBackground], below the Dock. */
@Composable
fun TopShelf(launcher: LauncherState) {
    val shelf = launcher.shelf
    val home = launcher.home
    val density = LocalDensity.current.density
    SideEffect { shelf.density = density }
    val open by remember { derivedStateOf { shelf.entered || home.immersion.value > 0.001f } }

    Box(Modifier.fillMaxSize().graphicsLayer {
        val depth = home.depth.coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = 1f - (depth * 2f).coerceAtMost(1f)
        // The titles ride on the same page as the Dock, so the Dock never runs into them.
        translationY = -maxOf(home.scroll.value, depth * ShelfMetrics.ScrollAway).dp.toPx()
    }) {
        if (open) shelf.heroes.slots.forEach { slot -> key(slot) { ShelfHero(launcher, slot) } }
        shelf.pages.slots.forEach { slot ->
            key(slot) {
                if (slot.value.kind == ShelfPage.Kind.Titles) {
                    slot.value.composed.forEach { row -> key(row) { TitleRow(launcher, slot, row) } }
                } else {
                    PlainShelf(launcher, slot)
                }
            }
        }
    }
}

/** A row's title and cards. Its origin is the cards' top edge at the left of the screen. */
@Composable
private fun TitleRow(launcher: LauncherState, slot: Swap.Slot<ShelfPage>, row: RowState) {
    val page = slot.value
    Box(Modifier.graphicsLayer {
        // How many rows below its place this one is; negative once focus has moved on past it.
        val below = row.slot.value - page.position.value
        val immersion = launcher.home.immersion.value
        val bottom = lerp(ShelfMetrics.RestBottom, ShelfMetrics.FullBottom, immersion)
        // All but the first row belong to the full screen; leaving it from there, they are gone before the Dock is back.
        val room = lerp(1f, (2.5f * immersion - 1.5f).coerceIn(0f, 1f), row.slot.value.coerceIn(0f, 1f))
        val shift = if (below > 0f) below * ShelfMetrics.rowTravel(row.height) else below * PASSED_TRAVEL
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = room * slot.stay.value * row.presence.value * (1f - if (below > 0f) below else -below * 2.4f).coerceIn(0f, 1f)
        translationX = -slot.outX * (1f - slot.stay.value) * LEAVE_TRAVEL.dp.toPx()
        translationY = (bottom - row.height + shift).dp.toPx()
    }) {
        TvLine(
            row.title, HeaderStyle, HEADER_WIDTH,
            Modifier.offset(ShelfMetrics.SafeX.dp, -ShelfMetrics.HeaderRise.dp).arriving(slot, 0f),
        )
        Box(Modifier.graphicsLayer { translationX = (ShelfMetrics.SafeX - row.scroll.value).dp.toPx() }) {
            // One more card per frame: the later ones are still invisible, and no single frame pays for them all.
            var ready by remember(row) { mutableIntStateOf(2) }
            val cards = row.composed
            LaunchedEffect(row) {
                while (ready < row.composed.size) {
                    withFrameNanos {}
                    ready++
                }
                ready = Int.MAX_VALUE
            }
            cards.take(ready).forEach { card -> key(card) { TitleCard(launcher, slot, row, card) } }
        }
    }
}

/** Slides and fades in as the part of [slot] numbered [index], from the side focus is heading to. */
internal fun <T> Modifier.arriving(slot: Swap.Slot<T>, index: Float, travel: Float = 72f): Modifier = graphicsLayer {
    val here = slot.part(index)
    compositingStrategy = CompositingStrategy.ModulateAlpha
    alpha = here
    translationX = slot.dx * (1f - here) * travel.dp.toPx()
    translationY = slot.dy * (1f - here) * travel.dp.toPx() * 0.5f
}

/** Rows that focus has passed only drift a little: the next title's description is right above them. */
private const val PASSED_TRAVEL = 150f
private const val LEAVE_TRAVEL = 40f
internal const val HEADER_WIDTH = 1200f
internal val HeaderStyle = TvType.Callout.copy(fontWeight = FontWeight.SemiBold)
