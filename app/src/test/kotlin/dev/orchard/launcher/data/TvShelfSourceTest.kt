package dev.orchard.launcher.data

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.media.tv.TvContract
import android.media.tv.TvContract.Channels
import android.media.tv.TvContract.PreviewPrograms
import android.media.tv.TvContract.WatchNextPrograms
import android.net.Uri
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRow
import dev.orchard.launcher.model.ShelfRowKind
import dev.orchard.launcher.model.SmartTubeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.atomic.AtomicInteger

/** Behaves like com.android.providers.tv towards an app without ACCESS_ALL_EPG_DATA. */
class StrictTvProvider : ContentProvider() {
    val tables = mapOf("channel" to ArrayList<ContentValues>(), "preview_program" to ArrayList(), "watch_next_program" to ArrayList())
    val queries = AtomicInteger()

    /** Columns this vendor's provider does not know. */
    var missing = emptySet<String>()

    override fun onCreate() = true

    @Synchronized
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        queries.incrementAndGet()
        if (!selection.isNullOrEmpty() || selectionArgs != null) throw SecurityException("Selection not allowed for $uri")
        val rows = tables[uri.lastPathSegment] ?: throw IllegalArgumentException("Unknown URI $uri")
        projection?.firstOrNull { it in missing }?.let { throw IllegalArgumentException("Invalid column $it") }
        val mayRead = context!!.checkSelfPermission(TvShelfSource.READ_TV_LISTINGS) == 0
        val columns = projection ?: rows.flatMap { it.keySet() }.distinct().toTypedArray()
        val cursor = MatrixCursor(columns)
        for (row in rows) {
            if (!mayRead || row.getAsInteger("searchable") == 0) continue
            cursor.addRow(columns.map { row[it] })
        }
        return cursor
    }

    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = throw SecurityException("Not yours")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = throw SecurityException("Not yours")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = throw SecurityException("Not yours")
}

@RunWith(RobolectricTestRunner::class)
class TvShelfSourceTest {
    private val context = RuntimeEnvironment.getApplication()
    private lateinit var provider: StrictTvProvider
    private val settings by lazy { JsonSettingsStore(context, appScope()) }
    private var nextId = 1L

    private fun start(access: Boolean = true): TvShelfSource {
        if (access) shadowOf(context).grantPermissions(TvShelfSource.READ_TV_LISTINGS)
        if (!::provider.isInitialized) install()
        return TvShelfSource(context, appScope(), settings)
    }

    private fun install() {
        provider = Robolectric.buildContentProvider(StrictTvProvider::class.java).create(TvContract.AUTHORITY).get()
    }

    private fun put(table: String, vararg values: Pair<String, Any?>): Long {
        if (!::provider.isInitialized) install()
        val id = nextId++
        val row = ContentValues().apply {
            put("_id", id)
            put("searchable", 1)
            if (table != "channel") put("browsable", 1)
            for ((key, value) in values) when (value) {
                null -> putNull(key)
                is Int -> put(key, value)
                is Long -> put(key, value)
                else -> put(key, value.toString())
            }
        }
        synchronized(provider) { provider.tables.getValue(table) += row }
        return id
    }

    private fun change(uri: Uri, edit: () -> Unit) {
        synchronized(provider) { edit() }
        context.contentResolver.notifyChange(uri, null)
    }

    // region NuvioTV, column for column what its ProgramBuilder and AndroidTvChannelManager write

