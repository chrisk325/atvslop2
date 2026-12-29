package dev.orchard.launcher.design

import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.VectorizedSpringSpec
import androidx.compose.animation.core.tween

/**
 * One motion vocabulary for the whole launcher, so every surface moves the way tvOS does:
 * focus arrives quickly with a hint of overshoot, focus leaves slower and without any, and large surfaces travel on
 * critically damped springs that can be interrupted at any moment without a velocity jump.
 */
object Motion {
    /** An element gaining focus. */
    fun <T> focusIn(): FiniteAnimationSpec<T> = FineSpring(0.74f, 420f)

    /** An element losing focus: longer than [focusIn], as in UIKit's focus coordinator. */
    fun <T> focusOut(): FiniteAnimationSpec<T> = FineSpring(1f, 190f)

    /** The remote's click travelling down into an element. */
    fun <T> press(): FiniteAnimationSpec<T> = FineSpring(0.9f, 1100f)
    fun <T> release(): FiniteAnimationSpec<T> = FineSpring(0.55f, 520f)

    /** Scrolling a page, or moving the dock and shelf. */
    fun <T> scroll(): FiniteAnimationSpec<T> = FineSpring(1f, 150f)

    /** [scroll] and its faster sibling for something measured in points, where a tenth is nothing to see. */
    fun <T> page(): FiniteAnimationSpec<T> = FineSpring(1f, 150f, threshold = 0.1f)
    fun <T> fastPage(): FiniteAnimationSpec<T> = FineSpring(1f, 480f, threshold = 0.1f)

    /** Icons flowing out of the way while one is being moved. */
    fun <T> reflow(): FiniteAnimationSpec<T> = FineSpring(0.82f, 260f)

    /** Panels: context menu, folder, Control Center. */
    fun <T> panelIn(): FiniteAnimationSpec<T> = FineSpring(0.8f, 300f)
    fun <T> panelOut(): FiniteAnimationSpec<T> = FineSpring(1f, 480f)

    /** An icon tilting towards the direction focus came from, then settling. */
    fun <T> tilt(): FiniteAnimationSpec<T> = FineSpring(0.5f, 170f)

    /** An app opening out of its icon, and closing back into it. */
    fun <T> launch(): FiniteAnimationSpec<T> = FineSpring(1f, 130f)

    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

    /** Full-screen artwork dissolves. */
    fun <T> dissolve(): FiniteAnimationSpec<T> = tween(durationMillis = 480, easing = CubicBezierEasing(0.33f, 0f, 0.3f, 1f))
    fun <T> fade(millis: Int = 220): FiniteAnimationSpec<T> = tween(durationMillis = millis, easing = CubicBezierEasing(0.33f, 0f, 0.3f, 1f))
}

/**
 * Compose ends a spring as soon as it is within 0.01 of its target. For a progress from 0 to 1 that carries something
 * across the screen this is a jump of 20 pixels in the last frame, so here it runs on until there is nothing to see.
 */
private class FineSpring<T>(private val dampingRatio: Float, private val stiffness: Float, private val threshold: Float = 0.0005f) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> {
        @Suppress("UNCHECKED_CAST")
        val threshold = if (converter === Float.VectorConverter) AnimationVector1D(threshold) as V else null
        return VectorizedSpringSpec(dampingRatio, stiffness, threshold)
    }
}
