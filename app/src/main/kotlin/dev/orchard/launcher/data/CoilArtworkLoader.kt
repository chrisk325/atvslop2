package dev.orchard.launcher.data

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import dev.orchard.launcher.design.Blur
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.design.toGpu
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.ArtworkLoader
import dev.orchard.launcher.model.KnownLogo
import dev.orchard.launcher.model.SceneArt
import dev.orchard.launcher.model.Wallpaper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/** Loads artwork with Coil, then cuts it to size and moves it to graphics memory itself, so drawing it is one plain quad. */
class CoilArtworkLoader(
    private val context: Context,
    private val work: CoroutineDispatcher = Quiet,
) : ArtworkLoader {
    private val scope = CoroutineScope(SupervisorJob() + work)

    private val coil: ImageLoader by lazy {
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { client() })) }
            .memoryCache(null)
            .diskCache { DiskCache.Builder().directory(File(context.cacheDir, "artwork").toOkioPath()).maxSizeBytes(DISK_BYTES).build() }
            .decoderCoroutineContext(work)
            .build()
    }

    private val budget = if (context.getSystemService(ActivityManager::class.java).isLowRamDevice) THUMBNAIL_BYTES / 2 else THUMBNAIL_BYTES
    private val thumbnails = object : LruCache<String, ImageBitmap>(budget) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val scenes = LruCache<String, SceneArt>(SCENES)
    private val logos = LruCache<String, Logo>(LOGOS)
    private val stored = LogoStore(context)

    /** The chosen wallpaper as it is behind the Dock, and one more for trying out another blur in Settings. */
    private val soft = LruCache<String, SceneArt>(2)

    /** Work under way, shared by everyone who asks for the same thing. */
    private class Flight(val result: Deferred<Any?>) {
        var waiting = 0
    }

    private val flights = HashMap<String, Flight>()
    private val failures = HashMap<String, Long>()

    init {
        context.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                when {
                    level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> trim(budget / 6, 1)
                    // An app is in front (or memory is short); keep what the first screen needs on return.
                    level >= @Suppress("DEPRECATION") ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> trim(budget / 2, 2)
                }
            }

            override fun onConfigurationChanged(newConfig: Configuration) {}

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        })
    }

    private fun trim(bytes: Int, sceneCount: Int) {
        thumbnails.trimToSize(bytes)
        scenes.trimToSize(sceneCount)
        logos.trimToSize(sceneCount)
        soft.trimToSize(1)
    }

    override fun cachedThumbnail(uri: String, width: Int, height: Int): ImageBitmap? = thumbnails[thumbnailKey(uri, width, height)]

    override suspend fun thumbnail(uri: String, width: Int, height: Int): ImageBitmap? {
        val key = thumbnailKey(uri, width, height)
        return thumbnails[key] ?: shared(key) {
            thumbnails[key] ?: decode(uri, width, height)?.let { source ->
                crop(source, width, height, focusY(source, width, height)).toGpu().also { thumbnails.put(key, it) }
            }
        }
    }

    override fun cachedCard(uri: String, width: Int, height: Int, corner: Int, shaded: Boolean): ImageBitmap? = thumbnails[cardKey(uri, width, height, corner, shaded)]

    override suspend fun card(uri: String, width: Int, height: Int, corner: Int, shaded: Boolean): ImageBitmap? {
        val key = cardKey(uri, width, height, corner, shaded)
        return thumbnails[key] ?: shared(key) {
            thumbnails[key] ?: decode(uri, width, height)?.let { source ->
                CardPainter.finish(crop(source, width, height, focusY(source, width, height)), corner.toFloat(), shaded).toGpu().also { thumbnails.put(key, it) }
            }
        }
    }

    override suspend fun scene(uri: String): SceneArt? = scenes[uri] ?: shared("scene:$uri") {
        scenes[uri] ?: (sharper(uri)?.let { decode(it, SCENE_WIDTH, SCENE_HEIGHT) } ?: decode(uri, SCENE_WIDTH, SCENE_HEIGHT))?.let { source ->
            // Small sources stay small: the GPU scales them up just as well, and they are blurred less by one pass than by two.
            val width = minOf(SCENE_WIDTH, source.width, source.height * 16 / 9).coerceAtLeast(16)
            val height = width * 9 / 16
            remember(uri, crop(source, width, height, focusY(source, width, height)))
        }
    }

    override suspend fun appScene(app: AppInfo): SceneArt {
        val accent = app.art.accent.toArgb()
        // The colours are part of the key: an app update can bring a new icon.
        val key = "app:${app.id}:$accent"
        return scenes[key] ?: shared<SceneArt>("scene:$key") {
            scenes[key] ?: remember(key, Backdrop.paint(accent, app.art.accentDeep.toArgb(), app.id.hashCode()))
        } ?: plain
    }

    override suspend fun wallpaper(id: String): SceneArt {
        val picture = Picture.all.firstOrNull { it.wallpaper.id == id } ?: Picture.all.first()
        val key = "wallpaper:${picture.wallpaper.id}"
        return scenes[key] ?: shared<SceneArt>("scene:$key") {
            scenes[key] ?: BitmapFactory.decodeResource(context.resources, picture.resource, BitmapFactory.Options().apply { inScaled = false })?.let { remember(key, it) }
        } ?: plain
    }

    override val wallpapers: List<Wallpaper> = Picture.all.map { it.wallpaper }

    override suspend fun softWallpaper(id: String, blur: Int): SceneArt {
        val key = "soft:$blur:$id"
        soft[key]?.let { return it }
        val sharp = wallpaper(id)
        return shared<SceneArt>(key) {
            soft[key] ?: Blur.backdrop(sharp.sharp.asAndroidBitmap(), blur).toGpu().let { picture ->
                val light = if (blur >= Blur.LIGHT) picture else Blur.backdrop(sharp.sharp.asAndroidBitmap(), Blur.LIGHT).toGpu()
                SceneArt(key, picture, sharp.blurred, sharp.accent, behindApps = if (blur == 0) picture else sharp.blurred, light = light)
            }.also { soft.put(key, it) }
        } ?: sharp
    }

    override suspend fun logo(app: AppInfo): ImageBitmap? {
        cachedLogo(app)?.let { return it.image }
        val image = shared("logo:${app.id}") {
            stored.logo(app.id) { if (LogoPainter.belongsOnLight(app.art.tile.asAndroidBitmap())) null else artOf(app)?.let(LogoPainter::lift) }?.toGpu()
        }
        logos.put(app.id, Logo(app.art.tile, image))
        return image
    }

    // An app update can bring a new logo, and always a new tile.
    override fun cachedLogo(app: AppInfo): KnownLogo? = logos[app.id]?.takeIf { it.tile === app.art.tile }?.known

    private fun artOf(app: AppInfo): Drawable? {
        val packages = context.packageManager
        val activity = runCatching { packages.getActivityInfo(ComponentName.unflattenFromString(app.id) ?: return null, 0) }.getOrNull() ?: return null
        val resources = runCatching { packages.getResourcesForApplication(activity.applicationInfo) }.getOrNull() ?: return null
        val banner = if (activity.banner != 0) activity.banner else activity.applicationInfo.banner
        return listOf(banner, activity.iconResource).filter { it != 0 }
            .firstNotNullOfOrNull { runCatching { resources.getDrawableForDensity(it, DisplayMetrics.DENSITY_XXXHIGH, null) }.getOrNull() }
    }

    /** Takes ownership of [sharp]. */
    private fun remember(key: String, sharp: Bitmap): SceneArt {
        val blurred = Blur.bake(sharp)
        val (accent, _) = TileBaker.accents(blurred)
        sharp.setHasAlpha(false)
        return SceneArt(key, sharp.toGpu(), blurred.toGpu(), Color(accent)).also { scenes.put(key, it) }
    }

    /** Stands in when memory runs out halfway through painting. */
    private val plain: SceneArt by lazy {
        val dark = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1C1C1F.toInt()) }
        SceneArt("plain", dark.toGpu(), Blur.bake(dark).toGpu(), Color(0xFF3A3A3C))
    }

    /** At least [width] x [height] unless the source is smaller. Null when it cannot be loaded. */
    private suspend fun decode(uri: String, width: Int, height: Int): Bitmap? {
        val now = SystemClock.elapsedRealtime()
        synchronized(failures) { failures[uri]?.let { if (now < it) return null else failures -= uri } }
        val request = ImageRequest.Builder(context)
            .data(numbered(uri))
            .size(width, height)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            // Cropped and blurred on the CPU first; [toGpu] uploads the result.
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        return when (val result = coil.execute(request)) {
            is SuccessResult -> result.image.toBitmap()
            is ErrorResult -> {
                Log.i("Orchard", "No artwork at $uri: ${result.throwable}")
                synchronized(failures) {
                    if (failures.size > 200) failures.clear()
                    failures[uri] = now + RETRY_MS
                }
                null
            }
        }
    }

    /** Apps publish android.resource://package/type/name as well as .../id; Coil only knows the latter. */
    private fun numbered(uri: String): String {
        if (!uri.startsWith("android.resource://")) return uri
        val parts = uri.toUri().pathSegments
        val app = uri.toUri().authority ?: return uri
        if (parts.size != 2) return uri
        val id = runCatching { context.packageManager.getResourcesForApplication(app).getIdentifier(parts[1].substringBeforeLast('.'), parts[0], app) }.getOrDefault(0)
        return if (id == 0) uri else "android.resource://$app/$id"
    }

    /**
     * Runs [load] once for all callers asking for [key] at the same time, and cancels it when none of them wants it any
     * longer. Never throws, except for the caller's own cancellation.
     */
    private suspend fun <T : Any> shared(key: String, load: suspend () -> T?): T? {
        val flight = synchronized(flights) {
            flights.getOrPut(key) {
                Flight(scope.async {
                    try {
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.w("Orchard", "Could not load $key", e)
                        null
                    }
                })
            }.also { it.waiting++ }
        }
        try {
            @Suppress("UNCHECKED_CAST")
            return flight.result.await() as T?
        } finally {
            synchronized(flights) {
                if (--flight.waiting == 0) {
                    if (flights[key] === flight) flights -= key
                    flight.result.cancel()
                }
            }
        }
    }

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    /** [image] is null for an app whose icon only works as a whole; that is worth remembering too. */
    private class Logo(val tile: ImageBitmap, val image: ImageBitmap?) {
        val known = KnownLogo(image)
    }

    internal companion object {
        private const val THUMBNAIL_BYTES = 24 * 1024 * 1024
        private const val DISK_BYTES = 60L * 1024 * 1024
        private const val SCENES = 4
        private const val SCENE_WIDTH = 1280
        private const val SCENE_HEIGHT = 720
        private const val RETRY_MS = 20_000L

        /** As many as the Dock holds, and one to come. */
        private const val LOGOS = 9

        private fun cardKey(uri: String, width: Int, height: Int, corner: Int, shaded: Boolean) = "$width/$height/$corner/$shaded/$uri"
        private fun thumbnailKey(uri: String, width: Int, height: Int) = "$width/$height/$uri"

        /** Faces and titles sit in the upper half of a poster; cutting a wide strip from its middle would lose them. */
        private fun focusY(source: Bitmap, width: Int, height: Int) = if (source.height * width > source.width * height * 1.4f) 0.2f else 0.5f

        private val tmdb = Regex("""(//image\.tmdb\.org/t/p/)w\d+/""")
        private val youtube = Regex("""(//i\d?\.ytimg\.com/vi/[^/]+/)(?:default|mqdefault|hqdefault|sddefault|hq720)\.jpg.*""")

        /** Apps publish artwork sized for a card. Where the service has the same picture larger, use that full-screen. */
        fun sharper(uri: String): String? = when {
            tmdb.containsMatchIn(uri) -> uri.replace(tmdb, "$1w1280/")
            youtube.containsMatchIn(uri) -> uri.replace(youtube, "$1maxresdefault.jpg")
            else -> null
        }?.takeIf { it != uri }
    }
}
