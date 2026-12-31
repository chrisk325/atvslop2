package dev.orchard.launcher.ui.shelf

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TestMonotonicFrameClock
import dev.orchard.launcher.model.BackgroundBlur
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.design.Hardware
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.ArtworkLoader
import dev.orchard.launcher.model.LauncherServices
import dev.orchard.launcher.model.SceneArt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Navigation, memory and data changes, on a virtual clock and without any UI. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class ShelfStateTest {
    private val world = FakeWorld()
    private val loaded = mutableListOf<String>()
    private lateinit var launcher: LauncherState
    private val shelf get() = launcher.shelf

    /** Notes which full-screen artworks were decoded. */
    private inner class CountingArtwork(private val real: ArtworkLoader) : ArtworkLoader by real {
        override suspend fun scene(uri: String): SceneArt? = real.scene(uri).also { loaded += uri }
        override suspend fun appScene(app: AppInfo): SceneArt = real.appScene(app).also { loaded += app.label }
        override suspend fun wallpaper(id: String): SceneArt = real.wallpaper(id).also { loaded += "wallpaper:$id" }
        override suspend fun softWallpaper(id: String, blur: BackgroundBlur): SceneArt = real.softWallpaper(id, blur).also { loaded += it.key }
    }

    @Before fun setUp() {
        Hardware.disabled = true
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest {
        val services = with(world.services) {
            LauncherServices(apps, shelf, layout, settings, CountingArtwork(artwork), recents, nowPlaying, system)
        }
        launcher = LauncherState(services, backgroundScope + TestMonotonicFrameClock(backgroundScope))
        runCurrent()
        // Home shows its first Dock app once it sees the layout; that must not come in the middle of a test.
        Snapshot.sendApplyNotifications()
        runCurrent()
        block()
    }

    private fun TestScope.show(pkg: String, wait: Long = 1_000) {
        shelf.show(launcher.app(FakeWorld.id(pkg)))
        advanceTimeBy(wait)
    }

    private fun press(key: TvKey): Boolean {
        launcher.hint.moving(key)
        return shelf.onKey(key, KeyPhase.Press).also { shelf.onKey(key, KeyPhase.Release) }
    }

    private val focused get() = shelf.focusedCard?.item?.id
    private val stageUri get() = shelf.stage.current?.key

    @Test fun rightAndLeftWalkTheRowAndStopAtItsEnds() = test {
        show(FakeWorld.NUVIO)
        assertNull("nothing is focused while the Dock has focus", focused)
        shelf.enter()
        assertEquals("northlight", focused)
        assertFalse(press(TvKey.Left))
        repeat(4) { assertTrue(press(TvKey.Right)) }
        assertEquals("neon", focused)
        assertFalse(press(TvKey.Right))
        assertEquals("neon", focused)
    }

    @Test fun theRowScrollsOnlyAsFarAsNeeded() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        val row = shelf.page!!.row!!
        repeat(3) { press(TvKey.Right) }
        advanceTimeBy(2_000)
        assertEquals("the first four cards fit", 0f, row.scroll.value, 0.5f)
        press(TvKey.Right)
        advanceTimeBy(2_000)
        assertEquals("the fifth comes in at the right edge", 450f, row.scroll.value, 0.5f)
        press(TvKey.Left)
        advanceTimeBy(2_000)
        assertEquals(450f, row.scroll.value, 0.5f)
    }

    @Test fun eachRowRemembersItsPlace() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        assertFalse("above the first row is nothing", press(TvKey.Up))
        press(TvKey.Right)
        assertTrue(press(TvKey.Down))
        assertEquals("dunes", focused)
        press(TvKey.Right)
        press(TvKey.Right)
        assertTrue(press(TvKey.Up))
        assertEquals("saltwater", focused)
        assertTrue(press(TvKey.Down))
        assertEquals("lanterns", focused)
        assertFalse("below the last row is the Dock", press(TvKey.Down))
        assertFalse(shelf.onKey(TvKey.Back, KeyPhase.Click))
    }

    @Test fun leavingGoesBackToTheFirstRow() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        press(TvKey.Right)
        press(TvKey.Down)
        shelf.exit()
        advanceTimeBy(1_000)
        assertNull(focused)
        assertEquals(SOFT, stageUri)
        shelf.enter()
        assertEquals("saltwater", focused)
        advanceTimeBy(1_000)
        assertEquals("art:saltwater", stageUri)
    }

    @Test fun focusFollowsATitleThatMoves() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        repeat(2) { press(TvKey.Right) }
        world.shelf.shelves.value = world.shelf.shelves.value.mapValues { (_, content) ->
            content.copy(rows = content.rows.map { row -> row.copy(items = row.items.sortedByDescending { it.id == "redmesa" }) })
        }
        advanceTimeBy(1_000)
        assertEquals("redmesa", focused)
        assertEquals(0, shelf.page!!.row!!.index)
    }

    @Test fun dismissingTheFocusedTitleFocusesItsNeighbour() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        repeat(4) { press(TvKey.Right) }
        world.shelf.dismiss(shelf.focusedCard!!.item)
        advanceTimeBy(1_000)
        assertEquals("the last one's left neighbour", "aurora", focused)
        press(TvKey.Left)
        world.shelf.dismiss(shelf.focusedCard!!.item)
        advanceTimeBy(1_000)
        assertEquals("otherwise the one that takes its place", "aurora", focused)
    }

    @Test fun dismissingARowsLastTitleFocusesTheNextRow() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        repeat(5) {
            world.shelf.dismiss(shelf.focusedCard!!.item)
            advanceTimeBy(1_000)
        }
        assertEquals("dunes", focused)
        assertEquals(1, shelf.page!!.composed.size)
    }

    @Test fun losingEveryTitleLeavesNothingToEnter() = test {
        show("com.amazon.amazonvideo.livingroom")
        shelf.enter()
        repeat(2) {
            world.shelf.dismiss(shelf.focusedCard!!.item)
            advanceTimeBy(1_000)
        }
        assertNull(focused)
        assertFalse(shelf.canEnter)
        assertFalse(press(TvKey.Down))
    }

    @Test fun selectOpensTheTitleAndHoldingItOpensItsMenu() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        press(TvKey.Right)
        shelf.onKey(TvKey.Select, KeyPhase.Press)
        assertTrue(shelf.pressed)
        shelf.onKey(TvKey.Select, KeyPhase.LongPress)
        assertFalse(shelf.pressed)
        val menu = launcher.topOverlay!!.overlay as Overlay.ContextMenu
        assertEquals("saltwater", (menu.target as MenuTarget.Title).item.id)

        shelf.onKey(TvKey.PlayPause, KeyPhase.Click)
        val source = launcher.launchSource!!
        assertEquals("saltwater", source.key)
        assertEquals("out of the second card", 530f, source.rect.left, 25f)
    }

    @Test fun titlesOpenFromWhereTheyAreDrawnFocusIncluded() = test {
        show(FakeWorld.NUVIO)
        shelf.enter()
        launcher.home.immersion.snapTo(1f)
        shelf.focusedCard!!.motion.focus.snapTo(1f)
        shelf.focusedCard!!.motion.press.snapTo(1f)

        shelf.onKey(TvKey.Select, KeyPhase.LongPress)
        val card = Rect(ShelfMetrics.SafeX, ShelfMetrics.FullBottom - 231f, ShelfMetrics.SafeX + 410f, ShelfMetrics.FullBottom)
        assertRect(card, scale = 1.1f, (launcher.topOverlay!!.overlay as Overlay.ContextMenu).anchor)
        shelf.onKey(TvKey.Select, KeyPhase.Click)
        assertRect(card, scale = 1.1f * 0.93f, launcher.launchSource!!.rect)
    }

    private fun assertRect(card: Rect, scale: Float, actual: Rect) {
        assertEquals(card.center.x, actual.center.x, 0.5f)
        assertEquals(card.center.y, actual.center.y, 0.5f)
        assertEquals(card.width * scale, actual.width, 0.5f)
        assertEquals(card.height * scale, actual.height, 0.5f)
    }

    @Test fun appsWithoutTitlesCannotBeEntered() = test {
        show("com.netflix.ninja")
        assertFalse(shelf.canEnter)
        assertEquals("its logo stands on the blurred wallpaper", SOFT, stageUri)
        show(FakeWorld.YOUTUBE)
        assertTrue(shelf.canEnter)
    }

    @Test fun withoutPermissionAppsOfferToAskForIt() = test {
        world.shelf.shelves.value = emptyMap()
        world.shelf.hasAccess.value = false
        show(FakeWorld.NUVIO)
        assertTrue(shelf.canEnter)
        shelf.enter()
        assertFalse(press(TvKey.Down))
        shelf.onKey(TvKey.Select, KeyPhase.Click)
        assertTrue("listings" in world.system.log)

        world.shelf.hasAccess.value = true
        world.shelf.shelves.value = FakeWorld().shelf.shelves.value
        advanceTimeBy(1_000)
        assertEquals("focus lands on the first title", "northlight", focused)

        world.shelf.hasAccess.value = false
        shelf.show(launcher.app(BuiltIn.Settings))
        assertFalse("Settings will never have titles", shelf.canEnter)
        world.settings.update { it.copy(mutedShelves = setOf("com.netflix.ninja")) }
        show("com.netflix.ninja")
        assertFalse("switched off by the user", shelf.canEnter)
    }

    @Test fun runningAlongTheDockDecodesOnlyWhereItStops() = test {
        show(FakeWorld.NUVIO)
        loaded.clear()
        for (pkg in listOf(FakeWorld.YOUTUBE, "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.spotify.tv.android")) show(pkg, wait = 85)
        assertEquals("only the page being left is still composed", 0, shelf.pages.slots.count { it.value.app.packageName != FakeWorld.NUVIO })
        advanceTimeBy(700)
        assertEquals("the wallpaper just stays", emptyList<String>(), loaded)
        assertEquals(listOf("Spotify"), shelf.pages.slots.map { it.value.app.label })
        advanceTimeBy(1_000)
        assertEquals("titles beside it only need their cards", emptyList<String>(), loaded)
    }

    @Test fun enteringRightAfterAMoveDoesNotWaitForThePage() = test {
        show(FakeWorld.NUVIO)
        show(FakeWorld.YOUTUBE, wait = 10)
        shelf.enter()
        assertEquals("yt-peaks", focused)
        assertTrue(shelf.pages.slots.any { it.value === shelf.page })
    }

    @Test fun artworkOnlyFillsTheScreenOnceItsTitleHasTheFocus() = test {
        show(FakeWorld.NUVIO, wait = 3_000)
        assertEquals("in the Dock", SOFT, stageUri)
        assertEquals("ready for the way up", listOf("art:northlight"), loaded.filter { it.startsWith("art:") })
        shelf.enter()
        advanceTimeBy(1_000)
        assertEquals("art:northlight", stageUri)
        shelf.exit()
        advanceTimeBy(1_000)
        assertEquals("back in the Dock", SOFT, stageUri)
    }

    @Test fun theWallpaperStaysWhenDynamicBackgroundIsOff() = test {
        world.settings.update { it.copy(dynamicBackground = false) }
        show(FakeWorld.NUVIO)
        shelf.enter()
        advanceTimeBy(3_000)
        assertEquals(SOFT, stageUri)
        assertTrue(loaded.none { it.startsWith("art:") })
    }

    @Test fun anotherBlurShowsAtOnce() = test {
        show(FakeWorld.NUVIO)
        world.settings.update { it.copy(blur = BackgroundBlur.Off) }
        advanceTimeBy(1_000)
        val scene = shelf.stage.current!!
        assertEquals("soft:Off:dusk", scene.key)
        assertSame("sharp behind the apps too", scene.sharp, scene.behindApps)
    }

    private companion object {
        const val SOFT = "soft:Light:dusk"
    }
}
