package dev.orchard.launcher.data

import android.app.ActivityManager
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GlassQuality
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.createFolder
import dev.orchard.launcher.model.placeInDock
import dev.orchard.launcher.design.Hardware
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(RobolectricTestRunner::class)
class StoresTest {
    private val context = RuntimeEnvironment.getApplication()
    private val layoutFile = File(context.filesDir, "layout.json")
    private val settingsFile = File(context.filesDir, "settings.json")

    private val nuvio = app("com.nuvio.tv", ".launcher.AppIconDefault", "Nuvio")
    private val youtube = app("com.google.android.youtube.tv", label = "YouTube")
    private val kodi = app("org.xbmc.kodi", label = "Kodi")
    private val smartTube = app("org.smarttube.stable", label = "SmartTube")
    private val extras = ('a'..'j').map { app("tv.app.$it") }
    private val settingsApp = AppInfo(BuiltIn.Settings, context.packageName, "Settings", nuvio.art, removable = false)
    private val all = listOf(kodi, nuvio, smartTube) + extras + youtube + settingsApp

    @Before fun offDevice() { Hardware.disabled = true }

    private fun settings() = JsonSettingsStore(context, appScope())

    /** Classic's Dock holds as many apps as there are columns. */
    private fun classic() = settings().apply { update { it.copy(look = Look.Classic) } }

    private fun layout(apps: ListedApps, settings: JsonSettingsStore = classic()) =
        JsonLayoutStore(context, appScope(), apps, settings).also { store -> if (apps.apps.value != null) eventually("layout is ready") { store.layout.value != null } }

    @Test fun `settings survive a restart and are there at once`() {
        settings().update { it.copy(columns = 6, glass = GlassQuality.Frosted, mutedShelves = setOf("x")) }
        eventually("saved") { settingsFile.exists() }
        val again = settings().settings.value
        assertEquals(LauncherSettings(columns = 6, glass = GlassQuality.Frosted, mutedShelves = setOf("x")), again)
    }

    @Test fun `settings tolerate newer, older and damaged files`() {
        settingsFile.writeText("""{"columns":6,"glass":"Holographic","somethingNew":[1,2],"clock24h":true}""")
        assertEquals(LauncherSettings(columns = 6, clock24h = true), settings().settings.value)
        settingsFile.writeText("""{"columns":6,"wall""")
        assertEquals(LauncherSettings(), settings().settings.value)
        settingsFile.writeText("""{"columns":0}""")
        assertEquals(5, settings().settings.value.columns)
    }

    @Test fun `the blur chosen by name in older versions is kept as a number`() {
        fun blur(stored: String): Int {
            settingsFile.writeText("""{"blur":$stored}""")
            return settings().settings.value.blur
        }
        assertEquals(listOf(0, 10, 20, 50), listOf("Off", "Light", "Medium", "Strong").map { blur("\"$it\"") })
        assertEquals(listOf(35, 35, 50, 0), listOf("35", "37", "80", "-3").map(::blur))
        settings().update { it.copy(blur = 45) }
        eventually("saved") { "45" in settingsFile.readText() }
        assertEquals(45, settings().settings.value.blur)
    }

    @Test fun `first run puts streaming apps in the dock`() {
        val layout = layout(ListedApps(*all.toTypedArray())).layout.value!!
        assertEquals(listOf(nuvio, youtube, kodi, smartTube, extras[0]).map { it.id }, layout.dock)
        assertEquals(BuiltIn.Settings, layout.grid[4].key)
        assertEquals(all.size, layout.dock.size + layout.grid.size)
    }

    @Test fun `edits survive a restart, corruption falls back to the default`() {
        val apps = ListedApps(*all.toTypedArray())
        val store = layout(apps)
        val first = store.layout.value
        store.update { it.placeInDock(extras[5].id, 0, 5).createFolder("f", "Stuff", extras[1].id, extras[2].id) }
        val edited = store.layout.value
        eventually("saved") { layoutFile.exists() && "Stuff" in layoutFile.readText() }
        assertEquals(edited, layout(apps).layout.value)

        layoutFile.writeText(layoutFile.readText().dropLast(20))
        assertEquals(first, layout(apps).layout.value)
        store.reset()
        assertEquals(first, store.layout.value)
    }

