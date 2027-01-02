package dev.orchard.launcher.ui.search

import android.graphics.Picture
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.film.Film
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.BluetoothState
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.PLAY_STORE
import dev.orchard.launcher.model.SoundState
import dev.orchard.launcher.model.hide
import dev.orchard.launcher.ui.search.SearchState.Section
import dev.orchard.launcher.ui.search.SearchState.Videos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The search page from the remote's side, and what the quick settings say about Bluetooth and sound. */
@RunWith(RobolectricTestRunner::class)
class SearchTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun Film.develop(rounds: Int = 12) = repeat(rounds) { Thread.sleep(25); run(16) }

    /** Runs all drawing code without making a picture. */
    private fun Film.draw() = rule.runOnUiThread {
        val view = rule.activity.window.decorView
        Picture().apply { view.draw(beginRecording(view.width, view.height)); endRecording() }
    }

    private fun film(look: Look = Look.Prism, prepare: FakeWorld.() -> Unit = {}): Film {
        val world = FakeWorld(LauncherSettings(look = look, onboardingDone = true, screensaverMinutes = 0)).apply(prepare)
        return Film(rule, world).apply { start(); develop(); run(900) }
    }

    private val Film.search get() = launcher.topOverlay!!.state as SearchState

    private fun Film.openSearch(): SearchState {
        ui { open(Overlay.Search) }
        develop()
        run(700)
        return search
    }

    private fun Film.write(text: String) {
        ui { text.forEach { type(it.toString()) } }
        develop()
        run(700)
        develop()
    }

    private val store = FakeWorld.catalogue.first().let { AppInfo("$PLAY_STORE/.Main", PLAY_STORE, "Google Play Store", it.art, removable = false) }

    @Test fun `typing finds apps, titles and videos, which open with Select`() {
        val film = film { apps.apps.value = apps.apps.value!! + store }
        val search = film.openSearch()
        assertEquals("what was used last is offered first", FakeWorld.catalogue.take(7).map { it.label }, search.tiles.take(7).map { it.label })
        film.draw()
        film.write("you")
        assertEquals(listOf("YouTube", "Search Play Store"), search.tiles.map { it.label })
        assertEquals("one question for three letters", listOf("you"), film.world.videos.asked)
        assertEquals(Videos.Found, search.status)
        assertEquals(9, search.videos.cards.size)
        film.draw()

        repeat(3) { film.press(TvKey.Down, settle = 200) }
        assertEquals(Section.Apps, search.section)
        film.press(TvKey.Left)
        film.press(TvKey.Right)
        film.press(TvKey.Select, settle = 900)
        assertTrue("find:you" in film.world.system.log)
        film.run(6_000)

        while (search.section != Section.Videos) film.press(TvKey.Down, settle = 200)
        film.press(TvKey.Right)
        film.run(800)
        film.draw()
        val focused = search.videos.focused!!.item
        assertEquals(search.videos.cards[1].item, focused)
        film.press(TvKey.Select, settle = 100)
        film.draw()
        film.run(900)
        assertEquals("title:${focused.id}", film.world.system.log.last { it.startsWith("title:") })
        film.run(6_000)
        assertEquals("the page is still there for the next one", Overlay.Search, film.launcher.topOverlay?.overlay)

        film.press(TvKey.Back)
        assertNull("Back leads to the keyboard first", search.section)
        film.press(TvKey.Back, settle = 900)
        assertNull(film.launcher.topOverlay)
    }

    @Test fun `the keyboard is worked with the arrows`() {
        val film = film()
        val search = film.openSearch()
        film.press(TvKey.Select)
        film.press(TvKey.Down)
        film.press(TvKey.Right)
        film.press(TvKey.Select)
        assertEquals("ao", search.query)
        repeat(12) { film.press(TvKey.Right, settle = 40) }
        film.press(TvKey.Select)
        film.press(TvKey.Select)
        assertEquals("one space is enough", "ao ", search.query)
        film.press(TvKey.Up)
        film.press(TvKey.Select)
        film.press(TvKey.Select)
        assertEquals("a", search.query)
        film.hold(TvKey.Select)
        assertEquals("holding Delete clears everything", "", search.query)
        film.press(TvKey.Right)
        assertEquals("nothing lies beyond the edge", "Delete", search.key.label)
        film.press(TvKey.Back, settle = 900)
        assertNull(film.launcher.topOverlay)
    }

    @Test fun `it says why there are no videos, and still finds apps`() {
        val film = film { videos.found = null }
        val search = film.openSearch()
        film.write("plex")
        assertEquals(Videos.Unreachable, search.status)
        assertEquals(listOf("Plex"), search.tiles.map { it.label })
        rule.onNodeWithText("YouTube did not answer. Change the search to try again.").assertExists()
        film.world.videos.found = emptyList()
        film.write(" ")
        assertEquals("a space asks again", Videos.Nothing, search.status)
        film.ui { type(null); repeat(4) { type(null) } }
        film.develop()
        assertEquals(Videos.Idle, search.status)
        rule.onAllNodesWithText("No videos found.").assertCountEquals(0)
        film.draw()
    }

    @Test fun `without a player there is nothing to look for, and hidden apps stay hidden`() {
        val film = film(Look.Classic) {
            videos.playing = emptySet()
            layout.update { it.hide(FakeWorld.id("com.plexapp.android")) }
        }
        val search = film.openSearch()
        film.write("plex")
        assertEquals(Videos.NoPlayer, search.status)
        assertTrue(film.world.videos.asked.isEmpty())
        assertTrue(search.tiles.isEmpty())
        film.press(TvKey.Down)
        film.press(TvKey.Down)
        film.press(TvKey.Down)
        assertNull("focus stays where something is", search.section)
        film.draw()
    }

    @Test fun `TizenTube is preferred`() {
        val tizen = AppInfo("io.gh.reisxd.tizentube.cobalt/.Main", "io.gh.reisxd.tizentube.cobalt", "TizenTube", store.art, removable = true)
        val film = film {
            apps.apps.value = apps.apps.value!! + tizen
            videos.playing = setOf(FakeWorld.YOUTUBE, tizen.packageName)
        }
        val search = film.openSearch()
        film.write("volcano")
        assertEquals("TizenTube", search.player?.label)
        assertTrue(search.videos.cards.all { it.item.packageName == tizen.packageName })
    }

    @Test fun `Prism's panel names what is connected and shows when it is muted`() {
        val film = film()
        film.ui { open(Overlay.ControlCenter) }
        film.develop()
        film.run(900)
        rule.onNodeWithText("Bluetooth").assertExists()
        film.world.system.bluetooth.value = BluetoothState(devices = listOf("WH-1000XM4"))
        film.world.system.sound.value = SoundState(0.4f, muted = true)
        film.develop()
        rule.onNodeWithText("WH-1000XM4").assertExists()
        rule.onNodeWithContentDescription("Bluetooth, WH-1000XM4").assertExists()
        rule.onAllNodesWithText("Muted").assertCountEquals(2)
        film.draw()
        film.world.system.sound.value = SoundState(0.7f)
        film.develop()
        rule.onNodeWithText("70%").assertExists()
    }

    @Test fun `Classic's Control Center says the same`() {
        val film = film(Look.Classic)
        film.world.system.bluetooth.value = BluetoothState(devices = listOf("JBL Flip 5"))
        film.ui { open(Overlay.ControlCenter) }
        film.develop()
        film.run(900)
        rule.onNodeWithText("JBL Flip 5").assertExists()
        assertFalse(film.world.system.sound.value.muted)
        film.draw()
    }
}
