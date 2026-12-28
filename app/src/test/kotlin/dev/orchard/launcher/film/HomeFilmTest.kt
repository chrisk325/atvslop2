package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LauncherSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Dock, the grid and edit mode, photographed at rest and halfway through every move. */
@RunWith(RobolectricTestRunner::class)
class HomeFilmTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun move(film: Film, key: TvKey, ms: Int) {
        film.ui { onKey(key, KeyPhase.Press); onKey(key, KeyPhase.Release) }
        film.run(ms)
    }

    @Test fun browsing() {
        val film = Film(rule)
        film.start()
        film.run(120)
        film.still("home-01-arriving")
        film.run(1200)
        film.still("home-02-rest")
        move(film, TvKey.Right, 90)
        film.still("home-03-focus-moving")
        film.run(500)
        move(film, TvKey.Down, 130)
        film.still("home-04-scrolling")
        film.run(900)
        film.still("home-05-first-row")
        move(film, TvKey.Down, 700)
        film.still("home-06-second-row")
        repeat(3) { move(film, TvKey.Down, 100) }
        film.run(900)
        film.still("home-07-last-row")
    }
}
