package dev.orchard.launcher.design

import android.view.Choreographer
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.WeakHashMap
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** How something gets from one place to another. [Motion] has all the ways the launcher uses. */
sealed interface Movement {
    /** Ends once it is, and stays, within [threshold] of its target. */
    class Spring(damping: Float, stiffness: Float, internal val threshold: Float) : Movement {
        internal val critical = damping >= 1f
        internal val omega = sqrt(stiffness)
        internal val decay = damping.coerceAtMost(1f) * omega
        internal val ringing = omega * sqrt((1f - damping * damping).coerceAtLeast(0f))
    }

    class Timed(internal val millis: Int, internal val easing: Easing, internal val delayMillis: Int = 0) : Movement
}

/** One number on its way. */
private class Track(var value: Float) {
    var target = value
    var velocity = 0f
    private var by: Movement? = null
    private var from = value
    private var elapsed = 0f
    private var a = 0f
    private var b = 0f

    fun rest(at: Float) {
        value = at
        target = at
        velocity = 0f
    }

    fun head(to: Float, by: Movement, speed: Float) {
        this.by = by
        from = value
        target = to
        velocity = speed
        elapsed = 0f
        if (by !is Movement.Spring) return
        a = value - to
        b = if (by.critical) speed + by.omega * a else (speed + by.decay * a) / by.ringing
    }

    /** True once there is nothing left to see. */
    fun advance(seconds: Float, coarseness: Float): Boolean {
        elapsed += seconds
        val done = when (val by = by) {
            is Movement.Spring -> spring(by, coarseness)
            is Movement.Timed -> timed(by, seconds)
            null -> true
        }
        if (done) rest(target)
        return done
    }

    /** The exact solution for this moment, so uneven frames do not change the path. */
    private fun spring(by: Movement.Spring, coarseness: Float): Boolean {
        val fade = exp(-by.decay * elapsed)
        val x: Float
        val reach: Float
        if (by.critical) {
            x = (a + b * elapsed) * fade
            velocity = b * fade - by.omega * x
            reach = (abs(a) + abs(b) * elapsed) * fade
        } else {
            val c = cos(by.ringing * elapsed)
            val s = sin(by.ringing * elapsed)
            x = (a * c + b * s) * fade
            velocity = by.ringing * (b * c - a * s) * fade - by.decay * x
            reach = (abs(a) + abs(b)) * fade
        }
        value = target + x
        return reach < maxOf(by.threshold, coarseness)
    }

    private fun timed(by: Movement.Timed, seconds: Float): Boolean {
        val t = (elapsed * 1000f - by.delayMillis) / by.millis
        if (t >= 1f) return true
        val before = value
        value = from + (target - from) * if (t <= 0f) 0f else by.easing.transform(t)
        velocity = if (seconds > 0f) (value - before) / seconds else 0f
        return false
    }
}

/**
 * Something that moves. Used like Compose's `Animatable`: a new target takes over at any moment without a jump, and
 * [animateTo] returns on arrival, or is cancelled if something else takes over.
 *
 * Compose runs a coroutine for every animation in every frame, and what they change shows a frame or two late. Focus
 * moving along the Dock starts a dozen at once, which is most of what a slow TV has time for. Here one callback per frame
 * moves everything, and the first frame after a key press already shows it.
 */
@Stable
abstract class Mover internal constructor(internal val coarseness: Float) {
    private var beat: Beat? = null
    private var waiting: CancellableContinuation<Unit>? = null
    private var running by mutableStateOf(false)

    val isRunning: Boolean get() = running

    /** Moves on by one frame. True on arrival. */
    internal abstract fun advance(seconds: Float): Boolean

    internal val isMoving: Boolean get() = beat != null

    /** What waits for the arrival, to be told once everything else has moved, too. */
    internal fun arrived(): CancellableContinuation<Unit>? {
        beat = null
        running = false
        return waiting.also { waiting = null }
    }

    /** Leaves it where it is right now. */
    protected fun halt() {
        val beat = beat
        val waiting = arrived()
        beat?.left()
        waiting?.cancel()
    }

    internal fun depart(on: Beat, context: CoroutineContext) {
        beat = on
        running = true
        on.join(this, context)
    }

    protected suspend fun awaitArrival() {
        if (!isMoving) return
        suspendCancellableCoroutine { caller ->
            waiting = caller
            caller.invokeOnCancellation { if (waiting === caller) { waiting = null; halt() } }
        }
    }
}

/** A number that moves. */
class Moving(initial: Float) : Mover(coarseness = 0f) {
    private val track = Track(initial)
    private val shown = mutableFloatStateOf(initial)
    private val target = mutableFloatStateOf(initial)

    val value: Float get() = shown.floatValue
    val targetValue: Float get() = target.floatValue

    fun snapTo(to: Float) {
        halt()
        track.rest(to)
        shown.floatValue = to
        target.floatValue = to
    }

    /** Sets out at once; the frame clock is that of [scope]. */
    fun moveTo(to: Float, by: Movement, scope: CoroutineScope, initialVelocity: Float = track.velocity) =
        moveTo(to, by, scope.coroutineContext, initialVelocity)

    private fun moveTo(to: Float, by: Movement, context: CoroutineContext, initialVelocity: Float) {
        halt()
        target.floatValue = to
        if (track.value == to && initialVelocity == 0f) return track.rest(to)
        track.head(to, by, initialVelocity)
        depart(Beat.of(context), context)
    }