    private fun nuvioIntent(id: String, name: String) = Intent(Intent.ACTION_VIEW).setClassName(NUVIO, "$NUVIO.MainActivity")
        .putExtra("contentId", id).putExtra("name", name).putExtra("launchMode", "stream")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).toUri(Intent.URI_INTENT_SCHEME)

    private class Progress(
        val id: String, val name: String, val season: Int? = null, val episode: Int? = null, val episodeTitle: String? = null,
        val position: Int? = null, val duration: Int? = null, val watched: Long = 0L,
    )

    private fun Progress.key() = if (season != null) "${id}_s${season}e$episode" else id

    private fun Progress.shared(): Array<Pair<String, Any?>> = arrayOf(
        "package_name" to NUVIO,
        "type" to if (season == null) WatchNextPrograms.TYPE_MOVIE else WatchNextPrograms.TYPE_TV_EPISODE,
        "title" to name,
        "intent_uri" to nuvioIntent(id, name),
        "poster_art_aspect_ratio" to PreviewPrograms.ASPECT_RATIO_16_9,
        "last_playback_position_millis" to position,
        "duration_millis" to duration,
        "season_display_number" to season?.toString(),
        "episode_display_number" to episode?.toString(),
        "episode_title" to episodeTitle,
    )

    private fun nuvioWatchNext(progress: Progress) = put(
        "watch_next_program", *progress.shared(),
        "watch_next_type" to WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
        "internal_provider_id" to "wn_${progress.key()}",
        "last_engagement_time_utc_millis" to progress.watched,
        "poster_art_uri" to "https://image.tmdb.org/t/p/w500/${progress.id}.jpg?v=horizontal_fix",
    )

    private fun nuvioChannel(vararg titles: Progress) {
        val channel = put("channel", "package_name" to NUVIO, "type" to Channels.TYPE_PREVIEW, "display_name" to "Continue Watching", "internal_provider_id" to NUVIO, "browsable" to 0)
        titles.forEachIndexed { i, title ->
            put(
                "preview_program", *title.shared(), "channel_id" to channel, "internal_provider_id" to title.key(), "weight" to Int.MAX_VALUE - i,
                "poster_art_uri" to "https://image.tmdb.org/t/p/w500/${title.id}.jpg",
            )
        }
    }

    private val northlight = Progress("tt1", "Northlight", 2, 4, "The Crossing", position = 1_800_000, duration = 2_880_000, watched = 3_000)
    private val redMesa = Progress("tt2", "Red Mesa", position = 3_120_000, duration = 7_440_000, watched = 5_000)
    private val nextUp = Progress("tt3", "Saltwater", 1, 8, "High Tide", watched = 4_000)
    private val fromTrakt = Progress("tt4", "Neon Harbor", 1, 3, "Signal", position = 42_000, duration = 100_000, watched = 1_000)
    private val nuvioTitles = arrayOf(northlight, redMesa, nextUp, fromTrakt)

    // endregion

    private fun youtube(channelName: String, browsable: Int, vararg titles: Pair<String, Long>) {
        val channel = put("channel", "package_name" to YOUTUBE, "type" to Channels.TYPE_PREVIEW, "display_name" to channelName, "browsable" to browsable)
        titles.forEachIndexed { i, (name, views) ->
            put(
                "preview_program", "package_name" to YOUTUBE, "channel_id" to channel, "type" to PreviewPrograms.TYPE_CLIP, "title" to name,
                "author" to "Slow Rails", "interaction_type" to PreviewPrograms.INTERACTION_TYPE_VIEWS, "interaction_count" to views,
                "duration_millis" to 2_520_000, "poster_art_uri" to "https://i.ytimg.com/vi/id$i/hqdefault.jpg", "content_id" to "id$i",
                "intent_uri" to "https://www.youtube.com/watch?v=id$i", "weight" to 10 - i, "live" to if (i == 0) 1 else 0,
            )
        }
    }

    private fun TvShelfSource.rows(packageName: String): List<ShelfRow> = shelves.value[packageName]?.rows.orEmpty()
    private fun TvShelfSource.item(title: String): ShelfItem = shelves.value.values.flatMap { it.rows }.flatMap { it.items }.first { it.title == title }

    @Test fun `NuvioTV's Continue Watching reads like Apple's`() {
        nuvioTitles.forEach(::nuvioWatchNext)
        nuvioChannel(*nuvioTitles)
        val source = start()
        eventually("shelf") { source.shelves.value.isNotEmpty() }
        assertTrue(source.hasAccess.value)

        // The channel repeats Watch Next, so there is one row, most recently watched first.
        val row = source.rows(NUVIO).single()
        assertEquals(ShelfRowKind.ContinueWatching, row.kind)
        assertEquals("Continue Watching", row.title)
        assertEquals(listOf("Red Mesa", "Saltwater", "Northlight", "Neon Harbor"), row.items.map { it.title })

        val episode = source.item("Northlight")
        assertEquals("S2 E4 · The Crossing", episode.subtitle)
        assertEquals(0.625f, episode.progress!!, 0.001f)
        assertEquals("18 min left", episode.remaining)
        assertEquals("48 min", episode.metadata)
        assertEquals(ShelfAspect.Wide, episode.aspect)
        assertEquals("https://image.tmdb.org/t/p/w500/tt1.jpg?v=horizontal_fix", episode.artUri)
        assertEquals(nuvioIntent("tt1", "Northlight"), episode.intentUri)

        val movie = source.item("Red Mesa")
        assertEquals("1 h 12 min left", movie.remaining)
        assertEquals("1 h 12 min left", movie.subtitle)
        assertEquals("2 h 4 min", movie.metadata)

        val upcoming = source.item("Saltwater")
        assertEquals("Next · S1 E8 · High Tide", upcoming.subtitle)
        assertNull(upcoming.progress)
        assertNull(upcoming.remaining)

        // Only a percentage is known: a bar, but no invented minutes.
        val percentage = source.item("Neon Harbor")
        assertEquals(0.42f, percentage.progress!!, 0.001f)
        assertNull(percentage.remaining)
        assertNull(percentage.metadata)
    }

    @Test fun `NuvioTV's channel stands in when it publishes no Watch Next rows`() {
        nuvioChannel(northlight, redMesa, nextUp)
        val source = start()
        eventually("shelf") { source.shelves.value.isNotEmpty() }
        val row = source.rows(NUVIO).single()
        assertEquals(ShelfRowKind.ContinueWatching, row.kind)
        assertEquals(listOf("Northlight", "Red Mesa", "Saltwater"), row.items.map { it.title })
    }

    @Test fun `YouTube's channels keep their names, order and view counts`() {
        youtube("Trending", 0, "Trains" to 1_234_567L)
        youtube("Recommended", 1, "Alps by Night" to 1_200_000L, "Ramen" to 890_400L, "Rings" to 0L)
        val source = start()
        eventually("shelf") { source.shelves.value.isNotEmpty() }
        assertEquals(listOf("Recommended", "Trending"), source.rows(YOUTUBE).map { it.title })
        val row = source.rows(YOUTUBE).first()
        assertEquals(ShelfRowKind.Channel, row.kind)
        assertEquals(listOf("Slow Rails · 1.2M views", "Slow Rails · 890K views", "Slow Rails"), row.items.map { it.subtitle })
        assertEquals("42 min", row.items[1].metadata)
        assertEquals(listOf(true, false, false), row.items.map { it.isLive })
        assertNull(row.items[1].progress)
    }

    private fun plays(packageName: String, host: String? = "www.youtube.com") {
        val component = ComponentName(packageName, "$packageName.Main")
        val packages = shadowOf(context.packageManager)
        packages.addOrUpdateActivity(ActivityInfo().apply {
            this.packageName = packageName
            name = component.className
            exported = true
            applicationInfo = ApplicationInfo().also { it.packageName = packageName }
        })
        packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
            addDataScheme("https")
            host?.let { addDataAuthority(it, null) }
        })
    }

    /** Installs SmartTube as far as others can tell: an app with a receiver for the TV having started. */
    private fun installSmartTube() {
        plays(SMARTTUBE)
        val component = ComponentName(SMARTTUBE, SMARTTUBE_RECEIVER)
        val packages = shadowOf(context.packageManager)
        packages.addOrUpdateReceiver(ActivityInfo().apply {
            packageName = SMARTTUBE
            name = component.className
            exported = true
            applicationInfo = ApplicationInfo().also { it.packageName = SMARTTUBE }
        })
        packages.addIntentFilterForReceiver(component, IntentFilter(Intent.ACTION_BOOT_COMPLETED))
    }

    private fun installStockLauncher() = shadowOf(context.packageManager).installPackage(PackageInfo().apply {
        packageName = "com.google.android.tvlauncher"
        applicationInfo = ApplicationInfo().also { it.packageName = packageName }
    })

    private fun asked() = shadowOf(context).broadcastIntents.filter { it.component == ComponentName(SMARTTUBE, SMARTTUBE_RECEIVER) }

    @Test fun `SmartTube that never shared anything is asked to, once`() {
        installSmartTube(); installStockLauncher(); plays(TIZENTUBE)
        nuvioWatchNext(northlight)
        val source = start()
        eventually("asked") { asked().size == 1 }
        assertTrue("wakes an app that was never opened", asked().single().flags and Intent.FLAG_INCLUDE_STOPPED_PACKAGES != 0)
        assertEquals("Android 13 drops what the receiver does not list", "android.intent.action.QUICKBOOT_POWERON", asked().single().action)
        assertEquals(SmartTubeState.Silent, source.smartTube.value)
        repeat(3) { source.refresh(); settle(100) }
        assertEquals("a second request would restart its sync", 1, asked().size)

        change(Channels.CONTENT_URI) {
            val channel = put("channel", "package_name" to SMARTTUBE, "type" to Channels.TYPE_PREVIEW, "display_name" to "History")
            video(channel, "Peaks", "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        }
        eventually("rows") { source.shelves.value.keys == setOf(NUVIO, SMARTTUBE, TIZENTUBE) }
        eventually("told so right after") { source.smartTube.value == SmartTubeState.Sharing }
        assertEquals(1, asked().size)
    }

    @Test fun `SmartTube is not bothered where it would refuse, until the launcher it wants is there`() {
        installSmartTube()
        nuvioWatchNext(northlight)
        val source = start()
        eventually("told") { source.smartTube.value == SmartTubeState.NeedsLauncher }
        assertTrue(asked().isEmpty())
        installStockLauncher()
        source.refresh()
        eventually("asked") { asked().size == 1 }
        assertEquals(SmartTubeState.Silent, source.smartTube.value)
    }

    private fun video(channel: Long, title: String, link: String?, art: String = "https://i.ytimg.com/vi/aaaaaaaaaaa/hq720.jpg") = put(
        "preview_program", "package_name" to SMARTTUBE, "channel_id" to channel, "type" to PreviewPrograms.TYPE_MOVIE, "title" to title,
        "intent_uri" to link, "poster_art_uri" to art, "poster_art_aspect_ratio" to PreviewPrograms.ASPECT_RATIO_16_9,
    )

    @Test fun `TizenTube, which publishes nothing, shows SmartTube's rows and plays them itself`() {
        plays(TIZENTUBE); installSmartTube(); plays("com.android.chrome", host = null)
        youtube("Recommended", 1, "Alps" to 5L)
        val channel = put("channel", "package_name" to SMARTTUBE, "type" to Channels.TYPE_PREVIEW, "display_name" to "Subscriptions")
        video(channel, "Peaks", "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        video(channel, "By picture", null, "https://i.ytimg.com/vi/a-b_c123XYZ/hq720.jpg")
        video(channel, "A playlist", "https://www.youtube.com/playlist?list=PL123", "https://example.com/cover.jpg")
        val source = start()
        eventually("shelves") { source.shelves.value.keys == setOf(YOUTUBE, SMARTTUBE, TIZENTUBE) }

        val row = source.rows(TIZENTUBE).single()
        assertEquals("Subscriptions", row.title)
        assertEquals(setOf("Peaks", "By picture"), row.items.map { it.title }.toSet())
        assertTrue(row.items.all { it.packageName == TIZENTUBE })
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", row.items.first { it.title == "Peaks" }.intentUri)
        assertEquals("https://www.youtube.com/watch?v=a-b_c123XYZ", row.items.first { it.title == "By picture" }.intentUri)
        assertTrue("SmartTube's own row is untouched", source.rows(SMARTTUBE).single().items.all { it.packageName == SMARTTUBE })

        eventually("asked for newer rows") { asked().size == 1 }

        settings.update { it.copy(mutedShelves = setOf(SMARTTUBE)) }
        eventually("muted apps still lend") { source.shelves.value.keys == setOf(YOUTUBE, TIZENTUBE) }
        settings.update { it.copy(mutedShelves = setOf(TIZENTUBE)) }
        eventually("muted itself") { TIZENTUBE !in source.shelves.value }
    }

    @Test fun `a half-watched video can be removed from TizenTube's Continue Watching`() {
        plays(TIZENTUBE)
        for ((title, id) in listOf("Alps" to "aaaaaaaaaaa", "Ramen" to "bbbbbbbbbbb")) put(
            "watch_next_program", "package_name" to YOUTUBE, "type" to WatchNextPrograms.TYPE_CLIP, "watch_next_type" to WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
            "title" to title, "intent_uri" to "https://www.youtube.com/watch?v=$id", "last_playback_position_millis" to 60_000, "duration_millis" to 600_000,
            "last_engagement_time_utc_millis" to 5_000,
        )
        val source = start()
        eventually("shelves") { TIZENTUBE in source.shelves.value }
        assertEquals(ShelfRowKind.ContinueWatching, source.rows(TIZENTUBE).single().kind)
        source.dismiss(source.rows(TIZENTUBE).single().items.first { it.title == "Alps" })
        eventually("removed") { source.rows(TIZENTUBE).single().items.map { it.title } == listOf("Ramen") }
    }

    @Test fun `video ids are found in every kind of link and picture`() {
        fun of(link: String?, art: String? = null) = YouTubeRows.videoOf(ShelfItem("1", YOUTUBE, "t", artUri = art, intentUri = link))
        val id = "dQw4w9WgXcQ"
        for (link in listOf(
            "https://www.youtube.com/watch?v=$id", "https://www.youtube.com/watch?list=PL1&v=$id&t=5", "https://youtu.be/$id?t=1", "vnd.youtube:$id",
            "https://www.youtube.com/shorts/$id", "intent://www.youtube.com/watch?v=$id#Intent;scheme=https;package=$YOUTUBE;end",
            "https://www.youtube.com/tv?launch=launcher#url=watch%3Fv%3D$id%26t%3D1",
        )) assertEquals(link, id, of(link))
        assertEquals(id, of("intent:#Intent;end", "https://i.ytimg.com/vi_webp/$id/maxresdefault.webp"))
        assertNull(of("https://www.youtube.com/channel/UCabcdefghijklmnop", "https://yt3.ggpht.com/abcdefghijk"))
        assertNull(of("https://www.youtube.com/watch?v=tooshort"))
    }

    @Test fun `every kind of Watch Next row and aspect ratio is understood`() {
        fun row(name: String, type: Int, engaged: Long, vararg more: Pair<String, Any?>) =
            put("watch_next_program", "package_name" to PRIME, "title" to name, "watch_next_type" to type, "last_engagement_time_utc_millis" to engaged, "content_id" to name, *more)
        row("Next", WatchNextPrograms.WATCH_NEXT_TYPE_NEXT, 9, "type" to 3, "season_display_number" to "1", "episode_display_number" to "3", "episode_title" to "Title",
            "poster_art_uri" to "http://10.0.0.2/a.jpg", "poster_art_aspect_ratio" to PreviewPrograms.ASPECT_RATIO_2_3)
        row("New", WatchNextPrograms.WATCH_NEXT_TYPE_NEW, 8, "type" to 0, "release_date" to "2024-05-01", "canonical_genre" to "MOVIES,DRAMA", "duration_millis" to 2_880_000,
            "thumbnail_uri" to "content://a/b", "poster_thumbnail_aspect_ratio" to PreviewPrograms.ASPECT_RATIO_1_1)
        row("Saved", WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST, 7, "type" to 0)
        row("Removed", WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE, 6, "browsable" to 0)
        row("Private", WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE, 5, "searchable" to 0)
        val source = start()
        eventually("shelf") { source.shelves.value.isNotEmpty() }
        val items = source.rows(PRIME).single().items
        assertEquals(listOf("Next · S1 E3 · Title", "New", "Watchlist"), items.map { it.subtitle })
        assertEquals(listOf(ShelfAspect.Poster, ShelfAspect.Square, ShelfAspect.Wide), items.map { it.aspect })
        assertEquals("Drama · 2024 · 48 min", items[1].metadata)
        assertEquals("content://a/b", items[1].artUri)
    }

    @Test fun `settings choose what is shown without reading again`() {
        nuvioTitles.forEach(::nuvioWatchNext)
        youtube("Recommended", 1, "Alps" to 5L)
        val source = start()
        eventually("both") { source.shelves.value.size == 2 }
        val reads = provider.queries.get()
        settings.update { it.copy(showContinueWatching = false) }
        eventually("no Continue Watching") { source.shelves.value.keys == setOf(YOUTUBE) }
        settings.update { it.copy(showContinueWatching = true, showChannels = false) }
        eventually("no channels") { source.shelves.value.keys == setOf(NUVIO) }
        settings.update { it.copy(showChannels = true, mutedShelves = setOf(NUVIO)) }
        eventually("muted") { source.shelves.value.keys == setOf(YOUTUBE) }
        assertEquals(reads, provider.queries.get())
    }

    @Test fun `a dismissed title stays away until it is watched again`() {
        val id = nuvioWatchNext(northlight)
        nuvioWatchNext(redMesa)
        val source = start()
        eventually("shelf") { source.shelves.value.isNotEmpty() }
        source.dismiss(source.item("Northlight"))
        eventually("gone") { source.rows(NUVIO).single().items.map { it.title } == listOf("Red Mesa") }
        eventually("saved") { context.filesDir.resolve("dismissed.json").exists() }

        val restarted = TvShelfSource(context, appScope(), settings)
        eventually("shelf") { restarted.shelves.value.isNotEmpty() }
        settle(100)
        assertEquals(listOf("Red Mesa"), restarted.rows(NUVIO).single().items.map { it.title })

        change(WatchNextPrograms.CONTENT_URI) {
            provider.tables.getValue("watch_next_program").first { it.getAsLong("_id") == id }.put("last_engagement_time_utc_millis", 9_000L)
        }
        eventually("back") { restarted.rows(NUVIO).single().items.map { it.title } == listOf("Northlight", "Red Mesa") }
    }

    @Test fun `a series appears once, and removing it removes every episode of it`() {
        nuvioWatchNext(northlight)
        nuvioWatchNext(Progress("tt1", "Northlight", 2, 3, "Whiteout", position = 2_700_000, duration = 2_880_000, watched = 2_000))
        nuvioWatchNext(redMesa)
        val source = start()
        eventually("shelf") { source.shelves.value.isNotEmpty() }
        assertEquals(listOf(null, "S2 E4 · The Crossing"), source.rows(NUVIO).single().items.map { if (it.title == "Northlight") it.subtitle else null })
        source.dismiss(source.item("Northlight"))
        eventually("gone") { source.rows(NUVIO).single().items.map { it.title } == listOf("Red Mesa") }

        // The next episode of a series nobody has watched since stays away as well; watching any brings it back.
        val id = nuvioWatchNext(Progress("tt1", "Northlight", 2, 5, "Thaw", watched = 3_000))
        change(WatchNextPrograms.CONTENT_URI) {}
        settle()
        assertEquals(1, source.rows(NUVIO).single().items.size)
        change(WatchNextPrograms.CONTENT_URI) { provider.tables.getValue("watch_next_program").first { it.getAsLong("_id") == id }.put("last_engagement_time_utc_millis", 8_000L) }
        eventually("back") { source.rows(NUVIO).single().items.first().subtitle == "Next · S2 E5 · Thaw" }
    }

    @Test fun `bursts of changes are read once and leave other apps' shelves alone`() {
        nuvioWatchNext(northlight)
        youtube("Recommended", 1, "Alps" to 5L)
        val source = start()
        eventually("both") { source.shelves.value.size == 2 }
        settle(200)
        val reads = provider.queries.get()
        val youtube = source.shelves.value[YOUTUBE]
        repeat(20) { i -> change(WatchNextPrograms.CONTENT_URI) { if (i == 19) provider.tables.getValue("watch_next_program").clear() } }
        eventually("updated") { source.shelves.value.size == 1 }
        settle()
        assertTrue("${provider.queries.get() - reads} queries", provider.queries.get() - reads <= 6)
        assertSame(youtube, source.shelves.value[YOUTUBE])
    }

    @Test fun `access is noticed as soon as it is granted`() {
        nuvioWatchNext(northlight)
        val source = start(access = false)
        settle(200)
        assertFalse(source.hasAccess.value)
        assertTrue(source.shelves.value.isEmpty())
        shadowOf(context).grantPermissions(TvShelfSource.READ_TV_LISTINGS)
        source.refresh()
        assertTrue(source.hasAccess.value)
        eventually("shelf") { source.rows(NUVIO).isNotEmpty() }
    }

    @Test fun `a provider that lacks newer columns still works`() {
        nuvioWatchNext(northlight)
        provider.missing = setOf("end_time_utc_millis", "interaction_count")
        val source = start()
        eventually("shelf") { source.rows(NUVIO).isNotEmpty() }
        assertEquals("S2 E4 · The Crossing", source.item("Northlight").subtitle)
    }

    @Test fun `a device without a TV provider just has no shelves`() {
        shadowOf(context as android.app.Application).grantPermissions(TvShelfSource.READ_TV_LISTINGS)
        val source = TvShelfSource(context as Context, appScope(), settings)
        source.refresh()
        settle(300)
        assertTrue(source.shelves.value.isEmpty())
    }

    @Test fun `durations and counts read naturally`() {
        assertEquals("1 min", ShelfBuilder.duration(4_000))
        assertEquals("59 min", ShelfBuilder.duration(59 * 60_000L + 20_000))
        assertEquals("1 h", ShelfBuilder.duration(59 * 60_000L + 40_000))
        assertEquals("2 h 3 min", ShelfBuilder.duration(123 * 60_000L))
        assertEquals(listOf("940", "1K", "8.2K", "410K", "1M", "1.2M", "51M", "3.4B"), listOf(940L, 1_000, 8_240, 410_000, 999_900, 1_230_000, 51_000_000, 3_400_000_000).map(ShelfBuilder::compact))
    }

    private companion object {
        const val NUVIO = "com.nuvio.tv"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val TIZENTUBE = "io.gh.reisxd.tizentube.cobalt"
        const val SMARTTUBE = "org.smarttube.stable"
        const val SMARTTUBE_RECEIVER = "com.liskovsoft.leanbackassistant.channels.UpdateChannelsReceiver"
        const val PRIME = "com.amazon.amazonvideo.livingroom"
    }
}
