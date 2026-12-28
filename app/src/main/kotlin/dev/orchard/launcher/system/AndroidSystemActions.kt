package dev.orchard.launcher.system

import android.app.Activity
import android.content.Context
import androidx.activity.ComponentActivity
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfSource
import dev.orchard.launcher.model.SystemActions
import dev.orchard.launcher.model.UiSound

class AndroidSystemActions(private val context: Context, private val shelf: ShelfSource) : SystemActions {
    fun attach(activity: ComponentActivity) {}
    fun detach(activity: Activity) {}
    override fun launchApp(app: AppInfo): Boolean = false
    override fun openShelfItem(item: ShelfItem, app: AppInfo?): Boolean = false
    override fun appDetails(packageName: String) {}
    override fun uninstall(packageName: String) {}
    override fun isDefaultLauncher(): Boolean = false
    override fun requestDefaultLauncher(): Boolean = false
    override fun isHomeServiceEnabled(): Boolean = false
    override fun openAccessibilitySettings(): Boolean = false
    override fun requestTvListingsPermission() {}
    override fun openNotificationAccessSettings(): Boolean = false
    override fun openSystemSettings(): Boolean = false
    override fun openWifiSettings(): Boolean = false
    override fun openBluetoothSettings(): Boolean = false
    override fun openSoundSettings(): Boolean = false
    override fun openDisplaySettings(): Boolean = false
    override fun openSearch(): Boolean = false
    override fun startAssistant(): Boolean = false
    override fun sleep(): Boolean = false
    override fun openPowerMenu(): Boolean = false
    override fun memory(): Pair<Int, Int> = 0 to 0
    override fun freeMemory(): Int = 0
    override fun networkState(): NetworkState = NetworkState.Offline
    override fun deviceName(): String = ""
    override fun playSound(sound: UiSound) {}
}
