package dev.orchard.launcher.model

import androidx.compose.runtime.Immutable
import java.text.Normalizer
import java.util.Locale

/** The package of Android's app store. */
const val PLAY_STORE = "com.android.vending"

/** A video found on YouTube. */
@Immutable
data class FoundVideo(
    val id: String,
    val title: String,
    val channel: String? = null,
    /** "1.2M views", or for a live stream "684 watching". */
    val views: String? = null,
    /** "2 years ago". */
    val age: String? = null,
    /** "12:34"; null for a live stream. */
    val length: String? = null,
    val isLive: Boolean = false,
) {
    /** As a title that plays in [player]. */
    fun titleFor(player: String) = ShelfItem(
        id = "video:$id",
        packageName = player,
        title = title,
        subtitle = listOfNotNull(channel, views, age).joinToString(" · ").ifEmpty { null },
        artUri = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        remaining = length,
        isLive = isLive,
        intentUri = "https://www.youtube.com/watch?v=$id",
    )
}

interface VideoSearch {
    /** What YouTube finds, best first; null if it cannot be reached. */
    suspend fun find(query: String): List<FoundVideo>?

    /** Packages of the installed apps that play YouTube's videos. */
    suspend fun players(): Set<String>
}

/** How well something called [name] answers a search. */
class SearchTerm(text: String) {
    private val wanted = plain(text)
    val isEmpty: Boolean get() = wanted.isEmpty()

    /** 3 = it begins like that, 2 = one of its words does, 1 = it is in there somewhere, 0 = no. */
    fun rank(name: String): Int {
        if (wanted.isEmpty()) return 0
        val words = plain(name)
        return when {
            words.startsWith(wanted) || words.squeezed().startsWith(wanted.squeezed()) -> 3
            " $wanted" in words -> 2
            wanted in words -> 1
            else -> 0
        }
    }

    private fun String.squeezed() = replace(" ", "")

    private companion object {
        private val marks = Regex("\\p{Mn}+")
        private val gaps = Regex("[^\\p{L}\\p{N}]+")

        /** Without accents and punctuation, which nobody types with a remote. */
        fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").replace(gaps, " ").trim().lowercase(Locale.ROOT)
    }
}
