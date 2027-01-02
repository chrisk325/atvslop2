package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeArt
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.NowPlaying
import dev.orchard.launcher.model.Sky
import dev.orchard.launcher.model.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Prism at rest and halfway through every move, in the glass that a TV with Android 12 gets. */
@RunWith(RobolectricTestRunner::class)
class PrismFilmTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun Film.develop(rounds: Int = 14) = repeat(rounds) { Thread.sleep(30); run(16) }

    private fun film(wallpaper: String = "tide") = Film(rule, world(wallpaper)).apply { start(); develop(); run(1400); develop(4) }

    @Test fun home() {
        val film = film()
        film.still("prism-01-home")
        film.press(TvKey.Right, settle = 40)
        film.still("prism-02-lens-moving")
        film.run(600)
        film.develop()
        film.run(900)
        film.still("prism-03-tizentube")
        film.press(TvKey.Right, settle = 300)
        film.develop()
        film.run(900)
        film.still("prism-03b-no-titles")
        film.press(TvKey.Down, settle = 60)
        film.still("prism-04-scrolling")
        film.develop(20)
        film.run(900)
        film.still("prism-05-title")
        film.press(TvKey.Right, settle = 200)
        film.develop(20)
        film.run(900)
        film.still("prism-06-title-two")
        repeat(2) { film.press(TvKey.Down, settle = 300) }
        film.develop(20)
        film.run(900)
        film.still("prism-07-recommended")
        film.press(TvKey.Back, settle = 900)
        assertTrue(film.launcher.surface.atRest)
        assertTrue("rows start over", film.launcher.prism.rows.all { it.index == 0 })
    }

    @Test fun bar() {
        val film = film("iris")
        film.press(TvKey.Up, settle = 70)
        film.still("prism-10-bar-unfolding")
        film.run(700)
        film.still("prism-11-bar")
        film.hold(TvKey.Select, settle = 0)
        film.still("prism-12-bar-menu-opening")
        film.develop()
        film.run(700)
        film.still("prism-13-bar-menu")
        film.press(TvKey.Select, settle = 900)
        film.press(TvKey.Right, settle = 500)
        film.still("prism-14-bar-carrying")
        film.press(TvKey.Select, settle = 500)
        assertEquals(null, film.launcher.prism.bar.carried)
    }

    @Test fun sheet() {
        val film = film()
        film.ui { prism.openSheet() }
        film.run(140)
        film.still("prism-20-sheet-opening")
        film.run(1400)
        film.still("prism-21-sheet")
        film.press(TvKey.Right)
        film.hold(TvKey.Select, settle = 0)
        film.develop()
        film.run(700)
        film.still("prism-22-app-menu")
        film.press(TvKey.Right)
        film.press(TvKey.Select, settle = 1200)
        assertTrue(film.launcher.home.editing)
        film.press(TvKey.Right, settle = 600)
        film.still("prism-23-editing")
        film.press(TvKey.Back, settle = 900)
        film.ui { home.focus("folder:games") }
        film.run(600)
        film.press(TvKey.Select)
        film.develop()
        film.run(700)
        film.still("prism-24-folder")
        film.press(TvKey.Back, settle = 900)
        film.press(TvKey.Back, settle = 1200)
        assertFalse(film.launcher.prism.sheetOpen)
        assertTrue(film.launcher.surface.atRest)
    }

    @Test fun panel() {
        val film = film("ember")
        film.ui { open(Overlay.ControlCenter) }
        film.run(64)
        film.still("prism-30-panel-opening")
        film.run(64)
        film.still("prism-31-panel-opening")
        film.develop()
        film.run(1000)
        film.still("prism-32-panel")
        repeat(3) { film.press(TvKey.Down, settle = 300) }
        repeat(3) { film.press(TvKey.Right, settle = 200) }
        film.run(300)
        film.still("prism-33-volume")
        assertEquals(0.7f, film.world.system.sound.value.level!!, 0.01f)
    }

    @Test fun menuAndRecents() {
        val film = film("mint")
        film.press(TvKey.Right)
        film.hold(TvKey.Select, settle = 0)
        film.still("prism-40-menu-opening")
        film.develop()
        film.run(700)
        film.still("prism-41-menu")
        film.press(TvKey.Back, settle = 900)
        film.ui { open(Overlay.Switcher) }
        film.develop()
        film.run(900)
        film.press(TvKey.Right, settle = 400)
        film.develop()
        film.run(600)
        film.still("prism-42-recents")
        film.press(TvKey.Back, settle = 900)
        film.press(TvKey.Select, settle = 120)
        film.still("prism-43-launching")
    }

    @Test fun settings() {
        val film = film("iris")
        film.ui { open(Overlay.Settings(null)) }
        film.develop()
        film.run(900)
        film.still("prism-50-settings")
        film.press(TvKey.Down)
        film.press(TvKey.Select, settle = 900)
        film.press(TvKey.Down)
        film.develop()
        film.still("prism-51-top-bar")
        film.press(TvKey.Back, settle = 900)
        repeat(4) { film.press(TvKey.Down, settle = 120) }
        film.press(TvKey.Select, settle = 900)
        film.develop()
        film.run(600)
        film.still("prism-52-appearance")
    }

    /** What only shows when the two looks are used in turn, or when there is nothing to show. */
    @Test fun looksAndEmptiness() {
        val film = film("opal")
        film.press(TvKey.Up)
        film.ui { open(Overlay.Settings(null)) }
        film.run(700)
        film.world.settings.update { it.copy(look = Look.Classic) }
        film.run(900)
        film.press(TvKey.Back, settle = 1200)
        film.develop()
        film.run(900)
        film.still("prism-60-classic")
        assertFalse("focus shows again in Classic", film.launcher.home.away)
        film.world.settings.update { it.copy(look = Look.Prism) }
        film.run(500)
        film.press(TvKey.Down, settle = 700)
        assertTrue(film.launcher.surface.onKey(TvKey.Back, dev.orchard.launcher.input.KeyPhase.Click))
        film.world.shelf.shelves.value = emptyMap()
        film.world.shelf.hasAccess.value = false
        film.develop()
        film.run(900)
        film.still("prism-61-no-access")
        film.press(TvKey.Down, settle = 900)
        film.press(TvKey.Select, settle = 300)
        assertTrue("listings" in film.world.system.log)
        film.press(TvKey.Back, settle = 900)
        film.world.shelf.hasAccess.value = true
        film.develop()
        film.run(900)
        film.still("prism-62-no-titles")
        film.press(TvKey.Down, settle = 1200)
        assertTrue("with no feed, Down leads to the apps", film.launcher.prism.sheetOpen)
    }

    /** A title's menu: its tiles are all there, and Resume opens the title out of its card. */
    @Test fun titleMenu() {
        val film = film()
        film.press(TvKey.Down, settle = 500)
        film.develop()
        film.run(700)
        film.hold(TvKey.Select)
        film.develop()
        film.still("prism-70-title-menu")
        film.press(TvKey.Select, settle = 200)
        film.still("prism-71-title-opening")
        film.run(900)
        assertTrue("title:northlight" in film.world.system.log)
    }

    @Test fun firstRun() {
        val world = FakeWorld(LauncherSettings(look = Look.Prism, wallpaper = "iris", onboardingDone = false, screensaverMinutes = 0))
        val film = Film(rule, world)
        film.start()
        film.develop()
        film.run(2500)
        film.still("prism-80-welcome")
    }

    companion object {
        internal fun world(wallpaper: String = "tide") = FakeWorld(
            LauncherSettings(look = Look.Prism, wallpaper = wallpaper, blur = 0, onboardingDone = true, screensaverMinutes = 0),
        ).apply {
            // TizenTube as it is on a TV where SmartTube lends it its rows.
            apps.apps.value = FakeWorld.catalogue.map { if (it.packageName == FakeWorld.YOUTUBE) AppInfo(it.id, it.packageName, "TizenTube", it.art, true) else it }
            weather.weather.value = Weather(Sky.PartlyCloudy, night = false, celsius = 21f, place = "Lisbon")
            recents.recents.value = listOf(FakeWorld.NUVIO, "com.plexapp.android", "com.disney.disneyplus", "tv.twitch.android.app", "org.videolan.vlc", "com.netflix.ninja")
                .mapIndexed { i, name -> dev.orchard.launcher.model.RecentApp(FakeWorld.id(name), 1_000L - i) }
            nowPlaying.nowPlaying.value = NowPlaying(
                "com.spotify.tv.android", "Slow Tide", "Marble Coast", FakeArt.crop(FakeArt.scene("art:saltwater"), 200, 200).asImageBitmap(), isPlaying = true,
            )
        }
    }
}
