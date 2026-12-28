package dev.orchard.launcher.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.glass

/**
 * An app without titles: its name over a scene in its colours, like the still image tvOS shows for apps that publish
 * nothing. If titles may exist but Android has not let us read them yet, an offer to allow that sits below.
 */
@Composable
internal fun PlainShelf(launcher: LauncherState, slot: Swap.Slot<ShelfPage>) {
    val page = slot.value
    val prompt = page.kind == ShelfPage.Kind.Prompt
    Box(Modifier.fillMaxSize().graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = slot.stay.value
        translationX = -slot.outX * (1f - slot.stay.value) * 40.dp.toPx()
        translationY = launcher.home.immersion.value * OPEN_TRAVEL.dp.toPx()
    }) {
        TvText(
            page.app.label, TvType.Title1, align = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (if (prompt) 236 else 330).dp)
                .width(1400.dp)
                .arriving(slot, 0f),
        )
        if (prompt) AccessPrompt(launcher, slot)
    }
}

@Composable
private fun BoxScope.AccessPrompt(launcher: LauncherState, slot: Swap.Slot<ShelfPage>) {
    val shelf = launcher.shelf
    val focused = shelf.entered && shelf.page === slot.value
    val pressed = focused && shelf.pressed
    val focus = remember { Animatable(0f) }
    val press = remember { Animatable(0f) }
    LaunchedEffect(focused) { focus.animateTo(if (focused) 1f else 0f, if (focused) Motion.focusIn() else Motion.focusOut()) }
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }

    Box(
        Modifier
            .align(Alignment.TopStart)
            .offset(PROMPT_X.dp, PROMPT_Y.dp)
            .arriving(slot, 1.5f)
            .graphicsLayer {
                val s = (1f + 0.06f * focus.value) * (1f - 0.05f * press.value)
                scaleX = s
                scaleY = s
            }
            .size(PROMPT_WIDTH.dp, 124.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = TITLE
                selected = focused
            }
            .glass(
                radius = 40.dp,
                origin = { Offset(PROMPT_X, PROMPT_Y + launcher.home.immersion.value * OPEN_TRAVEL) * shelf.density },
            )
            .drawBehind { drawRect(TvColors.Focus, alpha = focus.value.coerceIn(0f, 1f)) }
    ) {
        fun fraction() = focus.value.coerceIn(0f, 1f)
        Row(
            Modifier.fillMaxSize().padding(horizontal = 34.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(56.dp).drawBehind { drawTitles(lerp(TvColors.Label, TvColors.OnFocus, fraction())) })
            Column {
                TvText(TITLE, PromptStyle, color = { lerp(TvColors.Label, TvColors.OnFocus, fraction()) })
                TvText(
                    "Allow access to your apps’ titles", TvType.Caption2,
                    color = { lerp(TvColors.Label.copy(alpha = 0.75f), TvColors.OnFocusSecondary, fraction()) },
                )
            }
        }
    }
}

private const val TITLE = "Show Continue Watching here"
private val PromptStyle = TvType.Body.copy(fontWeight = FontWeight.SemiBold)
private const val PROMPT_WIDTH = 620f
private const val PROMPT_X = (Tv.CanvasWidth - PROMPT_WIDTH) / 2
private const val PROMPT_Y = 392f

/** Down to the middle of the screen once the Dock is gone. */
private const val OPEN_TRAVEL = (Tv.CanvasHeight - ShelfMetrics.DockTop) / 2
