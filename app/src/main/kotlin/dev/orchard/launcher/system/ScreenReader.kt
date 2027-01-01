package dev.orchard.launcher.system

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager

/** Whether an accessibility service is on that tells people what is on screen, or lets them use it another way. */
fun Context.hasScreenReader(): Boolean {
    val manager = getSystemService(AccessibilityManager::class.java) ?: return false
    if (!manager.isEnabled) return false
    return manager.isTouchExplorationEnabled ||
        manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { it.describesTheScreen(packageName) }
}

/** The launcher's own service, and apps that only remap buttons, have no use for a description of the screen. */
internal fun AccessibilityServiceInfo.describesTheScreen(ownPackage: String): Boolean = when {
    resolveInfo?.serviceInfo?.packageName == ownPackage -> false
    feedbackType and (AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE) != 0 -> true
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> isAccessibilityTool
    else -> capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0
}
