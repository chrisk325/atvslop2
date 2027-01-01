package dev.orchard.launcher.system

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.view.accessibility.AccessibilityManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ScreenReaderTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun service(from: String, feedback: Int) = AccessibilityServiceInfo().apply {
        feedbackType = feedback
        val resolved = ResolveInfo().also { it.serviceInfo = ServiceInfo().apply { packageName = from; name = "$from.Service" } }
        AccessibilityServiceInfo::class.java.getDeclaredField("mResolveInfo").apply { isAccessible = true }.set(this, resolved)
    }

    private fun on(vararg services: AccessibilityServiceInfo) = shadowOf(context.getSystemService(AccessibilityManager::class.java)).run {
        setEnabled(services.isNotEmpty())
        setEnabledAccessibilityServiceList(services.toList())
    }

    @Test fun `only services that tell people what is on screen need it described`() {
        on()
        assertFalse(context.hasScreenReader())
        val own = service(context.packageName, AccessibilityServiceInfo.FEEDBACK_GENERIC)
        on(own)
        assertFalse("the Home button takeover only listens to keys", context.hasScreenReader())
        on(own, service("com.example.buttons", AccessibilityServiceInfo.FEEDBACK_GENERIC))
        assertFalse("nor does an app that remaps buttons", context.hasScreenReader())
        on(own, service("com.google.android.marvin.talkback", AccessibilityServiceInfo.FEEDBACK_SPOKEN))
        assertTrue(context.hasScreenReader())
    }
}
