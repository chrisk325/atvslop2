package dev.orchard.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.net.toUri
import dev.orchard.launcher.model.FoundVideo
import dev.orchard.launcher.model.VideoSearch
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Apps that claim youtube.com links for themselves; a browser opens any link and names no site. */
internal fun Context.youtubePlayers(): Set<String> {
    val link = Intent(Intent.ACTION_VIEW, "https://www.youtube.com/watch?v=aqz-KE-bpKQ".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
    return packageManager.queryIntentActivities(link, PackageManager.GET_RESOLVED_FILTER or PackageManager.MATCH_ALL)
        .filter { found -> found.filter?.authoritiesIterator()?.asSequence()?.any { it.host.endsWith("youtube.com") } == true }
        .mapTo(HashSet()) { it.activityInfo.packageName }
}

/**
 * Asks YouTube the way its own web page does, without an account. TizenTube shares nothing that could be searched, but it
 * plays any video it is given. This is not an official interface: should YouTube change it, nothing is found and the rest
 * of the search goes on working.
 */
class YouTubeSearch(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val ask: (String) -> String = ::post,
) : VideoSearch {
    /** Going back a letter should not ask again. */
    private val known = object : LinkedHashMap<String, List<FoundVideo>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<FoundVideo>>) = size > REMEMBERED
    }

    override suspend fun players(): Set<String> = withContext(io) { context.youtubePlayers() }

    override suspend fun find(query: String): List<FoundVideo>? {
        val words = query.trim()
        synchronized(known) { known[words] }?.let { return it }
        return withContext(io) {
            try {
                videos(ask(question(words, Locale.getDefault()))).also { synchronized(known) { known[words] = it } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i("Orchard", "No videos: $e")
                null
            }
        }
    }

    internal companion object {
        private const val REMEMBERED = 30
        private const val MOST = 20
        private const val ADDRESS = "https://youtubei.googleapis.com/youtubei/v1/search?prettyPrint=false"

        /** Only videos; no channels or playlists. */
        private const val VIDEOS = "EgIQAQ%3D%3D"

        /** Nine kilobytes instead of seven hundred, which matters to a slow TV. */
        private const val FIELDS = "contents.twoColumnSearchResultsRenderer.primaryContents.sectionListRenderer.contents.itemSectionRenderer.contents." +
            "videoRenderer(videoId,title.runs.text,lengthText.simpleText,ownerText.runs.text,shortViewCountText(simpleText,runs.text)," +
            "publishedTimeText.simpleText,badges.metadataBadgeRenderer.style)"

        fun question(words: String, locale: Locale): String = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20260101.00.00")
                    put("hl", locale.language.ifEmpty { "en" })
                    if (locale.country.length == 2) put("gl", locale.country)
                }
            }
            put("query", words)
            put("params", VIDEOS)
        }.toString()

        fun videos(json: String): List<FoundVideo> {
            val answer = Json.parseToJsonElement(json) as? JsonObject ?: throw IOException("No answer")
            val sections = answer.at("contents", "twoColumnSearchResultsRenderer", "primaryContents", "sectionListRenderer", "contents")
            return sections.each().flatMap { it.at("itemSectionRenderer", "contents").each() }.mapNotNull { video(it.at("videoRenderer") ?: return@mapNotNull null) }
                .distinctBy { it.id }.take(MOST).toList()
        }

        private fun video(from: JsonElement): FoundVideo? {
            val id = from.at("videoId").text()?.takeIf { id -> id.length == 11 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' } } ?: return null
            val length = from.at("lengthText").text()
            return FoundVideo(
                id = id,
                title = from.at("title").text() ?: return null,
                channel = from.at("ownerText").text(),
                views = from.at("shortViewCountText").text(),
                age = from.at("publishedTimeText").text(),
                length = length,
                isLive = length == null && from.at("badges").each().any { it.at("metadataBadgeRenderer", "style").text() == "BADGE_STYLE_TYPE_LIVE_NOW" },
            )
        }

        private fun JsonElement?.at(vararg path: String): JsonElement? = path.fold(this) { here, name -> (here as? JsonObject)?.get(name) }
        private fun JsonElement?.each(): Sequence<JsonElement> = (this as? JsonArray).orEmpty().asSequence()

        /** YouTube writes a text either whole or in pieces. */
        private fun JsonElement?.text(): String? = when (this) {
            is JsonPrimitive -> contentOrNull
            is JsonObject -> at("simpleText").text() ?: at("runs").each().joinToString("") { (it.at("text") as? JsonPrimitive)?.contentOrNull.orEmpty() }
            else -> null
        }?.trim()?.takeIf { it.isNotEmpty() }

        private fun post(question: String): String {
            val connection = URL(ADDRESS).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("X-Goog-FieldMask", FIELDS)
                // The default one tells the make and model of the TV.
                connection.setRequestProperty("User-Agent", "Orchard")
                connection.outputStream.use { it.write(question.encodeToByteArray()) }
                if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                return connection.inputStream.use { it.readBytes().decodeToString() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
