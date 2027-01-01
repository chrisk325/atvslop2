package dev.orchard.launcher.data

import android.media.tv.TvContract.PreviewPrograms
import android.media.tv.TvContract.Programs
import android.media.tv.TvContract.WatchNextPrograms
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRow
import dev.orchard.launcher.model.ShelfRowKind
import java.util.Locale
import kotlin.math.roundToLong

/** Which rows the user wants to see. */
internal data class ShelfChoice(val continueWatching: Boolean, val channels: Boolean, val muted: Set<String>)

/** Turns raw listings into Top Shelf rows with Apple TV's wording. */
internal class ShelfBuilder(private val choice: ShelfChoice, private val dismissed: Map<String, Long>, private val now: Long) {
    fun build(listings: TvListings): Map<String, ShelfContent> {
        val watchNext = listings.watchNext.groupBy { it.packageName }
        val channels = listings.channels.groupBy { it.packageName }
        val programs = listings.programs.groupBy { it.channelId }
        val published = (watchNext.keys + channels.keys).associateWith { name ->
            ShelfContent(name, rows(watchNext[name].orEmpty(), channels[name].orEmpty(), programs))
        }.filterValues { !it.isEmpty }
        // Muted only now: an app the user does not want titles from can still lend them to another.
        return YouTubeRows.lend(published, listings.youtubePlayers).filterKeys { it !in choice.muted }
    }

    private fun rows(watchNext: List<ListedTitle>, channels: List<ListedChannel>, programs: Map<Long, List<ListedTitle>>): List<ShelfRow> {
        val resumable = watchNext.flatMapTo(HashSet()) { it.identities }
        val rows = ArrayList<ShelfRow>()
        if (choice.continueWatching) rows += continueWatching(watchNext.sortedByDescending { it.lastEngagement })
        // Channels the TV already shows come first, then the order in which the app made them.
        for (channel in channels.sortedWith(compareByDescending<ListedChannel> { it.browsable }.thenBy { it.id })) {
            val titles = programs[channel.id].orEmpty()
                .filter { it.packageName == channel.packageName && (it.endsAt <= 0L || it.endsAt > now) }
                .sortedWith(compareByDescending<ListedTitle> { it.weight }.thenBy { it.rowId })
            if (titles.isEmpty()) continue
            // Apps such as NuvioTV publish their Continue Watching twice, in Watch Next and as a channel of their own.
            val mirrored = titles.count { title -> title.identities.any { it in resumable } }
            if (mirrored * 2 > titles.size) continue
            val isResume = titles.count { it.fraction != null } * 2 > titles.size
            if (isResume && watchNext.isEmpty()) {
                if (choice.continueWatching) rows += continueWatching(titles)
            } else if (choice.channels) {
                val items = titles.take(MAX_ITEMS).mapNotNull { item(it, resume = false) }
                rows += ShelfRow("channel:${channel.id}", channel.name ?: "Recommended", ShelfRowKind.Channel, items.distinctIds())
            }
        }
        return rows.filter { it.items.isNotEmpty() }.distinctBy { it.id }.take(MAX_ROWS)
    }

    private fun continueWatching(titles: List<ListedTitle>): ShelfRow {
        val items = titles.filter { !isDismissed(it) }
            // Some apps leave the episode just finished next to the one that follows; only the latest counts.
            .distinctBy { if (it.type == PreviewPrograms.TYPE_TV_EPISODE) it.resumeKey else it.itemId }
            .take(MAX_ITEMS).mapNotNull { item(it, resume = true) }
        return ShelfRow("continue", "Continue Watching", ShelfRowKind.ContinueWatching, items.distinctIds())
    }

    private fun isDismissed(title: ListedTitle) = dismissed[title.resumeKey]?.let { title.watchedAt <= it } == true

    private fun List<ShelfItem>.distinctIds() = distinctBy { it.id }

    private fun item(title: ListedTitle, resume: Boolean): ShelfItem? {
        val art = title.posterUri ?: title.thumbnailUri
        val name = title.title ?: title.episodeTitle ?: return null
        val remaining = title.remaining
        val byline = listOfNotNull(if (resume) title.standing else null, title.line).joinToString(" · ").ifEmpty { null }
        return ShelfItem(
            id = title.itemId,
            packageName = title.packageName,
            title = name,
            subtitle = byline ?: if (resume) remaining ?: title.year else title.year,
            description = title.description,
            metadata = listOfNotNull(title.genreName, title.year, title.realDuration?.let(::duration)).joinToString(" · ").ifEmpty { null },
            artUri = art,
            aspect = aspect(if (title.posterUri != null) title.posterAspect else title.thumbnailAspect),
            progress = title.fraction,
            remaining = remaining,
            isLive = title.isLive,
            intentUri = title.intentUri,
            watchedAt = title.lastEngagement,
        )
    }

    private fun aspect(value: Int?): ShelfAspect = when (value) {
        PreviewPrograms.ASPECT_RATIO_1_1 -> ShelfAspect.Square
        PreviewPrograms.ASPECT_RATIO_2_3, ASPECT_RATIO_MOVIE_POSTER -> ShelfAspect.Poster
        else -> ShelfAspect.Wide
    }

