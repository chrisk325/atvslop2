package dev.orchard.launcher.design

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Takes a small picture of what is on screen right now. */
fun interface ScreenGrabber {
    suspend fun grab(width: Int, height: Int): Bitmap?
}

val LocalScreenGrabber = staticCompositionLocalOf { ScreenGrabber { _, _ -> null } }

/** Lets the GPU scale the window into a small bitmap; takes about a frame and never blocks drawing. */
class WindowGrabber(private val window: Window) : ScreenGrabber {
    private val handler = Handler(Looper.getMainLooper())

    override suspend fun grab(width: Int, height: Int): Bitmap? = suspendCancellableCoroutine { continuation ->
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, bitmap, { result ->
                if (continuation.isActive) continuation.resume(bitmap.takeIf { result == PixelCopy.SUCCESS })
            }, handler)
        } catch (_: IllegalArgumentException) {
            // The window has no surface yet.
            if (continuation.isActive) continuation.resume(null)
        }
    }
}

/**
 * The screen under an overlay, photographed once as it opens and blurred. The overlay fades it in over the live screen,
 * and its glass samples it. If the photo fails, the glass keeps sampling [fallback].
 */
@Stable
class FrozenScreen(private val fallback: GlassSource) : GlassSource {
    var image by mutableStateOf<ImageBitmap?>(null)
        private set

    /** How far the photo has dissolved in, on top of the overlay's own progress. */
    val reveal = Moving(0f)

    suspend fun capture(
        grabber: ScreenGrabber,
        /** Half as blurred, so that what lies behind a panel can still be made out. */
        light: Boolean = false,
        blurOn: kotlin.coroutines.CoroutineContext = Dispatchers.Default,
    ) {
        val shot = grabber.grab(Blur.WIDTH * 2, Blur.HEIGHT * 2) ?: return
        val blurred = withContext(blurOn) { if (light) Blur.bake(shot, radius = 6, saturation = 1.2f, detail = 2) else Blur.bake(shot, radius = 7, saturation = 1.25f) }
        shot.recycle()
        image = blurred.asPlainImage()
        reveal.animateTo(1f, Motion.fade(200))
    }

    override fun DrawScope.drawScene() {
        val photo = image
        val shown = reveal.value
        if (photo == null || shown < 1f) with(fallback) { drawScene() }
        if (photo != null) drawBlurred(photo, alpha = shown)
    }

    override fun eachPicture(draw: (ImageBitmap, Float, Float) -> Unit): Boolean {
        val photo = image
        val shown = reveal.value
        if ((photo == null || shown < 1f) && !fallback.eachPicture(draw)) return false
        if (photo != null) draw(photo, shown, 1f)
        return true
    }
}

private fun Bitmap.asPlainImage(): ImageBitmap = toGpu()
