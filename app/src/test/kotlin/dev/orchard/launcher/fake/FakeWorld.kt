package dev.orchard.launcher.fake

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.data.CardPainter
import dev.orchard.launcher.data.LogoPainter
import dev.orchard.launcher.data.Picture
import dev.orchard.launcher.design.Blur
import dev.orchard.launcher.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.robolectric.RuntimeEnvironment
import kotlin.math.cos
import kotlin.math.sin

/** A living room's worth of apps and shows, driving the real UI through [LauncherServices]. */
class FakeWorld(settings: LauncherSettings = LauncherSettings(look = Look.Classic, onboardingDone = true, screensaverMinutes = 0)) {
    val apps = FakeApps()
    val shelf = FakeShelf()
    val layout = FakeLayout()
    val settings = FakeSettings(settings)
    val artwork = FakeArtwork()
    val recents = FakeRecents()
    val nowPlaying = FakeNowPlaying()
    val system = FakeSystem()
    val weather = FakeWeather()
    val optimizer = FakeOptimizer()
    val videos = FakeVideos()
    val services = LauncherServices(apps, shelf, layout, this.settings, artwork, recents, nowPlaying, system, weather, optimizer, videos)

    companion object {
        const val NUVIO = "com.nuvio.tv"
        const val YOUTUBE = "com.google.android.youtube.tv"

        val catalogue: List<AppInfo> by lazy {
            listOf(
                app(NUVIO, "Nuvio", FakeArt.wordmark(0xFF1D2B64, 0xFF0B1026, "nuvio", 0xFFEAF0FF, 92f)),
                app(YOUTUBE, "YouTube", FakeArt.tile(0xFFFFFFFF, 0xFFE9E9EC) { w, h -> play(w, h) }),
                app("com.netflix.ninja", "Netflix", FakeArt.wordmark(0xFF1A1A1A, 0xFF000000, "NETFLIX", 0xFFE50914, 70f, 900)),
                app("com.amazon.amazonvideo.livingroom", "Prime Video", FakeArt.wordmark(0xFF1A98FF, 0xFF0F5FC4, "prime video", size = 60f)),
                app("com.spotify.tv.android", "Spotify", FakeArt.wordmark(0xFF1ED760, 0xFF12984A, "Spotify", 0xFF0B1A10, 76f)),
                app("com.disney.disneyplus", "Disney+", FakeArt.wordmark(0xFF0E3E6B, 0xFF071A33, "Disney+", size = 78f)),
                app("com.plexapp.android", "Plex", FakeArt.wordmark(0xFF2B2F33, 0xFF141618, "plex", 0xFFE5A00D, 96f)),
                app("org.xbmc.kodi", "Kodi", FakeArt.wordmark(0xFF2FB4E9, 0xFF14759E, "Kodi", size = 88f)),
                app("tv.twitch.android.app", "Twitch", FakeArt.wordmark(0xFF9146FF, 0xFF5B1FC2, "twitch", size = 84f)),
                app("com.google.android.apps.photos", "Photos", FakeArt.tile(0xFFFFFFFF, 0xFFEDEDF0) { w, h -> petals(w, h) }),
                app("org.videolan.vlc", "VLC", FakeArt.wordmark(0xFFFF9A2B, 0xFFE0620D, "VLC", size = 96f)),
                app("com.wbd.stream", "Max", FakeArt.wordmark(0xFF1330F5, 0xFF0A1580, "max", size = 104f)),
                app("com.apple.atve.androidtv.appletv", "TV", FakeArt.wordmark(0xFF2C2C2E, 0xFF0B0B0C, "tv", size = 112f)),
                app("com.crunchyroll.crunchyroid", "Crunchyroll", FakeArt.wordmark(0xFFFF7A1A, 0xFFE05300, "crunchyroll", size = 56f)),
                app("com.esaba.downloader", "Downloader", FakeArt.wordmark(0xFFFF8A3D, 0xFFC94700, "Downloader", size = 56f)),
                app("com.lonelycatgames.xplore", "Files", FakeArt.wordmark(0xFF5AC8FA, 0xFF1C7EC2, "Files", size = 88f)),
                app("com.valvesoftware.steamlink", "Steam Link", FakeArt.wordmark(0xFF1B4B72, 0xFF0B1B2B, "STEAM LINK", size = 52f)),
                app("com.nvidia.geforcenow", "GeForce NOW", FakeArt.wordmark(0xFF7DC41A, 0xFF3F6E05, "GeForce NOW", size = 50f)),
                app("com.weather.tv", "Weather", FakeArt.tile(0xFF4AA8FF, 0xFF1B62D1) { w, h -> sun(w, h) }),
                app("com.pocketcasts.tv", "Podcasts", FakeArt.wordmark(0xFFC86DD7, 0xFF7A2BC2, "Podcasts", size = 66f)),
                app("com.retroarch", "RetroArch", FakeArt.wordmark(0xFF3A3A3F, 0xFF161618, "RetroArch", size = 60f)),
                AppInfo(BuiltIn.Settings, "dev.orchard.launcher", "Settings", FakeArt.tile(0xFFB9B9BF, 0xFF6E6E75) { w, h -> gear(w, h) }, removable = false),
            )
        }

        private fun app(pkg: String, label: String, art: TileArt) = AppInfo("$pkg/.Main", pkg, label, art, removable = true)
        fun id(pkg: String) = "$pkg/.Main"

        private fun Canvas.play(w: Float, h: Float) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF0033.toInt() }
            drawRoundRect(RectF(w * 0.31f, h * 0.29f, w * 0.69f, h * 0.71f), 30f, 30f, p)
            p.color = -1
            drawPath(Path().apply { moveTo(w * 0.46f, h * 0.40f); lineTo(w * 0.565f, h * 0.5f); lineTo(w * 0.46f, h * 0.60f); close() }, p)
        }

        private fun Canvas.petals(w: Float, h: Float) {
            val colors = longArrayOf(0xFFEA4335, 0xFFFBBC04, 0xFF34A853, 0xFF4285F4)
            for (i in 0 until 4) {
                save(); rotate(90f * i, w / 2, h / 2)
                drawArc(RectF(w / 2 - 58, h / 2 - 66, w / 2 + 4, h / 2), 180f, 180f, true, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors[i].toInt() })
                restore()
            }
        }

        private fun Canvas.sun(w: Float, h: Float) {
            drawCircle(w * 0.44f, h * 0.44f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD60A.toInt() })
            val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, h * 0.45f, 0f, h * 0.75f, -1, 0xFFD6E8FF.toInt(), Shader.TileMode.CLAMP) }
            drawRoundRect(RectF(w * 0.36f, h * 0.53f, w * 0.70f, h * 0.72f), 26f, 26f, white)
            drawCircle(w * 0.53f, h * 0.53f, 36f, white)
        }

        fun Canvas.gear(w: Float, h: Float) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2C2C30.toInt() }
            for (i in 0 until 12) {
                save(); rotate(30f * i, w / 2, h / 2)
                drawRoundRect(RectF(w / 2 - 9, h / 2 - 78, w / 2 + 9, h / 2 - 50), 5f, 5f, p); restore()
            }
            p.style = Paint.Style.STROKE; p.strokeWidth = 15f
            drawCircle(w / 2, h / 2, 54f, p)
            p.strokeWidth = 10f
            for (i in 0 until 3) {
                val a = Math.toRadians(120.0 * i + 30)
                drawLine(w / 2, h / 2, w / 2 + 48 * cos(a).toFloat(), h / 2 + 48 * sin(a).toFloat(), p)
            }
        }
    }
}

