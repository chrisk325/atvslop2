package dev.orchard.launcher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePressTest {
    private val presses = HomePressClassifier(doubleMs = 300, longMs = 500)

    @Test fun `a tap acts the moment the button comes up`() {
        assertNull(presses.down(0))
        assertEquals(HomePress.Single, presses.up(90))
    }

    @Test fun `a second tap in time is a double press, reported as it goes down`() {
        presses.down(0)
        presses.up(90)
        assertEquals(HomePress.Double, presses.down(300))
        assertNull("its release must not act again", presses.up(380))
    }

    @Test fun `two slow taps are two single presses`() {
        presses.down(0)
        presses.up(90)
        assertNull(presses.down(500))
        assertEquals(HomePress.Single, presses.up(590))
    }

    @Test fun `a third tap right after a double press starts over`() {
        presses.down(0); presses.up(50); presses.down(150); presses.up(200)
        assertNull(presses.down(300))
        assertEquals(HomePress.Single, presses.up(350))
    }

    @Test fun `holding reports once while held`() {
        presses.down(0)
        assertNull("too early", presses.held(499))
        assertEquals(HomePress.Long, presses.held(500))
        assertNull(presses.held(700))
        assertNull(presses.up(900))
    }

    @Test fun `a late timer cannot turn a long press into a tap`() {
        presses.down(0)
        assertEquals(HomePress.Long, presses.up(650))
    }

    @Test fun `holding the second tap of a double press stays a double press`() {
        presses.down(0); presses.up(50)
        assertEquals(HomePress.Double, presses.down(150))
        assertNull(presses.held(700))
        assertNull(presses.up(800))
    }

    @Test fun `auto-repeat and stray releases are ignored`() {
        assertNull(presses.up(10))
        presses.down(100)
        assertNull(presses.down(150))
        assertEquals(HomePress.Single, presses.up(200))
    }

    @Test fun `a cancelled press does nothing and is no first half of a double`() {
        presses.down(0)
        presses.cancel()
        assertNull(presses.up(50))
        assertNull(presses.down(100))
        assertEquals(HomePress.Single, presses.up(150))
    }

    @Test fun `only a stock launcher's home screen counts, not its other windows`() {
        val google = "com.google.android.apps.tv.launcherx"
        assertTrue(StockLaunchers.isHome(google, "$google.home.HomeActivity", emptySet()))
        assertFalse(StockLaunchers.isHome(google, "$google.dashboard.QuickSettingsActivity", emptySet()))
        assertFalse(StockLaunchers.isHome(google, "android.widget.FrameLayout", emptySet()))
        assertTrue("found through the package manager", StockLaunchers.isHome("com.vendor.box", "com.vendor.box.Desk", setOf("com.vendor.box.Desk")))
        assertFalse(StockLaunchers.isHome("com.netflix.ninja", "com.netflix.ninja.MainActivity", emptySet()))
    }

    @Test fun `a launcher that keeps coming back wins for a while`() {
        val guard = TakeoverGuard(limit = 3, windowMs = 5_000, truceMs = 30_000)
        assertTrue(guard.shouldReplace("stock", 0))
        assertTrue(guard.shouldReplace("stock", 1_000))
        assertTrue(guard.shouldReplace("stock", 2_000))
        assertFalse(guard.shouldReplace("stock", 3_000))
        assertFalse(guard.shouldReplace("stock", 20_000))
        assertTrue(guard.shouldReplace("stock", 33_000))
    }

    @Test fun `normal use never trips the guard`() {
        val guard = TakeoverGuard(limit = 3, windowMs = 5_000)
        repeat(50) { assertTrue(guard.shouldReplace("stock", it * 6_000L)) }
    }

    @Test fun `a launcher the user opened on purpose is left alone until they return`() {
        val guard = TakeoverGuard()
        guard.userOpened("stock")
        assertFalse(guard.shouldReplace("stock", 0))
        assertTrue("another one is not", guard.shouldReplace("other", 0))
        guard.returned()
        assertTrue(guard.shouldReplace("stock", 10_000))
    }
}
