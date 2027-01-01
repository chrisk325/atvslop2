package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.hide
import dev.orchard.launcher.model.moveNode
import dev.orchard.launcher.model.unhide
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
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

    @Test fun editing() {
        val film = Film(rule)
        film.start()
        film.run(1200)
        move(film, TvKey.Down, 700)
        film.ui { home.beginEditing(home.composed.first { it.focused }.key) }
        film.run(160)
        film.still("edit-01-starting")
        film.run(700)
        film.still("edit-02-picked-up")
        move(film, TvKey.Right, 120)
        film.still("edit-03-reflow-sideways")
        film.run(500)
        move(film, TvKey.Down, 140)
        film.still("edit-04-reflow-down")
        film.run(700)
        move(film, TvKey.Up, 500)
        move(film, TvKey.Up, 130)
        film.still("edit-05-into-dock")
        film.run(700)
        film.still("edit-06-in-dock")
        move(film, TvKey.Down, 600)
        film.press(TvKey.PlayPause, settle = 90)
        film.still("edit-07-merging")
        film.run(600)
        film.still("edit-08-merge")
        film.press(TvKey.Select, settle = 0)
        film.run(60)
        film.still("edit-09-folder-forming")
        film.run(700)
        film.still("edit-10-folder")
        film.press(TvKey.Back, settle = 120)
        film.still("edit-11-settling")
        film.run(1000)
        film.still("edit-12-done")
        assertFalse(film.launcher.home.editing)
    }

    @Test fun sixColumnsAndFolder() {
        val film = Film(rule, FakeWorld(LauncherSettings(look = Look.Classic, columns = 6, onboardingDone = true, screensaverMinutes = 0)))
        film.start()
        film.run(1200)
        film.still("six-01-rest")
        move(film, TvKey.Down, 600)
        move(film, TvKey.Right, 300)
        move(film, TvKey.Down, 900)
        film.still("six-02-folder-focused")
    }

    @Test fun immersionAndRemoval() {
        val film = Film(rule)
        film.start()
        film.run(1200)
        film.ui { scope.launch { home.immersion.animateTo(1f, Motion.scroll()) } }
        film.run(160)
        film.still("dock-01-sliding-out")
        film.run(1000)
        film.still("dock-02-gone")
        film.ui { scope.launch { home.immersion.snapTo(0f) } }
        move(film, TvKey.Down, 900)
        film.world.layout.update { it.hide(FakeWorld.id("org.xbmc.kodi")) }
        film.run(110)
        film.still("home-08-removing")
        film.run(700)
        film.world.layout.update { it.unhide(FakeWorld.id("org.xbmc.kodi")).moveNode(FakeWorld.id("org.xbmc.kodi"), 2) }
        film.run(110)
        film.still("home-09-adding")
    }

    @Test fun holdingDown() {
        val world = FakeWorld()
        val apps = (0 until 20).flatMap { round -> FakeWorld.catalogue.take(20).map { AppInfo("${it.id}$round", it.packageName, it.label, it.art, true) } }.take(120)
        world.apps.apps.value = apps
        world.layout.layout.value = HomeLayout(apps.take(5).map { it.id }, apps.drop(5).map { GridNode.App(it.id) })
        val film = Film(rule, world)
        film.start()
        film.run(1200)
        repeat(10) { film.ui { onKey(TvKey.Down, KeyPhase.Repeat) }; film.run(85) }
        film.still("deep-01-held")
        film.run(900)
        film.still("deep-02-settled")
        film.press(TvKey.Back, settle = 100)
        film.still("deep-03-returning")
    }

    @Test fun emptyDock() {
        val world = FakeWorld()
        world.layout.update { layout -> layout.copy(dock = emptyList(), grid = layout.dock.map { GridNode.App(it) } + layout.grid) }
        val film = Film(rule, world)
        film.start()
        film.run(1200)
        film.still("empty-01-rest")
        film.ui { home.beginEditing(FakeWorld.id(FakeWorld.NUVIO)) }
        film.run(130)
        film.still("empty-02-dock-unfolding")
        film.run(900)
        move(film, TvKey.Up, 700)
        film.still("empty-03-first-app-in-dock")
        film.press(TvKey.Back, settle = 1200)
        film.still("empty-04-done")
    }

    /** Browsing, a long run down and up, rearranging, making a folder. */
    @Test fun clip() {
        assumeTrue(System.getProperty("films") == "true")
        val film = Film(rule)
        film.start()
        film.record("clip-home")
        film.run(1100)
        repeat(3) { move(film, TvKey.Right, 260) }
        move(film, TvKey.Down, 700)
        move(film, TvKey.Down, 500)
        move(film, TvKey.Up, 300)
        move(film, TvKey.Up, 800)
        move(film, TvKey.Down, 600)
        film.ui { home.beginEditing(home.composed.first { it.focused }.key) }
        film.run(900)
        move(film, TvKey.Left, 450)
        move(film, TvKey.Down, 700)
        move(film, TvKey.Up, 500)
        move(film, TvKey.Up, 800)
        move(film, TvKey.Down, 600)
        film.press(TvKey.PlayPause, settle = 800)
        film.press(TvKey.Select, settle = 900)
        film.press(TvKey.Back, settle = 700)
        film.press(TvKey.Back, settle = 900)
        film.cut()
    }
}
