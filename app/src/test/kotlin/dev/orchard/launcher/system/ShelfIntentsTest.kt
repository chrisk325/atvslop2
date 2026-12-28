package dev.orchard.launcher.system

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ShelfIntentsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val own get() = context.packageName

    private fun install(packageName: String, activity: String, scheme: String, exported: Boolean = true) {
        val component = ComponentName(packageName, "$packageName.$activity")
        shadowOf(context.packageManager).addOrUpdateActivity(ActivityInfo().apply {
            this.packageName = packageName
            name = component.className
            this.exported = exported
            applicationInfo = context.applicationInfo.let { android.content.pm.ApplicationInfo(it) }.also { it.packageName = packageName }
        })
        shadowOf(context.packageManager).addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme(scheme)
            addCategory(Intent.CATEGORY_DEFAULT)
        })
    }

    @Before fun world() {
        install("com.nuvio.tv", "Deep", "nuvio")
        install("com.nuvio.tv", "Hidden", "secret", exported = false)
        install("com.browser", "Tab", "https")
        install(own, "MainActivity", "orchard")
    }

    @Test fun `a plain deep link opens in the app that published it`() {
        val intent = ShelfIntents.candidates("nuvio://title/42", "com.nuvio.tv", context).first()
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("nuvio://title/42", intent.dataString)
        assertEquals("com.nuvio.tv", intent.`package`)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
    }

    @Test fun `a web link its publisher cannot open goes to whoever can`() {
        val intents = ShelfIntents.candidates("https://example.com/watch", "com.nuvio.tv", context)
        assertEquals(1, intents.size)
        assertNull(intents.single().`package`)
    }

    @Test fun `an intent uri keeps its target and extras but not its powers`() {
        val published = Intent(Intent.ACTION_VIEW, Uri.parse("nuvio://title/42"))
            .setComponent(ComponentName("com.nuvio.tv", "com.nuvio.tv.Deep"))
            .putExtra("position", 1234)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val intent = ShelfIntents.candidates(published.toUri(Intent.URI_INTENT_SCHEME), "com.nuvio.tv", context).single()
        assertEquals("com.nuvio.tv.Deep", intent.component?.className)
        assertEquals(1234, intent.getIntExtra("position", 0))
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP, intent.flags)
    }

    @Test fun `a selector cannot smuggle in another target`() {
        val sneaky = "intent://title/42#Intent;scheme=nuvio;SEL;component=$own/.MainActivity;end"
        val intent = ShelfIntents.parse(sneaky, own)
        assertNotNull(intent)
        assertNull(intent!!.selector)
    }

    @Test fun `nothing leads back into the launcher or into private screens`() {
        assertNull(ShelfIntents.parse("intent:#Intent;component=$own/.MainActivity;end", own))
        assertNull(ShelfIntents.parse("intent://x#Intent;scheme=orchard;package=$own;end", own))
        assertTrue(ShelfIntents.candidates("orchard://home", "com.nuvio.tv", context).isEmpty())
        assertTrue(ShelfIntents.candidates("secret://x", "com.nuvio.tv", context).isEmpty())
        assertTrue(ShelfIntents.candidates("intent:#Intent;component=com.nuvio.tv/.Hidden;end", "com.nuvio.tv", context).isEmpty())
    }

    @Test fun `rubbish is refused quietly`() {
        listOf("", "   ", "intent:#Intent;nonsense", "file:///data/data/x").forEach { assertNull(it, ShelfIntents.parse(it, own)) }
        assertTrue(ShelfIntents.candidates("unknown://x", "com.nuvio.tv", context).isEmpty())
    }

    @Test fun `every system destination has somewhere to fall back to`() {
        listOf(SystemScreens.wifi, SystemScreens.bluetooth, SystemScreens.sound, SystemScreens.display, SystemScreens.accessibility, SystemScreens.notificationAccess)
            .forEach { assertEquals(android.provider.Settings.ACTION_SETTINGS, it.last().action) }
    }
}
