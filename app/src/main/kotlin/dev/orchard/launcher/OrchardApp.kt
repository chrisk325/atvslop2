package dev.orchard.launcher

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import androidx.activity.ComponentActivity
import dev.orchard.launcher.data.CoilArtworkLoader
import dev.orchard.launcher.data.InstalledApps
import dev.orchard.launcher.data.JsonLayoutStore
import dev.orchard.launcher.data.JsonSettingsStore
import dev.orchard.launcher.data.OpenMeteo
import dev.orchard.launcher.data.RecentApps
import dev.orchard.launcher.data.TvShelfSource
import dev.orchard.launcher.data.YouTubeSearch
import dev.orchard.launcher.model.LauncherServices
import dev.orchard.launcher.system.AndroidSystemActions
import dev.orchard.launcher.system.MediaSessionNowPlaying
import dev.orchard.launcher.system.PerformanceGovernor
import dev.orchard.launcher.system.SelfOptimizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class OrchardApp : Application() {
    /** Lives as long as the process; launchers are rarely killed. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var system: AndroidSystemActions

    val governor: PerformanceGovernor by lazy {
        PerformanceGovernor(this, scope, services.settings, lowRam = getSystemService(ActivityManager::class.java).isLowRamDevice)
    }

    val services: LauncherServices by lazy {
        val settings = JsonSettingsStore(this, scope)
        val apps = InstalledApps(this, scope)
        val layout = JsonLayoutStore(this, scope, apps, settings)
        val shelf = TvShelfSource(this, scope, settings)
        val artwork = CoilArtworkLoader(this)
        system = AndroidSystemActions(this, scope, shelf, settings)
        LauncherServices(
            apps = apps,
            shelf = shelf,
            layout = layout,
            settings = settings,
            artwork = artwork,
            recents = RecentApps(this, scope, apps),
            nowPlaying = MediaSessionNowPlaying(this, scope, artwork),
            system = system,
            weather = OpenMeteo(this, scope, settings),
            optimizer = SelfOptimizer(this, scope).also { it.ask = system::ask },
            videos = YouTubeSearch(this),
        )
    }

    /** The activity currently hosting the launcher, for prompts that need one. */
    fun attach(activity: ComponentActivity) {
        services
        system.attach(activity)
    }

    fun detach(activity: Activity) = system.detach(activity)
}
