package dev.orchard.launcher.data

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import dev.orchard.launcher.model.FoundVideo
import dev.orchard.launcher.model.SearchTerm
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class YouTubeSearchTest {
    private val context = RuntimeEnvironment.getApplication()

    /** As YouTube answers: empty entries where something else than a video was found, and two ways to write a text. */
    private val answer = """{"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":{"contents":[
        {"itemSectionRenderer":{"contents":[{},
          {"videoRenderer":{"videoId":"6x3aVY1892U","title":{"runs":[{"text":"A paradise "},{"text":"among the stars"}]},"publishedTimeText":{"simpleText":"1 day ago"},
            "lengthText":{"simpleText":"43:42"},"badges":[{"metadataBadgeRenderer":{"style":"BADGE_STYLE_TYPE_SIMPLE"}}],"ownerText":{"runs":[{"text":"DW Documentary"}]},
            "shortViewCountText":{"simpleText":"93K views"}}},
          {"videoRenderer":{"videoId":"jfKfPfyJRdk","title":{"runs":[{"text":"lofi radio"}]},"badges":[{"metadataBadgeRenderer":{"style":"BADGE_STYLE_TYPE_LIVE_NOW"}}],
            "ownerText":{"runs":[{"text":"Lofi"}]},"shortViewCountText":{"runs":[{"text":"7.6K"},{"text":" watching"}]}}},
          {"videoRenderer":{"videoId":"../../etc/x","title":{"runs":[{"text":"not an id"}]}}},
          {"videoRenderer":{"videoId":"aaaaaaaaaaa"}}]}},
        {},
        {"itemSectionRenderer":{"contents":[{"videoRenderer":{"videoId":"6x3aVY1892U","title":{"runs":[{"text":"again"}]}}}]}}]}}}}}"""

    @Test fun `videos are read from YouTube's answer, and everything else is left out`() {
        assertEquals(
            listOf(
                FoundVideo("6x3aVY1892U", "A paradise among the stars", "DW Documentary", "93K views", "1 day ago", "43:42"),
                FoundVideo("jfKfPfyJRdk", "lofi radio", "Lofi", "7.6K watching", isLive = true),
            ),
            YouTubeSearch.videos(answer),
        )
        assertEquals("nothing found", emptyList<FoundVideo>(), YouTubeSearch.videos("{}"))
    }

    @Test fun `a found video opens as a link in the chosen player`() {
        val title = YouTubeSearch.videos(answer).first().titleFor("io.gh.reisxd.tizentube.cobalt")
        assertEquals("https://www.youtube.com/watch?v=6x3aVY1892U", title.intentUri)
        assertEquals("io.gh.reisxd.tizentube.cobalt", title.packageName)
        assertEquals("DW Documentary · 93K views · 1 day ago", title.subtitle)
        assertEquals("43:42", title.remaining)
    }

    @Test fun `what is typed stays data`() {
        val sent = Json.parseToJsonElement(YouTubeSearch.question("say \"hi\" \\ {}", Locale.GERMANY)).jsonObject
        assertEquals("say \"hi\" \\ {}", sent.getValue("query").jsonPrimitive.content)
        val client = sent.getValue("context").jsonObject.getValue("client").jsonObject
        assertEquals("de", client.getValue("hl").jsonPrimitive.content)
        assertEquals("DE", client.getValue("gl").jsonPrimitive.content)
    }

    @Test fun `the same words are asked once, unless there was no answer`() = runBlocking {
        var asked = 0
        var online = false
        val search = YouTubeSearch(context, Dispatchers.Unconfined) { asked++; if (online) answer else throw IOException("HTTP 403") }
        assertNull(search.find("stars"))
        online = true
        assertEquals(2, search.find("stars")!!.size)
        assertEquals(2, search.find(" stars ")!!.size)
        assertEquals(2, asked)
        val broken = YouTubeSearch(context, Dispatchers.Unconfined) { "<html>Sorry…</html>" }
        assertNull("a page instead of an answer", broken.find("stars"))
    }

    @Test fun `players are the apps that claim YouTube's links, not browsers`() = runBlocking {
        val packages = shadowOf(context.packageManager)
        fun install(name: String, host: String?) {
            val component = ComponentName(name, "$name.Main")
            packages.addOrUpdateActivity(ActivityInfo().apply {
                packageName = name
                this.name = component.className
                exported = true
                applicationInfo = android.content.pm.ApplicationInfo().also { it.packageName = name }
            })
            packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
                host?.let { addDataAuthority(it, null) }
            })
        }
        install("io.gh.reisxd.tizentube.cobalt", "www.youtube.com")
        install("org.browser", null)
        assertEquals(setOf("io.gh.reisxd.tizentube.cobalt"), YouTubeSearch(context).players())
    }

    @Test fun `names match from their beginning first, whatever their accents and spaces`() {
        fun rank(typed: String, name: String) = SearchTerm(typed).rank(name)
        assertEquals(3, rank("you", "YouTube"))
        assertEquals(3, rank("smart tube", "SmartTube"))
        assertEquals(3, rank("smarttube", "Smart Tube"))
        assertEquals(2, rank("video", "Prime Video"))
        assertEquals(1, rank("tube", "YouTube"))
        assertEquals(3, rank("pokemon", "Pokémon TV"))
        assertEquals(3, rank("disney", "Disney+"))
        assertEquals(0, rank("kodi", "Plex"))
        assertTrue(SearchTerm("  ").isEmpty)
        assertEquals(0, rank(" ", "Plex"))
    }
}
