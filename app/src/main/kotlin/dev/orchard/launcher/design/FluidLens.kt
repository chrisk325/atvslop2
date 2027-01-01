package dev.orchard.launcher.design

import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import java.util.IdentityHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Glass that bends light at its rim, without a shader program: those only exist since Android 13, and most TVs are older.
 *
 * The pane is a mesh of rings. Towards the rim each ring looks a little further into the pane than where it lies, which
 * is what a thick edge of glass does. The GPU stretches the blurred picture over that mesh in one go, so a pane costs what
 * a plain picture of its size costs, and nothing is blurred while drawing.
 */
internal class FluidLens {
    private val places = FloatArray(POINTS * 2)
    private val looks = FloatArray(POINTS * 2)
    private val inward = FloatArray(AROUND * 2)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    /** [looks] in the pixels of the picture being drawn: whether a mesh heeds a shader's matrix differs between versions of Android. */
    private val pixels = FloatArray(POINTS * 2)
    private val shaders = IdentityHashMap<ImageBitmap, BitmapShader>(4)
    private var shaped: List<Float> = emptyList()

    /** False when [source] has no pictures to bend, or this Android cannot stretch one over a mesh. */
    fun DrawScope.draw(source: GlassSource, origin: Offset, radius: Float, depth: Float, strength: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        shape(size, origin, radius, depth, strength)
        val whole = canvasSize()
        var any = false
        drawIntoCanvas { canvas ->
            any = source.eachPicture { picture, alpha, light -> canvas.nativeCanvas.stretch(picture, whole, alpha, light) }
        }
        return any
    }

    private fun Canvas.stretch(picture: ImageBitmap, whole: Size, alpha: Float, light: Float) {
        val level = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        if (level == 0) return
        if (shaders.size > 6) shaders.clear()
        val shader = shaders.getOrPut(picture) { BitmapShader(picture.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        val sx = picture.width / whole.width
        val sy = picture.height / whole.height
        for (i in pixels.indices step 2) {
            pixels[i] = looks[i] * sx
            pixels[i + 1] = looks[i + 1] * sy
        }
        paint.shader = shader
        paint.alpha = level
        paint.colorFilter = if (light >= 1f) null else dimmed(light)
        drawVertices(Canvas.VertexMode.TRIANGLES, places.size, places, 0, pixels, 0, null, 0, triangles, 0, triangles.size, paint)
    }

    private fun shape(size: Size, origin: Offset, radius: Float, depth: Float, strength: Float) {
        val wanted = listOf(size.width, size.height, origin.x, origin.y, radius, depth, strength)
        if (wanted == shaped) return
        shaped = wanted
        val round = radius.coerceAtMost(minOf(size.width, size.height) / 2f)
        val reach = depth.coerceAtMost(minOf(size.width, size.height) / 2f - 1f).coerceAtLeast(1f)
        for (i in 0 until AROUND) {
            val corner = i / PER_CORNER
            val angle = (corner + i % PER_CORNER / (PER_CORNER - 1f)) * (PI.toFloat() / 2f) + PI.toFloat()
            inward[i * 2] = -cos(angle)
            inward[i * 2 + 1] = -sin(angle)
        }
        var at = 0
        for (ring in RINGS) {
            val inset = reach * ring
            val r = (round - inset).coerceAtLeast(0f)
            val bend = (1f - ring) * (1f - ring) * strength
            for (i in 0 until AROUND) {
                val corner = i / PER_CORNER
                val cx = if (corner == 0 || corner == 3) inset + r else size.width - inset - r
                val cy = if (corner < 2) inset + r else size.height - inset - r
                val x = cx - inward[i * 2] * r
                val y = cy - inward[i * 2 + 1] * r
                places[at] = x
                places[at + 1] = y
                looks[at] = origin.x + x + inward[i * 2] * bend
                looks[at + 1] = origin.y + y + inward[i * 2 + 1] * bend
                at += 2
            }
        }
        places[at] = size.width / 2
        places[at + 1] = size.height / 2
        looks[at] = origin.x + size.width / 2
        looks[at + 1] = origin.y + size.height / 2
    }

    private companion object {
        const val PER_CORNER = 9
        const val AROUND = PER_CORNER * 4

        /** How far in each ring lies, as a fraction of the depth of the edge. */
        val RINGS = floatArrayOf(0f, 0.12f, 0.28f, 0.5f, 0.75f, 1f)
        val POINTS = AROUND * RINGS.size + 1

        val triangles: ShortArray = ArrayList<Short>().apply {
            fun point(ring: Int, i: Int) = (ring * AROUND + i % AROUND).toShort()
            for (ring in 0 until RINGS.size - 1) for (i in 0 until AROUND) {
                addAll(listOf(point(ring, i), point(ring, i + 1), point(ring + 1, i)))
                addAll(listOf(point(ring + 1, i), point(ring, i + 1), point(ring + 1, i + 1)))
            }
            for (i in 0 until AROUND) addAll(listOf(point(RINGS.size - 1, i), point(RINGS.size - 1, i + 1), (POINTS - 1).toShort()))
        }.toShortArray()

        private val dims = HashMap<Int, ColorMatrixColorFilter>()

        /** In steps, so that an animated one does not make a filter for every frame. */
        fun dimmed(light: Float): ColorMatrixColorFilter = dims.getOrPut((light * 32).toInt()) {
            val level = (light * 32).toInt() / 32f
            ColorMatrixColorFilter(ColorMatrix().apply { setScale(level, level, level, 1f) })
        }
    }
}

/** What makes the pane look like a thing rather than a hole: light falling on it from above, and a bright rim. */
internal fun DrawScope.drawFluidLight(radius: Float) {
    drawRect(Brush.verticalGradient(0f to Color(0x2EFFFFFF), 0.5f to Color(0x0AFFFFFF), 1f to Color(0x14FFFFFF)))
    drawRim(radius, alpha = 1.15f)
}
