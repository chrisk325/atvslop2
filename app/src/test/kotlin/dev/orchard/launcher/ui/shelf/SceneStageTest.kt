package dev.orchard.launcher.ui.shelf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TestMonotonicFrameClock
import dev.orchard.launcher.model.SceneArt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalTime
import kotlin.math.abs
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class SceneStageTest {
    private val arts = List(6) { SceneArt("$it", ImageBitmap(1, 1), ImageBitmap(1, 1), Color.Black) }

    /** How much of each artwork reaches the eye through the layers above it. */
    private fun SceneStage.visible(): Map<String, Float> {
        var through = 1f
        val seen = HashMap<String, Float>()
        for (layer in layers.reversed()) {
            seen[layer.art.key] = through * layer.alpha.value
            through *= 1f - layer.alpha.value
        }
        return seen
    }

    @Test fun anyInterruptionContinuesFromWhatIsOnScreen() = runTest {
        val stage = SceneStage(backgroundScope + TestMonotonicFrameClock(backgroundScope))
        val random = Random(7)
        var last = arts[0]
        var before = stage.visible()
        repeat(600) { frame ->
            if (frame % 7 == 0 && random.nextFloat() < 0.6f) stage.show(arts.random(random).also { last = it })
            advanceTimeBy(16)
            val now = stage.visible()
            assertTrue("${stage.layers.size} layers", stage.layers.size <= SceneStage.MAX_LAYERS)
            for (key in before.keys + now.keys) {
                val jump = abs((now[key] ?: 0f) - (before[key] ?: 0f))
                assertTrue("artwork $key jumped by $jump in frame $frame", jump < 0.14f)
            }
            before = now
        }
        advanceTimeBy(3_000)
        assertEquals(listOf(last.key), stage.layers.map { it.art.key })
        assertEquals(1f, stage.layers.single().alpha.value, 0f)
    }

    @Test fun goingBackMidwayReversesTheFade() = runTest {
        val stage = SceneStage(backgroundScope + TestMonotonicFrameClock(backgroundScope))
        stage.show(arts[0])
        advanceTimeBy(1_000)
        stage.show(arts[1])
        advanceTimeBy(200)
        stage.show(arts[0])
        assertEquals("no third layer for an artwork that is already there", 2, stage.layers.size)
        advanceTimeBy(1_000)
        assertEquals(listOf("0"), stage.layers.map { it.art.key })
    }

    @Test fun theClockReadsLikeAppleTv() {
        assertEquals("9:41", formatTime(LocalTime.of(9, 41), use24h = false))
        assertEquals("9:41", formatTime(LocalTime.of(21, 41), use24h = false))
        assertEquals("12:05", formatTime(LocalTime.of(0, 5), use24h = false))
        assertEquals("12:05", formatTime(LocalTime.of(12, 5), use24h = false))
        assertEquals("21:41", formatTime(LocalTime.of(21, 41), use24h = true))
        assertEquals("09:05", formatTime(LocalTime.of(9, 5), use24h = true))
    }
}
