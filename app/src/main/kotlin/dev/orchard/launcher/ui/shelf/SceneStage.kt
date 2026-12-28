package dev.orchard.launcher.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.model.SceneArt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The full-screen artworks currently dissolving into each other, bottom first. Layers only ever fade between where they
 * are and fully shown or gone, so a new target at any moment continues from what is on screen. There are never more than
 * [MAX_LAYERS]: what comes in beyond that waits for the bottom one to be covered, and only the latest is kept.
 */
@Stable
internal class SceneStage(private val scope: CoroutineScope) {
    @Stable
    class Layer(val art: SceneArt, drifts: Boolean) {
        val alpha = Animatable(0f)

        /** 0..1: how far the slow drift that follows the artwork's arrival has come. */
        val drift = Animatable(if (drifts) 0f else 1f)
    }

    val layers = mutableStateListOf<Layer>()
    private var waiting: Layer? = null

    /** The artwork that is, or is on its way to being, the only one. */
    var current: SceneArt? = null
        private set

    fun show(art: SceneArt, drifts: Boolean = true) {
        waiting = null
        if (current?.key == art.key) return
        val index = layers.indexOfFirst { it.art.key == art.key }
        if (index >= 0) {
            current = art
            layers.drop(index + 1).forEach { fade(it, 0f) }
            fade(layers[index], 1f)
        } else {
            arrive(Layer(art, drifts))
        }
    }

    private fun arrive(layer: Layer) {
        if (layers.size == MAX_LAYERS) {
            waiting = layer
            return
        }
        waiting = null
        current = layer.art
        layers += layer
        fade(layer, 1f)
        scope.launch { layer.drift.animateTo(1f, tween(DRIFT_MS, easing = Motion.EaseOut)) }
    }

    private fun fade(layer: Layer, to: Float) {
        scope.launch {
            layer.alpha.animateTo(to, Motion.dissolve())
            val index = layers.indexOf(layer)
            if (to == 0f) layers -= layer else if (index > 0) layers.removeRange(0, index)
            waiting?.let(::arrive)
        }
    }

    companion object {
        const val MAX_LAYERS = 3
        private const val DRIFT_MS = 2200
    }
}