class FakeApps : AppSource { override val apps = MutableStateFlow<List<AppInfo>?>(FakeWorld.catalogue) }

class FakeSettings(initial: LauncherSettings) : SettingsStore {
    override val settings = MutableStateFlow(initial)
    override fun update(transform: (LauncherSettings) -> LauncherSettings) { settings.value = transform(settings.value) }
}

class FakeLayout : LayoutStore {
    private fun initial(): HomeLayout {
        val ids = FakeWorld.catalogue.map { it.id }
        val games = listOf("com.valvesoftware.steamlink", "com.nvidia.geforcenow", "com.retroarch").map { FakeWorld.id(it) }
        val rest = ids.drop(5) - games.toSet()
        return HomeLayout(ids.take(5), rest.take(7).map { GridNode.App(it) } + GridNode.Folder("games", "Games", games) + rest.drop(7).map { GridNode.App(it) })
    }
    override val layout = MutableStateFlow<HomeLayout?>(initial())
    override fun update(transform: (HomeLayout) -> HomeLayout) { layout.value = transform(layout.value!!) }
    override fun reset() { layout.value = initial() }
}

class FakeShelf : ShelfSource {
    private fun ep(id: String, pkg: String, title: String, sub: String, progress: Float?, left: String?, meta: String, about: String) =
        ShelfItem(id, pkg, title, sub, about, meta, "art:$id", ShelfAspect.Wide, progress, left, intentUri = "demo://$id")

