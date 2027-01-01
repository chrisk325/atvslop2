package dev.orchard.launcher.system

import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.fake.FakeSettings
import dev.orchard.launcher.model.GlassQuality
import dev.orchard.launcher.model.LauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PerformanceGovernorTest {
    private val budget = 16_666_667L
    private val fine = budget
    private val slow = budget * 2
    private var clock = 0L

    /** Feeds [count] back-to-back frames, every [lateEvery]th one slow; true if any of them called for cheaper glass. */
    private fun JankMeter.play(count: Int, lateEvery: Int = Int.MAX_VALUE): Boolean = (1..count).count { i ->
        val duration = if (i % lateEvery == 0) slow else fine
        frame(clock, duration, budget).also { clock += maxOf(budget, duration) }
    } > 0

    @Test fun `smooth motion never steps down`() = assertFalse(JankMeter().play(5_000))

    @Test fun `one frame in ten late is tolerated`() = assertFalse(JankMeter().play(5_000, lateEvery = 10))

    @Test fun `sustained jank steps down, but not on the first bad stretch`() {
        val meter = JankMeter(window = 120, settle = 0)
        assertFalse(meter.play(121, lateEvery = 2))
        assertTrue(meter.play(121, lateEvery = 2))
    }

    @Test fun `a good stretch in between forgives`() {
        val meter = JankMeter(window = 120, settle = 0)
        repeat(6) {
            assertFalse(meter.play(120, lateEvery = 2))
            assertFalse(meter.play(120))
        }
    }

    @Test fun `start-up frames are not held against the glass`() {
        val meter = JankMeter(window = 100, settle = 200)
        assertFalse(meter.play(200, lateEvery = 1))
        assertFalse(meter.play(1_000))
    }

    @Test fun `lone slow frames after a pause are ignored`() {
        val meter = JankMeter(window = 10, settle = 0)
        repeat(500) {
            assertFalse(meter.frame(clock, slow, budget))
            clock += 1_000_000_000L
        }
    }

    @Test fun `tiers get cheaper, but the blur stays`() {
        assertEquals(GlassTier.Frosted, GlassTier.Liquid.cheaper())
        assertNull(GlassTier.Frosted.cheaper())
        assertNull(GlassTier.Reduced.cheaper())
    }

    @Test fun `what was learned survives a restart, binds only Auto, and is forgotten when glass is chosen by hand`() {
        val context = RuntimeEnvironment.getApplication()
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        context.getSharedPreferences("performance", 0).edit().putString("glass_limit", "Frosted").putLong("glass_limit_installed", installed).commit()
        val settings = FakeSettings(LauncherSettings())
        val governor = PerformanceGovernor(context, CoroutineScope(Dispatchers.Unconfined + Job()), settings, lowRam = false)
        assertEquals(GlassTier.Frosted, governor.tier(GlassQuality.Auto))
        assertEquals(GlassTier.Liquid, governor.tier(GlassQuality.Liquid))

        settings.update { it.copy(glass = GlassQuality.Liquid) }
        settings.update { it.copy(glass = GlassQuality.Auto) }
        assertEquals(GlassTier.Liquid, governor.tier(GlassQuality.Auto))
        assertNull(context.getSharedPreferences("performance", 0).getString("glass_limit", null))
    }

    @Test fun `another installation starts over`() {
        val context = RuntimeEnvironment.getApplication()
        // As versions before 1.2 left it, too.
        for (at in listOf(null, 5L)) {
            context.getSharedPreferences("performance", 0).edit().putString("glass_limit", "Reduced").apply { if (at != null) putLong("glass_limit_installed", at) }.commit()
            val governor = PerformanceGovernor(context, CoroutineScope(Dispatchers.Unconfined + Job()), FakeSettings(LauncherSettings()), lowRam = false)
            assertEquals(GlassTier.Liquid, governor.tier(GlassQuality.Auto))
        }
    }

    @Test fun `the display is only disturbed to leave a film rate, or when it does not show`() {
        val film = ScreenMode(1, 1920, 1080, 23.976f)
        val pal = ScreenMode(2, 1920, 1080, 50f)
        val ntsc = ScreenMode(3, 1920, 1080, 60f)
        val fast = ScreenMode(4, 1920, 1080, 120f)
        val uhd = ScreenMode(5, 3840, 2160, 60f)
        val modes = listOf(film, pal, ntsc, uhd)
        assertEquals(ntsc, betterMode(film, modes))
        assertNull(betterMode(pal, modes))
        assertNull(betterMode(ntsc, modes + fast))
        assertEquals(fast, betterMode(ntsc, modes + fast, seamless = setOf(120f)))
        assertNull("never change resolution", betterMode(ScreenMode(6, 3840, 2160, 30f), listOf(ntsc, fast)))
    }
}
