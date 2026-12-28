package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeArt
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.NowPlaying
import dev.orchard.launcher.ui.overlay.FolderState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OverlayFilmTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val film by lazy { Film(rule) }

    /** Decoding and blurring happen on real threads; give them time without letting much animation pass. */
    private fun develop(rounds: Int = 12) = repeat(rounds) {
        Thread.sleep(40)
        film.run(16)
    }

    /** The resting rectangle of the tile [key], focused, or [fallback] when Home does not show it. */
    private fun anchor(key: String, fallback: Rect): Rect {
        film.ui { home.focus(key) }
        film.run(600)
        return film.launcher.home.rectOf(key) ?: fallback
    }

    private fun open(overlay: Overlay, name: String) {
        film.ui { open(overlay) }
        film.run(64)
        film.still("$name-1-opening")
        film.run(48)
        film.still("$name-2-opening")
        develop()
        film.run(700)
        film.still("$name-3-open")
    }

    private fun close(name: String) {
        film.ui { closeAll() }
        film.run(64)
        film.still("$name-8-closing")
        film.run(80)
        film.still("$name-9-closing")
        film.run(900)
        assertTrue(film.launcher.overlays.isEmpty())
    }

    @Test fun contextMenu() {
        film.start()
        val id = FakeWorld.id("com.netflix.ninja")
        val from = anchor(id, Rect(800f, 780f, 1120f, 972f))
        open(Overlay.ContextMenu(MenuTarget.App(id), from), "menu")
        film.press(TvKey.Down)
        film.press(TvKey.Down, settle = 0)
        film.still("menu-4-sliding")
        film.run(500)
        film.press(TvKey.Select, settle = 112)
        film.still("menu-5-pushing")
        film.run(600)
        film.still("menu-6-moveto")
        film.press(TvKey.Back)
        repeat(4) { film.press(TvKey.Down, settle = 200) }
        film.press(TvKey.Select)
        film.still("menu-7-delete")
        close("menu")
    }

    @Test fun folder() {
        film.start()
        val from = anchor("folder:games", Rect(1160f, 400f, 1480f, 592f))
        open(Overlay.Folder("games", from), "folder")
        film.press(TvKey.Right)
        film.hold(TvKey.Select)
        develop()
        film.run(400)
        film.still("folder-4-menu")
        film.press(TvKey.Back)
        film.press(TvKey.Up)
        film.still("folder-5-name")
        film.press(TvKey.Down)
        close("folder")
    }

    @Test fun switcher() {
        film.start()
        open(Overlay.Switcher, "switcher")
        film.press(TvKey.Right, settle = 0)
        film.still("switcher-4-turning")
        film.run(48)
        film.still("switcher-5-turning")
        develop()
        film.run(500)
        film.still("switcher-6-second")
        film.press(TvKey.Up, settle = 80)
        film.still("switcher-7-throwing")
        develop()
        film.run(500)
        film.still("switcher-7b-gap-closed")
        film.press(TvKey.Down)
        film.still("switcher-7c-close-all")
        close("switcher")
    }

    @Test fun controlCenter() {
        film.world.nowPlaying.nowPlaying.value = NowPlaying(
            "com.spotify.tv.android", "Slow Tide", "Marble Coast", FakeArt.crop(FakeArt.scene("art:saltwater"), 200, 200).asImageBitmap(), isPlaying = true,
        )
        film.start()
        open(Overlay.ControlCenter, "control")
        repeat(2) { film.press(TvKey.Down) }
        film.still("control-4-round")
        film.press(TvKey.Right)
        film.press(TvKey.Right)
        film.press(TvKey.Select, settle = 112)
        film.still("control-5-pushing")
        film.run(600)
        film.still("control-6-timer")
        film.press(TvKey.Back)
        close("control")
    }

    @Test fun launchZoom() {
        film.start()
        val id = FakeWorld.id("com.netflix.ninja")
        val from = anchor(id, Rect(800f, 780f, 1120f, 972f))
        film.still("launch-0-before")
        film.ui { launch(app(id)!!, from) }
        film.run(16)
        film.still("launch-1")
        film.run(80)
        film.still("launch-2")
        film.run(80)
        film.still("launch-3")
        film.run(80)
        film.still("launch-4")
        film.run(700)
        film.still("launch-5-splash")
        film.ui { onPause(); onResume() }
        film.run(250)
        film.still("launch-6-returning")
        film.run(1500)
        film.still("launch-7-back")
        assertTrue(film.launcher.launchSource == null)
    }

    @Test fun screensaver() {
        film.start()
        film.ui { open(Overlay.Screensaver) }
        develop()
        film.run(400)
        film.still("saver-1-fading-in")
        develop(20)
        film.run(1500)
        film.still("saver-2")
        film.run(14_000)
        develop(20)
        film.run(1200)
        film.still("saver-3-crossfade")
        film.run(4000)
        film.still("saver-4")
        film.press(TvKey.Select, settle = 200)
        film.still("saver-5-waking")
        film.run(600)
        assertTrue(film.launcher.overlays.isEmpty())
    }

    @Test fun titleMenu() {
        film.start()
        film.run(200)
        val item = film.world.shelf.shelves.value.getValue(FakeWorld.NUVIO).rows.first().items[1]
        open(Overlay.ContextMenu(MenuTarget.Title(item), Rect(1230f, 420f, 1830f, 757f)), "title")
        close("title")
    }

    @Test fun folderMenu() {
        film.start()
        val from = anchor("folder:games", Rect(1160f, 400f, 1480f, 592f))
        open(Overlay.ContextMenu(MenuTarget.Folder("games"), from), "foldermenu")
        film.press(TvKey.Down)
        film.press(TvKey.Select, settle = 800)
        develop()
        film.run(600)
        film.still("rename-1-field")
        film.ui { (topOverlay!!.state as FolderState).finishRenaming("Arcade") }
        film.run(500)
        film.still("rename-2-done")
        assertTrue(!film.launcher.textInputActive)
        close("rename")
    }

    @Test fun manyAppsAndRearranging() {
        val all = FakeWorld.catalogue.map { it.id }.drop(2)
        film.world.layout.update { it.copy(dock = it.dock.take(2), grid = listOf(GridNode.Folder("all", "Everything", all))) }
        film.start()
        val from = anchor("folder:all", Rect(80f, 100f, 400f, 292f))
        open(Overlay.Folder("all", from), "many")
        repeat(3) { film.press(TvKey.Down, settle = 150) }
        film.run(600)
        film.still("many-4-scrolled")
        film.ui { (topOverlay!!.state as FolderState).beginEditing(all[6]) }
        film.run(700)
        film.still("edit-1-lifted")
        film.press(TvKey.Right, settle = 32)
        film.still("edit-2-moving")
        film.run(500)
        film.press(TvKey.Select)
        film.press(TvKey.Back)
        film.still("edit-3-done")
        assertEquals(all[7], (film.world.layout.layout.value!!.grid.first() as GridNode.Folder).apps[6])
        close("edit")
    }
}
