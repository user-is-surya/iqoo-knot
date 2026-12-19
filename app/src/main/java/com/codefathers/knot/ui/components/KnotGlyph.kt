package com.codefathers.knot.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Knot mark: a thread that makes one loop (a trochoid, so the loop is a real crossing).
 * [drawn] 0..1 draws the thread in from the left. [tight] 0..1 pulls the loop smaller (tying).
 * [loose] 0..1 opens the loop until it's a plain thread again (untying).
 * The same shape is in res/drawable/ic_knot.xml (D = 2.8).
 */
@Composable
fun KnotGlyph(
    color: Color,
    modifier: Modifier = Modifier,
    drawn: Float = 1f,
    tight: Float = 0f,
    strokeWidth: Float = 2.2f,
    loose: Float = 0f,
) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        val ox = (size.width - 24f * unit) / 2f
        val oy = (size.height - 24f * unit) / 2f

        // loop depth: 2.8 at rest, 2.1 pulled tight, 0.4 untied
        val rest = 2.8f - 0.7f * tight.coerceIn(0f, 1f)
        val d = rest + (0.4f - rest) * loose.coerceIn(0f, 1f)
        val ext = 1.8f
        val s = 20f / (2f * PI.toFloat() + 2f * ext)
        val cx = 12f
        val base = 12f + 2.8f * s // baseline stays put while the loop changes
        fun px(v: Float) = ox + (cx + v * s) * unit
        fun py(v: Float) = oy + (base + v * s) * unit

        val path = Path().apply {
            moveTo(px(-PI.toFloat() - ext), py(0f))
            val n = 48
            for (i in 0..n) {
                val t = (-PI + 2 * PI * i / n).toFloat()
                lineTo(px(t - d * sin(t)), py(-d * cos(t) - d))
            }
            lineTo(px(PI.toFloat() + ext), py(0f))
        }
        val stroke = Stroke(width = strokeWidth * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (drawn >= 1f) {
            drawPath(path, color, style = stroke)
        } else {
            val pm = PathMeasure().apply { setPath(path, false) }
            val part = Path()
            pm.getSegment(0f, pm.length * drawn.coerceIn(0f, 1f), part, true)
            drawPath(part, color, style = stroke)
        }
    }
}
