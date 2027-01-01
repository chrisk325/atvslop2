package dev.orchard.launcher.ui.settings

import android.graphics.RectF
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.IconGrid
import dev.orchard.launcher.design.LocalGlassTier
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Squircle
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.design.inPrism
import dev.orchard.launcher.design.resolve
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GlassQuality
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.SceneArt
import kotlinx.coroutines.delay

/** Draws [art] in the middle of the space given. */
@Composable
fun ArtView(art: Art, launcher: LauncherState, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (art) {
            is Art.Plate -> PlateView(art.glyph, art.color)
            is Art.App -> launcher.app(art.id)?.let { AppView(it) }
            is Art.Picture -> PictureView(launcher, art.wallpaper, art.blur)
            is Art.Home -> PictureView(launcher, launcher.settings.wallpaper) { HomeMiniature(launcher, art.columns) }
            is Art.Screen -> PictureView(launcher, launcher.settings.wallpaper) {
                if (art.look == Look.Prism) PrismMiniature(launcher) else HomeMiniature(launcher, launcher.settings.columns)
            }
            is Art.Glass -> GlassSample(launcher, art.quality)
            is Art.Remote -> RemoteView(art.button, art.gesture)
            is Art.Command -> CommandView(art.line)
            is Art.Memory -> MemoryView(art.usedMb, art.totalMb)
        }
    }
}

/** A [TileBaker.shadow] under an element of this size. */
fun Modifier.softShadow(corner: Dp, alpha: Float = 0.5f, drop: Dp = 22.dp): Modifier = drawBehind {
    val shadow = TileBaker.shadow(size.width.toInt(), size.height.toInt(), corner.toPx())
    val pad = size.height * TileBaker.SHADOW_PAD
    drawImage(
        shadow,
        dstOffset = IntOffset(-pad.toInt(), (drop.toPx() - pad).toInt()),
        dstSize = IntSize((size.width + pad * 2).toInt(), (size.height + pad * 2).toInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

/** Keeps a picture that never changes as one texture, so fading or scaling it costs a single quad. */
private fun Modifier.still(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }

/** An icon on a coloured tile with continuous corners. */
@Composable
fun PlateView(glyph: Glyph, color: PlateColor, side: Dp = 330.dp) {
    Box(Modifier.softShadow(side * 0.23f)) {
        Spacer(
            Modifier.size(side).still().drawWithCache {
                val shape = Squircle.path(RectF(0f, 0f, size.width, size.height), size.width * 0.23f).asComposePath()
                val rim = size.width * 0.006f
                val edge = Squircle.path(RectF(rim / 2, rim / 2, size.width - rim / 2, size.height - rim / 2), size.width * 0.23f - rim / 2).asComposePath()
                val face = Brush.verticalGradient(listOf(color.top, color.bottom))
                val sheen = Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.30f), Color.Transparent),
                    center = Offset(size.width * 0.3f, -size.height * 0.1f), radius = size.width * 0.9f,
                )
                val light = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.6f), 0.4f to Color.White.copy(alpha = 0.1f), 1f to Color.White.copy(alpha = 0.25f),
                )
                onDrawBehind {
                    drawPath(shape, face)
                    drawPath(shape, sheen)
                    drawPath(edge, light, style = Stroke(rim))
                    val icon = size.width * 0.56f
                    drawGlyph(glyph, Offset((size.width - icon) / 2, (size.height - icon) / 2), icon, Color.White)
                }
            }
        )
    }
}

@Composable
private fun AppView(app: AppInfo) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(30.dp)) {
        val height = 252.dp
        Spacer(Modifier.size(height * Tv.IconAspect, height).softShadow(height * Tv.IconCorner).drawBehind { drawTile(app.art.tile) })
        TvText(app.label, TvType.Headline)
    }
}

/** Loads a built-in wallpaper; null until it is there. */
@Composable
fun rememberWallpaper(launcher: LauncherState, id: String, blur: Int = 0): SceneArt? {
    var scene by remember { mutableStateOf<SceneArt?>(null) }
    LaunchedEffect(id, blur) {
        // Running through the list must not decode every picture passed.
        delay(90)
        scene = with(launcher.services.artwork) { if (blur == 0) wallpaper(id) else softWallpaper(id, blur) }
    }
    return scene
}

private val PictureWidth = 680.dp
private val PictureHeight = PictureWidth * 9f / 16f
private val PictureCorner = 30.dp