    companion object {
        /** Defined by androidx.tvprovider (1:1.441) but missing from the SDK. */
        private const val ASPECT_RATIO_MOVIE_POSTER = 5

        /** Beyond this nobody scrolls; it bounds what a careless app can make us hold. */
        private const val MAX_ITEMS = 24
        private const val MAX_ROWS = 10

        /**
         * No episode or film is this short. Apps that only know a percentage (NuvioTV with Trakt history) publish it as a
         * position in a made-up 100-second video: good for the bar, meaningless as time.
         */
        private const val SHORTEST_VIDEO_MS = 3 * 60_000L

        private const val MINUTE_MS = 60_000.0

        /** Stable across updates of the row, and across the app deleting and re-inserting it. */
        val ListedTitle.itemId: String
            get() = "$packageName/${providerId ?: contentId ?: intentUri ?: identities.last()}"

        /**
         * What "Remove from Continue Watching" removes: a film, or a series whatever its next episode is. By name, since
         * the same title has different ids in Watch Next and in a channel.
         */
        val ListedTitle.resumeKey: String get() = if (title == null) itemId else "$packageName|${title.lowercase(Locale.ROOT)}"

        /** Grows when the title is watched again, which brings a dismissed one back. */
        val ListedTitle.watchedAt: Long get() = if (lastEngagement > 0L) lastEngagement else position

        /** Two rows sharing any of these are the same title. */
        private val ListedTitle.identities: List<String>
            get() = listOfNotNull(intentUri, "${(title ?: episodeTitle.orEmpty()).lowercase(Locale.ROOT)}|${season.orEmpty()}|${episode.orEmpty()}")

        private val ListedTitle.isVideo: Boolean
            get() = type == PreviewPrograms.TYPE_MOVIE || type == PreviewPrograms.TYPE_TV_EPISODE ||
                type == PreviewPrograms.TYPE_TV_SERIES || type == PreviewPrograms.TYPE_TV_SEASON

        private val ListedTitle.realDuration: Long?
            get() = duration.takeIf { it > 0L && !(isVideo && it < SHORTEST_VIDEO_MS) }

        private val ListedTitle.fraction: Float?
            get() = if (duration > 0L && position > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else null

        private val ListedTitle.remaining: String?
            get() = realDuration?.takeIf { position in 1..<it }?.let { "${duration(it - position)} left" }

        private val ListedTitle.year: String? get() = releaseDate?.take(4)?.takeIf { year -> year.length == 4 && year.all(Char::isDigit) }

        /** Why a title is in Continue Watching, unless simply because it was started. */
        private val ListedTitle.standing: String?
            get() = when (watchNextType) {
                WatchNextPrograms.WATCH_NEXT_TYPE_NEXT -> "Next"
                WatchNextPrograms.WATCH_NEXT_TYPE_NEW -> "New"
                WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST -> "Watchlist"
                // NuvioTV files upcoming episodes under "continue", without a position.
                WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE -> "Next".takeIf { type == PreviewPrograms.TYPE_TV_EPISODE && position <= 0L }
                else -> null
            }

        /** "S2 E4 · The Crossing", "Slow Rails · 1.2M views", or null. */
        private val ListedTitle.line: String?
            get() {
                fun numbered(prefix: String, value: String?) = value?.let { if (it.all(Char::isDigit)) prefix + it else it }
                val number = listOfNotNull(numbered("S", season), numbered("E", episode)).joinToString(" ").ifEmpty { null }
                val name = episodeTitle?.takeIf { it != title && title != null }
                val parts = if (number != null || name != null) listOfNotNull(number, name) else listOfNotNull(author, audience)
                return parts.joinToString(" · ").ifEmpty { null }
            }

        private val ListedTitle.audience: String?
            get() {
                val count = interactionCount?.takeIf { it > 0L } ?: return null
                val noun = when (interactionType) {
                    PreviewPrograms.INTERACTION_TYPE_LISTENS -> "listens"
                    PreviewPrograms.INTERACTION_TYPE_FOLLOWERS -> "followers"
                    PreviewPrograms.INTERACTION_TYPE_FANS -> "fans"
                    PreviewPrograms.INTERACTION_TYPE_LIKES, PreviewPrograms.INTERACTION_TYPE_THUMBS -> "likes"
                    PreviewPrograms.INTERACTION_TYPE_VIEWERS -> "watching"
                    else -> "views"
                }
                return "${compact(count)} $noun"
            }

        private val ListedTitle.genreName: String?
            get() = genre?.let { runCatching { Programs.Genres.decode(it) }.getOrNull() }
                ?.firstNotNullOfOrNull { code ->
                    when (code) {
                        // True of everything on a TV.
                        Programs.Genres.MOVIES, Programs.Genres.ENTERTAINMENT, Programs.Genres.PREMIER, "" -> null
                        Programs.Genres.FAMILY_KIDS -> "Family"
                        Programs.Genres.ANIMAL_WILDLIFE -> "Nature"
                        Programs.Genres.TECH_SCIENCE -> "Science"
                        Programs.Genres.LIFE_STYLE -> "Lifestyle"
                        else -> if (code.any(Char::isLowerCase)) code else code.replace('_', ' ').lowercase(Locale.ROOT).replaceFirstChar(Char::uppercase)
                    }
                }

        /** "48 min", "2 h", "2 h 4 min". */
        internal fun duration(ms: Long): String {
            val minutes = (ms / MINUTE_MS).roundToLong().coerceAtLeast(1)
            val hours = minutes / 60
            val rest = minutes % 60
            return listOfNotNull(if (hours > 0) "$hours h" else null, if (rest > 0) "$rest min" else null).joinToString(" ")
        }

        /** "940", "8.2K", "410K", "1.2M". */
        internal fun compact(count: Long): String {
            val (value, unit) = when {
                count >= 999_500_000 -> count / 1e9 to "B"
                count >= 999_500 -> count / 1e6 to "M"
                count >= 1_000 -> count / 1e3 to "K"
                else -> return count.toString()
            }
            val text = if (value < 9.95) String.format(Locale.US, "%.1f", value).removeSuffix(".0") else value.roundToLong().toString()
            return text + unit
        }
    }
}
