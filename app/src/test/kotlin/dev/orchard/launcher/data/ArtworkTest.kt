package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.orchard.launcher.model.BlurAmount
import dev.orchard.launcher.design.Hardware
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.TileArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.math.abs
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
class ArtworkTest {
    private val context = RuntimeEnvironment.getApplication()
    private val loader by lazy { CoilArtworkLoader(context) }
    private val asked = CopyOnWriteArrayList<String>()
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val base = "http://127.0.0.1:${server.localPort}"

    @Before fun serve() {
        Hardware.disabled = true
        warmUpGraphics()
        thread(isDaemon = true) {
            while (true) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use {
                        val path = it.getInputStream().bufferedReader().readLine().split(' ')[1]
                        asked += path
                        val name = path.substringAfterLast('/')
                        if (name.startsWith("slow")) Thread.sleep(400)
                        val size = Regex("""(\d+)x(\d+)""").find(name)
                        val body = if (size == null) null else jpeg(size.groupValues[1].toInt(), size.groupValues[2].toInt())
                        val head = "HTTP/1.1 ${if (body == null) "404 Not Found" else "200 OK"}\r\nContent-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n"
                        // The client may have hung up on purpose.
                        runCatching { it.getOutputStream().write(head.toByteArray() + (body ?: ByteArray(0))) }
                    }
                }
            }
        }
    }

    @After fun hangUp() = server.close()

    /** Red top third, green middle, blue bottom. */
    private fun jpeg(w: Int, h: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        listOf(Color.RED, Color.GREEN, Color.BLUE).forEachIndexed { i, color ->
            canvas.drawRect(0f, h * i / 3f, w.toFloat(), h * (i + 1) / 3f, android.graphics.Paint().apply { this.color = color })
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
    }

    private fun ImageBitmap.isAt(x: Float, y: Float): Int = asAndroidBitmap().getPixel((x * (width - 1)).toInt(), (y * (height - 1)).toInt())
    private fun assertMostly(color: Int, actual: Int) = assertTrue(
        "expected ${Integer.toHexString(color)}, was ${Integer.toHexString(actual)}",
        listOf(16, 8, 0).all { kotlin.math.abs((color shr it and 0xFF) - (actual shr it and 0xFF)) < 40 },
    )

    @Test fun `thumbnails have the exact size and are cropped, not squeezed`() = runBlocking<Unit> {
        val wide = loader.thumbnail("$base/1600x900.jpg", 400, 225)!!
        assertEquals(400 to 225, wide.width to wide.height)
        assertMostly(Color.RED, wide.isAt(0.5f, 0.1f))
        assertMostly(Color.BLUE, wide.isAt(0.5f, 0.9f))
        assertSame(wide, loader.cachedThumbnail("$base/1600x900.jpg", 400, 225))
        assertSame(wide, loader.thumbnail("$base/1600x900.jpg", 400, 225))
        assertEquals(1, asked.size)

        val poster = loader.thumbnail("$base/600x900.jpg", 400, 225)!!
        assertEquals(400 to 225, poster.width to poster.height)
        assertMostly(Color.RED, poster.isAt(0.5f, 0.05f))
        assertMostly(Color.GREEN, poster.isAt(0.5f, 0.95f))

        val tiny = loader.thumbnail("$base/64x64.jpg", 300, 300)!!
        assertEquals(300 to 300, tiny.width to tiny.height)
    }

    @Test fun `scenes are 16 by 9, at most 720p, and come blurred`() = runBlocking<Unit> {
        val scene = loader.scene("$base/1920x1080.jpg")!!
        assertEquals(1280 to 720, scene.sharp.width to scene.sharp.height)
        assertEquals(240 to 135, scene.blurred.width to scene.blurred.height)
        assertSame(scene, loader.scene("$base/1920x1080.jpg"))
        // YouTube's 4:3 stills: cutting 16:9 out of the middle removes the black bars.
        val still = loader.scene("$base/480x360.jpg")!!
        assertEquals(480 to 270, still.sharp.width to still.sharp.height)
        (1..5).forEach { loader.scene("$base/$it/320x180.jpg") }
        assertTrue("old scenes are let go", scene !== loader.scene("$base/1920x1080.jpg"))
    }

    @Test fun `callers asking at the same time share one request`() = runBlocking<Unit> {
        val all = (1..6).map { async(Dispatchers.Default) { loader.thumbnail("$base/slow-320x180.jpg", 160, 90) } }.awaitAll()
        assertEquals(1, asked.size)
        all.forEach { assertSame(all.first(), it) }
    }

    @Test fun `one caller leaving does not fail the others, and leaving entirely is clean`() = runBlocking<Unit> {
        val url = "$base/slow-321x181.jpg"
        val leaving = launch(Dispatchers.Default) { loader.thumbnail(url, 160, 90) }
        val staying = async(Dispatchers.Default) { loader.thumbnail(url, 160, 90) }
        delay(100)
        leaving.cancelAndJoin()
        assertNotNull(staying.await())

        val gone = launch(Dispatchers.Default) { loader.thumbnail("$base/slow-322x182.jpg", 160, 90) }
        delay(100)
        gone.cancelAndJoin()
        assertNotNull(loader.thumbnail("$base/slow-322x182.jpg", 160, 90))
    }

    @Test fun `failures are null, quiet and not hammered`() = runBlocking<Unit> {
        repeat(3) { assertNull(loader.thumbnail("$base/missing.jpg", 160, 90)) }
        assertNull(loader.scene("$base/missing.jpg"))
        assertEquals(1, asked.size)
        for (uri in listOf("", "not a uri", "content://nobody/1", "android.resource://no.such.app/drawable/x", "http://127.0.0.1:1/x.jpg", "nuvio://odd")) {
            assertNull(uri, loader.thumbnail(uri, 160, 90))
        }
    }

    @Test fun `resources of an installed app load`() = runBlocking<Unit> {
        val art = loader.thumbnail("android.resource://${context.packageName}/drawable/wallpaper_dusk", 320, 180)
        assertEquals(320, art!!.width)
    }

    @Test fun `wallpapers and app backdrops are always there`() = runBlocking<Unit> {
        assertEquals("the first ones never move: they stand in on first run and in the screensaver", listOf("dusk", "ocean", "aurora", "dunes", "bloom", "graphite"), loader.wallpapers.take(6).map { it.id })
        assertEquals(37, loader.wallpapers.distinctBy { it.id }.size)
        for (picture in loader.wallpapers) {
            val scene = loader.wallpaper(picture.id)
            assertEquals("wallpaper:${picture.id}", scene.key)
            assertEquals(picture.id, 16 / 9f, scene.sharp.width / scene.sharp.height.toFloat(), 0.01f)
            assertTrue(picture.id, picture.credit.isNotEmpty())
        }
        val soft = BlurAmount.choices.map { blur ->
            loader.softWallpaper("valley", blur).also {
                assertEquals("soft:$blur:valley", it.key)
                assertSame(it, loader.softWallpaper("valley", blur))
            }
        }
        assertEquals(listOf(1920, 960, 480, 480) + List(7) { 240 }, soft.map { it.sharp.width })
        val detail = soft.map { scene ->
            val small = Bitmap.createScaledBitmap(scene.sharp.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false), 240, 135, true)
            (0 until 135).sumOf { y -> (1 until 240).sumOf { x -> abs(Color.green(small.getPixel(x, y)) - Color.green(small.getPixel(x - 1, y))) } }
        }
        assertEquals("each is softer than the one before: $detail", detail.sortedDescending(), detail)
        val dir = File(System.getProperty("captures.dir") ?: "../captures").apply { mkdirs() }
        assertEquals(1280, loader.wallpaper("ocean").sharp.width)
        assertEquals("wallpaper:dusk", loader.wallpaper("from a newer version").key)

        val apps = FakeWorld.catalogue.take(11)
        val sheet = Bitmap.createBitmap(3 * 640, 4 * 360, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        for ((i, app) in apps.withIndex()) {
            val scene = loader.appScene(app)
            assertSame(scene, loader.appScene(app))
            canvas.drawBitmap(scene.sharp.asAndroidBitmap(), null, android.graphics.Rect(i % 3 * 640, i / 3 * 360, i % 3 * 640 + 640, i / 3 * 360 + 360), null)
            canvas.drawBitmap(app.art.tile.asAndroidBitmap(), null, android.graphics.RectF(i % 3 * 640 + 40f, i / 3 * 360 + 250f, i % 3 * 640 + 140f, i / 3 * 360 + 310f), null)
        }
        File(dir, "app-backdrops.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val scene = loader.appScene(apps[0]).sharp.asAndroidBitmap()
        val t = System.nanoTime()
        Backdrop.paint(0xFF1D2B64.toInt(), 0xFF0B1026.toInt(), 1)
        println("backdrop painted in ${(System.nanoTime() - t) / 1_000_000} ms")
        // Dithered: along a line of the picture, colour changes in many tiny steps instead of a few long bands.
        val steps = (1 until scene.width).count { scene.getPixel(it, 300) != scene.getPixel(it - 1, 300) }
        assertTrue("$steps steps", steps > scene.width / 3)
    }

    @Test fun `grey apps get grey backdrops`() = runBlocking<Unit> {
        val grey = AppInfo("g/.M", "g", "Grey", TileArt(FakeWorld.catalogue[0].art.tile, ComposeColor(0xFF8A8A8E), ComposeColor(0xFF232325)), true)
        val scene = loader.appScene(grey).sharp.asAndroidBitmap()
        for (x in 0 until scene.width step 97) {
            val c = scene.getPixel(x, 200)
            assertTrue(maxOf(Color.red(c), Color.green(c), Color.blue(c)) - minOf(Color.red(c), Color.green(c), Color.blue(c)) < 16)
        }
    }

    @Test fun `known services are asked for their larger picture first`() {
        assertEquals("https://image.tmdb.org/t/p/w1280/a.jpg?v=1", CoilArtworkLoader.sharper("https://image.tmdb.org/t/p/w500/a.jpg?v=1"))
        assertEquals("https://i.ytimg.com/vi/abc/maxresdefault.jpg", CoilArtworkLoader.sharper("https://i.ytimg.com/vi/abc/hqdefault.jpg?sqp=x&rs=y"))
        assertNull(CoilArtworkLoader.sharper("https://image.tmdb.org/t/p/w1280/a.jpg"))
        assertNull(CoilArtworkLoader.sharper("https://example.com/w500/a.jpg"))
    }
}
