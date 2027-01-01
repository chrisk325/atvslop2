package dev.orchard.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import dev.orchard.launcher.model.SmartTubeState

/**
 * SmartTube shares its Subscriptions, Recommended and History with the home screen, but only if something tells it to:
 * the TV starting, its own process starting (which is before anyone could sign in), or its timer, which Android all but
 * stops for an app nobody opens. Its receiver for "the TV has started" makes it share at once.
 */
internal class SmartTube(private val context: Context) {
    private val packages = context.packageManager
    private var asked = Long.MIN_VALUE / 2
    private var refused = false
    private var editions = emptySet<String>()

    /** Every edition has a package name of its own, but the same receiver. */
    private fun installed(): Set<String> = packages.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), PackageManager.MATCH_ALL)
        .filter { it.activityInfo.name == RECEIVER }.mapTo(HashSet()) { it.activityInfo.packageName }

    /** With [search], also notices editions that were installed since. */
    fun state(listings: TvListings, search: Boolean): SmartTubeState {
        if (search) editions = installed()
        return when {
            listings.programs.any { it.packageName in editions } -> SmartTubeState.Sharing
            editions.isEmpty() -> SmartTubeState.Missing
            LAUNCHERS.none(::exists) -> SmartTubeState.NeedsLauncher
            else -> SmartTubeState.Silent
        }
    }

    /** Asks for fresh rows, unless that was done a moment ago. */
    fun wake(state: SmartTubeState) {
        if (state == SmartTubeState.NeedsLauncher) refused = true
        if (state == SmartTubeState.NeedsLauncher || state == SmartTubeState.Missing) return
        val now = SystemClock.elapsedRealtime()
        if (now - asked < if (state == SmartTubeState.Sharing) RENEW_MS else RETRY_MS) return
        asked = now
        for (edition in editions) {
            // It looks for a launcher once and remembers the answer for as long as it runs.
            if (refused) context.getSystemService(ActivityManager::class.java).killBackgroundProcesses(edition)
            Log.i("Orchard", "Asking $edition for its rows ($state)")
            ACTIONS.firstOrNull { send(it, edition) }
        }
        refused = false
    }

    private fun send(action: String, edition: String) = try {
        // In the foreground, or it waits behind everything else a TV that just woke up has to do: a minute is not unusual.
        val flags = Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND
        context.sendBroadcast(Intent(action).setClassName(edition, RECEIVER).addFlags(flags))
        true
    } catch (e: SecurityException) {
        Log.w("Orchard", "This TV keeps $action to itself", e)
        false
    }

    private fun exists(packageName: String) = runCatching { packages.getPackageInfo(packageName, 0) }.isSuccess

    companion object {
        /** Between two requests while it shares nothing. A sync takes seconds, and a second request would restart it. */
        const val RETRY_MS = 60_000L

        /** Between two requests otherwise: what was just watched should be in History before long. */
        private const val RENEW_MS = 15 * 60_000L

        /** Those the receiver lists that apps may send. Since Android 13 a broadcast with any other action never arrives. */
        private val ACTIONS = listOf("android.intent.action.QUICKBOOT_POWERON", "com.htc.intent.action.QUICKBOOT_POWERON")
        private const val RECEIVER = "com.liskovsoft.leanbackassistant.channels.UpdateChannelsReceiver"

        /** SmartTube shares nothing unless one of these is installed (Helpers.isAndroidTVLauncher in its SharedModules). */
        private val LAUNCHERS = listOf(
            "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx", "com.google.android.leanbacklauncher",
            "com.amazon.tv.leanbacklauncher", "com.spocky.projengmenu", "com.tv.leanback.launcher",
        )
    }
}
