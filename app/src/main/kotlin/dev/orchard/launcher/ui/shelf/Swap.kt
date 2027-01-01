package dev.orchard.launcher.ui.shelf

import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Movement
import dev.orchard.launcher.design.Moving
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shows one thing at a time. The old one starts to leave at once; the new one is composed only when the choice has held
 * still for a moment, so running along the Dock or a row costs no more than a fade.
 */
@Stable
internal class Swap<T : Any>(private val scope: CoroutineScope) {
    /** [dx], [dy]: the direction focus travelled to get here. [outX], [outY]: the one it left in. */
    @Stable
    class Slot<T>(val value: T, val dx: Float, val dy: Float) {
        /** Runs linearly 0..1 over [ENTER_MS]; see [part]. */
        val enter = Moving(0f)

        /** 1 while wanted, 0 = gone. */
        val stay = Moving(1f)
        var outX = 0f
            private set
        var outY = 0f
            private set
        internal var leaving = false
            private set

        internal fun leave(dx: Float, dy: Float) {
            leaving = true
            outX = dx
            outY = dy
        }

        internal fun remain() {
            leaving = false
        }

        /** Progress of the [index]th part to arrive, eased. */
        fun part(index: Float): Float {
            val left = 1f - ((enter.value * ENTER_MS - index * STAGGER_MS) / PART_MS).coerceIn(0f, 1f)
            return 1f - left * left * left
        }
    }

    val slots = mutableStateListOf<Slot<T>>()
    private var wanted: T? = null
    private var pending: Job? = null

    /** Everything already here leaves; [value] arrives, right away if [now]. */
    fun show(value: T?, dx: Float = 0f, dy: Float = 0f, now: Boolean = false) {
        val waiting = pending?.isActive == true
        if (value === wanted && !(now && waiting)) return
        val first = wanted == null
        val running = waiting || slots.any { !it.leaving && it.enter.isRunning }
        wanted = value
        pending?.cancel()
        slots.forEach { if (it.value !== value) leave(it, dx, dy) }
        if (value == null) return
        val here = slots.firstOrNull { it.value === value }
        when {
            here != null -> stay(here)
            now || first -> arrive(value, dx, dy)
            else -> pending = scope.launch {
                delay(if (running) RUN_SETTLE_MS else SETTLE_MS)
                arrive(value, dx, dy)
            }
        }
    }

    private fun arrive(value: T, dx: Float, dy: Float) {
        val slot = Slot(value, dx, dy)
        slots += slot
        slot.enter.moveTo(1f, Entrance, scope)
    }

    private fun stay(slot: Slot<T>) {
        if (!slot.leaving) return
        slot.remain()
        slot.stay.moveTo(1f, Exit, scope)
    }

    private fun leave(slot: Slot<T>, dx: Float, dy: Float) {
        if (slot.leaving) return
        slot.leave(dx, dy)
        scope.launch {
            slot.stay.animateTo(0f, Exit)
            slots -= slot
        }
    }

    companion object {
        const val ENTER_MS = 620
        private const val PART_MS = 420f
        private const val STAGGER_MS = 40f
        private const val LEAVE_MS = 150
        private const val SETTLE_MS = 90L

        /** After the first of several quick moves: longer than the repeats of a held button are apart. */
        private const val RUN_SETTLE_MS = 150L
        private val Entrance = Movement.Timed(ENTER_MS, LinearEasing)
        private val Exit = Motion.fade(LEAVE_MS)
    }
}
