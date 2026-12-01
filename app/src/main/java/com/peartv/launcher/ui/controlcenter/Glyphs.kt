package com.peartv.launcher.ui.controlcenter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/** The small drawn symbols on Control Center's tiles. */
internal enum class Glyph { Moon, Wifi, Timer, Speaker, Display, Bluetooth, Gear, Tiles }

@Composable
internal fun GlyphIcon(glyph: Glyph, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val line = Stroke(width = s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            Glyph.Moon -> {
                val moon = Path.combine(
                    PathOperation.Difference,
                    Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(s * 0.12f, s * 0.08f), Size(s * 0.76f, s * 0.76f))) },
                    Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(s * 0.38f, s * 0.0f), Size(s * 0.74f, s * 0.74f))) },
                )
                drawPath(moon, color, style = Fill)
            }
            Glyph.Wifi -> {
                val centre = Offset(s * 0.5f, s * 0.82f)
                for (radius in listOf(0.62f, 0.4f)) {
                    drawArc(
                        color, startAngle = 225f, sweepAngle = 90f, useCenter = false,
                        topLeft = Offset(centre.x - s * radius, centre.y - s * radius),
                        size = Size(s * radius * 2, s * radius * 2), style = line,
                    )
                }
                drawCircle(color, radius = s * 0.07f, center = centre)
            }
            Glyph.Timer -> {
                drawCircle(color, radius = s * 0.4f, center = Offset(s * 0.5f, s * 0.54f), style = line)
                drawLine(color, Offset(s * 0.5f, s * 0.54f), Offset(s * 0.5f, s * 0.34f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.5f, s * 0.54f), Offset(s * 0.64f, s * 0.6f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.4f, s * 0.06f), Offset(s * 0.6f, s * 0.06f), line.width, StrokeCap.Round)
            }
            Glyph.Speaker -> {
                val cone = Path().apply {
                    moveTo(s * 0.1f, s * 0.38f); lineTo(s * 0.32f, s * 0.38f); lineTo(s * 0.55f, s * 0.18f)
                    lineTo(s * 0.55f, s * 0.82f); lineTo(s * 0.32f, s * 0.62f); lineTo(s * 0.1f, s * 0.62f); close()
                }
                drawPath(cone, color, style = Fill)
                for (radius in listOf(0.2f, 0.36f)) {
                    drawArc(
                        color, startAngle = -45f, sweepAngle = 90f, useCenter = false,
                        topLeft = Offset(s * 0.55f - s * radius, s * 0.5f - s * radius),
                        size = Size(s * radius * 2, s * radius * 2), style = line,
                    )
                }
            }
            Glyph.Display -> {
                drawRoundRect(color, Offset(s * 0.06f, s * 0.14f), Size(s * 0.88f, s * 0.58f), CornerRadius(s * 0.08f), style = line)
                drawLine(color, Offset(s * 0.5f, s * 0.72f), Offset(s * 0.5f, s * 0.88f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.3f, s * 0.88f), Offset(s * 0.7f, s * 0.88f), line.width, StrokeCap.Round)
            }
            Glyph.Bluetooth -> {
                val rune = Path().apply {
                    moveTo(s * 0.28f, s * 0.3f); lineTo(s * 0.72f, s * 0.7f); lineTo(s * 0.5f, s * 0.9f)
                    lineTo(s * 0.5f, s * 0.1f); lineTo(s * 0.72f, s * 0.3f); lineTo(s * 0.28f, s * 0.7f)
                }
                drawPath(rune, color, style = line)
            }
            Glyph.Gear -> drawGear(color, s)
            Glyph.Tiles -> {
                val tile = s * 0.36f
                for (x in listOf(0.1f, 0.54f)) for (y in listOf(0.1f, 0.54f)) {
                    drawRoundRect(color, Offset(s * x, s * y), Size(tile, tile), CornerRadius(s * 0.1f), style = Fill)
                }
            }
        }
    }
}

private fun DrawScope.drawGear(color: Color, s: Float) {
    val centre = Offset(s / 2f, s / 2f)
    for (tooth in 0 until 8) {
        val angle = Math.toRadians(tooth * 45.0)
        val from = Offset(centre.x + (s * 0.3f * Math.cos(angle)).toFloat(), centre.y + (s * 0.3f * Math.sin(angle)).toFloat())
        val to = Offset(centre.x + (s * 0.46f * Math.cos(angle)).toFloat(), centre.y + (s * 0.46f * Math.sin(angle)).toFloat())
        drawLine(color, from, to, s * 0.14f, StrokeCap.Round)
    }
    drawCircle(color, radius = s * 0.3f, center = centre, style = Stroke(width = s * 0.1f))
    drawCircle(color, radius = s * 0.1f, center = centre)
}
