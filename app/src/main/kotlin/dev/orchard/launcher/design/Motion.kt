package dev.orchard.launcher.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * One motion vocabulary for the whole launcher, so every surface moves the way tvOS does:
 * focus arrives quickly with a hint of overshoot, focus leaves slower and without any, and large surfaces travel on
 * critically damped springs that can be interrupted at any moment without a velocity jump.
 */
object Motion {
    /** An element gaining focus. */
    fun <T> focusIn(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.74f, stiffness = 420f)

    /** An element losing focus: longer than [focusIn], as in UIKit's focus coordinator. */
    fun <T> focusOut(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 190f)

    /** The remote's click travelling down into an element. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.9f, stiffness = 1100f)
    fun <T> release(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.55f, stiffness = 520f)

    /** Scrolling a page, or moving the dock and shelf. */
    fun <T> scroll(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 150f)

    /** Icons flowing out of the way while one is being moved. */
    fun <T> reflow(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.82f, stiffness = 260f)

    /** Panels: context menu, folder, Control Center. */
    fun <T> panelIn(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 300f)
    fun <T> panelOut(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 480f)

    /** An icon tilting towards the direction focus came from, then settling. */
    fun <T> tilt(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.5f, stiffness = 170f)

    /** An app opening out of its icon, and closing back into it. */
    fun <T> launch(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 130f)

    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

    /** Full-screen artwork dissolves. */
    fun <T> dissolve(): FiniteAnimationSpec<T> = tween(durationMillis = 480, easing = CubicBezierEasing(0.33f, 0f, 0.3f, 1f))
    fun <T> fade(millis: Int = 220): FiniteAnimationSpec<T> = tween(durationMillis = millis, easing = CubicBezierEasing(0.33f, 0f, 0.3f, 1f))
}
