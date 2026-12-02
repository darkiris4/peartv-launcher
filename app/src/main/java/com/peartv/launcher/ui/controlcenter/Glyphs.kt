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

/** The small drawn symbols on Control Center's tiles and the popover's rows. */
internal enum class Glyph {
    Moon, Wifi, Timer, Gear, Display, Power, Audio, Gamepad, Accessibility, Search, Toggles, Remove,
}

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
            Glyph.Display -> {
                drawRoundRect(color, Offset(s * 0.06f, s * 0.14f), Size(s * 0.88f, s * 0.58f), CornerRadius(s * 0.08f), style = line)
                drawLine(color, Offset(s * 0.5f, s * 0.72f), Offset(s * 0.5f, s * 0.88f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.3f, s * 0.88f), Offset(s * 0.7f, s * 0.88f), line.width, StrokeCap.Round)
            }
            Glyph.Gear -> drawGear(color, s)
            Glyph.Power -> {
                drawArc(
                    color, startAngle = -60f, sweepAngle = 300f, useCenter = false,
                    topLeft = Offset(s * 0.14f, s * 0.2f), size = Size(s * 0.72f, s * 0.72f), style = line,
                )
                drawLine(color, Offset(s * 0.5f, s * 0.06f), Offset(s * 0.5f, s * 0.5f), line.width, StrokeCap.Round)
            }
            Glyph.Audio -> {
                drawArc(
                    color, startAngle = 125f, sweepAngle = 290f, useCenter = false,
                    topLeft = Offset(s * 0.08f, s * 0.04f), size = Size(s * 0.84f, s * 0.84f), style = line,
                )
                val triangle = Path().apply {
                    moveTo(s * 0.5f, s * 0.58f); lineTo(s * 0.74f, s * 0.92f); lineTo(s * 0.26f, s * 0.92f); close()
                }
                drawPath(triangle, color, style = Fill)
            }
            Glyph.Gamepad -> {
                drawRoundRect(color, Offset(s * 0.06f, s * 0.26f), Size(s * 0.88f, s * 0.48f), CornerRadius(s * 0.24f), style = line)
                drawLine(color, Offset(s * 0.27f, s * 0.38f), Offset(s * 0.27f, s * 0.62f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.15f, s * 0.5f), Offset(s * 0.39f, s * 0.5f), line.width, StrokeCap.Round)
                drawCircle(color, radius = s * 0.045f, center = Offset(s * 0.68f, s * 0.43f))
                drawCircle(color, radius = s * 0.045f, center = Offset(s * 0.78f, s * 0.57f))
            }
            Glyph.Accessibility -> {
                drawCircle(color, radius = s * 0.42f, center = Offset(s * 0.5f, s * 0.5f), style = line)
                drawCircle(color, radius = s * 0.06f, center = Offset(s * 0.5f, s * 0.28f))
                drawLine(color, Offset(s * 0.27f, s * 0.43f), Offset(s * 0.73f, s * 0.43f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.5f, s * 0.43f), Offset(s * 0.5f, s * 0.6f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.5f, s * 0.6f), Offset(s * 0.38f, s * 0.78f), line.width, StrokeCap.Round)
                drawLine(color, Offset(s * 0.5f, s * 0.6f), Offset(s * 0.62f, s * 0.78f), line.width, StrokeCap.Round)
            }
            Glyph.Search -> {
                drawCircle(color, radius = s * 0.28f, center = Offset(s * 0.43f, s * 0.43f), style = line)
                drawLine(color, Offset(s * 0.64f, s * 0.64f), Offset(s * 0.9f, s * 0.9f), line.width, StrokeCap.Round)
            }
            Glyph.Toggles -> {
                drawRoundRect(color, Offset(s * 0.08f, s * 0.14f), Size(s * 0.84f, s * 0.3f), CornerRadius(s * 0.15f), style = line)
                drawCircle(color, radius = s * 0.07f, center = Offset(s * 0.72f, s * 0.29f))
                drawRoundRect(color, Offset(s * 0.08f, s * 0.56f), Size(s * 0.84f, s * 0.3f), CornerRadius(s * 0.15f), style = line)
                drawCircle(color, radius = s * 0.07f, center = Offset(s * 0.28f, s * 0.71f))
            }
            Glyph.Remove -> {
                drawCircle(color, radius = s * 0.42f, center = Offset(s * 0.5f, s * 0.5f), style = line)
                drawLine(color, Offset(s * 0.3f, s * 0.5f), Offset(s * 0.7f, s * 0.5f), line.width, StrokeCap.Round)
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
