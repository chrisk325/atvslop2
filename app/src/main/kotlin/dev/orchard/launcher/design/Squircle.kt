package dev.orchard.launcher.design

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.min

/** Apple's continuous-corner rounded rectangle, for shapes baked into bitmaps. */
object Squircle {
    /** Control points of a UIBezierPath rounded rect, in units of the corner radius. */
    fun path(bounds: RectF, radius: Float): Path {
        val r = min(radius, min(bounds.width(), bounds.height()) / 2f / 1.528665f)
        val l = bounds.left
        val t = bounds.top
        val rt = bounds.right
        val b = bounds.bottom
        return Path().apply {
            moveTo(l + 1.528665f * r, t)
            lineTo(rt - 1.528665f * r, t)
            cubicTo(rt - 1.08849296f * r, t, rt - 0.86840694f * r, t, rt - 0.63149379f * r, t + 0.07491139f * r)
            cubicTo(rt - 0.37282383f * r, t + 0.16905956f * r, rt - 0.16905956f * r, t + 0.37282383f * r, rt - 0.07491139f * r, t + 0.63149379f * r)
            cubicTo(rt, t + 0.86840694f * r, rt, t + 1.08849296f * r, rt, t + 1.528665f * r)
            lineTo(rt, b - 1.528665f * r)
            cubicTo(rt, b - 1.08849296f * r, rt, b - 0.86840694f * r, rt - 0.07491139f * r, b - 0.63149379f * r)
            cubicTo(rt - 0.16905956f * r, b - 0.37282383f * r, rt - 0.37282383f * r, b - 0.16905956f * r, rt - 0.63149379f * r, b - 0.07491139f * r)
            cubicTo(rt - 0.86840694f * r, b, rt - 1.08849296f * r, b, rt - 1.528665f * r, b)
            lineTo(l + 1.528665f * r, b)
            cubicTo(l + 1.08849296f * r, b, l + 0.86840694f * r, b, l + 0.63149379f * r, b - 0.07491139f * r)
            cubicTo(l + 0.37282383f * r, b - 0.16905956f * r, l + 0.16905956f * r, b - 0.37282383f * r, l + 0.07491139f * r, b - 0.63149379f * r)
            cubicTo(l, b - 0.86840694f * r, l, b - 1.08849296f * r, l, b - 1.528665f * r)
            lineTo(l, t + 1.528665f * r)
            cubicTo(l, t + 1.08849296f * r, l, t + 0.86840694f * r, l + 0.07491139f * r, t + 0.63149379f * r)
            cubicTo(l + 0.16905956f * r, t + 0.37282383f * r, l + 0.37282383f * r, t + 0.16905956f * r, l + 0.63149379f * r, t + 0.07491139f * r)
            cubicTo(l + 0.86840694f * r, t, l + 1.08849296f * r, t, l + 1.528665f * r, t)
            close()
        }
    }
}
