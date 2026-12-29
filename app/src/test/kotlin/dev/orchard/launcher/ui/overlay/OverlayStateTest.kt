package dev.orchard.launcher.ui.overlay

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.film.Film
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.TvKey.Back
import dev.orchard.launcher.input.TvKey.Down
import dev.orchard.launcher.input.TvKey.Left
import dev.orchard.launcher.input.TvKey.Right
import dev.orchard.launcher.input.TvKey.Select
import dev.orchard.launcher.input.TvKey.Up
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.folder
import dev.orchard.launcher.model.folderOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the overlays do, through the remote and against the composed screen, without taking pictures. */
@RunWith(RobolectricTestRunner::class)
class OverlayStateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val world = FakeWorld()
    private val film by lazy { Film(rule, world).also { it.start(); it.run(700) } }
    private val launcher get() = film.launcher
    private val layout get() = world.layout.layout.value!!
    private val log get() = world.system.log

    private val netflix = FakeWorld.id("com.netflix.ninja")
    private val plex = FakeWorld.id("com.plexapp.android")
    private val steam = FakeWorld.id("com.valvesoftware.steamlink")

    private inline fun <reified T> top(): T = launcher.topOverlay!!.state as T
    private fun open(overlay: Overlay) { film.ui { open(overlay) }; film.run(700) }
    private fun press(vararg keys: TvKey) = keys.forEach { film.press(it, settle = 48) }

    private fun menu(target: MenuTarget) = open(Overlay.ContextMenu(target, Rect(800f, 780f, 1120f, 972f)))
    private val labels get() = top<ContextMenuState>().stack.page.items.map { it.label }

    /** Walks down to the item [label] of the open menu and clicks it. */
    private fun choose(label: String, settle: Int = 900) {
        val stack = top<ContextMenuState>().stack
        repeat(labels.indexOf(label).also { assertTrue("$label in $labels", it >= 0) } - stack.index) { press(Down) }
        film.press(Select, settle)
    }

    // region Context menu

    @Test fun menusFitTheirTarget() {
        menu(MenuTarget.App(netflix))
        assertEquals(listOf("Open", "Edit Home Screen", "Move to", "Hide App", "App Info", "Close App", "Delete App"), labels)
        choose("Move to")
        assertEquals(listOf("Home Screen", "New Folder", "Games"), labels)
        press(Back)
        assertEquals("back on the row it came from", 2, top<ContextMenuState>().stack.index)
        press(Back); film.run(900)
        assertTrue(launcher.overlays.isEmpty())

        world.recents.close(plex)
        menu(MenuTarget.App(plex))
        assertFalse("not running, nothing to close", "Close App" in labels)
        choose("Move to")
        assertEquals("Top Row", labels.first())
        film.ui { closeAll() }; film.run(900)

        menu(MenuTarget.App(BuiltIn.Settings))
        assertEquals(listOf("Edit Home Screen", "Move to"), labels)
        film.ui { closeAll() }; film.run(900)

        menu(MenuTarget.Folder("games"))
        assertEquals(listOf("Open", "Rename", "Edit Home Screen", "Delete Folder"), labels)
        film.ui { closeAll() }; film.run(900)

        val rows = world.shelf.shelves.value.getValue(FakeWorld.NUVIO).rows
        menu(MenuTarget.Title(rows.first().items.first()))
        assertEquals(listOf("Resume", "Open Nuvio", "Remove from Continue Watching"), labels)
        choose("Remove from Continue Watching")
        assertEquals(rows.first().items.drop(1), world.shelf.shelves.value.getValue(FakeWorld.NUVIO).rows.first().items)
    }

    @Test fun movingApps() {
        menu(MenuTarget.App(netflix)); choose("Move to"); choose("Home Screen")
        assertFalse(netflix in layout.dock)
        assertEquals(netflix, layout.grid.first().key)

        menu(MenuTarget.App(netflix)); choose("Move to"); choose("Top Row")
        assertTrue(netflix in layout.dock)

        menu(MenuTarget.App(netflix)); choose("Move to"); choose("Games")
        assertEquals("games", layout.folderOf(netflix)?.folderId)

        menu(MenuTarget.App(plex)); choose("Move to"); choose("New Folder")
        assertEquals(listOf(plex), layout.folderOf(plex)?.apps)

        menu(MenuTarget.App(plex)); choose("Hide App")
        assertTrue(plex in layout.hidden)
        assertNull("a folder without apps goes with its last one", layout.folderOf(plex))
    }

    @Test fun deletingAsksFirst() {
        menu(MenuTarget.App(netflix)); choose("Delete App")
        assertEquals(listOf("Delete", "Cancel"), labels)
        assertFalse(log.any { it.startsWith("uninstall") })
        choose("Cancel")
        assertFalse(log.any { it.startsWith("uninstall") })
        menu(MenuTarget.App(netflix)); choose("Delete App"); choose("Delete")
        assertTrue("uninstall:com.netflix.ninja" in log)
        assertTrue(launcher.overlays.isEmpty())
    }

    @Test fun appsOfADeletedFolderReturnHome() {
        val apps = layout.folder("games")!!.apps
        val before = layout.grid.indexOfFirst { it.key == "folder:games" }
        menu(MenuTarget.Folder("games")); choose("Delete Folder")
        assertNull(layout.folder("games"))
        assertEquals(apps, layout.grid.subList(before, before + apps.size).map { it.key })
    }

    // endregion

    // region Folder

    @Test fun focusInAFolder() {
        val apps = FakeWorld.catalogue.map { it.id }.drop(2)
        world.layout.update { it.copy(dock = it.dock.take(2), grid = listOf(GridNode.Folder("all", "Everything", apps))) }
        open(Overlay.Folder("all", Rect(80f, 100f, 400f, 292f)))
        val folder = top<FolderState>()
        press(Left); assertEquals(0, folder.index)
        press(Right, Right, Down); assertEquals(7, folder.index)
        press(Down, Down); assertEquals(17, folder.index)
        assertEquals("scrolled just far enough", 1, folder.topRow)
        press(Down); assertEquals(17, folder.index)
        press(Up, Up, Up); assertEquals(2, folder.index); assertEquals(0, folder.topRow)
        press(Up); assertTrue(folder.nameFocused)
        press(Down); assertFalse(folder.nameFocused); assertEquals(2, folder.index)

        press(Select)
        assertEquals(folder.tileRect(2), launcher.launchSource!!.rect)
        assertFalse("nothing stays pressed in behind the app", folder.pressed)
    }

    @Test fun aFolderClosesWithItsLastApp() {
        world.layout.update { it.copy(grid = listOf(GridNode.Folder("one", "One", listOf(steam)))) }
        open(Overlay.Folder("one", Rect(80f, 100f, 400f, 292f)))
        film.hold(Select)
        choose("Move to"); choose("Home Screen", settle = 1500)
        assertNull(layout.folder("one"))
        assertTrue(launcher.overlays.isEmpty())
    }

    // endregion

    // region App Switcher

    @Test fun backTwiceOpensTheAppSwitcher() {
        film.run(100)
        press(Back); film.run(600)
        assertNull("one press does nothing at the top", launcher.topOverlay)
        press(Back, Back); film.run(500)
        assertEquals(Overlay.Switcher, launcher.topOverlay?.overlay)
        press(Back); film.run(900)
        assertNull("Back closes it, and is no first half of another double press", launcher.topOverlay)
        press(Back); film.run(500)
        assertNull(launcher.topOverlay)

        press(Down); film.run(500)
        assertTrue(launcher.home.depth > 0f)
        press(Back); film.run(900)
        assertNull("the first one only goes back to the top", launcher.topOverlay)

        world.settings.update { it.copy(doubleBackSwitcher = false) }
        press(Back, Back); film.run(500)
        assertNull("switched off", launcher.topOverlay)
    }

    @Test fun closingApps() {
        open(Overlay.Switcher)
        val switcher = top<SwitcherState>()
        val apps = switcher.cards.map { it.id }
        press(Right, Up); film.run(900)
        assertEquals(apps - apps[1], switcher.cards.map { it.id })
        assertEquals(apps - apps[1], world.recents.recents.value.map { it.appId })
        assertEquals(1, switcher.index)
        press(Down); assertTrue(switcher.closeAllFocused)
        film.press(Select, settle = 1500)
        assertTrue(world.recents.recents.value.isEmpty())
        assertTrue(launcher.overlays.isEmpty())

        open(Overlay.Switcher)
        press(Up, Down, Left, Select)
        assertNull("an empty deck opens nothing", launcher.launchSource)
    }

    @Test fun openingACard() {
        open(Overlay.Switcher)
        press(Right)
        film.run(500)
        val app = top<SwitcherState>().cards[1]
        film.press(Select, settle = 32)
        val source = launcher.launchSource!!
        assertEquals(app.id, source.key)
        assertEquals(1100f, source.rect.width, 40f)
        assertEquals(960f, source.rect.center.x, 1f)
        film.press(Back, settle = 1500)
        assertNull(launcher.launchSource)
        assertEquals("taken back, it is a card again", Overlay.Switcher, launcher.topOverlay?.overlay)
        film.press(Select, settle = 2000)
        assertTrue("launch:${app.packageName}" in log)
        assertTrue(launcher.overlays.isEmpty())
    }

    // endregion

    // region Opening apps

    @Test fun anAppOpensOutOfTheFocusedIcon() {
        film.ui { home.focus(netflix) }
        film.run(700)
        film.press(Select, settle = 0)
        val source = launcher.launchSource!!
        assertEquals(launcher.home.rectOf(netflix), source.rect)
        assertTrue("springs back from where the button left it", source.pressed > 0.5f)
        film.run(1200)
        assertTrue("launch:com.netflix.ninja" in log)
    }

    @Test fun backTakesAnOpeningAppBack() {
        film.ui { home.focus(netflix) }
        film.run(700)
        film.press(Select, settle = 32)
        assertNotNull(launcher.launchSource)
        film.press(Back, settle = 1500)
        assertNull(launcher.launchSource)
        assertEquals(0f, launcher.launchProgress.value, 0f)
        assertFalse(log.any { it.startsWith("launch:") })
    }

    @Test fun theRemoteWorksBeforeAnAppHasQuiteShrunk() {
        film.ui { home.focus(netflix) }
        film.run(700)
        film.press(Select, settle = 1200)
        film.ui { onPause(); onResume() }
        while (launcher.launchProgress.value > 0.1f) film.run(16)
        assertNotNull("still on its way", launcher.launchSource)
        rule.runOnUiThread { launcher.onKey(Right, KeyPhase.Press) }
        film.press(Select, settle = 32)
        assertEquals(FakeWorld.id("com.amazon.amazonvideo.livingroom"), launcher.launchSource!!.key)
        assertTrue(launcher.launchProgress.targetValue == 1f)
        film.run(1200)
        assertTrue("launch:com.amazon.amazonvideo.livingroom" in log)
    }

    // endregion

    // region Control Center

    @Test fun controls() {
        open(Overlay.ControlCenter)
        val center = top<ControlCenterState>()
        press(Right, Down); assertEquals(Control.Sound, center.focus)
        press(Down, Down); assertEquals(Control.Memory, center.focus)
        film.press(Select)
        // Freeing memory runs on a background thread, in real time.
        for (i in 0 until 400) { if ("free" in log) break; Thread.sleep(5); film.run(16) }
        assertTrue("free" in log)
        press(Up); assertEquals("back where it came from", Control.Timer, center.focus)
        press(Select, Down, Select)
        assertEquals(15, launcher.sleepTimer.minutes)
        assertNull(center.timerMenu)
        press(Left, Select); film.run(900)
        assertEquals(Overlay.Screensaver, launcher.topOverlay?.overlay)
    }

    @Test fun theKeyThatWakesTheScreenDoesNothingElse() {
        open(Overlay.Screensaver)
        val focus = launcher.home.rectOf(netflix)
        film.press(Select, settle = 900)
        assertTrue(launcher.overlays.isEmpty())
        assertNull(launcher.launchSource)
        assertEquals(focus, launcher.home.rectOf(netflix))
    }

    // endregion

    @Test fun animationsDoNotRecompose() {
        film.run(1500)
        fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        fun still(what: String, ms: Int, allowed: Int = 0) {
            val before = changes()
            film.run(ms)
            assertTrue("$what: ${changes() - before} changes", changes() - before <= allowed)
        }
        fun opening(name: String, overlay: Overlay) {
            film.ui { open(overlay) }
            film.run(96)
            val presence = launcher.topOverlay!!.presence
            assertTrue("$name is on its way", presence.isRunning)
            still("$name opening", 200)
            film.run(900)
            film.ui { closeAll() }
            film.run(48)
            assertTrue("$name is leaving", presence.isRunning)
            still("$name closing", 100)
            film.run(900)
        }
        film.ui { home.focus("folder:games") }
        film.run(900)
        val folder = launcher.home.rectOf("folder:games")!!
        opening("menu", Overlay.ContextMenu(MenuTarget.Folder("games"), folder))
        opening("folder", Overlay.Folder("games", folder))
        opening("Control Center", Overlay.ControlCenter)

        open(Overlay.Switcher)
        // Cards are painted on other threads and appear as they are done.
        repeat(20) { Thread.sleep(40); film.run(16) }
        film.run(600)
        rule.runOnUiThread { launcher.onKey(Right, KeyPhase.Press) }
        film.run(48)
        still("turning the deck, but for the cards trading places", 250, allowed = 1)
        film.ui { closeAll() }
        film.run(900)

        film.ui { home.focus(netflix) }
        film.run(1500)
        film.press(Select, settle = 48)
        assertTrue(launcher.launchProgress.isRunning)
        still("launching", 130)
        film.run(1200)
        film.ui { onPause(); onResume() }
        film.run(64)
        assertTrue(launcher.launchProgress.isRunning)
        still("returning", 300)
    }
}
