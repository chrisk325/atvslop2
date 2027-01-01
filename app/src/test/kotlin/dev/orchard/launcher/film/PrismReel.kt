package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A walk through Prism at 60 frames per second: `-Pfilms=true --tests '*PrismReel*'`. */
@RunWith(RobolectricTestRunner::class)
class PrismReel {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun Film.tap(key: TvKey, ms: Int) {
        ui { onKey(key, KeyPhase.Press); onKey(key, KeyPhase.Release) }
        run(ms)
    }

    @Test fun clip() {
        assumeTrue(System.getProperty("films") == "true")
        // Everything that is about to be shown has been seen once, as it would have been prepared on a TV.
        val film = Film(rule, PrismFilmTest.world("tide"))
        film.start()
        repeat(40) { Thread.sleep(25); film.run(16) }
        film.run(1600)
        film.record("clip-prism")
        film.run(500)
        repeat(3) { film.tap(TvKey.Right, 520) }
        repeat(3) { film.tap(TvKey.Left, 220) }
        film.run(500)
        film.tap(TvKey.Down, 900)
        repeat(3) { film.tap(TvKey.Right, 560) }
        film.tap(TvKey.Down, 700)
        film.tap(TvKey.Down, 900)
        film.press(TvKey.Back, settle = 900)
        film.hold(TvKey.Select, settle = 700)
        film.tap(TvKey.Right, 260)
        film.tap(TvKey.Down, 360)
        film.press(TvKey.Back, settle = 500)
        film.ui { open(Overlay.ControlCenter) }
        film.run(1100)
        film.tap(TvKey.Right, 260)
        film.tap(TvKey.Down, 300)
        film.press(TvKey.Back, settle = 500)
        film.ui { prism.openSheet() }
        film.run(1000)
        film.tap(TvKey.Right, 260)
        film.tap(TvKey.Down, 400)
        film.press(TvKey.Back, settle = 900)
        film.ui { open(Overlay.Switcher) }
        film.run(1000)
        film.tap(TvKey.Right, 500)
        film.press(TvKey.Back, settle = 700)
        film.cut()
    }
}
