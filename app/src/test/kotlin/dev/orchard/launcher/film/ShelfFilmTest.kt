package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRow
import dev.orchard.launcher.model.ShelfRowKind
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Top Shelf at rest, opening, filling the screen and changing between titles. Focus in the Dock is played by the test. */
@RunWith(RobolectricTestRunner::class)
class ShelfFilmTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun film(world: FakeWorld = FakeWorld()) = Film(rule, world).apply { start() }

    private fun Film.highlight(pkg: String, settle: Int = 1300) {
        ui { hint.moving(TvKey.Right); shelf.show(app(FakeWorld.id(pkg))) }
        run(settle)
    }

    private fun Film.enter(settle: Int = 1300) {
        ui { hint.moving(TvKey.Up); shelf.enter(); scope.launch { home.immersion.animateTo(1f, Motion.scroll()) } }
        run(settle)
    }

    private fun Film.exit(settle: Int = 1300) {
        ui { shelf.exit(); scope.launch { home.immersion.animateTo(0f, Motion.scroll()) } }
        run(settle)
    }

    private fun Film.move(key: TvKey, settle: Int = 1300): Boolean {
        var used = false
        ui {
            hint.moving(key)
            used = shelf.onKey(key, KeyPhase.Press)
            shelf.onKey(key, KeyPhase.Release)
        }
        run(settle)
        return used
    }

    @Test fun titlesOfTheHighlightedApp() {
        val film = film()
        film.highlight(FakeWorld.NUVIO)
        film.still("shelf-rest-nuvio")
        rule.onNodeWithText("Continue Watching").assertExists()
        rule.onNodeWithContentDescription("Northlight, S2 E4 · The Crossing, 18 min left").assertExists()

        film.highlight(FakeWorld.YOUTUBE, settle = 110)
        film.still("shelf-change-110ms")
        film.run(110)
        film.still("shelf-change-220ms")
        film.run(110)
        film.still("shelf-change-330ms")
        film.run(1200)
        film.still("shelf-rest-youtube")
        rule.onNodeWithText("Recommended").assertExists()
        rule.onNodeWithText("Continue Watching").assertDoesNotExist()

        film.highlight("com.netflix.ninja")
        film.still("shelf-rest-netflix")
        rule.onNodeWithText("Recommended").assertDoesNotExist()
        assertFalse(film.launcher.shelf.canEnter)
    }

    @Test fun fillingTheScreen() {
        val film = film()
        film.highlight(FakeWorld.NUVIO)
        film.enter(settle = 170)
        film.still("shelf-open-half")
        film.run(1200)
        film.still("shelf-open")
        rule.onNodeWithText("Resume").assertExists()

        film.move(TvKey.Right, settle = 100)
        film.still("shelf-move-100ms")
        film.run(1200)
        film.move(TvKey.Right)
        film.still("shelf-redmesa")
        repeat(2) { film.move(TvKey.Right, settle = 130) }
        film.still("shelf-scrolling")
        film.run(1200)
        film.still("shelf-last-card")

        assertTrue(film.move(TvKey.Down, settle = 180))
        film.still("shelf-next-row-180ms")
        film.run(1200)
        film.move(TvKey.Right)
        film.still("shelf-next-row")
        rule.onNodeWithText("Play").assertExists()
        assertFalse(film.move(TvKey.Down, settle = 16))

        film.exit(settle = 180)
        film.still("shelf-close-180ms")
        film.run(1200)
        film.still("shelf-closed")
    }

    @Test fun offerToReadTitles() {
        val world = FakeWorld()
        world.shelf.hasAccess.value = false
        world.shelf.shelves.value = emptyMap()
        val film = film(world)
        film.highlight(FakeWorld.NUVIO)
        film.still("shelf-prompt")
        film.enter()
        film.still("shelf-prompt-focused")
        film.ui { shelf.onKey(TvKey.Select, KeyPhase.Click) }
        assertTrue("listings" in world.system.log)

        world.shelf.hasAccess.value = true
        world.shelf.shelves.value = FakeWorld().shelf.shelves.value
        film.run(1300)
        film.still("shelf-prompt-granted")
        rule.onNodeWithText("Resume").assertExists()
    }

    /** Posters, squares, long names, live channels and missing artwork in one row. */
    @Test fun mixedShapes() {
        fun item(id: String, title: String, aspect: ShelfAspect, sub: String? = null, art: String? = "art:$id", live: Boolean = false, progress: Float? = null) =
            ShelfItem(id, FakeWorld.NUVIO, title, sub, artUri = art, aspect = aspect, isLive = live, progress = progress)
        val world = FakeWorld()
        world.shelf.shelves.value = mapOf(
            FakeWorld.NUVIO to ShelfContent(FakeWorld.NUVIO, listOf(ShelfRow("mix", "New on Nuvio", ShelfRowKind.Channel, listOf(
                item("orchardfilm", "The Orchard", ShelfAspect.Wide, "2022"),
                item("lanterns", "Paper Lanterns", ShelfAspect.Poster, "2023"),
                item("orbit", "Low Orbit and the Long Way Home", ShelfAspect.Poster),
                item("yt-synth", "Ambient Mix for Late Work", ShelfAspect.Square, "Tidewave"),
                item("glacier", "A Very Long Programme Title That Cannot Possibly Fit on One Line", ShelfAspect.Wide, "Channel 4", live = true),
                item("none", "No Artwork at All", ShelfAspect.Wide, "2021", art = null),
            )))),
        )
        val film = film(world)
        film.highlight(FakeWorld.NUVIO)
        film.still("shelf-mixed")
        film.enter()
        film.still("shelf-mixed-open")
        repeat(4) { film.move(TvKey.Right, settle = 300) }
        film.run(1000)
        film.still("shelf-mixed-live")
        rule.onNodeWithText("Watch Live").assertExists()
        assertTrue(film.move(TvKey.Right))
        film.still("shelf-mixed-end")
        assertEquals("none", film.launcher.shelf.focusedCard?.item?.id)
    }

    @Test fun dismissingTheFocusedTitle() {
        val world = FakeWorld()
        val film = film(world)
        film.highlight(FakeWorld.NUVIO)
        film.enter()
        film.move(TvKey.Right)
        film.ui { services.shelf.dismiss(shelf.focusedCard!!.item) }
        film.run(160)
        film.still("shelf-dismiss-160ms")
        film.run(1200)
        film.still("shelf-dismissed")
        assertEquals("redmesa", film.launcher.shelf.focusedCard?.item?.id)
    }

    /** Animations must run in the draw phase alone: many frames, a handful of recompositions. */
    @Test fun movingDoesNotRecomposeEveryFrame() {
        val film = film()
        fun recompositions(block: () -> Unit): Long {
            fun total() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
            val before = total()
            block()
            return total() - before
        }
        film.highlight(FakeWorld.NUVIO)
        val opening = recompositions { film.enter(settle = 1600) }
        assertTrue("opening took $opening recompositions in 100 frames", opening <= 14)
        val moving = recompositions { film.move(TvKey.Right, settle = 1600) }
        assertTrue("a move took $moving recompositions in 100 frames", moving <= 8)
        val changing = recompositions { film.highlight(FakeWorld.YOUTUBE, settle = 1600) }
        assertTrue("another app took $changing recompositions in 100 frames", changing <= 16)
        println("recompositions per 100 frames: opening $opening, moving $moving, another app $changing")
    }

    @Test fun offline() {
        val world = FakeWorld()
        world.system.network = NetworkState.Offline
        val film = film(world)
        film.highlight("com.spotify.tv.android")
        film.still("shelf-offline")
        rule.onNodeWithContentDescription("No Internet connection").assertExists()
        rule.onNodeWithText("9:41").assertExists()
    }

    @Test fun theShelfInMotion() {
        assumeTrue(System.getProperty("films") == "true")
        val film = film()
        film.highlight(FakeWorld.NUVIO)
        film.record("top-shelf")
        film.run(500)
        film.highlight(FakeWorld.YOUTUBE, settle = 1200)
        film.highlight(FakeWorld.NUVIO, settle = 1000)
        film.enter(settle = 1300)
        repeat(3) { film.move(TvKey.Right, settle = 900) }
        film.move(TvKey.Down, settle = 1200)
        film.move(TvKey.Right, settle = 900)
        film.exit(settle = 1200)
        film.cut()
    }
}
