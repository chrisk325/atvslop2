package dev.orchard.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.R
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
    private val bakery: CoroutineDispatcher = Quiet,
) : AppSource {
    /** One launcher icon. [app] is null until its tile is ready. */
    private class Slot(val id: String, val stamp: String, val packageName: String, val activity: ActivityInfo?, val isTv: Boolean, val removable: Boolean, val installedAt: Long) {
        @Volatile
        var label: String = ""

        @Volatile
        var app: AppInfo? = null

        /** Stands in for [app] during a very first start. */
        var stand: AppInfo? = null

        fun sameAs(other: Slot) = stamp == other.stamp && isTv == other.isTv && removable == other.removable
    }

    private val packages: PackageManager = context.packageManager
    private val cache by lazy { TileCache(File(context.cacheDir, "tiles")) }
    private val rescans = Channel<Unit>(Channel.CONFLATED)
    private var slots: Map<String, Slot> = emptyMap()

    private val state = MutableStateFlow<List<AppInfo>?>(null)
    override val apps: StateFlow<List<AppInfo>?> = state.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            restore()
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

    /** Shows the apps as they were last time. The package manager, slow to answer while a TV boots, then only corrects it. */
    private suspend fun restore() {
        val locale = locale()
        val known = cache.all().filterValues { it.stamp == BUILT_IN || it.stamp.endsWith("/$locale") }.map { (id, entry) ->
            Slot(id, entry.stamp, entry.packageName, null, entry.isTv, entry.removable, entry.installedAt)
        }
        coroutineScope { known.forEach { slot -> launch(bakery) { recall(slot) } } }
        val ready = known.filter { it.app != null }
        if (ready.none { it.id != BuiltIn.Settings }) return
        slots = ready.associateBy { it.id }
        publish(ready)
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
        val next = found.associate { slot -> slot.id to (slots[slot.id]?.takeIf { it.sameAs(slot) } ?: slot) }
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
        val locale = locale()
        val tv = launchers(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val tvPackages = tv.mapTo(HashSet()) { it.packageName }
        // Our own Settings covers the system's; two identical entries would only confuse.
        val systemSettings = packages.queryIntentActivities(Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_SYSTEM_ONLY).mapTo(HashSet()) { it.activityInfo.packageName }
        val phone = launchers(Intent.CATEGORY_LAUNCHER).filter { it.packageName !in tvPackages }
        val slots = (tv.map { it to true } + phone.map { it to false })
            .filter { (activity, _) -> activity.packageName != context.packageName && activity.packageName !in systemSettings }
            .mapNotNull { (activity, isTv) -> slot(activity, isTv, locale) }
        val settings = Slot(BuiltIn.Settings, BUILT_IN, context.packageName, null, isTv = true, removable = false, installedAt = 0L)
        return (slots + settings).distinctBy { it.id }
    }

    private fun locale() = context.resources.configuration.locales.toLanguageTags()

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

    /** Never throws: whatever is wrong with an app's artwork, it still gets a tile. */
    private fun bake(slot: Slot): TileArt {
        val activity = slot.activity ?: return bake(slot) { IconPainter.paintSettings(it) } ?: blank
        val icon = icon(activity)
        return banner(activity)?.let { banner -> bake(slot, icon) { IconPainter.paint(it, banner) } ?: bake(slot) { IconPainter.paint(it, banner) } }
            ?: icon?.let { bake(slot, icon) { IconPainter.paint(it, icon) } ?: bake(slot) { IconPainter.paint(it, icon) } }
            ?: bake(slot) { IconPainter.paintLetter(it, slot.label, slot.packageName.hashCode(), font) }
            ?: blank
    }

    /** [icon] is the app's square one, if it is to be different from the middle of its tile. */
    private fun bake(slot: Slot, icon: Drawable? = null, paint: (Canvas) -> Unit): TileArt? = try {
        TileBaker.bake(save = { tile, plate, square, accent, deep ->
            cache.save(slot.id, slot.stamp, tile, plate, square) { file ->
                TileCache.Entry(slot.stamp, slot.label, slot.packageName, slot.isTv, slot.removable, slot.installedAt, file, accent, deep)
            }
        }, icon = icon?.let { { canvas -> IconPainter.paintIcon(canvas, TileBaker.SIDE, it) } }, face = paint)
    } catch (e: Throwable) {
        // Includes OutOfMemoryError: some apps ship banners the size of a cinema poster.
        Log.w("Orchard", "Unusable artwork in ${slot.packageName}", e)
        null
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

    private val blank: TileArt by lazy { TileBaker.bake { IconPainter.paintBlank(it) } }
    private val font: Typeface by lazy { context.resources.getFont(R.font.inter_variable) }

    // endregion

    private companion object {
        /** How long the first list waits for its icons before showing blank tiles in their places. */
        const val FIRST_LIST_MS = 900L
        const val PROGRESS_MS = 250L
        const val BURST_MS = 350L
        const val BUILT_IN = "builtin"
        const val RETRY_MS = 2_000L
    }
}
