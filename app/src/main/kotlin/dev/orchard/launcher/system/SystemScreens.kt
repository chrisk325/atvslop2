package dev.orchard.launcher.system

import android.app.SearchManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.net.toUri

/**
 * Where Android keeps each screen we send people to. TV firmware leaves many of them out or hides them under a name of
 * its own, so every destination is a list to try in order, ending with the nearest screen that always exists.
 */
object SystemScreens {
    private const val TV_SETTINGS = "com.android.tv.settings"
    private const val KATNISS = "com.google.android.katniss"

    /** Tells the TV search app to open with its keyboard (2) or listening (1). */
    private const val SEARCH_TYPE = "search_type"

    private val settings = Intent(Settings.ACTION_SETTINGS)
    private fun tvSettings(activity: String) = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(TV_SETTINGS, TV_SETTINGS + activity))
    private fun packageUri(packageName: String) = Uri.fromParts("package", packageName, null)

    val all: List<Intent> get() = listOf(settings, tvSettings(".MainSettings"))

    val wifi get() = listOf(
        Intent(Settings.ACTION_WIFI_SETTINGS),
        tvSettings(".connectivity.NetworkActivity"),
        Intent(Settings.ACTION_WIRELESS_SETTINGS),
        settings,
    )

    val bluetooth get() = listOf(
        Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
        tvSettings(".accessories.BluetoothAccessoriesActivity"),
        tvSettings(".accessories.AddAccessoryActivity"),
        Intent("com.google.android.intent.action.CONNECT_INPUT"),
        settings,
    )

    val sound get() = listOf(
        Intent(Settings.ACTION_SOUND_SETTINGS),
        tvSettings(".device.displaysound.DisplaySoundActivity"),
        tvSettings(".device.sound.SoundActivity"),
        settings,
    )

    val display get() = listOf(
        Intent(Settings.ACTION_DISPLAY_SETTINGS),
        tvSettings(".device.displaysound.DisplaySoundActivity"),
        tvSettings(".device.display.DisplayActivity"),
        settings,
    )

    val accessibility get() = listOf(
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        tvSettings(".accessibility.AccessibilityActivity"),
        tvSettings(".system.AccessibilityActivity"),
        settings,
    )

    val notificationAccess get() = listOf(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        tvSettings(".device.apps.specialaccess.NotificationAccessActivity"),
        Intent(Settings.ACTION_APPLICATION_SETTINGS),
        settings,
    )

    val homeApp get() = listOf(
        Intent(Settings.ACTION_HOME_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
    )

    val search get() = listOf(
        Intent(Intent.ACTION_ASSIST).setPackage(KATNISS).putExtra(SEARCH_TYPE, 2),
        Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).setPackage(KATNISS),
        Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH),
        Intent(Intent.ACTION_WEB_SEARCH).setPackage("com.google.android.googlequicksearchbox"),
        Intent(Intent.ACTION_ASSIST).putExtra(SEARCH_TYPE, 2),
    )

    val assistant get() = listOf(
        Intent(Intent.ACTION_ASSIST).setPackage(KATNISS).putExtra(SEARCH_TYPE, 1),
        Intent("android.intent.action.VOICE_ASSIST"),
        Intent(Intent.ACTION_VOICE_COMMAND),
        Intent(Intent.ACTION_ASSIST).putExtra(SEARCH_TYPE, 1),
    )

    fun appDetails(packageName: String) = listOf(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(packageName)),
        Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
        settings,
    )

    fun store(packageName: String) = listOf("market://details?id=$packageName", "https://play.google.com/store/apps/details?id=$packageName")
        .map { Intent(Intent.ACTION_VIEW, it.toUri()) }

    fun uninstall(packageName: String) = listOf(Intent(Intent.ACTION_DELETE, packageUri(packageName))) + appDetails(packageName)
}
