package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.ui.settings.PageId
import dev.orchard.launcher.ui.settings.SettingsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsFilmTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val film by lazy { Film(rule) }
    private val tile = Rect(1520f, 700f, 1840f, 892f)
    private val settings get() = film.launcher.topOverlay!!.state as SettingsState

    private fun open(anchor: Rect? = tile, settle: Int = 900) {
        film.start()
        film.ui { open(Overlay.Settings(anchor)) }
        film.run(settle)
    }

    /** Moves down to the row with this title and selects it. */
    private fun choose(title: String, settle: Int = 900) {
        goTo(title)
        film.press(TvKey.Select, settle)
    }

    private fun goTo(title: String) {
        val target = settings.top.page.rows.indexOfFirst { it.title == title }
        check(target >= 0) { "no row called $title on ${settings.top.page.title}" }
        while (settings.top.focus != target) film.press(if (settings.top.focus < target) TvKey.Down else TvKey.Up, 60)
        film.run(700)
    }

    @Test fun opensOutOfItsTileAndGoesBack() {
        open(settle = 90)
        film.still("settings-open-1")
        film.run(90)
        film.still("settings-open-2")
        film.run(800)
        film.still("settings-root")
        film.press(TvKey.Back, 60)
        film.still("settings-close")
        film.run(900)
        assertTrue(film.launcher.overlays.isEmpty())
    }

    @Test fun rootAndHomeScreenPages() {
        open()
        goTo("Default Launcher")
        film.still("settings-root-default")
        goTo("Home Screen")
        film.press(TvKey.Select, 110)
        film.still("settings-push")
        film.run(800)
        film.still("settings-home")
        assertEquals(PageId.HomeScreen, settings.top.id)
        goTo("Icon Size")
        film.still("settings-home-size")
        film.press(TvKey.Select, 900)
        film.press(TvKey.Down, 700)
        film.still("settings-size")
        film.press(TvKey.Back, 90)
        film.still("settings-pop")
        film.run(800)
        choose("Reset Home Screen Layout")
        film.press(TvKey.Up, 700)
        film.still("settings-reset")
        film.press(TvKey.Back, 700)
        film.press(TvKey.Back, 700)
        choose("Hide Apps")
        repeat(9) { film.press(TvKey.Down, 40) }
        film.press(TvKey.Select, 700)
        film.still("settings-hidden")
        film.press(TvKey.Back, 700)
        choose("Remotes and Buttons")
        choose("App Switcher Button")
        film.still("settings-switcher-button")
        choose("Choose a Button")
        film.still("settings-switcher-listening")
        film.ui { buttonLearner!!(android.view.KeyEvent.KEYCODE_PROG_RED) }
        film.run(700)
        film.still("settings-switcher-learnt")
    }

    @Test fun dockEditor() {
        open()
        choose("Home Screen")
        choose("Top Row Apps")
        film.still("settings-dock-list")
        film.press(TvKey.Up, 700)
        film.still("settings-dock-focus")
        film.press(TvKey.Select, 400)
        film.press(TvKey.Left, 90)
        film.still("settings-dock-moving")
        film.run(600)
        film.still("settings-dock-lifted")
        film.press(TvKey.Select, 300)
        film.press(TvKey.Down, 300)
        repeat(6) { film.press(TvKey.Down, 40) }
        film.run(500)
        film.still("settings-dock-scrolled")
    }

    @Test fun otherPages() {
        open()
        choose("Continue Watching")
        film.still("settings-watching")
        film.press(TvKey.Back, 700)
        choose("Appearance")
        film.still("settings-appearance")
        choose("Wallpaper")
        film.press(TvKey.Up, 700)
        film.still("settings-wallpaper")
        goTo("Monument Valley")
        film.still("settings-wallpaper-photo")
        film.press(TvKey.Back, 700)
        film.press(TvKey.Back, 700)
        choose("Default Launcher")
        film.still("settings-default")
        goTo("Set Default from a Computer")
        film.still("settings-default-adb")
        film.press(TvKey.Back, 700)
        choose("Remotes and Buttons")
        film.run(500)
        film.still("settings-remote")
        film.press(TvKey.Back, 700)
        choose("Screen Saver")
        film.still("settings-saver")
        film.press(TvKey.Back, 700)
        choose("Performance")
        film.still("settings-performance")
        goTo("Memory")
        film.still("settings-memory")
        goTo("Glass Quality")
        film.press(TvKey.Select, 900)
        film.press(TvKey.Down, 700)
        film.still("settings-glass")
        film.press(TvKey.Down, 700)
        film.press(TvKey.Down, 700)
        film.still("settings-glass-reduced")
        film.press(TvKey.Back, 700)
        film.press(TvKey.Back, 700)
        choose("About")
        film.still("settings-about")
    }

    /** What is changed in Settings is there on the real Home behind it, and Settings goes back to where its tile is now. */
    @Test fun dockEditsShowOnHome() {
        film.start()
        film.run(1_200)
        val home = film.launcher.home
        film.ui { home.focus(BuiltIn.Settings) }
        film.run(900)
        film.press(TvKey.Select, 1_200)
        val dock = film.launcher.layout.dock
        val before = dock.associateWith { home.rectOf(it) }

        choose("Home Screen")
        choose("Top Row Apps")
        film.press(TvKey.Up, 500)
        film.press(TvKey.Select, 300)
        repeat(4) { film.press(TvKey.Left, 250) }
        film.press(TvKey.Select, 300)
        film.press(TvKey.Down, 300)
        choose(film.launcher.app(dock[1])!!.label, settle = 500)
        film.press(TvKey.Back, 700)
        choose("Icon Size")
        film.press(TvKey.Down, 300)
        film.press(TvKey.Select, 900)
        val moved = listOf(dock[4], dock[0], dock[2], dock[3])
        assertEquals(moved, film.launcher.layout.dock)

        film.ui { closeAll() }
        film.run(130)
        film.still("settings-home-after-1")
        film.run(1_200)
        film.still("settings-home-after-2")
        assertTrue(film.launcher.overlays.isEmpty())
        assertEquals("first in the Dock on Home too", moved.sortedBy { home.rectOf(it)!!.left }, moved)
        assertNotEquals(before[dock[0]], home.rectOf(dock[0]))
    }
}
