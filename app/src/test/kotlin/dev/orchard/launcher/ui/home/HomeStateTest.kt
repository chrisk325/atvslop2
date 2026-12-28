package dev.orchard.launcher.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.film.Film
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.TvKey.Back
import dev.orchard.launcher.input.TvKey.Down
import dev.orchard.launcher.input.TvKey.Left
import dev.orchard.launcher.input.TvKey.PlayPause
import dev.orchard.launcher.input.TvKey.Right
import dev.orchard.launcher.input.TvKey.Select
import dev.orchard.launcher.input.TvKey.Up
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.hide
import dev.orchard.launcher.model.moveOutOfFolder
import dev.orchard.launcher.model.placeInDock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

/** Focus and edit mode through the remote, against the composed screen but without taking pictures. */
@RunWith(RobolectricTestRunner::class)
class HomeStateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val world = FakeWorld()
    private val film by lazy { Film(rule, world).also { it.start(); it.run(700) } }
    private val home get() = film.launcher.home

    /** Apps `a`, `b`, ... laid out as "dock|grid"; an upper-case letter is a folder with apps `<letter>1` and `<letter>2`. */
    private fun given(text: String) {
        val (dock, grid) = text.split("|")
        val folders = grid.filter { it.isUpperCase() }
        val ids = text.filter { it.isLowerCase() }.map { "$it" } + folders.flatMap { listOf("${it}1", "${it}2") }
        world.apps.apps.value = ids.mapIndexed { i, id -> app(id, i) }
        world.layout.layout.value = HomeLayout(dock.map { "$it" }, grid.map { if (it.isUpperCase()) GridNode.Folder("$it", "$it", listOf("${it}1", "${it}2")) else GridNode.App("$it") })
        film.run(32)
    }

    private fun many(count: Int) {
        val ids = (0 until count).map { "app$it" }
        world.apps.apps.value = ids.mapIndexed { i, id -> app(id, i) }
        world.layout.layout.value = HomeLayout(ids.take(5), ids.drop(5).map { GridNode.App(it) })
    }

    private fun app(id: String, i: Int = 0) = AppInfo(id, "pkg.$id", id, FakeWorld.catalogue[i % 20].art, removable = true)

    private fun press(vararg keys: TvKey) = keys.forEach { film.press(it, settle = 32) }
    private fun hold(key: TvKey) = film.hold(key, settle = 32)
    private fun used(key: TvKey): Boolean = rule.runOnUiThread<Boolean> { home.onKey(key, KeyPhase.Press) }
    private fun change(edit: (HomeLayout) -> HomeLayout) { world.layout.update(edit); film.run(32) }

    private val focused get() = home.composed.filter { it.focused }.map { it.key }.also { assertTrue("one focus, not $it", it.size <= 1) }.firstOrNull()
    private val arrangement get() = world.layout.layout.value!!.let { l -> l.dock.joinToString("") + "|" + l.grid.joinToString("") { (it as? GridNode.Folder)?.folderId ?: it.key } }

    @Test fun columnMemory() {
        given("ab|fghijkl")
        press(Right, Down); assertEquals("g", focused)
        press(Right, Right, Right, Down); assertEquals("l", focused)
        press(Up); assertEquals("j", focused)
        press(Up); assertEquals("b", focused)
        press(Down); assertEquals("j", focused)
        press(Up, Left, Down); assertEquals("f", focused)
        assertFalse(used(Left))
    }

    @Test fun backLeadsToTheTopAndThenNowhere() {
        given("abc|fghijklmnopq")
        press(Right, Down, Down); assertEquals("l", focused)
        press(Back); assertEquals("a", focused)
        press(Right, Right, Back); assertEquals("c", focused)
        assertTrue(film.launcher.overlays.isEmpty())
        rule.runOnUiThread { home.returnToTop() }
        film.run(32); assertEquals("a", focused)
    }

    @Test fun shelfFollowsTheDockOnly() {
        given("ab|fg")
        assertEquals("a", film.launcher.shelf.app?.id)
        press(Right); assertEquals("b", film.launcher.shelf.app?.id)
        press(Down, Left); assertEquals("b", film.launcher.shelf.app?.id)
        change { it.hide("b") }
        assertEquals("a", film.launcher.shelf.app?.id)
        press(Up); assertEquals("a", film.launcher.shelf.app?.id)
    }

    @Test fun emptyDockAndEmptyHome() {
        given("|fghijkl")
        assertEquals("f", focused)
        assertEquals(0f, home.scroll.targetValue)
        assertFalse(used(Up))
        press(Down); assertEquals("k", focused)
        press(Back); assertEquals("f", focused)
        given("|")
        assertNull(focused)
        press(Down, Up, Left, Right, Select, Back); hold(Select)
        given("a|")
        assertEquals("a", focused)
        assertFalse(used(Down))
    }

    @Test fun focusSurvivesRemoval() {
        given("abc|fghijkl")
        press(Right, Down); assertEquals("g", focused)
        world.apps.apps.value = world.apps.apps.value!!.filter { it.id != "g" }
        film.run(32); assertEquals("h", focused)
        press(Down); assertEquals("l", focused)
        change { it.hide("l") }; assertEquals("k", focused)
        press(Up, Up, Right, Right); assertEquals("c", focused)
        change { it.hide("c") }; assertEquals("b", focused)
        change { it.hide("a").hide("b") }; assertEquals("h", focused)
        assertNull(film.launcher.shelf.app)
    }

    @Test fun focusFollowsATileMovedByAnOverlay() {
        given("ab|fghijGl")
        press(Down, Down)
        assertEquals("folder:G", focused)
        rule.runOnUiThread { world.layout.update { it.moveOutOfFolder("G1") }; home.focus("G1") }
        film.run(32); assertEquals("G1", focused)
        change { it.placeInDock("G1", 2, 5) }; assertEquals("G1", focused)
        assertEquals("G1", film.launcher.shelf.app?.id)
        assertEquals(0f, home.scroll.targetValue)
    }

    @Test fun selectOpensTheFocusedApp() {
        given("ab|f")
        press(Right, Select); film.run(900)
        assertEquals(listOf("launch:pkg.b"), world.system.log.filter { it.startsWith("launch") })
        assertFalse(home.composed.any { it.pressed })
    }

    @Test fun selectWorksBeforeTheTileHasScrolledIntoView() {
        many(60)
        film.run(700)
        repeat(9) { press(Down) }
        film.run(1000)
        rule.runOnUiThread { film.launcher.home.returnToTop(); listOf(KeyPhase.Press, KeyPhase.Click).forEach { film.launcher.onKey(Select, it) } }
        assertEquals("app0", film.launcher.launchSource?.key)
        assertEquals(726f, film.launcher.launchSource!!.rect.top)
    }

    @Test fun editingCanEndAsItBegins() {
        given("ab|fg")
        rule.runOnUiThread { home.beginEditing("a"); home.returnToTop() }
        film.run(1200)
        assertFalse(home.editing)
        assertEquals(0f, home.wobble.value)
        assertEquals(0f, home.scroll.value)
    }

    @Test fun menusOpenOnTheRightTile() {
        given("ab|Gf")
        press(Down)
        hold(Select)
        assertEquals(MenuTarget.Folder("G"), (film.launcher.topOverlay!!.overlay as Overlay.ContextMenu).target)
        assertFalse("the button came up in the menu", home.composed.any { it.pressed })
        film.ui { closeAll() }; film.run(900)
        press(Select)
        assertEquals("G", (film.launcher.topOverlay!!.overlay as Overlay.Folder).folderId)
    }

    @Test fun rearranging() {
        given("abcde|fghijkl")
        press(Down)
        rule.runOnUiThread { home.beginEditing("f") }; film.run(32)
        assertEquals("f", home.carried)
        press(Right, Right); assertEquals("abcde|ghfijkl", arrangement)
        press(Down); assertEquals("abcde|ghijklf", arrangement)
        press(Up); assertEquals("abcde|ghfijkl", arrangement)
        press(Up); assertEquals("abfcd|eghijkl", arrangement)
        press(Down); assertEquals("abcde|ghfijkl", arrangement)
        press(Select); assertNull(home.carried)
        press(Right); assertEquals("i", focused)
        assertEquals("abcde|ghfijkl", arrangement)
        press(Select, Left, Select, Back); assertEquals("abcde|ghifjkl", arrangement)
        assertFalse(home.editing)
        press(Left); assertEquals("abcde|ghifjkl", arrangement)
        assertEquals("h", focused)
    }

    @Test fun carryingTheOnlyDockAppOutFoldsTheDockAway() {
        given("a|fg")
        rule.runOnUiThread { home.beginEditing("a") }; film.run(32)
        press(Down); assertEquals("|afg", arrangement)
        assertTrue(home.hasDock)
        press(Back)
        assertFalse(home.hasDock)
        assertEquals("a", focused)
        assertEquals(0f, home.scroll.targetValue)
    }

    @Test fun foldersStayInTheGrid() {
        given("a|Gf")
        rule.runOnUiThread { home.beginEditing("folder:G") }; film.run(32)
        assertFalse(used(Up))
        press(PlayPause); assertNull(home.mergeTarget)
        press(Right); assertEquals("a|fG", arrangement)
    }

    @Test fun makingAFolder() {
        given("ab|fghGi")
        press(Down)
        rule.runOnUiThread { home.beginEditing("f") }; film.run(32)
        press(PlayPause); assertEquals("g", home.mergeTarget)
        press(Right); assertEquals("h", home.mergeTarget)
        assertEquals("ab|fghGi", arrangement)
        press(Back); assertNull(home.mergeTarget)
        assertTrue(home.editing)
        press(PlayPause, Right, Select)
        val folder = world.layout.layout.value!!.grid.filterIsInstance<GridNode.Folder>().first()
        assertEquals(listOf("h", "f"), folder.apps)
        assertEquals(folder.key, focused)
        assertNull(home.carried)

        press(Left, Select); hold(Select)
        assertEquals(folder.key, home.mergeTarget)
        press(Right, Select)
        assertEquals(listOf("G1", "G2", "g"), world.layout.layout.value!!.grid.filterIsInstance<GridNode.Folder>().last().apps)
        assertEquals("folder:G", focused)
        press(Back); assertFalse(home.editing)
    }

    @Test fun carriedAppIsUninstalled() {
        given("ab|fgh")
        rule.runOnUiThread { home.beginEditing("b") }; film.run(32)
        world.apps.apps.value = world.apps.apps.value!!.filter { it.id != "b" }
        film.run(32)
        assertNull(home.carried); assertEquals("a", focused)
        press(Right, Down, Back); assertFalse(home.editing)
    }

    @Test fun rectOfFollowsThePage() {
        many(60)
        film.run(1500)
        assertEquals(Rect(80f, 726f, 400f, 918f), home.rectOf("app0"))
        press(Down); film.run(1500)
        assertEquals(444f, home.rectOf("app5")!!.top)
        assertEquals("centred in its pane while nothing in it is named", 152f, home.rectOf("app0")!!.top)
        press(Down, Down); film.run(1500)
        assertEquals(444f, home.rectOf("app15")!!.top)
        assertNull(home.rectOf("app0"))
        assertNull(home.rectOf("nobody"))
    }

    @Test fun onlyRowsNearTheScreenAreComposed() {
        many(125)
        film.run(700)
        assertEquals("app0", focused)
        assertEquals("rows 0..4", 25, home.composed.size)
        repeat(20) { rule.runOnUiThread { film.launcher.onKey(Down, KeyPhase.Repeat) }; film.run(85) }
        assertNotNull("the focused row keeps up", home.rectOf("app100"))
        film.run(2500)
        assertEquals("app100", focused)
        assertTrue("${home.composed.size} tiles", home.composed.size <= 17 * 5)
        assertEquals(444f, home.rectOf("app100")!!.top)
    }

    @Test fun columnsSwitchLive() {
        given("abcdex|fghijkl")
        world.settings.update { it.copy(columns = 6) }; film.run(200)
        assertEquals(260f, home.rectOf("x")!!.width)
        world.settings.update { it.copy(columns = 5) }; film.run(200)
        press(Down); assertEquals("x", focused)
        press(Right); assertEquals("f", focused)
    }

    /** Whatever is pressed, however fast and in the middle of whichever animation, everything ends up in its place. */
    @Test fun anyPressesAtAnySpeedSettle() {
        given("abcde|fghFijkGlmnopqr")
        // Without titles there would be no Top Shelf to run in and out of.
        val titles = world.shelf.shelves.value.getValue(FakeWorld.NUVIO)
        world.shelf.shelves.value = listOf("a", "b", "c", "f", "k").associate { "pkg.$it" to titles.copy(packageName = "pkg.$it") }
        val before = world.layout.layout.value!!
        val random = Random(7)
        var merges = 0
        var immersions = 0
        val keys = listOf(Up, Down, Left, Right, Up, Down, Left, Right, Select, Select, PlayPause, Back)
        repeat(6) { round ->
            repeat(70) {
                val key = keys.random(random)
                film.ui {
                    if (random.nextInt(25) == 0) home.composed.randomOrNull(random)?.let { home.beginEditing(it.key) }
                    home.onKey(key, KeyPhase.Press)
                    home.onKey(key, if (random.nextInt(6) == 0) KeyPhase.LongPress else KeyPhase.Click)
                    home.onKey(key, KeyPhase.Release)
                }
                if (home.mergeTarget != null) merges++
                if (home.immersion.value > 0f) immersions++
                film.run(random.nextInt(8) * 16)
            }
            film.ui { home.returnToTop(); closeAll() }
            film.run(2_600)
            val layout = world.layout.layout.value!!
            val keysThere = layout.dock + layout.grid.map { it.key }
            assertEquals("round $round", keysThere.sorted(), home.composed.map { it.key }.sorted())
            assertEquals(0f, home.scroll.value, 0f)
            assertEquals(0f, home.immersion.value, 0f)
            for (tile in home.composed) {
                assertEquals(tile.key, tile.target, tile.position.value)
                assertEquals(tile.key, listOf(1f, 1f, 0f), listOf(tile.presence.value, tile.size.value, tile.wrap.value))
                assertFalse(tile.key, tile.crossing || tile.leaving || tile.wrapped || tile.lifted || tile.hovering)
            }
            assertNotNull(focused)
        }
        val after = world.layout.layout.value!!
        assertTrue("merges $merges, immersions $immersions", merges > 0 && immersions > 0)
        assertTrue("$after", after.dock != before.dock && after.grid.count { it is GridNode.Folder } != 2)
    }

    @Test fun animationsDoNotRecompose() {
        film.run(1500)
        fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        fun still(what: String, ms: Int) {
            val before = changes()
            film.run(ms)
            assertEquals(what, 0, changes() - before)
        }
        still("at rest", 200)
        val resting = changes()
        rule.runOnUiThread { film.launcher.onKey(Down, KeyPhase.Press) }; film.run(64)
        assertTrue("focus itself recomposes, once", changes() > resting)
        assertTrue(home.scroll.isRunning)
        still("scrolling", 300)
        rule.runOnUiThread { home.beginEditing(focused!!) }; film.run(700)
        val clock = home.clock.floatValue
        still("wobbling", 300)
        assertTrue(home.clock.floatValue > clock)
        press(Back); film.run(1200)
        val stopped = home.clock.floatValue
        still("done", 200)
        assertEquals("the clock has stopped", stopped, home.clock.floatValue)
    }
}
