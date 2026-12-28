package dev.orchard.launcher.data

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Paints soft mesh gradients like tvOS's, for apps that publish no artwork. */
internal object Backdrop {
    const val WIDTH = 960
    const val HEIGHT = 540

    /** Colour control points; the picture between them is a smooth surface, not a ramp. */
    private const val COLS = 20
    private const val ROWS = 12

    /** Degrees around the colour wheel between an icon's colour and its companion. */
    private const val NEIGHBOUR = 32f

    /** A soft light at ([x], [y]) in screen fractions. [reach] is in screen heights. */
    private class Light(val x: Float, val y: Float, val reach: Float, val color: FloatArray, val strength: Float)

    fun paint(accent: Int, deep: Int, seed: Int): Bitmap {
        val random = Random(seed)
        fun drift() = (random.nextFloat() - 0.5f) * 0.16f
        val main = toLab(accent)
        val base = toLab(deep)
        // Greys stay grey; colours pick up their neighbours on the wheel, as in Apple's backdrops. Dark yellow-greens
        // look like mud, so turn the other way when a neighbour would be one.
        val hue = atan2(main[2], main[1]) * 180f / PI.toFloat()
        fun muddy(shift: Float) = hue + shift in 85f..140f
        val turn = if (muddy(NEIGHBOUR)) -1f else if (muddy(-NEIGHBOUR) || random.nextBoolean()) 1f else -1f
        val glow = shade(main, lightness = main[0].coerceIn(0.46f, 0.66f), hue = 0f, chroma = 1f)
        val warm = shade(main, lightness = main[0].coerceIn(0.38f, 0.56f), hue = NEIGHBOUR * turn, chroma = 1f)
        val cool = shade(main, lightness = main[0].coerceIn(0.26f, 0.40f), hue = if (muddy(-22f * turn)) 0f else -22f * turn, chroma = 0.9f)
        val dark = shade(base, lightness = base[0].coerceIn(0.14f, 0.22f), hue = 0f, chroma = 0.9f)
        return render(
            dark,
            listOf(
                Light(0.20f + drift(), 0.10f + drift(), 0.62f, glow, 1.5f),
                Light(0.82f + drift(), 0.22f + drift(), 0.55f, warm, 1.25f),
                Light(0.55f + drift(), 0.58f + drift(), 0.42f, cool, 0.9f),
                Light(0.02f + drift(), 0.86f + drift(), 0.45f, cool, 0.7f),
                Light(0.70f + drift(), 1.05f, 0.55f, dark, 1.6f),
            ),
            random,
        )
    }

    private fun render(base: FloatArray, lights: List<Light>, random: Random): Bitmap {
        // Mixed in OKLab, where halfway between two colours is a colour and not mud. One extra point around the edge.
        val grid = Array(3) { FloatArray((COLS + 3) * (ROWS + 3)) }
        val rgb = FloatArray(3)
        for (j in 0 until ROWS + 3) for (i in 0 until COLS + 3) {
            val x = (i - 1f) / COLS
            val y = (j - 1f) / ROWS
            var total = 0.35f
            val sum = FloatArray(3) { base[it] * total }
            for (light in lights) {
                val dx = (x - light.x) * 16f / 9f
                val dy = y - light.y
                val weight = light.strength * exp(-(dx * dx + dy * dy) / (light.reach * light.reach))
                total += weight
                for (k in 0..2) sum[k] += light.color[k] * weight
            }
            toRgb(sum[0] / total, sum[1] / total, sum[2] / total, rgb)
            for (k in 0..2) grid[k][j * (COLS + 3) + i] = rgb[k] * 255f
        }

        val pixels = IntArray(WIDTH * HEIGHT)
        val across = Spline(WIDTH, COLS)
        val down = Spline(HEIGHT, ROWS)
        val lines = Array(3) { FloatArray(COLS + 3) }
        var noise = random.nextInt() or 1
        for (y in 0 until HEIGHT) {
            for (k in 0..2) for (i in 0 until COLS + 3) lines[k][i] = down.at(y) { grid[k][it * (COLS + 3) + i] }
            for (x in 0 until WIDTH) {
                var argb = 0xFF
                for (k in 0..2) {
                    val line = lines[k]
                    val value = across.at(x) { line[it] }
                    // Triangular noise of one step hides the 8-bit steps, which a dark TV picture would show as bands.
                    noise = noise xor (noise shl 13)
                    noise = noise xor (noise ushr 17)
                    noise = noise xor (noise shl 5)
                    val dither = ((noise and 0xFFFF) + (noise ushr 16)) / 65536f - 0.5f
                    argb = argb shl 8 or (value + dither).toInt().coerceIn(0, 255)
                }
                pixels[y * WIDTH + x] = argb
            }
        }
        return Bitmap.createBitmap(pixels, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    }

    /** Uniform cubic B-spline weights for every pixel of a side with [spans] spans. */
    private class Spline(size: Int, spans: Int) {
        val first = IntArray(size)
        val weights = FloatArray(size * 4)

        init {
            for (p in 0 until size) {
                val t = (p + 0.5f) / size * spans
                val i = t.toInt().coerceAtMost(spans - 1)
                val f = t - i
                first[p] = i
                weights[p * 4] = (1 - f).pow(3) / 6
                weights[p * 4 + 1] = (3 * f * f * f - 6 * f * f + 4) / 6
                weights[p * 4 + 2] = (-3 * f * f * f + 3 * f * f + 3 * f + 1) / 6
                weights[p * 4 + 3] = f * f * f / 6
            }
        }

        inline fun at(p: Int, value: (Int) -> Float): Float {
            val i = first[p]
            val w = p * 4
            return value(i) * weights[w] + value(i + 1) * weights[w + 1] + value(i + 2) * weights[w + 2] + value(i + 3) * weights[w + 3]
        }
    }

    // region OKLab

    /** [lab] with another lightness, turned by [hue] degrees, and only as vivid as a screen can show without clipping. */
    private fun shade(lab: FloatArray, lightness: Float, hue: Float, chroma: Float): FloatArray {
        val angle = hue * PI.toFloat() / 180f
        val a = lab[1] * cos(angle) - lab[2] * sin(angle)
        val b = lab[1] * sin(angle) + lab[2] * cos(angle)
        val rgb = FloatArray(3)
        var vivid = chroma
        while (vivid > 0.05f) {
            toLinear(lightness, a * vivid, b * vivid, rgb)
            if (rgb.all { it in 0f..1f }) break
            vivid -= 0.03f
        }
        return floatArrayOf(lightness, a * vivid, b * vivid)
    }

    private fun toLab(color: Int): FloatArray {
        fun linear(shift: Int): Float {
            val v = (color shr shift and 0xFF) / 255f
            return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }
        val r = linear(16)
        val g = linear(8)
        val b = linear(0)
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        return floatArrayOf(
            0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
            1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
            0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
        )
    }

    private fun toRgb(lightness: Float, a: Float, b: Float, out: FloatArray) {
        toLinear(lightness, a, b, out)
        for (k in 0..2) {
            val v = out[k]
            out[k] = (if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f).coerceIn(0f, 1f)
        }
    }

    private fun toLinear(lightness: Float, a: Float, b: Float, out: FloatArray) {
        val l = (lightness + 0.3963377774f * a + 0.2158037573f * b).pow(3)
        val m = (lightness - 0.1055613458f * a - 0.0638541728f * b).pow(3)
        val s = (lightness - 0.0894841775f * a - 1.2914855480f * b).pow(3)
        out[0] = 4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s
        out[1] = -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s
        out[2] = -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s
    }

    // endregion
}
