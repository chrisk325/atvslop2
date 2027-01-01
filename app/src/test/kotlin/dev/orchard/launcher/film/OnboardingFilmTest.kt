package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.OptimizerState
import dev.orchard.launcher.ui.onboarding.OnboardingState
import dev.orchard.launcher.ui.onboarding.OnboardingStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OnboardingFilmTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val world = FakeWorld(LauncherSettings(look = Look.Classic, onboardingDone = false, screensaverMinutes = 0)).apply { shelf.hasAccess.value = false }
    private val film by lazy { Film(rule, world) }
    private val onboarding get() = film.launcher.topOverlay!!.state as OnboardingState

    @Test fun firstRun() {
        film.start()
        assertEquals("opens by itself", Overlay.Onboarding, film.launcher.topOverlay?.overlay)
        film.run(1_100)
        film.still("onboarding-hello-writing")
        film.run(1_600)
        film.still("onboarding-welcome")
        film.press(TvKey.Select, 120)
        film.still("onboarding-slide")
        film.run(1_200)
        film.still("onboarding-titles")

        film.press(TvKey.Select, 100)
        assertTrue("listings" in world.system.log)
        rule.runOnUiThread { world.shelf.hasAccess.value = true }
        film.run(1_200)
        assertEquals("moves on once access is there", OnboardingStep.Home, onboarding.step)
        film.press(TvKey.Down, 600)
        film.still("onboarding-home")
        film.press(TvKey.Down, 300)
        film.press(TvKey.Select, 1_200)
        assertEquals("can be skipped", OnboardingStep.Shortcuts, onboarding.step)
        film.still("onboarding-shortcuts")

        film.press(TvKey.Back, 700)
        assertEquals(OnboardingStep.Home, onboarding.step)
        film.press(TvKey.Down, 200)
        film.press(TvKey.Down, 200)
        film.press(TvKey.Select, 700)
        film.press(TvKey.Select, 40)
        film.still("onboarding-done")
        film.run(900)
        assertTrue(film.launcher.overlays.isEmpty())
        assertTrue(world.settings.settings.value.onboardingDone)
    }

    /** After an update from an APK the launcher offers once to have itself compiled. */
    @Test fun optimizing() {
        world.settings.update { it.copy(onboardingDone = true) }
        world.optimizer.state.value = OptimizerState.Needed
        film.start()
        film.run(2_000)
        assertTrue("not in the middle of arriving", film.launcher.overlays.isEmpty())
        film.run(2_200)
        assertEquals(Overlay.Optimize, film.launcher.topOverlay?.overlay)
        assertTrue(world.optimizer.offered)
        film.run(1_200)
        film.still("optimize-offer")
        film.press(TvKey.Select, 600)
        assertEquals(1, world.optimizer.started)
        film.still("optimize-working")
        rule.runOnUiThread { world.optimizer.state.value = OptimizerState.Needed }
        film.run(1_500)
        assertTrue("called off, it leaves", film.launcher.overlays.isEmpty())
    }

    @Test fun offeredOnlyOnce() {
        world.settings.update { it.copy(onboardingDone = true) }
        world.optimizer.state.value = OptimizerState.Needed
        world.optimizer.offered = true
        film.start()
        film.run(5_000)
        assertTrue(film.launcher.overlays.isEmpty())
    }
}