/** The TV's screen in miniature: a wallpaper with [content] on it, laid out on this small canvas. */
@Composable
private fun PictureView(launcher: LauncherState, wallpaper: String, blur: Int = 0, content: @Composable BoxScope.(SceneArt) -> Unit = {}) {
    val scene = rememberWallpaper(launcher, wallpaper, blur)
    val shown = remember { Moving(0f) }
    LaunchedEffect(scene != null) { if (scene != null) shown.animateTo(1f, Motion.fade()) }
    Box(Modifier.size(PictureWidth, PictureHeight).softShadow(PictureCorner)) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRoundRect(TvColors.Panel, cornerRadius = CornerRadius(PictureCorner.toPx())) })
        if (scene != null) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value; compositingStrategy = CompositingStrategy.ModulateAlpha }) {
                Spacer(Modifier.fillMaxSize().drawPicture(scene.sharp, PictureCorner))
                content(scene)
            }
        }
    }
}

/** [image] filling the element, with rounded corners and light on its edge, without clipping. */
fun Modifier.drawPicture(image: ImageBitmap, corner: Dp): Modifier = drawWithCache {
    val shader = ImageShader(image)
    val scale = maxOf(size.width / image.width, size.height / image.height)
    shader.setLocalMatrix(android.graphics.Matrix().apply {
        setScale(scale, scale)
        postTranslate((size.width - image.width * scale) / 2, (size.height - image.height * scale) / 2)
    })
    val brush = ShaderBrush(shader)
    val radius = CornerRadius(corner.toPx())
    val line = 2.dp.toPx()
    onDrawBehind {
        drawRoundRect(brush, cornerRadius = radius)
        drawRoundRect(
            Color.White.copy(alpha = 0.22f), Offset(line / 2, line / 2), Size(size.width - line, size.height - line),
            CornerRadius(radius.x - line / 2), Stroke(line),
        )
    }
}

/** The user's own Home Screen as it would look with this many [columns]. */
@Composable
private fun HomeMiniature(launcher: LauncherState, columns: Int) {
    val grid = remember(columns) { IconGrid(columns) }
    val layout = launcher.layout
    val apps = launcher.apps
    Spacer(
        Modifier.fillMaxSize().clip(RoundedCornerShape(PictureCorner)).still().drawBehind {
            val unit = size.width / Tv.CanvasWidth
            val icon = Size(grid.iconWidth * unit, grid.iconHeight * unit)
            val top = 104f
            val pad = 32f
            drawRect(Color.Black, alpha = 0.18f)
            fun cell(column: Int, row: Int) = Offset(grid.x(column) * unit, (top + pad + row * grid.rowPitch + if (row > 0) 26f else 0f) * unit)
            val wide = (Tv.CanvasWidth - grid.startX * 2 + pad * 2) * unit
            drawRoundRect(
                Color.White.copy(alpha = 0.26f), Offset((grid.startX - pad) * unit, top * unit), Size(wide, (grid.iconHeight + pad * 2) * unit),
                CornerRadius(56f * unit),
            )
            fun tile(id: String, at: Offset, size: Size) {
                val art = apps[id]?.art?.tile ?: return
                drawImage(
                    art, dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.Medium,
                )
            }
            layout.dock.take(columns).forEachIndexed { i, id -> tile(id, cell(i, 0), icon) }
            layout.grid.take(columns * 3).forEachIndexed { i, node ->
                val at = cell(i % columns, 1 + i / columns)
                when (node) {
                    is GridNode.App -> tile(node.id, at, icon)
                    is GridNode.Folder -> {
                        drawRoundRect(Color.White.copy(alpha = 0.26f), at, icon, CornerRadius(icon.height * Tv.IconCorner))
                        val small = Size(icon.width * 0.25f, icon.height * 0.25f)
                        node.apps.take(6).forEachIndexed { n, id ->
                            tile(id, at + Offset(icon.width * (0.08f + 0.295f * (n % 3)), icon.height * (0.18f + 0.38f * (n / 3))), small)
                        }
                    }
                }
            }
        }
    )
}

/** Prism in outline: the top bar, the strip of apps, what the first one has on, and the feed. */
@Composable
private fun PrismMiniature(launcher: LauncherState) {
    val apps = launcher.layout.dock.take(7).mapNotNull { launcher.app(it)?.art?.plate }
    Spacer(Modifier.fillMaxSize().clip(RoundedCornerShape(PictureCorner)).still().drawBehind {
        val u = size.width / Tv.CanvasWidth
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float, alpha: Float) =
            drawRoundRect(Color.White, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u), alpha = alpha)
        drawRect(Color.Black, alpha = 0.28f)
        box(72f, 40f, 130f, 60f, 30f, 0.4f)
        box(230f, 52f, 110f, 36f, 18f, 0.5f)
        box(1560f, 52f, 288f, 36f, 18f, 0.5f)
        var x = 72f
        apps.forEachIndexed { i, plate ->
            val w = if (i == 0) 300f else 190f
            drawImage(
                plate, dstOffset = IntOffset((x * u).toInt(), (150f * u).toInt()), dstSize = IntSize((w * u).toInt(), (w * 9f / 16f * u).toInt()),
                filterQuality = FilterQuality.Medium,
            )
            x += w + 24f
        }
        box(72f, 500f, 620f, 80f, 20f, 0.9f)
        box(72f, 616f, 440f, 32f, 16f, 0.5f)
        box(72f, 676f, 520f, 32f, 16f, 0.35f)
        for (i in 0..4) box(72f + i * 432f, 800f, 400f, 225f, 18f, 0.38f)
    })
}

