package dev.orchard.launcher.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser

/** "hello" as one pen stroke, on a [HELLO_WIDTH] x [HELLO_HEIGHT] grid. */
private const val HELLO =
    "M 14 176 C 56 158 112 98 114 48 C 115 20 92 16 82 46 C 70 84 66 140 60 196 C 66 152 86 110 110 110 C 134 110 126 146 122 166 " +
        "C 118 190 134 198 152 188 C 182 172 212 152 212 128 C 212 108 188 104 175 126 C 158 156 170 195 204 195 C 232 195 254 172 270 148 " +
        "C 292 116 312 82 313 48 C 314 20 295 16 286 44 C 274 84 268 146 278 176 C 285 198 306 198 322 178 C 350 142 377 90 378 48 " +
        "C 379 20 360 16 351 44 C 339 84 333 146 343 176 C 350 198 368 198 382 180 C 396 160 404 112 442 110 C 470 109 484 130 480 154 " +
        "C 476 180 456 196 434 195 C 408 194 398 168 406 144 C 412 124 428 110 446 111 C 470 114 476 140 520 122"

const val HELLO_WIDTH = 534f
const val HELLO_HEIGHT = 214f

/** Writes itself once, the way a pen would. */
@Composable
fun Hello(modifier: Modifier = Modifier) {
    val written = remember { Animatable(0f) }
    LaunchedEffect(Unit) { written.animateTo(1f, tween(durationMillis = 2_000, delayMillis = 250, easing = CubicBezierEasing(0.42f, 0f, 0.4f, 1f))) }
    val pen = remember { PathMeasure().apply { setPath(PathParser().parsePathString(HELLO).toPath(), false) } }
    val ink = remember { Path() }
    Spacer(modifier.drawBehind {
        val length = pen.length * written.value
        if (length <= 0f) return@drawBehind
        ink.rewind()
        pen.getSegment(0f, length, ink, true)
        scale(size.width / HELLO_WIDTH, Offset.Zero) {
            drawPath(ink, Color.White, style = Stroke(12.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    })
}
