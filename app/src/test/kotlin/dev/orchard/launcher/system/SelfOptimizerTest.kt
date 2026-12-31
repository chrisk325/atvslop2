package dev.orchard.launcher.system

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings
import dev.orchard.launcher.data.appScope
import dev.orchard.launcher.data.eventually
import dev.orchard.launcher.data.settle
import dev.orchard.launcher.model.OptimizerState
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SelfOptimizerTest {
    @get:Rule val folder = TemporaryFolder()
    private val context: Context = RuntimeEnvironment.getApplication()
    private val scope = appScope()
    private val app = ApplicationInfo()
    private val asked = mutableListOf<Intent>()
    private var allowed
        get() = context.packageManager.canRequestPackageInstalls()
        set(value) = shadowOf(context.packageManager).setCanRequestPackageInstalls(value)
    private val sessions get() = context.packageManager.packageInstaller.mySessions

    @Before fun install() {
        app.sourceDir = folder.newFile("base.apk").apply { writeBytes(ByteArray(1000)) }.path
        app.nativeLibraryDir = folder.newFolder("lib", "arm").path
        // What Android leaves next to an APK it has not compiled.
        folder.newFolder("oat", "arm")
        File(folder.root, "oat/arm/base.art").writeBytes(ByteArray(8192))
        code(45_724)
    }

    @After fun end() = scope.cancel()

    private fun code(bytes: Long) = RandomAccessFile(File(folder.root, "oat/arm/base.odex"), "rw").use { it.setLength(bytes) }

    private fun optimizer(profile: ByteArray? = ByteArray(500)) = SelfOptimizer(context, scope, app) { profile }.apply {
        ask = { asked += it; true }
        eventually("known") { state.value != OptimizerState.Unknown }
    }

    @Test fun `tells compiled from not`() {
        assertEquals(OptimizerState.Needed, optimizer().state.value)
        assertEquals("nothing to compile along", OptimizerState.Unsupported, optimizer(profile = null).state.value)
        code(14_000_000)
        assertEquals(OptimizerState.Optimized, optimizer().state.value)
    }

    @Test fun `asks for the permission first and goes on by itself`() {
        allowed = false
        val optimizer = optimizer()
        optimizer.start()
        assertEquals(OptimizerState.Working, optimizer.state.value)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, asked.single().action)
        assertEquals("package:${context.packageName}", asked.single().dataString)
        assertTrue("nothing is installed yet", sessions.isEmpty())
        allowed = true
        optimizer.resumed()
        eventually("a session") { sessions.size == 1 }
        assertEquals(OptimizerState.Working, optimizer.state.value)
        assertEquals("only itself", context.packageName, sessions.single().appPackageName)
    }

    @Test fun `without the permission nothing happens, and it can be tried again`() {
        allowed = false
        val optimizer = optimizer()
        optimizer.start()
        optimizer.resumed()
        eventually("called off") { optimizer.state.value == OptimizerState.Needed }
        assertTrue(sessions.isEmpty())
        optimizer.resumed(); settle(100)
        assertEquals("coming back later means nothing", OptimizerState.Needed, optimizer.state.value)
        optimizer.start()
        assertEquals(2, asked.size)
    }

    @Test fun `goes on even if Android ends the launcher on granting it`() {
        allowed = false
        optimizer().start()
        allowed = true
        val again = optimizer()
        assertTrue(sessions.isEmpty())
        again.resumed()
        eventually("a session") { sessions.size == 1 }
    }

    @Test fun `is offered once per version, and says so when Android left the code as it was`() {
        allowed = true
        val optimizer = optimizer()
        assertFalse(optimizer.offered)
        optimizer.markOffered()
        assertTrue(optimizer().offered)
        optimizer.start()
        eventually("a session") { sessions.size == 1 }
        eventually("under way") { SelfOptimizer.shouldReopen(context) }
        assertFalse("once only", SelfOptimizer.shouldReopen(context))
        assertEquals(OptimizerState.Refused, optimizer().state.value)
    }
}