    @Test fun `nothing is laid out before the apps are known`() {
        val apps = ListedApps()
        val store = layout(apps)
        store.update { error("There is nothing to edit yet") }
        store.reset()
        settle(100)
        assertEquals(null, store.layout.value)
        apps.apps.value = all
        eventually("layout is ready") { store.layout.value != null }
    }

    @Test fun `apps on a drive that mounts late return to their places`() {
        val apps = ListedApps(*all.toTypedArray())
        val before = layout(apps).layout.value!!
        eventually("saved") { layoutFile.exists() }
        val booting = ListedApps(*(all - kodi - extras[3]).toTypedArray())
        val store = layout(booting)
        assertEquals(before.dock - kodi.id, store.layout.value!!.dock)
        booting.apps.value = all
        eventually("mounted") { store.layout.value == before }
    }

    @Test fun `a newly installed app goes last and an icon switch changes nothing else`() {
        val apps = ListedApps(*all.toTypedArray())
        val store = layout(apps)
        val fresh = app("aaa.fresh")
        apps.apps.value = listOf(fresh) + all
        eventually("added") { store.layout.value!!.grid.last().key == fresh.id }

        val emerald = app("com.nuvio.tv", ".launcher.AppIconEmerald", "Nuvio")
        apps.apps.value = listOf(fresh, emerald) + (all - nuvio)
        eventually("followed") { store.layout.value!!.dock.first() == emerald.id }
        assertEquals(fresh.id, store.layout.value!!.grid.last().key)
    }

    @Test fun `a wider dock and back changes nothing for good`() {
        val settings = classic()
        val apps = ListedApps(*all.toTypedArray())
        settings.update { it.copy(columns = 6) }
        val store = layout(apps, settings)
        val wide = store.layout.value!!
        assertEquals(6, wide.dock.size)
        settings.update { it.copy(columns = 5) }
        eventually("narrow") { store.layout.value!!.dock.size == 5 }
        assertEquals(wide.dock.last(), store.layout.value!!.grid.first().key)
        settings.update { it.copy(columns = 6) }
        eventually("wide") { store.layout.value == wide }
    }

    @Test fun `trying the other look leaves every app where it was`() {
        val settings = settings()
        val store = layout(ListedApps(*all.toTypedArray()), settings)
        val prism = store.layout.value!!
        assertEquals(7, prism.dock.size)
        settings.update { it.copy(look = Look.Classic) }
        eventually("classic") { store.layout.value!!.dock.size == 5 }
        settings.update { it.copy(look = Look.Prism) }
        eventually("prism again") { store.layout.value == prism }
    }

    @Test fun `recents are capped, persistent and only name installed apps`() {
        val apps = ListedApps(*all.toTypedArray())
        val recents = RecentApps(context, appScope(), apps)
        settle(100)
        all.forEach { recents.record(it.id) }
        val expected = (all - settingsApp).reversed().take(12).map { it.id }
        assertEquals(expected, recents.recents.value.map { it.appId })

        recents.recordPackage(context.packageName)
        recents.recordPackage("not.installed")
        assertEquals(expected, recents.recents.value.map { it.appId })
        recents.recordPackage(kodi.packageName)
        assertEquals(kodi.id, recents.recents.value.first().appId)

        val file = File(context.filesDir, "recents.json")
        eventually("saved") { file.exists() && file.readText().indexOf(kodi.id) in 0..20 }
        val installed = ListedApps(*(all - youtube).toTypedArray())
        val again = RecentApps(context, appScope(), installed)
        eventually("restored") { again.recents.value.firstOrNull()?.appId == kodi.id }
        assertFalse(again.recents.value.any { it.appId == youtube.id })
    }

    @Test fun `closing an app stops its processes`() {
        val recents = RecentApps(context, appScope(), ListedApps(kodi, youtube))
        settle(100)
        recents.record(kodi.id)
        recents.record(youtube.id)
        val manager = context.getSystemService(ActivityManager::class.java)
        recents.close(kodi.id)
        assertEquals(listOf(youtube.id), recents.recents.value.map { it.appId })
        eventually("killed") { shadowOf(manager).backgroundPackage == kodi.packageName }
        recents.closeAll()
        assertTrue(recents.recents.value.isEmpty())
    }
}
