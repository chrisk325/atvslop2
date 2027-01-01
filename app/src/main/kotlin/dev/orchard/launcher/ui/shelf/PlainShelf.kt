package dev.orchard.launcher.ui.shelf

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.data.LogoPainter
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.ui.settings.softShadow

/**
 * An app without titles: its logo over the wallpaper out of focus, like the still image tvOS shows for apps that publish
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
        AppLogo(
            launcher, page.app,
            Modifier.align(Alignment.TopCenter).offset(y = (if (prompt) PROMPT_LOGO_TOP else LOGO_TOP).dp).arriving(slot, 0f),
            fit = if (prompt) PROMPT_LOGO_FIT else 1f,
        )
        if (prompt) AccessPrompt(launcher, slot)
    }
}

/** What stands for an app here: its logo cut out of its icon, or the icon itself if it only works as a whole. */
private class Emblem(val image: ImageBitmap, val isTile: Boolean)

@Composable
private fun AppLogo(launcher: LauncherState, app: AppInfo, modifier: Modifier, fit: Float) {
    // Known already unless this app has never been highlighted; then its first frame has it.
    var emblem by remember { mutableStateOf(launcher.services.artwork.cachedLogo(app)?.let { Emblem(it.image ?: app.art.tile, isTile = it.image == null) }) }
    val shown = remember { Moving(0f) }
    LaunchedEffect(app) {
        val logo = launcher.services.artwork.logo(app)
        emblem = Emblem(logo ?: app.art.tile, isTile = logo == null)
        shown.animateTo(1f, Motion.dissolve())
    }
    Box(
        modifier.size(LogoPainter.WIDTH.dp, LogoPainter.HEIGHT.dp).semantics { contentDescription = app.label }.graphicsLayer {
            // Settles from a touch larger, as if coming into focus on top of the wallpaper.
            val scale = 1.05f - 0.05f * shown.value
            scaleX = scale * fit
            scaleY = scale * fit
            alpha = shown.value.coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
            transformOrigin = TransformOrigin(0.5f, 0f)
        },
        contentAlignment = Alignment.Center,
    ) {
        val now = emblem ?: return@Box
        if (now.isTile) {
            Spacer(
                Modifier.size(TILE_HEIGHT.dp * Tv.IconAspect, TILE_HEIGHT.dp)
                    .softShadow(TILE_HEIGHT.dp * Tv.IconCorner, alpha = 0.45f, drop = 18.dp)
                    .drawBehind { drawTile(now.image) }
            )
        } else {
            Spacer(Modifier.size(now.image.width.dp, now.image.height.dp).drawBehind { drawTile(now.image) })
        }
    }
}

@Composable
private fun BoxScope.AccessPrompt(launcher: LauncherState, slot: Swap.Slot<ShelfPage>) {
    val shelf = launcher.shelf
    val focused = shelf.entered && shelf.page === slot.value
    val pressed = focused && shelf.pressed
    val focus = remember { Moving(0f) }
    val press = remember { Moving(0f) }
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

/** Centres the logo between the clock and the Dock. */
private const val LOGO_TOP = 258f
private const val TILE_HEIGHT = 240f
private const val PROMPT_LOGO_TOP = 150f
private const val PROMPT_LOGO_FIT = 0.75f

/** Down to the middle of the screen once the Dock is gone. */
private const val OPEN_TRAVEL = (Tv.CanvasHeight - ShelfMetrics.DockTop) / 2