/** Real glass, at the chosen quality, over the wallpaper. */
@Composable
private fun GlassSample(launcher: LauncherState, quality: GlassQuality) {
    val inUse = LocalGlassTier.current
    val tier = if (quality == launcher.settings.glass) inUse else if (launcher.settings.prism) quality.inPrism() else quality.resolve(lowRam = false)
    PictureView(launcher, launcher.settings.wallpaper) { scene ->
        val source = remember(scene) {
            object : GlassSource {
                override fun DrawScope.drawScene() = drawImage(
                    scene.blurred, dstSize = IntSize(PictureWidth.roundToPx(), PictureHeight.roundToPx()), filterQuality = FilterQuality.Low,
                )
            }
        }
        val density = LocalDensity.current.density
        val x = 60.dp
        val y = 118.dp
        Box(Modifier.offset(x, y).size(560.dp, 146.dp).glass(44.dp, origin = { Offset(x.value, y.value) * density }, source = source, tier = tier))
        val icon = 82.dp
        launcher.layout.dock.take(3).forEachIndexed { i, id ->
            val art = launcher.app(id)?.art?.tile ?: return@forEachIndexed
            Spacer(
                Modifier.offset(x + 45.dp + (icon * Tv.IconAspect + 30.dp) * i, y + 32.dp).size(icon * Tv.IconAspect, icon)
                    .softShadow(icon * Tv.IconCorner, alpha = 0.3f, drop = 6.dp).drawBehind { drawTile(art) }
            )
        }
    }
}

@Composable
private fun CommandView(line: String) {
    Box(
        Modifier.width(740.dp).drawBehind {
            val radius = CornerRadius(26.dp.toPx())
            val hairline = 1.5.dp.toPx()
            drawRoundRect(Color(0xFF08080A), cornerRadius = radius)
            drawRoundRect(TvColors.Hairline, Offset(hairline / 2, hairline / 2), Size(size.width - hairline, size.height - hairline), radius, Stroke(hairline))
        }.padding(horizontal = 36.dp, vertical = 34.dp)
    ) {
        val text = remember(line) {
            buildAnnotatedString {
                pushStyle(androidx.compose.ui.text.SpanStyle(color = TvColors.Green))
                append("$ ")
                pop()
                append(line)
            }
        }
        BasicText(text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 27.sp, lineHeight = 42.sp, color = TvColors.Label))
    }
}

@Composable
private fun MemoryView(usedMb: Int, totalMb: Int) {
    val share = remember { Moving(0f) }
    LaunchedEffect(usedMb, totalMb) { share.animateTo(if (totalMb > 0) usedMb / totalMb.toFloat() else 0f, Motion.scroll()) }
    Box(contentAlignment = Alignment.Center) {
        Spacer(Modifier.size(340.dp).drawBehind {
            val line = 34.dp.toPx()
            val box = Size(size.width - line, size.height - line)
            val at = Offset(line / 2, line / 2)
            drawArc(TvColors.Fill, 0f, 360f, false, at, box, style = Stroke(line))
            val used = share.value
            val color = if (used > 0.85f) TvColors.Orange else TvColors.Green
            drawArc(color, -90f, 360f * used, false, at, box, style = Stroke(line, cap = StrokeCap.Round))
        })
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            TvText(SettingsPages.gigabytes(usedMb), TvType.Title3)
            TvText("of ${SettingsPages.gigabytes(totalMb)}", TvType.Body, color = { TvColors.SecondaryLabel })
        }
    }
}

/** A plain TV remote with one button showing how to use it. */
@Composable
private fun RemoteView(button: RemoteButton, gesture: Gesture) {
    val time = rememberLoop(2_000)
    val body = 168.dp
    Box(Modifier.size(body, 480.dp).softShadow(54.dp, alpha = 0.55f)) {
        Spacer(Modifier.fillMaxSize().still().drawBehind { drawRemote() })
        Spacer(Modifier.fillMaxSize().drawBehind { drawGesture(button, gesture, time.value) })
    }
}

/** 0 -> 1 over and over. */
@Composable
private fun rememberLoop(millis: Int): State<Float> {
    if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
        return rememberInfiniteTransition(label = "loop").animateFloat(0f, 1f, infiniteRepeatable(tween(millis, easing = LinearEasing)), label = "loop")
    }
    return remember { mutableFloatStateOf(0f) }
}

