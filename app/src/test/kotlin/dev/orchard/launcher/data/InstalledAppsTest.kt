package dev.orchard.launcher.data

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.design.Hardware
import dev.orchard.launcher.model.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class InstalledAppsTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(context.packageManager)
    private val painted = AtomicInteger()

    @Before fun offDevice() {
        Hardware.disabled = true
        warmUpGraphics()
    }

    /** Counts how often it is drawn; a warm start must not draw any icon. */
    private inner class Art(private val color: Long) : Drawable() {
        override fun getIntrinsicWidth() = 320
        override fun getIntrinsicHeight() = 180
        override fun draw(canvas: Canvas) { painted.incrementAndGet(); canvas.drawColor(color.toInt()) }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }

    private class Broken : Drawable() {
        override fun getIntrinsicWidth() = 320
        override fun getIntrinsicHeight() = 180
        override fun draw(canvas: Canvas) = throw OutOfMemoryError("Banner is 8000 x 4500")
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }

    private fun install(
        packageName: String, label: String, tv: Boolean = true, phone: Boolean = false, system: Boolean = false, version: Long = 1,
        activity: String = "$packageName.Main", banner: Drawable? = Art(0xFF335577),
    ) {
        val app = ApplicationInfo().apply {
            this.packageName = packageName
            name = packageName
            nonLocalizedLabel = label
            flags = ApplicationInfo.FLAG_INSTALLED or if (system) ApplicationInfo.FLAG_SYSTEM else 0
        }
        val main = ActivityInfo().apply {
            this.packageName = packageName
            name = activity
            nonLocalizedLabel = label
            applicationInfo = app
            exported = true
            if (banner != null) this.banner = 7
        }
        val component = ComponentName(packageName, activity)
        packages.addActivityIfNotPresent(component)
        packages.installPackage(PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = app
            longVersionCode = version
            lastUpdateTime = version * 1_000
            firstInstallTime = 500
            activities = arrayOf(main)
        })
        if (banner != null) packages.addDrawableResolution(packageName, 7, banner)
        packages.clearIntentFilterForActivity(component)
        for ((wanted, category) in listOf(tv to Intent.CATEGORY_LEANBACK_LAUNCHER, phone to Intent.CATEGORY_LAUNCHER)) {
            if (wanted) packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category) })
        }
    }

    private fun announce(action: String, packageName: String, replacing: Boolean = false) {
        context.sendBroadcast(Intent(action, Uri.parse("package:$packageName")).putExtra(Intent.EXTRA_REPLACING, replacing))
    }

    private fun start(): InstalledApps = InstalledApps(context, appScope()).also { source -> eventually("apps") { source.apps.value != null } }

    private fun InstalledApps.app(packageName: String): AppInfo? = apps.value!!.firstOrNull { it.packageName == packageName }

    private fun installSome() {
        install("tv.zebra", "zebra")
        install("tv.apple", "Älpen", phone = true)
        install("tv.mango", "Mango", system = true)
        install("phone.beta", "Beta", tv = false, phone = true, banner = null)
        install(context.packageName, "Orchard")
    }

    @Test fun `TV apps come first, then Settings, then phone apps, never ourselves`() {
        installSome()
        install("com.android.tv.settings", "Settings", system = true)
        packages.addIntentFilterForActivity(ComponentName("com.android.tv.settings", "com.android.tv.settings.Main"), IntentFilter(Settings.ACTION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        val source = start()
        val list = source.apps.value!!
        assertEquals(listOf("Älpen", "Mango", "zebra", "Settings", "Beta"), list.map { it.label })
        assertEquals("tv.apple/.Main", list.first().id)
        assertEquals(500L, list.first().installedAt)
        assertTrue(source.app("tv.apple")!!.removable)
        assertFalse(source.app("tv.mango")!!.removable)
        val settings = list.single { it.id == BuiltIn.Settings }
        assertFalse(settings.removable)
        assertEquals(context.packageName, settings.packageName)
        val pixel = source.app("tv.apple")!!.art.tile.asAndroidBitmap().getPixel(200, 120)
        assertEquals(0xFF335577.toInt(), pixel)
    }

    @Test fun `a warm start reads tiles from disk without painting any`() {
        installSome()
        val cold = start()
        eventually("index") { context.cacheDir.resolve("tiles/index.json").exists() }
        assertTrue(painted.getAndSet(0) > 0)
        val warm = start()
        assertEquals(0, painted.get())
        assertEquals(cold.apps.value!!.map { it.label }, warm.apps.value!!.map { it.label })
        val old = cold.app("tv.zebra")!!.art
        val new = warm.app("tv.zebra")!!.art
        assertEquals(old.accent, new.accent)
        assertEquals(old.accentDeep, new.accentDeep)
        assertTrue(old.tile.asAndroidBitmap().sameAs(new.tile.asAndroidBitmap()))
        assertTrue("the other shapes as well", old.plate.asAndroidBitmap().sameAs(new.plate.asAndroidBitmap()) && old.square.asAndroidBitmap().sameAs(new.square.asAndroidBitmap()))
    }

    @Test fun `installs, updates and removals touch only the app they are about`() {
        installSome()
        val source = start()
        val before = source.apps.value!!.associateBy { it.id }

        install("tv.new", "New")
        announce(Intent.ACTION_PACKAGE_ADDED, "tv.new")
        eventually("installed") { source.app("tv.new") != null }
        source.apps.value!!.forEach { app -> before[app.id]?.let { assertSame(it, app) } }

        announce(Intent.ACTION_PACKAGE_REMOVED, "tv.zebra", replacing = true)
        install("tv.zebra", "Zebra 2", version = 2)
        announce(Intent.ACTION_PACKAGE_REPLACED, "tv.zebra")
        eventually("updated") { source.app("tv.zebra")!!.label == "Zebra 2" }
        assertNotSame(before["tv.zebra/.Main"], source.app("tv.zebra"))
        assertSame(before["tv.mango/.Main"], source.app("tv.mango"))

        packages.removeActivity(ComponentName("tv.mango", "tv.mango.Main"))
        packages.removePackage("tv.mango")
        announce(Intent.ACTION_PACKAGE_REMOVED, "tv.mango")
        eventually("removed") { source.app("tv.mango") == null }
        eventually("files are cleaned up") { context.cacheDir.resolve("tiles").listFiles()!!.count { it.extension == "png" } == 3 * source.apps.value!!.size }
    }

    @Test fun `an app with impossible artwork still gets a tile`() {
        installSome()
        install("tv.broken", "Broken", banner = Broken())
        install("tv.nothing", "", banner = null)
        val source = start()
        eventually("all there") { source.apps.value!!.size == 7 }
        assertEquals("Broken", source.app("tv.broken")!!.label)
        assertEquals("tv.nothing", source.app("tv.nothing")!!.label)
        for (name in listOf("tv.broken", "tv.nothing")) {
            val tile = source.app(name)!!.art.tile.asAndroidBitmap()
            assertEquals(255, tile.getPixel(200, 120) ushr 24)
        }
    }

    @Test fun `the last known apps show before the package manager answers, then get corrected`() {
        installSome()
        start()
        eventually("index") { context.cacheDir.resolve("tiles/index.json").exists() }
        packages.removeActivity(ComponentName("tv.mango", "tv.mango.Main"))
        packages.removePackage("tv.mango")
        install("tv.zebra", "Zebra 2", version = 2)
        install("tv.new", "New")
        val seen = java.util.concurrent.CopyOnWriteArrayList<List<AppInfo>>()
        val scope = appScope()
        val source = InstalledApps(context, scope)
        scope.launch(Dispatchers.Unconfined) { source.apps.collect { list -> list?.let(seen::add) } }
        eventually("corrected") { source.apps.value?.any { it.packageName == "tv.new" } == true }
        assertEquals(listOf("Älpen", "Mango", "zebra", "Settings", "Beta"), seen.first().map { it.label })
        assertEquals(listOf("Älpen", "New", "Zebra 2", "Settings", "Beta"), seen.last().map { it.label })
        assertSame(seen.first().first(), seen.last().first())
    }
}
