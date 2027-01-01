package dev.orchard.launcher.ui.overlay

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv

/** Draws LauncherState.launchSource growing from its tile to the full screen as launchProgress goes 0 -> 1. */
@Composable
fun LaunchZoom(launcher: LauncherState) {
    val source = launcher.launchSource ?: return
    key(source) {
        val app = remember { launcher.app(source.key) }
        // The App Switcher launches out of a card.
        val fromCard = app != null && source.image !== app.art.tile && source.image !== app.art.plate
        // What was clicked springs back while it grows, in step with the tile below.
        val press = remember { Moving(source.pressed) }
        LaunchedEffect(Unit) { press.animateTo(0f, Motion.release()) }
        val picture = remember { source.image?.let(::ZoomPicture) }
        val tile = remember { app?.let(launcher::face)?.let { if (fromCard) ZoomPicture(it) else picture } }
        val splash = remember { ShaderBrush(LinearGradientShader(Offset.Zero, Offset(0f, Tv.CanvasHeight * 1.05f), listOf(source.accent, source.accentDeep))) }
        val gloss = remember { Gloss(Size(Tv.CanvasWidth, Tv.CanvasWidth * source.rect.height / source.rect.width)) }
        val icon = remember { app?.let(launcher::face) ?: launcher.iconOfTitle(source.key) }
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val progress = launcher.launchProgress.value
                // Everything below sinks into the dark. A scrim, because fading the layers themselves would take a buffer each.
                if (progress < 1f) drawRect(Color.Black, alpha = (0.9f * progress).coerceAtLeast(0f))
                // Once the app has been open the App Switcher is gone, and its icon on Home takes the app back.
                val toIcon = fromCard && launcher.launchProgress.targetValue == 0f && launcher.overlays.none { !it.closing && it.state is SwitcherState }
                val end = if (toIcon) launcher.surface.rectOf(source.key) else if (app != null && !fromCard) source.rect.focused() else source.rect
                // With nowhere to return to it dissolves on the way.
                val alpha = when {
                    end == null -> ramp(progress, 0.1f, 0.5f)
                    // The card below has a progress bar on its picture, which dissolves instead of vanishing.
                    app == null -> ramp(progress, 0f, 0.05f)
                    else -> 1f
                }
                drawZoom(
                    from = (end ?: source.rect.scaledBy(0.7f)).scaledBy(1f - PRESS_DEPTH * press.value),
                    corner = if (toIcon) launcher.shape.corner else source.corner / source.rect.height,
                    progress = progress, picture = if (toIcon) tile else picture, bakedCorners = toIcon || app != null && !fromCard || source.rounded,
                    splash = splash, icon = icon, gloss = gloss.takeIf { !fromCard }, isTitle = app == null, alpha = alpha,
                )
            }
        )
    }
}

/** How much smaller FocusTile gets while Select is held. */
internal const val PRESS_DEPTH = 0.07f

private fun LauncherState.iconOfTitle(id: String): ImageBitmap? =
    shelves.values.firstOrNull { content -> content.rows.any { row -> row.items.any { it.id == id } } }?.let { appForPackage(it.packageName)?.let(::face) }

/** An image used as a paint, so it can fill any rounded rectangle at any zoom without a clip. */
private class ZoomPicture(image: ImageBitmap) {
    private val bitmap = image.asAndroidBitmap()
    private val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val matrix = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Covers [width] x [height] with the image enlarged by [zoom] about the middle. */
    fun DrawScope.draw(width: Float, height: Float, radius: Float, zoom: Float, alpha: Float) {
        val scale = maxOf(width / bitmap.width, height / bitmap.height) * zoom
        matrix.setScale(scale, scale)
        matrix.postTranslate((width - bitmap.width * scale) / 2, (height - bitmap.height * scale) / 2)
        shader.setLocalMatrix(matrix)
        paint.shader = shader
        paint.alpha = (alpha * 255).toInt()
        drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, width, height, radius, radius, paint) }
    }
}

/** [corner] is the radius at rest as a fraction of the height. */
private fun DrawScope.drawZoom(
    from: Rect, corner: Float, progress: Float, picture: ZoomPicture?, bakedCorners: Boolean, splash: Brush, icon: ImageBitmap?, gloss: Gloss?,
    isTitle: Boolean, alpha: Float,
) {
    val rect = lerp(from, Rect(Offset.Zero, size), progress)
    // Everything is laid out for a full-width screen and scaled as one, so its parts keep their proportions.
    val k = rect.width / Tv.CanvasWidth
    val height = rect.height / k
    val start = corner * height
    val radius = mix(start, 0f, progress.coerceIn(0f, 1f))
    withTransform({
        translate(rect.left, rect.top)
        scale(k, k, Offset.Zero)
    }) {
        // Icons bring slightly different (continuous) corners, so the colour below stays hidden until they are out of the way.
        val under = if (bakedCorners) ramp(progress, 0.02f, 0.1f) else 1f
        drawRoundRect(splash, size = Size(Tv.CanvasWidth, height), cornerRadius = CornerRadius(radius), alpha = under * alpha)
        // A title's artwork fills the screen before it gives way to the app; a blown-up icon goes early.
        val pictureShown = 1f - if (isTitle) ramp(progress, 0.7f, 0.97f) else ramp(progress, 0.15f, 0.55f)
        if (picture != null && pictureShown > 0f) {
            // The image's own corners are pushed out of the frame while the frame's take over.
            val overscan = 1f + 0.8f * (start - radius) / height
            with(picture) { draw(Tv.CanvasWidth, height, if (bakedCorners) radius * 0.9f else radius, overscan, pictureShown * alpha) }
        }
        val light = 1f - ramp(progress, 0f, 0.3f)
        if (gloss != null && light > 0f) with(gloss) { draw(radius * 1.12f, light * alpha) }
        val iconShown = if (isTitle) ramp(progress, 0.86f, 0.99f) else ramp(progress, 0.5f, 0.92f)
        if (icon != null && iconShown > 0f) {
            val h = 240f * mix(0.88f, 1f, iconShown)
            val w = h * icon.width / icon.height
            drawImage(
                icon, dstOffset = IntOffset(((Tv.CanvasWidth - w) / 2).toInt(), ((height - h) / 2).toInt()), dstSize = IntSize(w.toInt(), h.toInt()),
                alpha = iconShown * alpha, filterQuality = FilterQuality.Low,
            )
        }
    }
}