private class Spot(val x: Float, val y: Float, val radius: Float)

private const val RING_Y = 122f
private val spots = mapOf(
    RemoteButton.Select to Spot(84f, RING_Y, 28f),
    RemoteButton.Up to Spot(84f, RING_Y - 45f, 16f),
    RemoteButton.Back to Spot(47f, 238f, 26f),
    RemoteButton.Home to Spot(121f, 238f, 26f),
    RemoteButton.Menu to Spot(47f, 310f, 26f),
    RemoteButton.PlayPause to Spot(121f, 310f, 26f),
)

private val RemoteButton.glyph: Glyph?
    get() = when (this) {
        RemoteButton.Back -> Glyph.Undo
        RemoteButton.Home -> Glyph.House
        RemoteButton.Menu -> Glyph.Menu
        RemoteButton.PlayPause -> Glyph.PlayPause
        RemoteButton.Select, RemoteButton.Up -> null
    }

private fun DrawScope.drawRemote() {
    val radius = CornerRadius(54.dp.toPx())
    val line = 2.dp.toPx()
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF56565C), Color(0xFF2B2B2F))), cornerRadius = radius)
    drawRoundRect(
        Brush.linearGradient(listOf(Color(0x99FFFFFF), Color(0x14FFFFFF), Color(0x40FFFFFF))),
        Offset(line / 2, line / 2), Size(size.width - line, size.height - line), radius, style = Stroke(line),
    )
    fun at(x: Float, y: Float) = Offset(x.dp.toPx(), y.dp.toPx())
    val well = Color(0xFF1B1B1E)
    drawCircle(well, 63.dp.toPx(), at(84f, RING_Y))
    drawCircle(Color(0xFF3A3A40), 29.dp.toPx(), at(84f, RING_Y))
    for (i in 0 until 4) {
        val a = Math.toRadians(90.0 * i)
        drawCircle(Color(0x73FFFFFF), 2.6.dp.toPx(), at(84f + 46f * kotlin.math.cos(a).toFloat(), RING_Y + 46f * kotlin.math.sin(a).toFloat()))
    }
    for ((button, spot) in spots) {
        val glyph = button.glyph ?: continue
        drawCircle(well, spot.radius.dp.toPx(), at(spot.x, spot.y))
        val side = 26.dp.toPx()
        drawGlyph(glyph, at(spot.x, spot.y) - Offset(side / 2, side / 2), side, Color(0xCCFFFFFF))
    }
    val rocker = 26.dp.toPx()
    drawRoundRect(well, at(84f - 26f, 372f), Size(rocker * 2, 72.dp.toPx()), CornerRadius(rocker))
    val stroke = 3.dp.toPx()
    drawLine(Color(0xCCFFFFFF), at(76f, 390f), at(92f, 390f), stroke, StrokeCap.Round)
    drawLine(Color(0xCCFFFFFF), at(84f, 382f), at(84f, 398f), stroke, StrokeCap.Round)
    drawLine(Color(0xCCFFFFFF), at(76f, 426f), at(92f, 426f), stroke, StrokeCap.Round)
}

/** The button lights up; rings show whether to tap, tap twice or hold. */
private fun DrawScope.drawGesture(button: RemoteButton, gesture: Gesture, time: Float) {
    val spot = spots.getValue(button)
    val centre = Offset(spot.x.dp.toPx(), spot.y.dp.toPx())
    val radius = spot.radius.dp.toPx()
    fun ripple(start: Float, length: Float) {
        val t = ((time - start) / length).takeIf { it in 0f..1f } ?: return
        val out = 1f - (1f - t) * (1f - t)
        drawCircle(TvColors.Blue, radius * (1f + 1.1f * out), centre, alpha = 0.55f * (1f - t))
    }
    when (gesture) {
        Gesture.Press -> ripple(0.1f, 0.5f)
        Gesture.DoublePress -> { ripple(0.1f, 0.4f); ripple(0.26f, 0.4f) }
        Gesture.Hold -> {
            val held = ((time - 0.05f) / 0.6f).coerceIn(0f, 1f)
            val gone = ((time - 0.75f) / 0.2f).coerceIn(0f, 1f)
            val line = 5.dp.toPx()
            val ring = radius + 11.dp.toPx()
            drawCircle(Color(0x33FFFFFF), ring, centre, style = Stroke(line))
            drawArc(
                TvColors.Blue, -90f, 360f * held, false, centre - Offset(ring, ring), Size(ring * 2, ring * 2),
                alpha = 1f - gone, style = Stroke(line, cap = StrokeCap.Round),
            )
        }
    }
    drawCircle(TvColors.Blue, radius, centre)
    val glyph = button.glyph ?: return
    val side = 26.dp.toPx()
    drawGlyph(glyph, centre - Offset(side / 2, side / 2), side, Color.White)
}
