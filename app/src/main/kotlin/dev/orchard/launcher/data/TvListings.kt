package dev.orchard.launcher.data

import android.content.ContentResolver
import android.database.Cursor
import android.media.tv.TvContract.Channels
import android.media.tv.TvContract.PreviewPrograms
import android.media.tv.TvContract.WatchNextPrograms
import android.net.Uri

/** A row of the preview_program or watch_next_program table; the two share nearly all columns. */
internal data class ListedTitle(
    val rowId: Long,
    val packageName: String,
    val providerId: String?,
    val contentId: String?,
    val type: Int?,
    val title: String?,
    val episodeTitle: String?,
    val season: String?,
    val episode: String?,
    val description: String?,
    val genre: String?,
    val releaseDate: String?,
    val author: String?,
    val interactionType: Int?,
    val interactionCount: Long?,
    val posterUri: String?,
    val posterAspect: Int?,
    val thumbnailUri: String?,
    val thumbnailAspect: Int?,
    val position: Long,
    val duration: Long,
    val isLive: Boolean,
    val endsAt: Long,
    val intentUri: String?,
    /** Watch Next only. */
    val watchNextType: Int?,
    val lastEngagement: Long,
    /** Channel rows only. */
    val channelId: Long,
    val weight: Int,
)

internal data class ListedChannel(val id: Long, val packageName: String, val name: String?, val browsable: Boolean)