    private val nuvio = ShelfContent(FakeWorld.NUVIO, listOf(
        ShelfRow("cw", "Continue Watching", ShelfRowKind.ContinueWatching, listOf(
            ep("northlight", FakeWorld.NUVIO, "Northlight", "S2 E4 · The Crossing", 0.62f, "18 min left", "Drama · 2025 · 48 min", "With the pass closing behind them, Ines has one night to bring the survey team across the ice."),
            ep("saltwater", FakeWorld.NUVIO, "Saltwater", "S1 E7 · Low Tide", 0.28f, "35 min left", "Mystery · 2024 · 51 min", "A name on a harbour ledger leads Tomas back to the island he swore he would never see again."),
            ep("redmesa", FakeWorld.NUVIO, "Red Mesa", "2023", 0.41f, "1 h 12 min left", "Adventure · 2023 · 2 h 4 min", "Two rival geologists get one shot at a canyon that is not on any map."),
            ep("aurora", FakeWorld.NUVIO, "The Long Aurora", "S3 E1 · Solstice", 0.08f, "44 min left", "Sci-Fi · 2025 · 47 min", "The sky has not gone dark for ninety days, and Station Nine has stopped answering."),
            ep("neon", FakeWorld.NUVIO, "Neon Harbor", "S1 E3 · Signal", 0.85f, "7 min left", "Thriller · 2024 · 44 min", "A dropped call, a missing courier, and forty blocks of rain between them."),
        )),
        ShelfRow("trend", "Trending on Nuvio", ShelfRowKind.Channel, listOf(
            ep("dunes", FakeWorld.NUVIO, "A Map of Dunes", "2025", null, null, "Drama · 2025 · 1 h 58 min", "A cartographer's daughter finishes the journey he could not."),
            ep("glacier", FakeWorld.NUVIO, "Under the Glacier", "2024", null, null, "Documentary · 2024 · 1 h 32 min", "Three winters beneath the ice with the people who listen to it move."),
            ep("lanterns", FakeWorld.NUVIO, "Paper Lanterns", "2023", null, null, "Romance · 2023 · 1 h 47 min", "Every summer the river carries a letter to the same address."),
            ep("orbit", FakeWorld.NUVIO, "Low Orbit", "2025", null, null, "Sci-Fi · 2025 · 2 h 11 min", "The last maintenance crew above Earth picks up a second heartbeat."),
            ep("orchardfilm", FakeWorld.NUVIO, "The Orchard", "2022", null, null, "Family · 2022 · 1 h 41 min", "Four siblings, one harvest, and a will nobody expected."),
        )),
    ))
    private val youtube = ShelfContent(FakeWorld.YOUTUBE, listOf(
        ShelfRow("rec", "Recommended", ShelfRowKind.Channel, listOf(
            ep("yt-peaks", FakeWorld.YOUTUBE, "Crossing the Alps by Night Train", "Slow Rails · 1.2M views", null, null, "42 min", "Ten hours, four countries, one window seat."),
            ep("yt-kitchen", FakeWorld.YOUTUBE, "The Perfect Weeknight Ramen", "Broth Lab · 3.4M views", null, null, "16 min", "A deep bowl in under forty minutes."),
            ep("yt-synth", FakeWorld.YOUTUBE, "Ambient Mix for Late Work", "Tidewave · 890K views", null, null, "2 h 3 min", "Analog pads and rain."),
            ep("yt-space", FakeWorld.YOUTUBE, "Why Saturn Is Losing Its Rings", "Orbit Notes · 5.1M views", null, null, "21 min", "The rings are younger than the dinosaurs."),
            ep("yt-bike", FakeWorld.YOUTUBE, "Bikepacking the Atlas", "Two Wheels · 410K views", null, null, "33 min", "Eleven days across the high passes."),
        )),
    ))
    private val prime = ShelfContent("com.amazon.amazonvideo.livingroom", listOf(
        ShelfRow("cw", "Continue Watching", ShelfRowKind.ContinueWatching, listOf(
            ep("pv-coast", "com.amazon.amazonvideo.livingroom", "Coastline", "S1 E2 · Undertow", 0.5f, "26 min left", "Crime · 2024 · 52 min", "The tide brings back more than driftwood."),
            ep("pv-kings", "com.amazon.amazonvideo.livingroom", "Kings of the Pass", "S2 E9 · Snowline", 0.15f, "49 min left", "Adventure · 2025 · 58 min", "The caravan splits, and so do the brothers."),
        )),
    ))
    override val shelves = MutableStateFlow(listOf(nuvio, youtube, prime).associateBy { it.packageName })
    override val hasAccess = MutableStateFlow(true)
    override val smartTube = MutableStateFlow(SmartTubeState.Missing)
    override fun refresh() {}
    override fun dismiss(item: ShelfItem) {
        shelves.value = shelves.value.mapValues { (_, c) -> c.copy(rows = c.rows.map { r -> r.copy(items = r.items.filter { it.id != item.id }) }.filter { it.items.isNotEmpty() }) }
    }
}

