package dev.orchard.launcher.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.GlassTint
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.glass
import kotlinx.coroutines.delay

private enum class Button { Select, PlayPause, Back }

private class Hint(val button: Button, val text: String)

private enum class HintSet(vararg val hints: Hint) {
    Idle(Hint(Button.Select, "Move"), Hint(Button.Select, "Hold for More"), Hint(Button.Back, "Done")),
    Carrying(Hint(Button.Select, "Drop"), Hint(Button.PlayPause, "Make a Folder"), Hint(Button.Back, "Done")),
    CarryingFolder(Hint(Button.Select, "Drop"), Hint(Button.Back, "Done")),
    Forming(Hint(Button.Select, "Create Folder"), Hint(Button.Back, "Cancel")),
    Joining(Hint(Button.Select, "Add to Folder"), Hint(Button.Back, "Cancel")),
}

/** What the remote does in edit mode: a glass bar that slides in from the bottom. */
@Composable
internal fun EditHints(home: HomeState) {
    val present by remember(home) { derivedStateOf { home.editing || home.wobble.value > 0f } }
    if (!present) return
    val slide = remember { Animatable(0f) }
    LaunchedEffect(home.editing) { slide.animateTo(if (home.editing) 1f else 0f, if (home.editing) Motion.panelIn() else Motion.panelOut()) }
    val drop = { (1f - slide.value) * 96f }
    val x = (Tv.CanvasWidth - WIDTH) / 2f
    Box(
        Modifier
            .offset(x.dp, TOP.dp)
            .size(WIDTH.dp, HEIGHT.dp)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                translationY = drop() * density
                alpha = slide.value.coerceIn(0f, 1f)
            }
            .glass(radius = (HEIGHT / 2).dp, origin = { Offset(x, TOP + drop()) * home.density }, tint = GlassTint.Thick)
    ) {
        val current = when {
            home.mergeTarget != null -> if (home.isFolder(home.mergeTarget)) HintSet.Joining else HintSet.Forming
            home.carried != null -> if (home.isFolder(home.carried)) HintSet.CarryingFolder else HintSet.Carrying
            else -> HintSet.Idle
        }
        HintSet.entries.forEach { set -> HintRow(set, shown = set == current) }
    }
}

@Composable
private fun HintRow(set: HintSet, shown: Boolean) {
    val alpha = remember { Animatable(if (shown) 1f else 0f) }
    LaunchedEffect(shown) {
        // One set leaves before the next arrives: two lines of text on top of each other cannot be read.
        if (shown && alpha.value < 1f) delay(90)
        alpha.animateTo(if (shown) 1f else 0f, Motion.fade(if (shown) 180 else 90))
    }
    Row(
        Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            this.alpha = alpha.value
        },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        set.hints.forEachIndexed { i, hint ->
            if (i > 0) Spacer(Modifier.size(52.dp))
            Spacer(Modifier.size(34.dp).drawBehind { drawButton(hint.button) })
            Spacer(Modifier.size(14.dp))
            TvText(hint.text, TvType.Caption1)
        }
    }
}

/** The remote's buttons, as seen on the remote. */
private fun DrawScope.drawButton(button: Button) {
    val line = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val u = size.width / 34f
    drawCircle(Color.White, radius = 15.5f * u, style = line)
    when (button) {
        Button.Select -> drawCircle(Color.White, radius = 8.5f * u)
        Button.Back -> drawPath(
            Path().apply { moveTo(19.4f * u, 10.6f * u); lineTo(13f * u, 17f * u); lineTo(19.4f * u, 23.4f * u) },
            Color.White, style = line,
        )
        Button.PlayPause -> {
            drawPath(
                Path().apply { moveTo(9.6f * u, 12.2f * u); lineTo(17f * u, 17f * u); lineTo(9.6f * u, 21.8f * u); close() },
                Color.White,
            )
            drawLine(Color.White, Offset(20.2f * u, 12.6f * u), Offset(20.2f * u, 21.4f * u), line.width, StrokeCap.Round)
            drawLine(Color.White, Offset(24.6f * u, 12.6f * u), Offset(24.6f * u, 21.4f * u), line.width, StrokeCap.Round)
        }
    }
}

private const val WIDTH = 690f
private const val HEIGHT = 68f
private const val TOP = Tv.CanvasHeight - 40f - HEIGHT
