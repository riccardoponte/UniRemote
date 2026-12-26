package uniremote.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

enum class ArrowDirection { UP, DOWN, LEFT, RIGHT }

@Composable
fun ArrowIcon(direction: ArrowDirection, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = Path()
        when (direction) {
            ArrowDirection.UP -> {
                p.moveTo(w * 0.50f, h * 0.22f); p.lineTo(w * 0.80f, h * 0.70f); p.lineTo(w * 0.20f, h * 0.70f)
            }
            ArrowDirection.DOWN -> {
                p.moveTo(w * 0.50f, h * 0.78f); p.lineTo(w * 0.80f, h * 0.30f); p.lineTo(w * 0.20f, h * 0.30f)
            }
            ArrowDirection.LEFT -> {
                p.moveTo(w * 0.22f, h * 0.50f); p.lineTo(w * 0.70f, h * 0.80f); p.lineTo(w * 0.70f, h * 0.20f)
            }
            ArrowDirection.RIGHT -> {
                p.moveTo(w * 0.78f, h * 0.50f); p.lineTo(w * 0.30f, h * 0.80f); p.lineTo(w * 0.30f, h * 0.20f)
            }
        }
        p.close()
        drawPath(p, tint)
    }
}

@Composable
fun PowerIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round)
        drawArc(
            color = tint, startAngle = -55f, sweepAngle = 290f, useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.24f), size = Size(w * 0.68f, h * 0.68f), style = stroke,
        )
        drawLine(tint, Offset(w * 0.5f, h * 0.08f), Offset(w * 0.5f, h * 0.46f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
    }
}

@Composable
fun HomeIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        val roof = Path().apply { moveTo(w * 0.12f, h * 0.48f); lineTo(w * 0.5f, h * 0.14f); lineTo(w * 0.88f, h * 0.48f) }
        drawPath(roof, tint, style = stroke)
        val body = Path().apply {
            moveTo(w * 0.22f, h * 0.44f); lineTo(w * 0.22f, h * 0.86f); lineTo(w * 0.78f, h * 0.86f); lineTo(w * 0.78f, h * 0.44f)
        }
        drawPath(body, tint, style = stroke)
    }
}

@Composable
fun BackIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val head = Path().apply { moveTo(w * 0.12f, h * 0.5f); lineTo(w * 0.44f, h * 0.22f); lineTo(w * 0.44f, h * 0.78f); close() }
        drawPath(head, tint)
        drawLine(tint, Offset(w * 0.42f, h * 0.5f), Offset(w * 0.86f, h * 0.5f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
    }
}

@Composable
fun PlayPauseIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val play = Path().apply { moveTo(w * 0.14f, h * 0.20f); lineTo(w * 0.46f, h * 0.5f); lineTo(w * 0.14f, h * 0.80f); close() }
        drawPath(play, tint)
        val barW = w * 0.11f
        val radius = CornerRadius(barW * 0.3f)
        drawRoundRect(color = tint, topLeft = Offset(w * 0.58f, h * 0.22f), size = Size(barW, h * 0.56f), cornerRadius = radius)
        drawRoundRect(color = tint, topLeft = Offset(w * 0.78f, h * 0.22f), size = Size(barW, h * 0.56f), cornerRadius = radius)
    }
}

@Composable
fun MuteIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val speaker = Path().apply {
            moveTo(w * 0.10f, h * 0.36f); lineTo(w * 0.28f, h * 0.36f); lineTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.50f, h * 0.84f); lineTo(w * 0.28f, h * 0.64f); lineTo(w * 0.10f, h * 0.64f); close()
        }
        drawPath(speaker, tint)
        val stroke = w * 0.10f
        drawLine(tint, Offset(w * 0.64f, h * 0.38f), Offset(w * 0.90f, h * 0.62f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.90f, h * 0.38f), Offset(w * 0.64f, h * 0.62f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
fun ScanIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        drawArc(
            color = tint, startAngle = -50f, sweepAngle = 290f, useCenter = false,
            topLeft = Offset(w * 0.18f, h * 0.18f), size = Size(w * 0.64f, h * 0.64f), style = stroke,
        )
        val head = Path().apply { moveTo(w * 0.68f, h * 0.10f); lineTo(w * 0.92f, h * 0.26f); lineTo(w * 0.64f, h * 0.36f); close() }
        drawPath(head, tint)
    }
}
