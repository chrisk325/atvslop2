package dev.orchard.launcher.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import dev.orchard.launcher.design.Motion

@Stable
private class Slide<T>(val value: T, shown: Float) {
    val shown = Animatable(shown)
}

/**
 * Cross-dissolves to [content] of the latest [value]. Changing it again half way, as happens when a direction is held
 * down, turns the running dissolve around instead of cutting.
 */
@Composable
fun <T> Dissolve(
    value: T,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.TopStart,
    /** How much smaller something is while it is not fully there. */
    grow: Float = 0f,
    /** Lets the old one leave before the new one comes, for text that would be unreadable on top of other text. */
    inTurn: Boolean = false,
    content: @Composable (T) -> Unit,
) {
    val slides = remember { mutableStateListOf(Slide(value, 1f)) }
    LaunchedEffect(value) {
        if (slides.last().value == value) return@LaunchedEffect
        val back = slides.firstOrNull { it.value == value }
        if (back != null) slides -= back
        slides += back ?: Slide(value, 0f)
    }
    Box(modifier, contentAlignment = alignment) {
        slides.forEach { slide ->
            key(slide) {
                val current = slide === slides.last()
                LaunchedEffect(current) {
                    slide.shown.animateTo(if (current) 1f else 0f, Motion.fade())
                    if (!current) slides -= slide
                }
                Box(
                    Modifier.graphicsLayer {
                        val shown = slide.shown.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = if (inTurn) (shown * 2f - 1f).coerceAtLeast(0f) else shown
                        scaleX = 1f - grow * (1f - shown)
                        scaleY = scaleX
                    }
                ) { content(slide.value) }
            }
        }
    }
}