class FakeArtwork : ArtworkLoader {
    private val thumbs = HashMap<String, ImageBitmap>()
    private val scenes = HashMap<String, SceneArt>()
    private val logos = HashMap<String, ImageBitmap?>()

    /** What a slow network costs each picture, in ms. */
    var latency = 0L

    override suspend fun thumbnail(uri: String, width: Int, height: Int): ImageBitmap {
        delay(latency)
        return thumbs.getOrPut("$uri/$width/$height") { FakeArt.crop(FakeArt.scene(uri), width, height).asImageBitmap() }
    }
    override fun cachedThumbnail(uri: String, width: Int, height: Int): ImageBitmap? = thumbs["$uri/$width/$height"]
    override suspend fun card(uri: String, width: Int, height: Int, corner: Int, shaded: Boolean): ImageBitmap {
        delay(latency)
        return thumbs.getOrPut("card:$uri/$width/$height/$shaded") { CardPainter.finish(FakeArt.crop(FakeArt.scene(uri), width, height), corner.toFloat(), shaded).asImageBitmap() }
    }
    override fun cachedCard(uri: String, width: Int, height: Int, corner: Int, shaded: Boolean): ImageBitmap? = thumbs["card:$uri/$width/$height/$shaded"]
    override suspend fun scene(uri: String): SceneArt {
        delay(latency)
        return scenes.getOrPut(uri) { make(uri, FakeArt.scene(uri)) }
    }
    override suspend fun appScene(app: AppInfo): SceneArt = scenes.getOrPut(app.id) {
        val bmp = android.graphics.Bitmap.createBitmap(1280, 720, android.graphics.Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawRect(0f, 0f, 1280f, 720f, Paint().apply { shader = LinearGradient(0f, 0f, 1280f, 720f, app.art.accent.toArgb(), app.art.accentDeep.toArgb(), Shader.TileMode.CLAMP) })
        make(app.id, bmp)
    }
    override suspend fun wallpaper(id: String): SceneArt = scenes.getOrPut("wp:$id") {
        val picture = Picture.all.firstOrNull { it.wallpaper.id == id } ?: Picture.all.first()
        make("wp:$id", BitmapFactory.decodeResource(RuntimeEnvironment.getApplication().resources, picture.resource, BitmapFactory.Options().apply { inScaled = false }))
    }
    override suspend fun softWallpaper(id: String, blur: Int): SceneArt {
        val sharp = wallpaper(id)
        val key = "soft:$blur:$id"
        return scenes.getOrPut(key) {
            val picture = Blur.backdrop(sharp.sharp.asAndroidBitmap(), blur).asImageBitmap()
            val light = if (blur >= Blur.LIGHT) picture else Blur.backdrop(sharp.sharp.asAndroidBitmap(), Blur.LIGHT).asImageBitmap()
            SceneArt(key, picture, sharp.blurred, sharp.accent, behindApps = if (blur == 0) picture else sharp.blurred, light = light)
        }
    }
    override suspend fun logo(app: AppInfo): ImageBitmap? = logos.getOrPut(app.id) {
        FakeArt.banner(app.art.tile)?.takeUnless { LogoPainter.belongsOnLight(app.art.tile.asAndroidBitmap()) }?.let { LogoPainter.lift(BitmapDrawable(Resources.getSystem(), it))?.asImageBitmap() }
    }
    override fun cachedLogo(app: AppInfo) = if (app.id in logos) KnownLogo(logos[app.id]) else null
    override val wallpapers = Picture.all.map { it.wallpaper }
    private fun make(key: String, bmp: android.graphics.Bitmap) = SceneArt(key, bmp.asImageBitmap(), Blur.bake(bmp).asImageBitmap(), Color(0xFF5E7CE2))
}

class FakeRecents : RecentsSource {
    override val recents = MutableStateFlow(FakeWorld.catalogue.take(7).mapIndexed { i, a -> RecentApp(a.id, 1_000L - i) })
    override fun record(appId: String) { recents.value = listOf(RecentApp(appId, System.nanoTime())) + recents.value.filter { it.appId != appId } }
    override fun recordPackage(packageName: String) {}
    override fun close(appId: String) { recents.value = recents.value.filter { it.appId != appId } }
    override fun closeAll() { recents.value = emptyList() }
}

class FakeNowPlaying : NowPlayingSource {
    override val nowPlaying = MutableStateFlow<NowPlaying?>(null)
    override val hasAccess = true
    override fun playPause() { nowPlaying.value = nowPlaying.value?.let { it.copy(isPlaying = !it.isPlaying) } }
    override fun next() {}
    override fun previous() {}
}

/** Records what the UI asked the system to do. */
class FakeSystem : SystemActions {
    val log = mutableListOf<String>()
    var default = false
    var network = NetworkState.Wifi
    private fun did(what: String): Boolean { log += what; return true }
    override fun launchApp(app: AppInfo) = did("launch:${app.packageName}")
    override fun openShelfItem(item: ShelfItem, app: AppInfo?) = did("title:${item.id}")
    override fun appDetails(packageName: String) { did("details:$packageName") }
    override fun uninstall(packageName: String) { did("uninstall:$packageName") }
    override fun openStore(packageName: String) = did("store:$packageName")
    override fun searchStore(words: String) = did("find:$words")
    override fun isDefaultLauncher() = default
    override fun requestDefaultLauncher() = did("default")
    override fun isHomeServiceEnabled() = false
    override fun openAccessibilitySettings() = did("accessibility")
    override fun requestTvListingsPermission() { did("listings") }
    override fun openNotificationAccessSettings() = did("notifications")
    override fun openSystemSettings() = did("settings")
    override fun openWifiSettings() = did("wifi")
    override fun openBluetoothSettings() = did("bluetooth")
    override fun openSoundSettings() = did("sound")
    override fun openDisplaySettings() = did("display")
    override fun startAssistant() = did("assistant")
    override fun sleep() = did("sleep")
    override fun openPowerMenu() = did("power")
    override fun memory() = 1740 to 2914
    override val sound = MutableStateFlow(SoundState(0.4f))
    override val bluetooth = MutableStateFlow(BluetoothState())
    override fun refresh() {}
    override fun changeVolume(step: Int): Float? {
        sound.value = sound.value.copy(level = sound.value.level?.let { (it + step * 0.1f).coerceIn(0f, 1f) })
        return sound.value.level
    }
    override fun freeMemory(): Int { did("free"); return 312 }
    override fun networkState() = network
    override fun deviceName() = "Living Room"
    override fun playSound(sound: UiSound) { log += "sound:$sound" }
}

class FakeWeather : WeatherSource {
    override val weather = MutableStateFlow<Weather?>(null)
    var cities: List<Place>? = listOf(Place("Springfield", "Illinois, United States", 39.8, -89.64), Place("Springfield", "Oregon, United States", 44.05, -123.02))
    override fun refresh() {}
    override suspend fun search(name: String) = cities?.filter { it.name.startsWith(name) }
}

class FakeOptimizer : Optimizer {
    override val state = MutableStateFlow(OptimizerState.Optimized)
    override var offered = false
    var started = 0
    override fun markOffered() { offered = true }
    override fun start() { started++; state.value = OptimizerState.Working }
    override fun resumed() {}
}

/** Knows a few videos, and who plays them. */
class FakeVideos : VideoSearch {
    val asked = mutableListOf<String>()
    var found: List<FoundVideo>? = (1..9).map { FoundVideo("video-${it}xxxx", "How Volcanoes Work, Part $it", "Deep Field", "${it}2K views", "$it years ago", "1$it:0$it") }
    var playing = setOf("com.google.android.youtube.tv")
    override suspend fun find(query: String): List<FoundVideo>? { asked += query; return found }
    override suspend fun players() = playing
}
