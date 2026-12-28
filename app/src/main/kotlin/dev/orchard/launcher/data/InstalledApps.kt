package dev.orchard.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.AppSource
import dev.orchard.launcher.model.TileArt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.Collator

/** Every app with a launcher icon: TV apps first, then sideloaded phone apps, each group alphabetical. */
class InstalledApps(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Leaves a core for the UI while icons are painted. */
    private val bakery: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(3),
) : AppSource {
    /** One launcher icon. [app] is null until its tile is ready. */
    private class Slot(val id: String, val stamp: String, val packageName: String, val activity: ActivityInfo?, val isTv: Boolean, val removable: Boolean, val installedAt: Long) {
        @Volatile
        var label: String = ""

        @Volatile
        var app: AppInfo? = null

        /** Stands in for [app] during a very first start. */
        var stand: AppInfo? = null
    }

    private val packages: PackageManager = context.packageManager
    private val cache by lazy { TileCache(File(context.cacheDir, "tiles")) }
    private val rescans = Channel<Unit>(Channel.CONFLATED)
    private var slots: Map<String, Slot> = emptyMap()

    private val state = MutableStateFlow<List<AppInfo>?>(null)
    override val apps: StateFlow<List<AppInfo>?> = state.asStateFlow()

    init {
        scope.launch(Dispatchers.Default) {
            scan()
            for (signal in rescans) {
                // Installs and icon changes come as bursts of broadcasts.
                delay(BURST_MS)
                rescans.tryReceive()
                scan()
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // The first half of an update: the app is about to be back.
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                rescans.trySend(Unit)
            }
        }
        val packageEvents = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        val otherEvents = IntentFilter().apply {
            addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE)
            addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, packageEvents, ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(context, receiver, otherEvents, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private suspend fun scan() {
        val found = try {
            find()
        } catch (e: Exception) {
            // Typically the package manager is still starting, or restarting.
            Log.w("Orchard", "Could not list apps", e)
            delay(RETRY_MS)
            rescans.trySend(Unit)
            return
        }
        // Unchanged apps keep their AppInfo, and with it their place on screen without a redraw.
        val next = found.associate { slot -> slot.id to (slots[slot.id]?.takeIf { it.stamp == slot.stamp } ?: slot) }
        slots = next
        coroutineScope {
            next.values.filter { it.app == null }.map { slot -> launch(bakery) { recall(slot) } }.joinAll()
            val jobs = next.values.filter { it.app == null }.sortedBy { DefaultLayout.rank(it.packageName) }.map { slot -> launch(bakery) { slot.app = slot.info(bake(slot)) } }
            if (state.value == null) {
                withTimeoutOrNull(FIRST_LIST_MS) { jobs.joinAll() }
                while (jobs.any { it.isActive }) {
                    publish(next.values)
                    delay(PROGRESS_MS)
                }
            }
        }
        publish(next.values)
        cache.commit(next.keys)
    }

    private fun publish(slots: Collection<Slot>) {
        val collator = Collator.getInstance()
        val list = slots.sortedWith(compareByDescending<Slot> { it.isTv }.thenBy { it.id == BuiltIn.Settings }.thenComparing({ it.label }, collator))
        state.value = list.map { slot -> slot.app ?: slot.stand ?: slot.info(blank).also { slot.stand = it } }
    }

    private fun Slot.info(art: TileArt) = AppInfo(id, packageName, label, art, removable, installedAt)

    // region Finding apps

    private fun find(): List<Slot> {
        val locale = context.resources.configuration.locales.toLanguageTags()
        val tv = launchers(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val tvPackages = tv.mapTo(HashSet()) { it.packageName }
        // Our own Settings covers the system's; two identical entries would only confuse.
        val systemSettings = packages.queryIntentActivities(Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_SYSTEM_ONLY).mapTo(HashSet()) { it.activityInfo.packageName }
        val phone = launchers(Intent.CATEGORY_LAUNCHER).filter { it.packageName !in tvPackages }
        val slots = (tv.map { it to true } + phone.map { it to false })
            .filter { (activity, _) -> activity.packageName != context.packageName && activity.packageName !in systemSettings }
            .mapNotNull { (activity, isTv) -> slot(activity, isTv, locale) }
        val settings = Slot(BuiltIn.Settings, "builtin", context.packageName, null, isTv = true, removable = false, installedAt = 0L)
        return (slots + settings).distinctBy { it.id }
    }

    private fun launchers(category: String): List<ActivityInfo> =
        packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).mapNotNull { it.activityInfo }

    private fun slot(activity: ActivityInfo, isTv: Boolean, locale: String): Slot? {
        // Gone between the query and now.
        val info = runCatching { packages.getPackageInfo(activity.packageName, 0) }.getOrNull() ?: return null
        return Slot(
            id = ComponentName(activity.packageName, activity.name).flattenToShortString(),
            stamp = "${PackageInfoCompat.getLongVersionCode(info)}/${info.lastUpdateTime}/$locale",
            packageName = activity.packageName,
            activity = activity,
            isTv = isTv,
            removable = activity.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0,
            installedAt = info.firstInstallTime,
        )
    }

    // endregion

    // region Labels and tiles

    /** Finds the label, and the tile if it was baked before. */
    private fun recall(slot: Slot) {
        val cached = cache.find(slot.id, slot.stamp)
        slot.label = cached?.label ?: label(slot)
        slot.app = cached?.let(cache::load)?.let { slot.info(it) }
    }

    private fun label(slot: Slot): String {
        val activity = slot.activity ?: return "Settings"
        val label = runCatching { activity.loadLabel(packages).toString().trim() }.getOrNull()
        return label.orEmpty().ifEmpty { activity.packageName }
    }

    /** Never throws: whatever is wrong with an app's resources, it still gets a tile. */
    private fun bake(slot: Slot): TileArt = try {
        TileBaker.bake(save = { tile, accent, deep -> cache.save(slot.id, slot.stamp, slot.label, tile, accent, deep) }) { canvas ->
            val activity = slot.activity
            if (activity == null) IconPainter.paintSettings(canvas) else IconPainter.paint(canvas, banner(activity), icon(activity))
        }
    } catch (e: Throwable) {
        // Includes OutOfMemoryError: some apps ship banners the size of a cinema poster.
        Log.w("Orchard", "No usable icon in ${slot.packageName}", e)
        blank
    }

    private fun banner(activity: ActivityInfo): Drawable? {
        val id = if (activity.banner != 0) activity.banner else activity.applicationInfo.banner
        return sharp(activity.applicationInfo, id) ?: runCatching { activity.loadBanner(packages) }.getOrNull()
    }

    private fun icon(activity: ActivityInfo): Drawable? =
        sharp(activity.applicationInfo, activity.iconResource) ?: runCatching { activity.loadIcon(packages) }.getOrNull()

    /** TV boxes report low densities, but tiles are painted larger than the matching bitmap. */
    private fun sharp(app: ApplicationInfo, id: Int): Drawable? {
        if (id == 0) return null
        return runCatching { packages.getResourcesForApplication(app).getDrawableForDensity(id, DisplayMetrics.DENSITY_XXHIGH, null) }.getOrNull()
    }

    private val blank: TileArt by lazy { TileBaker.bake { canvas -> IconPainter.paint(canvas, banner = null, icon = null) } }

    // endregion

    private companion object {
        /** How long the first list waits for its icons before showing blank tiles in their places. */
        const val FIRST_LIST_MS = 900L
        const val PROGRESS_MS = 250L
        const val BURST_MS = 350L
        const val RETRY_MS = 2_000L
    }
}
