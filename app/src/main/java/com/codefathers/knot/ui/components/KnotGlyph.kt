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

/**
 * The Knot mark: a thread with one loop. [drawn] 0..1 draws the thread in from the left,
 * [tight] 0..1 pulls the loop closed (tying), and back again when untying.
 */
@Composable
fun KnotGlyph(color: Color, modifier: Modifier = Modifier, drawn: Float = 1f, tight: Float = 0f, strokeWidth: Float = 2.2f) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        val ox = (size.width - 24f * s) / 2f
        val oy = (size.height - 24f * s) / 2f
        fun x(v: Float) = ox + v * s
        fun y(v: Float) = oy + v * s

        // the loop shrinks toward its centre as the knot tightens
        val k = 1f - 0.6f * tight.coerceIn(0f, 1f)
        val cx = 12f
        val cy = 8.1f
        fun lx(v: Float) = x(cx + (v - cx) * k)
        fun ly(v: Float) = y(cy + (v - cy) * k)

        val path = Path().apply {
            moveTo(x(2f), y(18f))
            cubicTo(x(7f), y(18f), x(8.6f), ly(6f), lx(12f), ly(6f))
            cubicTo(lx(14.6f), ly(6f), lx(14.6f), ly(10.2f), lx(12f), ly(10.2f))
            cubicTo(lx(9.4f), ly(10.2f), lx(9.4f), ly(6f), lx(12f), ly(6f))
            cubicTo(x(15.4f), ly(6f), x(17f), y(18f), x(22f), y(18f))
        }
        val stroke = Stroke(width = strokeWidth * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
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
