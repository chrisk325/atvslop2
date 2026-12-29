package dev.orchard.launcher.data

import android.net.Uri
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem

/**
 * Rows for YouTube players that publish none of their own. TizenTube, for one, only wraps YouTube's TV site and never
 * writes to Android's home-screen database, while the YouTube app and SmartTube do. Their rows are shown for such a
 * player too, with every video pointed at it.
 */
internal object YouTubeRows {
    private val smartTube = listOf("smarttube", "teamsmart", "liskovsoft")

    /** Every form of link and thumbnail address that carries a video's id. */
    private val videoId = Regex("""(?:[?&]v=|youtu\.be/|/vi(?:_webp)?/|/embed/|/shorts/|/live/|vnd\.youtube:(?://)?)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""")

    fun isSmartTube(packageName: String) = smartTube.any { it in packageName.lowercase() }

    /** [shelves] plus a shelf for each of the [players] that has none. */
    fun lend(shelves: Map<String, ShelfContent>, players: Set<String>): Map<String, ShelfContent> {
        val without = players - shelves.keys
        if (without.isEmpty()) return shelves
        // Whoever installs SmartTube is signed in to it. The YouTube app may only be there because the TV came with it.
        val lender = shelves.values.filter { content -> content.rows.any { row -> row.items.any { videoOf(it) != null } } }
            .maxByOrNull { if (isSmartTube(it.packageName)) 2 else if (it.packageName in players) 1 else 0 } ?: return shelves
        return shelves + without.associateWith { player -> forPlayer(lender, player) }
    }

    private fun forPlayer(lender: ShelfContent, player: String) = ShelfContent(player, lender.rows.mapNotNull { row ->
        // What is not a video (a mix, an advert) could only open in the app it came from.
        val videos = row.items.mapNotNull { item -> videoOf(item)?.let { item.copy(packageName = player, intentUri = "https://www.youtube.com/watch?v=$it") } }
        if (videos.isEmpty()) null else row.copy(items = videos)
    })

    fun videoOf(item: ShelfItem): String? = listOfNotNull(item.intentUri, item.intentUri?.let(Uri::decode), item.artUri).firstNotNullOfOrNull { idIn(it) }

    private fun idIn(link: String): String? = videoId.find(link)?.groupValues?.get(1)
}