/** Everything apps currently publish for home screens. */
internal data class TvListings(
    val watchNext: List<ListedTitle>,
    val channels: List<ListedChannel>,
    val programs: List<ListedTitle>,
    /** Installed apps that play YouTube videos, whether they publish anything or not. */
    val youtubePlayers: Set<String> = emptySet(),
) {
    companion object {
        val None = TvListings(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Reads Android TV's shared database.
 *
 * Without the system-only ACCESS_ALL_EPG_DATA permission the provider throws a SecurityException for any selection, so
 * whole tables are read and filtered here. It already leaves out rows that are not searchable for us.
 */
internal class TvListingsReader(private val resolver: ContentResolver) {
    fun read() = TvListings(
        watchNext = rows(WatchNextPrograms.CONTENT_URI, SHARED + WATCH_NEXT) { title() },
        channels = rows(Channels.CONTENT_URI, CHANNEL) { channel() },
        programs = rows(PreviewPrograms.CONTENT_URI, SHARED + PREVIEW) { title() },
    )

    private fun <T : Any> rows(uri: Uri, columns: Array<String>, read: Row.() -> T?): List<T> {
        val cursor = query(uri, columns)
        return cursor?.use { c ->
            val row = Row(c)
            buildList(c.count) { while (c.moveToNext()) row.read()?.let(::add) }
        }.orEmpty()
    }

    private fun query(uri: Uri, columns: Array<String>): Cursor? = try {
        resolver.query(uri, columns, null, null, null)
    } catch (_: IllegalArgumentException) {
        // A vendor's provider that lacks a newer column, or the whole table; ask for whatever it has.
        try {
            resolver.query(uri, null, null, null, null)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private class Row(private val cursor: Cursor) {
        private val index = cursor.columnNames.withIndex().associate { (i, name) -> name to i }

        private inline fun <T> value(name: String, get: Cursor.(Int) -> T): T? {
            val i = index[name] ?: return null
            return if (cursor.isNull(i)) null else cursor.get(i)
        }

        private fun text(name: String): String? = value(name) { getString(it) }?.trim()?.ifEmpty { null }
        private fun long(name: String): Long? = value(name) { getLong(it) }
        private fun int(name: String): Int? = value(name) { getInt(it) }

        /** The home screen's user removed it: Android keeps such rows, marked, until the app deletes them. */
        private fun removed() = int(PreviewPrograms.COLUMN_BROWSABLE) == 0

        fun title(): ListedTitle? {
            if (removed()) return null
            return ListedTitle(
                rowId = long(PreviewPrograms._ID) ?: return null,
                packageName = text(PreviewPrograms.COLUMN_PACKAGE_NAME) ?: return null,
                providerId = text(PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID),
                contentId = text(PreviewPrograms.COLUMN_CONTENT_ID),
                type = int(PreviewPrograms.COLUMN_TYPE),
                title = text(PreviewPrograms.COLUMN_TITLE),
                episodeTitle = text(PreviewPrograms.COLUMN_EPISODE_TITLE),
                season = text(PreviewPrograms.COLUMN_SEASON_DISPLAY_NUMBER),
                episode = text(PreviewPrograms.COLUMN_EPISODE_DISPLAY_NUMBER),
                description = text(PreviewPrograms.COLUMN_SHORT_DESCRIPTION) ?: text(PreviewPrograms.COLUMN_LONG_DESCRIPTION),
                genre = text(PreviewPrograms.COLUMN_CANONICAL_GENRE),
                releaseDate = text(PreviewPrograms.COLUMN_RELEASE_DATE),
                author = text(PreviewPrograms.COLUMN_AUTHOR),
                interactionType = int(PreviewPrograms.COLUMN_INTERACTION_TYPE),
                interactionCount = long(PreviewPrograms.COLUMN_INTERACTION_COUNT),
                posterUri = text(PreviewPrograms.COLUMN_POSTER_ART_URI),
                posterAspect = int(PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO),
                thumbnailUri = text(PreviewPrograms.COLUMN_THUMBNAIL_URI),
                thumbnailAspect = int(PreviewPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO),
                position = long(PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS) ?: 0L,
                duration = long(PreviewPrograms.COLUMN_DURATION_MILLIS) ?: 0L,
                isLive = int(PreviewPrograms.COLUMN_LIVE) == 1,
                endsAt = long(PreviewPrograms.COLUMN_END_TIME_UTC_MILLIS) ?: 0L,
                intentUri = text(PreviewPrograms.COLUMN_INTENT_URI),
                watchNextType = int(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE),
                lastEngagement = long(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS) ?: 0L,
                channelId = long(PreviewPrograms.COLUMN_CHANNEL_ID) ?: -1L,
                weight = int(PreviewPrograms.COLUMN_WEIGHT) ?: 0,
            )
        }

        fun channel(): ListedChannel? {
            if (text(Channels.COLUMN_TYPE) != Channels.TYPE_PREVIEW) return null
            return ListedChannel(
                id = long(Channels._ID) ?: return null,
                packageName = text(Channels.COLUMN_PACKAGE_NAME) ?: return null,
                name = text(Channels.COLUMN_DISPLAY_NAME),
                browsable = int(Channels.COLUMN_BROWSABLE) == 1,
            )
        }
    }

    companion object {
        val TABLES: List<Uri> = listOf(WatchNextPrograms.CONTENT_URI, Channels.CONTENT_URI, PreviewPrograms.CONTENT_URI)

        private val SHARED = arrayOf(
            PreviewPrograms._ID,
            PreviewPrograms.COLUMN_PACKAGE_NAME,
            PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            PreviewPrograms.COLUMN_CONTENT_ID,
            PreviewPrograms.COLUMN_TYPE,
            PreviewPrograms.COLUMN_TITLE,
            PreviewPrograms.COLUMN_EPISODE_TITLE,
            PreviewPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
            PreviewPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
            PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            PreviewPrograms.COLUMN_LONG_DESCRIPTION,
            PreviewPrograms.COLUMN_CANONICAL_GENRE,
            PreviewPrograms.COLUMN_RELEASE_DATE,
            PreviewPrograms.COLUMN_AUTHOR,
            PreviewPrograms.COLUMN_INTERACTION_TYPE,
            PreviewPrograms.COLUMN_INTERACTION_COUNT,
            PreviewPrograms.COLUMN_POSTER_ART_URI,
            PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            PreviewPrograms.COLUMN_THUMBNAIL_URI,
            PreviewPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO,
            PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            PreviewPrograms.COLUMN_DURATION_MILLIS,
            PreviewPrograms.COLUMN_LIVE,
            PreviewPrograms.COLUMN_END_TIME_UTC_MILLIS,
            PreviewPrograms.COLUMN_INTENT_URI,
            PreviewPrograms.COLUMN_BROWSABLE,
        )
        private val WATCH_NEXT = arrayOf(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)
        private val PREVIEW = arrayOf(PreviewPrograms.COLUMN_CHANNEL_ID, PreviewPrograms.COLUMN_WEIGHT)
        private val CHANNEL = arrayOf(
            Channels._ID, Channels.COLUMN_PACKAGE_NAME, Channels.COLUMN_TYPE, Channels.COLUMN_DISPLAY_NAME, Channels.COLUMN_BROWSABLE,
        )
    }
}