    suspend fun animateTo(to: Float, by: Movement, initialVelocity: Float = track.velocity) {
        moveTo(to, by, currentCoroutineContext(), initialVelocity)
        awaitArrival()
    }

    override fun advance(seconds: Float): Boolean = track.advance(seconds, coarseness).also { shown.floatValue = track.value }
}

/** Several numbers that move together, measured in points or pixels. */
sealed class MovingShape<T>(initial: T, size: Int) : Mover(coarseness = 0.05f) {
    private val tracks = Array(size) { Track(0f) }
    private val numbers = FloatArray(size)
    private var shown by mutableStateOf(initial)

    val value: T get() = shown
    var targetValue: T by mutableStateOf(initial)
        private set

    protected abstract fun T.into(numbers: FloatArray)
    protected abstract fun of(numbers: FloatArray): T

    protected fun begin(at: T) {
        at.into(numbers)
        tracks.forEachIndexed { i, track -> track.rest(numbers[i]) }
    }

    fun snapTo(to: T) {
        halt()
        begin(to)
        shown = to
        targetValue = to
    }

    /** Sets out at once; the frame clock is that of [scope]. */
    fun moveTo(to: T, by: Movement, scope: CoroutineScope) = moveTo(to, by, scope.coroutineContext)

    private fun moveTo(to: T, by: Movement, context: CoroutineContext) {
        halt()
        targetValue = to
        if (shown == to && tracks.all { it.velocity == 0f }) return
        to.into(numbers)
        tracks.forEachIndexed { i, track -> track.head(numbers[i], by, track.velocity) }
        depart(Beat.of(context), context)
    }

    suspend fun animateTo(to: T, by: Movement) {
        moveTo(to, by, currentCoroutineContext())
        awaitArrival()
    }

    override fun advance(seconds: Float): Boolean {
        var done = true
        for (i in tracks.indices) {
            if (!tracks[i].advance(seconds, coarseness)) done = false
            numbers[i] = tracks[i].value
        }
        shown = of(numbers)
        return done
    }
}

class MovingOffset(initial: Offset) : MovingShape<Offset>(initial, 2) {
    init { begin(initial) }

    override fun Offset.into(numbers: FloatArray) {
        numbers[0] = x
        numbers[1] = y
    }

    override fun of(numbers: FloatArray) = Offset(numbers[0], numbers[1])
}

class MovingRect(initial: Rect) : MovingShape<Rect>(initial, 4) {
    init { begin(initial) }

    override fun Rect.into(numbers: FloatArray) {
        numbers[0] = left
        numbers[1] = top
        numbers[2] = right
        numbers[3] = bottom
    }

    override fun of(numbers: FloatArray) = Rect(numbers[0], numbers[1], numbers[2], numbers[3])
}

/** Moves everything that is on its way, once per frame. Main thread only. */
internal abstract class Beat {
    private val movers = ArrayList<Mover>()
    private val arrivals = ArrayList<CancellableContinuation<Unit>>()
    private var stepping = false
    private var ticking = false
    private var last = NEVER

    protected abstract fun start(context: CoroutineContext)

    fun join(mover: Mover, context: CoroutineContext) {
        if (mover !in movers) movers += mover
        if (ticking) return
        ticking = true
        last = NEVER
        start(context)
    }

    /** Something has stopped halfway; it is dropped with the next frame. */
    fun left() {
        if (!stepping) movers.removeAll { !it.isMoving }
    }

    /** True while there is anything left to move. */
    protected fun step(now: Long): Boolean {
        // A frame that took too long must not be followed by a leap: things then arrive a little later instead.
        val seconds = if (last == NEVER) FIRST else ((now - last) / 1e9f).coerceIn(0f, LONGEST)
        last = now
        stepping = true
        for (i in movers.indices) {
            val mover = movers[i]
            if (mover.isMoving && mover.advance(seconds)) mover.arrived()?.let(arrivals::add)
        }
        stepping = false
        movers.removeAll { !it.isMoving }
        // Compose would only notice after this frame has been drawn.
        Snapshot.sendApplyNotifications()
        if (arrivals.isNotEmpty()) {
            val told = arrivals.toTypedArray()
            arrivals.clear()
            told.forEach { if (it.isActive) it.resume(Unit) }
        }
        ticking = movers.isNotEmpty()
        return ticking
    }

    /** The display's own frames. */
    private object Display : Beat(), Choreographer.FrameCallback {
        override fun start(context: CoroutineContext) = Choreographer.getInstance().postFrameCallback(this)

        override fun doFrame(now: Long) {
            if (step(now)) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** The frames of a test. */
    private class Clocked : Beat() {
        override fun start(context: CoroutineContext) {
            CoroutineScope(context.minusKey(Job)).launch {
                do { val more = context.clock.withFrameNanos { step(it) } } while (more)
            }
        }
    }

    companion object {
        private const val NEVER = Long.MIN_VALUE

        /** The first frame after a key press moves already. */
        private const val FIRST = 1 / 60f
        private const val LONGEST = 0.04f
        private val others = WeakHashMap<MonotonicFrameClock, Beat>()

        fun of(context: CoroutineContext): Beat =
            if (context[ContinuationInterceptor] is AndroidUiDispatcher) Display
            else others.getOrPut(context.clock) { Clocked() }
    }
}

private val CoroutineContext.clock: MonotonicFrameClock get() = this[MonotonicFrameClock] ?: error("Nothing can move without a frame clock")
