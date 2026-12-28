package dev.orchard.launcher.system

/** Recognises the home screen of another launcher from the window it puts up. */
object StockLaunchers {
    /** Launchers that ship on TVs. Whatever else answers to Home is found by asking the package manager. */
    val known = setOf(
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.google.android.leanbacklauncher",
        "com.amazon.tv.launcher",
        "com.amazon.firelauncher",
        "com.mitv.tvhome",
        "com.xiaomi.mitv.tvhome",
        "com.droidlogic.mboxlauncher",
    )

    /**
     * [homeActivities] are the package's activities that answer to Home. A stock launcher also hosts search, quick
     * settings and more, which must keep working, so the package alone is not enough.
     */
    fun isHome(packageName: String, className: String, homeActivities: Set<String>): Boolean {
        if (className in homeActivities) return true
        if (packageName !in known) return false
        val name = className.substringAfterLast('.')
        return "Activity" in name && ("Home" in name || "Launcher" in name || name == "MainActivity")
    }
}

/**
 * Decides whether to come back when a stock launcher shows up. Never twice too often: some firmware restarts its
 * launcher whenever it loses the screen, and fighting that would leave the TV flickering between the two.
 */
class TakeoverGuard(private val limit: Int = 3, private val windowMs: Long = 5_000, private val truceMs: Long = 30_000) {
    private val recent = ArrayDeque<Long>()
    private var truceUntil = Long.MIN_VALUE

    /** The launcher the user opened from ours on purpose. */
    private var chosen: String? = null

    fun userOpened(packageName: String) {
        chosen = packageName
    }

    /** Our own window is in front again. */
    fun returned() {
        chosen = null
    }

    fun shouldReplace(packageName: String, now: Long): Boolean {
        if (packageName == chosen || now < truceUntil) return false
        while (recent.isNotEmpty() && now - recent.first() > windowMs) recent.removeFirst()
        if (recent.size >= limit) {
            recent.clear()
            truceUntil = now + truceMs
            return false
        }
        recent.addLast(now)
        return true
    }
}
