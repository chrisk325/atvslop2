package dev.orchard.launcher.system

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.window.SplashScreen
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import dev.orchard.launcher.R
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.BluetoothState
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.PLAY_STORE
import dev.orchard.launcher.model.SettingsStore
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfSource
import dev.orchard.launcher.model.SoundState
import dev.orchard.launcher.model.SystemActions
import dev.orchard.launcher.model.UiSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

class AndroidSystemActions(
    private val context: Context, scope: CoroutineScope, private val shelf: ShelfSource, private val settings: SettingsStore,
) : SystemActions {
    private val packages = context.packageManager
    private val audio = context.getSystemService(AudioManager::class.java)
    private val activities = context.getSystemService(ActivityManager::class.java)

    private var activity: ComponentActivity? = null
    private var homeRole: ActivityResultLauncher<Intent>? = null
    private var listings: ActivityResultLauncher<String>? = null
    private var nearby: ActivityResultLauncher<String>? = null
    private var askedAt = 0L

    private val soundWatch = SoundWatch(context, audio)
    private val bluetoothWatch = BluetoothWatch(context, scope, audio)
    override val sound: StateFlow<SoundState> get() = soundWatch.state
    override val bluetooth: StateFlow<BluetoothState> get() = bluetoothWatch.state

    @Volatile
    private var network = NetworkState.Offline

    init {
        audio.loadSoundEffects()
        watchNetwork()
    }

    fun attach(activity: ComponentActivity) {
        this.activity = activity
        homeRole = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // Many TVs dismiss the prompt themselves without showing it.
            if (!isDefaultLauncher() && answeredWithoutAsking()) chooseHomeInSettings()
        }
        listings = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            shelf.refresh()
            // After two refusals Android stops asking; the switch in App Info is then the only way left.
            if (!granted && answeredWithoutAsking()) appDetails(context.packageName)
        }
        nearby = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            bluetoothWatch.look()
            startFirst(SystemScreens.bluetooth)
        }
    }

    fun detach(activity: Activity) {
        if (this.activity !== activity) return
        this.activity = null
        homeRole = null
        listings = null
        nearby = null
    }

    private fun answeredWithoutAsking() = SystemClock.uptimeMillis() - askedAt < 600

    // region Opening things

    private fun start(intent: Intent, options: Bundle? = null): Boolean = try {
        (activity ?: context).startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Shows a question Android itself has for the user. */
    fun ask(question: Intent): Boolean = start(question)

    private fun startFirst(intents: List<Intent>): Boolean = intents.any { start(it) }

    /** The launcher has already drawn the app opening; all that is left to do is dissolve into its window. */
    private fun dissolve(): Bundle {
        val options = ActivityOptions.makeCustomAnimation(context, R.anim.app_appear, R.anim.app_stay)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) options.splashScreenStyle = SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR
        return options.toBundle()
    }

    override fun launchApp(app: AppInfo): Boolean {
        val component = ComponentName.unflattenFromString(app.id) ?: return openPackage(app.packageName)
        // The same intent a stock launcher would send, so that an app that is already running comes back where it was.
        val leanback = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(app.packageName)
        val onTv = packages.queryIntentActivities(leanback, 0).any { it.activityInfo.name == component.className }
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(if (onTv) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        HomeKeyService.takeover.userOpened(app.packageName)
        return start(intent, dissolve()) || openPackage(app.packageName)
    }

    private fun openPackage(packageName: String): Boolean {
        val intent = packages.getLeanbackLaunchIntentForPackage(packageName) ?: packages.getLaunchIntentForPackage(packageName) ?: return false
        HomeKeyService.takeover.userOpened(packageName)
        return start(intent, dissolve())
    }

    override fun openShelfItem(item: ShelfItem, app: AppInfo?): Boolean {
        val links = item.intentUri?.let { ShelfIntents.candidates(it, item.packageName, context) }.orEmpty()
        HomeKeyService.takeover.userOpened(item.packageName)
        return links.any { start(it, dissolve()) } || if (app != null) launchApp(app) else openPackage(item.packageName)
    }

    override fun appDetails(packageName: String) {
        startFirst(SystemScreens.appDetails(packageName))
    }

    override fun uninstall(packageName: String) {
        startFirst(SystemScreens.uninstall(packageName))
    }

    override fun openStore(packageName: String): Boolean = startFirst(SystemScreens.store(packageName))
    override fun searchStore(words: String): Boolean {
        HomeKeyService.takeover.userOpened(PLAY_STORE)
        return SystemScreens.storeSearch(words).any { start(it, dissolve()) } || openPackage(PLAY_STORE)
    }

    override fun openSystemSettings(): Boolean = startFirst(SystemScreens.all)
    override fun openWifiSettings(): Boolean = startFirst(SystemScreens.wifi)

    /** The first time, Android asks whether the names of other devices than headphones may be shown as well. */
    override fun openBluetoothSettings(): Boolean {
        val asked = context.getSharedPreferences("system", Context.MODE_PRIVATE)
        val prompt = nearby
        if (prompt != null && bluetoothWatch.mayAsk && !asked.getBoolean(ASKED_NEARBY, false)) {
            asked.edit().putBoolean(ASKED_NEARBY, true).apply()
            try {
                prompt.launch(Manifest.permission.BLUETOOTH_CONNECT)
                return true
            } catch (_: ActivityNotFoundException) {
                // Then on to the settings without.
            }
        }
        return startFirst(SystemScreens.bluetooth)
    }

    override fun openSoundSettings(): Boolean = startFirst(SystemScreens.sound)
    override fun openDisplaySettings(): Boolean = startFirst(SystemScreens.display)
    override fun openAccessibilitySettings(): Boolean = startFirst(SystemScreens.accessibility)
    override fun openNotificationAccessSettings(): Boolean = startFirst(SystemScreens.notificationAccess)
    override fun startAssistant(): Boolean = startFirst(SystemScreens.assistant)

    // endregion

    // region Home and permissions

    private val homeIntent get() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    private fun currentHome(): String? = packages.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    override fun isDefaultLauncher(): Boolean = currentHome() == context.packageName

    override fun requestDefaultLauncher(): Boolean {
        if (isDefaultLauncher()) return true
        val prompt = homeRole
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && prompt != null) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                askedAt = SystemClock.uptimeMillis()
                try {
                    prompt.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
                    return true
                } catch (_: ActivityNotFoundException) {
                    // Falls through to the settings screens.
                }
            }
        }
        return chooseHomeInSettings()
    }

    private fun chooseHomeInSettings(): Boolean {
        if (startFirst(SystemScreens.homeApp)) return true
        // Without a default, asking for Home brings up Android's own chooser. With one, only its App Info can clear it.
        val home = currentHome()
        return if (home == null || home == "android") start(homeIntent) else startFirst(SystemScreens.appDetails(home))
    }

    override fun isHomeServiceEnabled(): Boolean = HomeKeyService.running != null ||
        context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo?.serviceInfo?.packageName == context.packageName }

    override fun requestTvListingsPermission() {
        val prompt = listings ?: return
        askedAt = SystemClock.uptimeMillis()
        prompt.launch(READ_TV_LISTINGS)
    }

    // endregion

    // region Device

    override fun sleep(): Boolean = HomeKeyService.running?.sleep() ?: false
    override fun openPowerMenu(): Boolean = HomeKeyService.running?.powerMenu() ?: false

    override fun refresh() {
        soundWatch.look()
        bluetoothWatch.look()
    }

    override fun changeVolume(step: Int): Float? {
        if (audio.isVolumeFixed) return null
        // The panel shows the level itself; Android's own slider would lie on top of it.
        runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (step > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }
        soundWatch.look()
        return sound.value.level
    }

    private fun memoryInfo() = ActivityManager.MemoryInfo().also(activities::getMemoryInfo)

    override fun memory(): Pair<Int, Int> = memoryInfo().run { ((totalMem - availMem) / MB).toInt() to (totalMem / MB).toInt() }

    override fun freeMemory(): Int {
        val before = memoryInfo().availMem
        val launchable = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
            .flatMap { packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
        launchable.asSequence()
            .map { it.activityInfo.applicationInfo }
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != context.packageName }
            .map { it.packageName }
            .distinct()
            .forEach(activities::killBackgroundProcesses)
        return ((memoryInfo().availMem - before) / MB).toInt().coerceAtLeast(0)
    }

    private fun watchNetwork() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(changed: Network, capabilities: NetworkCapabilities) {
                network = if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) NetworkState.Ethernet else NetworkState.Wifi
            }

            override fun onLost(lost: Network) {
                network = NetworkState.Offline
            }
        })
    }

    override fun networkState(): NetworkState = network

    override fun deviceName(): String = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
        ?: Build.MODEL

    override fun playSound(sound: UiSound) {
        if (!settings.settings.value.navigationSounds) return
        audio.playSoundEffect(
            when (sound) {
                UiSound.Move -> AudioManager.FX_FOCUS_NAVIGATION_DOWN
                UiSound.Select -> AudioManager.FX_KEY_CLICK
                UiSound.Edge -> AudioManager.FX_KEYPRESS_INVALID
            }
        )
    }

    // endregion

    private companion object {
        const val MB = 1024L * 1024L
        const val ASKED_NEARBY = "asked_nearby_devices"
        const val READ_TV_LISTINGS = "android.permission.READ_TV_LISTINGS"
    }
}
