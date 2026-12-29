package dev.orchard.launcher.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeyRouterTest {
    private val seen = mutableListOf<Pair<TvKey, KeyPhase>>()
    private var chosen = SpareButtons.NONE
    private val router = KeyRouter({ key, phase -> seen += key to phase; true }) { chosen }

    private fun tap(code: Int): Boolean {
        val down = router.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, code))
        return router.dispatch(KeyEvent(KeyEvent.ACTION_UP, code)) && down
    }

    @Test fun `the chosen button opens the App Switcher and others keep their job`() {
        assertFalse("not chosen yet", tap(KeyEvent.KEYCODE_PROG_RED))
        assertTrue(seen.isEmpty())

        chosen = KeyEvent.KEYCODE_PROG_RED
        assertTrue(tap(KeyEvent.KEYCODE_PROG_RED))
        assertEquals(listOf(TvKey.Switcher to KeyPhase.Press, TvKey.Switcher to KeyPhase.Click, TvKey.Switcher to KeyPhase.Release), seen)
        seen.clear()
        assertTrue(tap(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(TvKey.Up, seen.first().first)
    }

    @Test fun `a button with a job can be chosen too`() {
        chosen = KeyEvent.KEYCODE_MENU
        tap(KeyEvent.KEYCODE_MENU)
        assertTrue(seen.all { it.first == TvKey.Switcher })
    }

    @Test fun `buttons nobody can spare are not offered`() {
        for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP, SpareButtons.NONE)) {
            assertFalse(KeyEvent.keyCodeToString(code), SpareButtons.isSpare(code))
        }
        for (code in listOf(KeyEvent.KEYCODE_PROG_BLUE, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_BUTTON_3, 312)) assertTrue(SpareButtons.isSpare(code))
    }

    @Test fun `buttons have readable names`() {
        assertEquals("Red", SpareButtons.nameOf(KeyEvent.KEYCODE_PROG_RED))
        assertEquals("Button 9999", SpareButtons.nameOf(9999))
    }
}
