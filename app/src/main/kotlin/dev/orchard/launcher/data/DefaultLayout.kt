package dev.orchard.launcher.data

import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout

/** The arrangement on first run: what people watch most goes in the Dock. */
internal object DefaultLayout {
    /** Package names, or prefixes ending in a dot or a brand, best first. */
    private val dockOrder = listOf(
        "com.nuvio.tv",
        "com.nuvio",
        "io.gh.reisxd.tizentube.",
        "com.google.android.youtube.tv",
        "com.netflix.ninja",
        "com.amazon.amazonvideo.livingroom",
        "com.disney.disneyplus",
        "com.plexapp.android",
        "org.jellyfin.androidtv",
        "com.stremio.one",
        "com.wbd.stream",
        "com.hulu.livingroomplus",
        "com.apple.atve.androidtv.appletv",
        "org.xbmc.kodi",
        "com.spotify.tv.android",
        "tv.twitch.android.app",
        "org.smarttube.",
        "com.liskovsoft.",
        "com.teamsmart.videomanager.tv",
        "com.crunchyroll.crunchyroid",
        "com.cbs.ott",
        "com.peacocktv.peacockandroid",
        "tv.emby.embyatv",
        "com.google.android.youtube.tvmusic",
        "com.google.android.videos",
    )

    /** Position in the Dock wish list; [Int.MAX_VALUE] for everything else. */
    fun rank(packageName: String): Int {
        val index = dockOrder.indexOfFirst { packageName == it || packageName.startsWith(if (it.endsWith('.') || it == "com.nuvio") it else "$it.") }
        return if (index < 0) Int.MAX_VALUE else index
    }

    /** [apps] come TV apps first, each group in alphabetical order; the grid keeps that. */
    fun create(apps: List<AppInfo>, columns: Int): HomeLayout {
        val ranked = apps.filter { rank(it.packageName) != Int.MAX_VALUE }.sortedBy { rank(it.packageName) }
        // A half-empty Dock looks broken, so fill up with whatever the user installed.
        val filler = apps.filter { it !in ranked && it.removable }
        val dock = (ranked + filler).take(columns)
        val grid = (apps - dock.toSet()).toMutableList()
        val settings = grid.indexOfFirst { it.id == BuiltIn.Settings }
        if (settings > columns - 1) grid.add(columns - 1, grid.removeAt(settings))
        return HomeLayout(dock.map { it.id }, grid.map { GridNode.App(it.id) })
    }
}
