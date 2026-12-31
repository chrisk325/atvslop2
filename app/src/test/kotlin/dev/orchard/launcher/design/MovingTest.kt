package dev.orchard.launcher.design

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TestMonotonicFrameClock
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class MovingTest {
    private fun TestScope.stage(): CoroutineScope = backgroundScope + TestMonotonicFrameClock(backgroundScope)

    @Test fun `it sets out with the very next frame and arrives exactly`() = runTest {
        val x = Moving(0f)
        x.moveTo(100f, Motion.focusIn(), stage())
        assertEquals("not before a frame", 0f, x.value, 0f)
        assertTrue(x.isRunning)
        advanceTimeBy(17)
        assertTrue("one frame later it has moved: ${x.value}", x.value > 0.5f)
        advanceTimeBy(3_000)
        assertEquals(100f, x.value, 0f)
        assertFalse(x.isRunning)
    }

    @Test fun `a new target takes over place and speed`() = runTest {
        val scope = stage()
        val x = Moving(0f)
        x.moveTo(100f, Motion.page(), scope)
        advanceTimeBy(100)
        var before = x.value
        advanceTimeBy(16)
        val speed = x.value - before
        before = x.value
        x.moveTo(-50f, Motion.page(), scope)
        advanceTimeBy(16)
        assertTrue("it still goes the old way for a moment: $before to ${x.value}", x.value > before)
        assertTrue("without a leap", abs(x.value - before) <= speed * 1.5f)
        advanceTimeBy(3_000)
        assertEquals(-50f, x.value, 0f)
    }

    @Test fun `whoever waits is told on arrival, or let go when another target takes over`() = runTest {
        val scope = stage()
        val x = Moving(0f)
        var first = "waiting"
        var second = "waiting"
        scope.launch {
            try {
                x.animateTo(1f, Motion.fade(200))
                first = "arrived"
            } finally {
                if (first == "waiting") first = "let go"
            }
        }
        advanceTimeBy(80)
        assertEquals("waiting", first)
        scope.launch { x.animateTo(0f, Motion.fade(200)); second = "arrived" }
        advanceTimeBy(32)
        assertEquals("let go", first)
        advanceTimeBy(300)
        assertEquals("arrived", second)
        assertEquals(0f, x.value, 0f)
    }

    @Test fun `giving up on it stops it where it is`() = runTest {
        val scope = stage()
        val x = Moving(0f)
        val job = scope.launch { x.animateTo(1f, Motion.fade(400)) }
        advanceTimeBy(200)
        job.cancel()
        advanceTimeBy(20)
        val left = x.value
        assertTrue(left > 0f && left < 1f)
        advanceTimeBy(500)
        assertEquals(left, x.value, 0f)
    }

    @Test fun `timed ones wait and take their time, springs settle on both axes`() = runTest {
        val scope = stage()
        val late = Moving(0f)
        late.moveTo(1f, Movement.Timed(160, Motion.EaseOut, delayMillis = 160), scope)
        val place = MovingOffset(Offset(10f, 20f))
        place.moveTo(Offset(300f, -40f), Motion.reflow(), scope)
        advanceTimeBy(140)
        assertEquals(0f, late.value, 0f)
        advanceTimeBy(120)
        assertTrue(late.value > 0.3f && late.value < 1f)
        advanceTimeBy(2_000)
        assertEquals(1f, late.value, 0f)
        assertEquals(Offset(300f, -40f), place.value)
    }

    @Test fun `putting it somewhere ends any movement`() = runTest {
        val x = Moving(0f)
        x.moveTo(100f, Motion.page(), stage())
        advanceTimeBy(64)
        x.snapTo(7f)
        advanceTimeBy(500)
        assertEquals(7f, x.value, 0f)
        assertEquals(7f, x.targetValue, 0f)
        assertFalse(x.isRunning)
    }
}
