package dev.orchard.launcher.system

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.orchard.launcher.MainActivity
import dev.orchard.launcher.OrchardApp
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeSettings
import dev.orchard.launcher.fake.FakeShelf
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.SpareButtons
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.ShelfItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = OrchardApp::class)
class SystemIntegrationTest {
    @After fun forgetTheWindow() {
        HomeRequests.receiver = null
        HomeRequests.learner = null
    }

    private val app get() = RuntimeEnvironment.getApplication() as OrchardApp

    private fun install(packageName: String, activity: String, category: String) {
        val component = ComponentName(packageName, activity)
        shadowOf(app.packageManager).addOrUpdateActivity(ActivityInfo().apply {
            this.packageName = packageName
            name = activity
            exported = true
            applicationInfo = android.content.pm.ApplicationInfo().also { it.packageName = packageName }
        })
        shadowOf(app.packageManager).addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(category)
            addCategory(Intent.CATEGORY_DEFAULT)
        })
    }

    private fun home() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    @Test fun `Home closes what is open when the launcher is in front, and only shows it when it was not`() {
        app.services.settings.update { it.copy(onboardingDone = true) }
        val controller = Robolectric.buildActivity(MainActivity::class.java, home()).setup()
        val launcher = controller.get().launcher
        // The virtual clock starts at zero, which looks like a Home press moments ago.
        SystemClock.setCurrentTimeMillis(10_000)

        launcher.open(Overlay.Settings(null))
        // Android pauses a resumed activity around onNewIntent.
        controller.pause().newIntent(home()).resume()
        assertTrue(launcher.overlays.all { it.closing })

        launcher.open(Overlay.ControlCenter)
        controller.pause().stop().restart().newIntent(home()).resume()
        assertEquals("coming back from an app leaves things as they were", Overlay.ControlCenter, launcher.topOverlay?.overlay)

        controller.pause().stop().restart().newIntent(HomeRequest.intent(app, HomeRequest.Switcher)).resume()
        assertEquals(Overlay.Switcher, launcher.topOverlay?.overlay)

        HomeRequests.deliver(app, HomeRequest.ControlCenter)
        assertEquals("no intent needed while in front", Overlay.ControlCenter, launcher.topOverlay?.overlay)
        assertNull(shadowOf(app).nextStartedActivity)
        controller.pause().stop().destroy()
        assertNull(HomeRequests.receiver)
    }

    @Test fun `the button chosen for the App Switcher works in other apps, and only that one is taken`() {
        val service = Robolectric.buildService(HomeKeyService::class.java).create().get()
        val onKey = HomeKeyService::class.java.getDeclaredMethod("onKeyEvent", KeyEvent::class.java).apply { isAccessible = true }
        fun tap(code: Int): Boolean {
            val down = onKey.invoke(service, KeyEvent(KeyEvent.ACTION_DOWN, code)) as Boolean
            return onKey.invoke(service, KeyEvent(KeyEvent.ACTION_UP, code)) as Boolean && down
        }
        assertFalse(tap(KeyEvent.KEYCODE_PROG_RED))
        app.services.settings.update { it.copy(switcherButton = KeyEvent.KEYCODE_PROG_RED) }
        assertTrue(tap(KeyEvent.KEYCODE_PROG_RED))
        assertEquals(MainActivity::class.java.name, shadowOf(service).nextStartedActivity.component?.className)
        assertFalse(tap(KeyEvent.KEYCODE_PROG_BLUE))
        assertFalse(tap(KeyEvent.KEYCODE_DPAD_UP))

        HomeRequests.receiver = {}
        assertFalse("the launcher in front handles it itself", tap(KeyEvent.KEYCODE_PROG_RED))
        val learnt = mutableListOf<Int>()
        HomeRequests.learner = { learnt += it; true }
        assertTrue(tap(KeyEvent.KEYCODE_PROG_GREEN))
        assertFalse("not up for choice", tap(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(listOf(KeyEvent.KEYCODE_PROG_GREEN), learnt)
        app.services.settings.update { it.copy(switcherButton = SpareButtons.NONE) }
    }

    @Test fun `the Home service replaces a stock launcher but leaves the rest of its package alone`() {
        val service = Robolectric.buildService(HomeKeyService::class.java).create().get()
        fun show(packageName: String, className: String) = service.onAccessibilityEvent(
            AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
                this.packageName = packageName
                this.className = className
            }
        )
        val google = "com.google.android.apps.tv.launcherx"
        show(google, "$google.dashboard.QuickSettingsActivity")
        assertNull(shadowOf(service).nextStartedActivity)
        show(google, "$google.home.HomeActivity")
        assertEquals(MainActivity::class.java.name, shadowOf(service).nextStartedActivity.component?.className)

        install("com.vendor.box", "com.vendor.box.Desk", Intent.CATEGORY_HOME)
        show(app.packageName, MainActivity::class.java.name)
        show("com.vendor.box", "com.vendor.box.Desk")
        assertEquals("found by asking who answers to Home", MainActivity::class.java.name, shadowOf(service).nextStartedActivity.component?.className)

        HomeKeyService.takeover.userOpened(google)
        show("com.netflix.ninja", "com.netflix.ninja.MainActivity")
        show(google, "$google.home.HomeActivity")
        assertNull("opened on purpose", shadowOf(service).nextStartedActivity)
        HomeKeyService.takeover.returned()
    }

    @Test fun `apps open the way a TV launcher opens them`() {
        val system = AndroidSystemActions(app, CoroutineScope(Dispatchers.Main), FakeShelf(), FakeSettings(LauncherSettings()))
        install("com.tv", "com.tv.Leanback", Intent.CATEGORY_LEANBACK_LAUNCHER)
        install("com.phone", "com.phone.Main", Intent.CATEGORY_LAUNCHER)
        val art = FakeWorld.catalogue.first().art

        assertTrue(system.launchApp(AppInfo("com.tv/.Leanback", "com.tv", "TV", art, removable = true)))
        val tv = shadowOf(app).nextStartedActivity
        assertEquals(setOf(Intent.CATEGORY_LEANBACK_LAUNCHER), tv.categories)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED, tv.flags)

        assertTrue(system.launchApp(AppInfo("com.phone/com.phone.Main", "com.phone", "Phone", art, removable = true)))
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), shadowOf(app).nextStartedActivity.categories)

        val item = ShelfItem("1", "com.tv", "Title", intentUri = "nobody://opens/this")
        assertTrue("a dead link still opens its app", system.openShelfItem(item, null))
        assertEquals("com.tv", shadowOf(app).nextStartedActivity.component?.packageName)
        HomeKeyService.takeover.returned()
    }

    @Test fun `the Play Store is asked for what was typed`() {
        val system = AndroidSystemActions(app, CoroutineScope(Dispatchers.Main), FakeShelf(), FakeSettings(LauncherSettings()))
        assertTrue(system.searchStore("rock & roll"))
        val intent = shadowOf(app).nextStartedActivity
        assertEquals("rock & roll", intent.data?.getQueryParameter("q"))
        assertEquals("com.android.vending", intent.`package`)
        HomeKeyService.takeover.returned()
    }

    @Test fun `a missing app is reported instead of crashing`() {
        shadowOf(app).checkActivities(true)
        val system = AndroidSystemActions(app, CoroutineScope(Dispatchers.Main), FakeShelf(), FakeSettings(LauncherSettings()))
        assertFalse(system.launchApp(AppInfo("com.gone/.Main", "com.gone", "Gone", FakeWorld.catalogue.first().art, removable = true)))
        assertFalse(system.openShelfItem(ShelfItem("1", "com.gone", "Title"), null))
        assertFalse(system.sleep())
    }
}
