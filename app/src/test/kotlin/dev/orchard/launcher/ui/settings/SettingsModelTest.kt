package dev.orchard.launcher.ui.settings

import android.view.KeyEvent
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.OptimizerState
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GlassQuality
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.SmartTubeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsModelTest {
    private companion object {
        const val TIZENTUBE = "io.gh.reisxd.tizentube.cobalt"
    }

    private val world = FakeWorld()
    private val job = Job()

    /** Runs every spring to its end at once. */
    private object Instantly : androidx.compose.runtime.MonotonicFrameClock {
        private var now = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            now += 1_000_000_000L
            return onFrame(now)
        }
    }

    private val launcher = LauncherState(world.services, CoroutineScope(Dispatchers.Unconfined + job + Instantly))
    private lateinit var state: SettingsState

    @Before fun open() {
        state = launcher.open(Overlay.Settings(null)).state as SettingsState
    }

    @After fun close() = job.cancel()

    private fun press(key: TvKey) {
        launcher.onKey(key, KeyPhase.Press)
        if (key == TvKey.Select || key == TvKey.Back) launcher.onKey(key, KeyPhase.Click)
        launcher.onKey(key, KeyPhase.Release)
    }

    private fun choose(id: String) {
        val target = state.top.page.rows.indexOfFirst { it.id == id }
        assertTrue("no row $id on ${state.top.page.title}", target >= 0)
        while (state.top.focus < target) press(TvKey.Down)
        while (state.top.focus > target) press(TvKey.Up)
        press(TvKey.Select)
    }

    private val settings get() = world.settings.settings.value
    private val dock get() = world.layout.layout.value!!.dock

    @Test fun `every page builds, and every row can explain itself`() {
        fun visit(id: PageId, seen: MutableSet<PageId>) {
            if (!seen.add(id)) return
            choosePage(id).rows.forEach { row -> (row.action as? SettingsAction.Open)?.let { visit(it.page, seen) } }
        }
        val seen = mutableSetOf<PageId>()
        visit(PageId.Root, seen)
        assertEquals("all pages can be reached", PageId.entries.toSet(), seen)
        for (id in seen) {
            val rows = choosePage(id).rows
            assertEquals("ids on $id are unique", rows.size, rows.map { it.id }.toSet().size)
            if (id != PageId.Wallpaper) rows.forEach { assertTrue("${it.title} on $id", it.detail.length > 10) }
        }
    }

    private fun facts(settings: LauncherSettings = LauncherSettings(), allowed: Boolean = true, default: Boolean = false, service: Boolean = false) = SettingsFacts(
        settings, world.layout.layout.value!!, FakeWorld.catalogue, setOf(FakeWorld.NUVIO), allowed, default, service, GlassTier.Liquid,
        world.artwork.wallpapers, 1000, 3000, null, DeviceFacts("TV", "Box", "14", "armeabi-v7a", "1.0"),
    )

    private fun choosePage(id: PageId) = SettingsPages.build(id, facts())

    @Test fun `each switch writes its own setting and nothing else`() {
        Flag.entries.forEach { flag ->
            val before = LauncherSettings()
            val after = before.after(SettingsAction.Toggle(flag))
            assertEquals(flag.name, !flag.get(before), flag.get(after))
            assertEquals("only ${flag.name}", before, after.after(SettingsAction.Toggle(flag)))
            Flag.entries.filter { it != flag }.forEach { assertEquals(it.get(before), it.get(after)) }
        }
    }

    @Test fun `selecting a switch flips it in the store and shows it`() {
        choose("appearance")
        assertEquals("On", state.top.page.rows.first { it.id == "Clock" }.value)
        choose("Clock")
        assertFalse(settings.showClock)
        assertEquals("Off", state.top.page.rows.first { it.id == "Clock" }.value)
    }

    @Test fun `choices write the store and move the checkmark`() {
        choose("performance")
        choose("glass")
        assertEquals("starts on the current choice", "Auto", state.top.focusedRow?.id)
        choose("Frosted")
        assertEquals(GlassQuality.Frosted, settings.glass)
        assertEquals(listOf("Frosted"), state.top.page.rows.filter { it.checked == true }.map { it.id })
        press(TvKey.Back); press(TvKey.Back)

        choose("saver")
        choose("30")
        assertEquals(30, settings.screensaverMinutes)
        press(TvKey.Back)

        choose("home"); choose("size"); choose("6")
        assertEquals(6, settings.columns)
        press(TvKey.Back); press(TvKey.Back)

        choose("appearance"); choose("wallpaper"); choose("ocean")
        assertEquals("ocean", settings.wallpaper)
        press(TvKey.Back)

        choose("blur")
        assertEquals("10", state.top.focusedRow?.id)
        assertEquals("from none to 50 in steps of 5", listOf("Off") + (5..50 step 5).map { "$it" }, state.top.page.rows.map { it.title })
        choose("35")
        assertEquals(35, settings.blur)
        press(TvKey.Back)
        assertEquals("35", state.top.focusedRow?.value)
    }

    @Test fun `the weather can be moved to another city`() {
        choose("appearance"); choose("weather")
        assertEquals("On", state.top.focusedRow?.value)
        choose("find")
        assertTrue(state.typing && launcher.textInputActive)
        state.findCity(" Spring ")
        assertFalse(state.typing || launcher.textInputActive)
        val city = state.top.page.rows.last()
        assertEquals("Results for “Spring”", state.top.page.sections.last().header)
        choose(city.id)
        assertEquals("Oregon, United States", settings.weatherPlace?.region)
        assertEquals(listOf(city.id), state.top.page.rows.filter { it.checked == true }.map { it.id })
        press(TvKey.Back)
        press(TvKey.Select)
        assertTrue("the city stays, the results do not", state.top.page.sections.size == 2 && state.top.page.rows.any { it.id == city.id })
        choose("find")
        state.findCity("Nowhere")
        assertEquals("No City Found", state.top.page.rows.last().title)
        world.weather.cities = null
        choose("find")
        state.findCity("Spring")
        assertEquals("No Answer", state.top.page.rows.last().title)
        choose("here")
        assertNull(settings.weatherPlace)
        val before = settings.usesFahrenheit
        choose("degrees")
        assertEquals(!before, settings.usesFahrenheit)
    }

    @Test fun `the launcher offers to have itself compiled, once`() {
        launcher.scope.launch { state.followOptimizer() }
        world.optimizer.state.value = OptimizerState.Needed
        choose("performance")
        assertEquals("Recommended", state.top.focusedRow?.value)
        choose("optimize")
        assertEquals(1, world.optimizer.started)
        assertNull("nothing to press while it works", state.top.focusedRow?.action)
        for (state in OptimizerState.entries) {
            val row = SettingsPages.build(PageId.Performance, facts().copy(optimizer = state)).rows.first()
            assertEquals("$state", state in listOf(OptimizerState.Needed, OptimizerState.Failed, OptimizerState.Refused), row.action != null)
        }
    }

    @Test fun `apps that share titles can be muted one by one`() {
        choose("watching")
        choose(FakeWorld.YOUTUBE)
        assertEquals(setOf(FakeWorld.YOUTUBE), settings.mutedShelves)
        choose(FakeWorld.YOUTUBE)
        assertTrue(settings.mutedShelves.isEmpty())
    }

    @Test fun `a muted app stays in the list even when nothing is known about it any more`() {
        val facts = facts(LauncherSettings(mutedShelves = setOf("com.disney.disneyplus")))
        val row = SettingsPages.build(PageId.ContinueWatching, facts).rows.first { it.title == "Disney+" }
        assertEquals("Off", row.value)
    }

    @Test fun `access and default rows follow the system's state`() {
        val asking = SettingsPages.build(PageId.ContinueWatching, facts(allowed = false)).rows
        assertEquals(SettingsAction.AllowTitles, asking.first().action)
        assertEquals(Art.Command("adb shell pm grant dev.orchard.launcher android.permission.READ_TV_LISTINGS"), asking.last().art)
        assertNull(SettingsPages.build(PageId.ContinueWatching, facts(allowed = true)).rows.first().action)

        val off = SettingsPages.build(PageId.DefaultLauncher, facts()).rows
        assertTrue(off.any { it.art == Art.Command("adb shell cmd package set-home-activity dev.orchard.launcher/.MainActivity") })
        val on = SettingsPages.build(PageId.DefaultLauncher, facts(default = true, service = true)).rows
        assertEquals(listOf("Orchard", "On"), on.map { it.value })
    }

    @Test fun `pages go back one at a time, then Settings closes`() {
        choose("home"); choose("size")
        press(TvKey.Back)
        assertEquals(PageId.HomeScreen, state.top.id)
        press(TvKey.Back)
        assertEquals(PageId.Root, state.top.id)
        assertEquals("focus is where it was", "home", state.top.focusedRow?.id)
        assertFalse(state.entry.closing)
        press(TvKey.Back)
        assertTrue(state.entry.closing)
    }

    @Test fun `hidden apps leave Home and come back, and Settings itself cannot be hidden`() {
        choose("hidden")
        assertTrue(state.top.page.rows.none { it.id == BuiltIn.Settings })
        val plex = FakeWorld.id("com.plexapp.android")
        choose(plex)
        assertTrue(plex in world.layout.layout.value!!.hidden)
        press(TvKey.Back)
        assertEquals("1 Hidden", state.top.focusedRow?.value)
        press(TvKey.Select)
        choose(plex)
        assertTrue(world.layout.layout.value!!.hidden.isEmpty())
    }

    @Test fun `TizenTube is told where its suggestions come from until it has some`() {
        val tizenTube = AppInfo("$TIZENTUBE/.Main", TIZENTUBE, "TizenTube", FakeWorld.catalogue.first().art, removable = true)
        fun page(facts: SettingsFacts) = SettingsPages.build(PageId.ContinueWatching, facts).rows
        val facts = facts().copy(apps = FakeWorld.catalogue + tizenTube)
        assertEquals("Needs SmartTube or YouTube", page(facts).last().value)
        assertEquals("Waiting for SmartTube", page(facts.copy(smartTube = SmartTubeState.Silent)).last().value)
        val blocked = page(facts.copy(smartTube = SmartTubeState.NeedsLauncher)).last()
        assertEquals(SettingsAction.OpenStore("com.spocky.projengmenu"), blocked.action)
        assertEquals("On", page(facts.copy(publishers = setOf(TIZENTUBE))).first { it.title == "TizenTube" }.value)
        assertTrue(page(facts()).none { "TizenTube" in it.title })
    }

    // region Buttons

    private fun click(key: TvKey) { launcher.onKey(key, KeyPhase.Press); launcher.onKey(key, KeyPhase.Click); launcher.onKey(key, KeyPhase.Release) }

    @Test fun `any spare button can be taught to open the App Switcher`() {
        choose("remote"); choose("switcher")
        assertEquals("On", state.top.page.rows.first().value)
        choose("learn")
        assertEquals("Press a Button…", state.top.focusedRow?.value)
        press(TvKey.Back)
        assertNull("Back calls it off", launcher.buttonLearner)
        assertEquals("and does nothing else", PageId.SwitcherButton, state.top.id)

        choose("learn")
        launcher.buttonLearner!!(KeyEvent.KEYCODE_PROG_RED)
        assertNull(launcher.buttonLearner)
        assertEquals(KeyEvent.KEYCODE_PROG_RED, settings.switcherButton)
        assertEquals("Red", state.top.focusedRow?.value)

        click(TvKey.Switcher)
        assertEquals("from anywhere", Overlay.Switcher, launcher.topOverlay?.overlay)
        click(TvKey.Switcher)
        assertNull("and closes it again", launcher.topOverlay)
    }

    @Test fun `a taught button can be given back`() {
        world.settings.update { it.copy(switcherButton = KeyEvent.KEYCODE_PROG_RED) }
        choose("remote")
        assertEquals("Red", state.top.page.rows.first { it.id == "switcher" }.value)
        choose("switcher"); choose("forget")
        assertEquals(0, settings.switcherButton)
        assertTrue(state.top.page.rows.none { it.id == "forget" })
    }

    // endregion

    @Test fun `resetting asks first, with Cancel focused`() {
        val moved = world.layout.layout.value!!.moveInDock(dock.first(), 1)
        world.layout.layout.value = moved
        choose("home"); choose("reset")
        assertEquals("cancel", state.top.focusedRow?.id)
        press(TvKey.Select)
        assertEquals(moved, world.layout.layout.value)
        choose("reset"); choose("confirm")
        assertFalse(moved == world.layout.layout.value)
        assertEquals(PageId.HomeScreen, state.top.id)
    }

    // region Dock editor

    @Test fun `a full Dock refuses another app until one is taken out`() {
        choose("home"); choose("toprow")
        val before = dock
        val plex = FakeWorld.id("com.plexapp.android")
        choose(plex)
        assertEquals(before, dock)

        choose(FakeWorld.id(FakeWorld.YOUTUBE))
        assertEquals(4, dock.size)
        choose(plex)
        assertEquals(before - FakeWorld.id(FakeWorld.YOUTUBE) + plex, dock)
    }

    @Test fun `a Dock app is picked up, carried to the end and no further, and put down`() {
        choose("home"); choose("toprow")
        press(TvKey.Up)
        val last = dock.last()
        assertEquals(last, state.dock.focusedId)
        press(TvKey.Left)
        val carried = dock[3]
        assertEquals(carried, state.dock.focusedId)

        press(TvKey.Select)
        assertTrue(state.dock.lifted)
        repeat(9) { press(TvKey.Left) }
        assertEquals(carried, dock.first())
        assertEquals("focus travels with it", carried, state.dock.focusedId)
        assertEquals(5, dock.toSet().size)

        press(TvKey.Back)
        assertFalse("Back only puts it down", state.dock.lifted)
        assertEquals(PageId.TopRow, state.top.id)
        press(TvKey.Right)
        assertEquals("and arrows move focus again", dock[1], state.dock.focusedId)
        assertEquals(carried, dock.first())
        press(TvKey.Down)
        assertNull(state.dock.focusedId)
    }

    @Test fun `an empty Dock has nothing to focus`() {
        world.layout.layout.value = HomeLayout(grid = world.layout.layout.value!!.grid)
        choose("home"); choose("toprow")
        press(TvKey.Up)
        assertFalse(state.inDock)
    }

    @Test fun `moving within the Dock keeps every app exactly once`() {
        val layout = HomeLayout(dock = listOf("a", "b", "c"))
        assertEquals(listOf("b", "a", "c"), layout.moveInDock("a", 1).dock)
        assertEquals(listOf("a", "c", "b"), layout.moveInDock("c", -1).dock)
        assertSame(layout, layout.moveInDock("a", -1))
        assertSame(layout, layout.moveInDock("c", 1))
        assertSame(layout, layout.moveInDock("missing", 1))
    }

    // endregion

    @Test fun `long lists keep the focused row in view and never scroll past the ends`() {
        val rows = (0 until 40).map { SettingsRow("$it", "$it", Art.Plate(Glyph.Info, PlateColor.Blue), "") }
        val layout = ListLayout(SettingsPage("", listOf(SettingsSection(rows.take(10), "Header"), SettingsSection(rows.drop(10)))))
        val viewport = 800f
        assertEquals(0f, layout.scrollFor(0, viewport))
        assertEquals(layout.height - viewport, layout.scrollFor(39, viewport))
        for (i in rows.indices) {
            val top = layout.rowTops[i] - layout.scrollFor(i, viewport)
            assertTrue("row $i", top >= 0f && top + ListLayout.ROW <= viewport)
        }
        assertNotNull(layout.headerTops.first())
        assertTrue(layout.headerTops.last().isNaN())
    }
}
