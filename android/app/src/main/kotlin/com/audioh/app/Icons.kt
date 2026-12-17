package com.audioh.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class AudioHIconKind {
    GEAR, HELP, USB, BATTERY, SHIELD, LINK_OFF, CLOSE, BACK, CHEVRON, IMAGE, MOTION,
    PALETTE, CHECK, LOCK, SUN, MOON, AUTO, RESET, INFO
}

@Composable
fun AudioHIcon(
    kind: AudioHIconKind,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    contentDescription: String? = null
) {
    Canvas(
        modifier
            .size(size)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else Modifier
            )
    ) {
        val s = this.size.minDimension
        val stroke = Stroke(
            width = s * 0.075f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        val w = s
        val h = s
        fun path(block: Path.() -> Unit): Path = Path().apply(block)
        when (kind) {
            AudioHIconKind.GEAR -> {
                val center = Offset(w / 2f, h / 2f)
                drawCircle(color, radius = s * 0.27f, center = center, style = stroke)
                drawCircle(color, radius = s * 0.10f, center = center, style = stroke)
                repeat(8) { index ->
                    rotate(index * 45f, center) {
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(w * 0.465f, h * 0.04f),
                            size = Size(w * 0.07f, h * 0.14f),
                            cornerRadius = CornerRadius(w * 0.03f)
                        )
                    }
                }
            }
            AudioHIconKind.HELP -> {
                drawCircle(color, radius = s * 0.40f, style = stroke)
                drawPath(
                    path {
                        moveTo(w * 0.39f, h * 0.38f)
                        cubicTo(w * 0.41f, h * 0.27f, w * 0.65f, h * 0.26f, w * 0.65f, h * 0.42f)
                        cubicTo(w * 0.65f, h * 0.55f, w * 0.50f, h * 0.52f, w * 0.50f, h * 0.65f)
                    },
                    color,
                    style = stroke
                )
                drawCircle(color, radius = s * 0.035f, center = Offset(w * 0.50f, h * 0.76f))
            }
            AudioHIconKind.USB -> {
                drawRoundRect(
                    color,
                    topLeft = Offset(w * 0.32f, h * 0.13f),
                    size = Size(w * 0.36f, h * 0.42f),
                    cornerRadius = CornerRadius(w * 0.09f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.40f, h * 0.13f), Offset(w * 0.40f, h * 0.04f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.60f, h * 0.13f), Offset(w * 0.60f, h * 0.04f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.55f), Offset(w * 0.50f, h * 0.76f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.76f), Offset(w * 0.35f, h * 0.88f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.76f), Offset(w * 0.65f, h * 0.88f), stroke.width, StrokeCap.Round)
            }
            AudioHIconKind.BATTERY -> {
                drawRoundRect(
                    color,
                    topLeft = Offset(w * 0.12f, h * 0.30f),
                    size = Size(w * 0.68f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.08f),
                    style = stroke
                )
                drawRoundRect(
                    color,
                    topLeft = Offset(w * 0.82f, h * 0.42f),
                    size = Size(w * 0.07f, h * 0.16f),
                    cornerRadius = CornerRadius(w * 0.02f)
                )
                drawRoundRect(
                    color,
                    topLeft = Offset(w * 0.20f, h * 0.39f),
                    size = Size(w * 0.32f, h * 0.22f),
                    cornerRadius = CornerRadius(w * 0.03f)
                )
            }
            AudioHIconKind.SHIELD -> {
                drawPath(
                    path {
                        moveTo(w * 0.50f, h * 0.08f)
                        lineTo(w * 0.83f, h * 0.22f)
                        lineTo(w * 0.77f, h * 0.62f)
                        cubicTo(w * 0.72f, h * 0.80f, w * 0.58f, h * 0.90f, w * 0.50f, h * 0.94f)
                        cubicTo(w * 0.42f, h * 0.90f, w * 0.28f, h * 0.80f, w * 0.23f, h * 0.62f)
                        lineTo(w * 0.17f, h * 0.22f)
                        close()
                    },
                    color,
                    style = stroke
                )
                drawPath(
                    path {
                        moveTo(w * 0.36f, h * 0.52f)
                        lineTo(w * 0.46f, h * 0.63f)
                        lineTo(w * 0.66f, h * 0.41f)
                    },
                    color,
                    style = stroke
                )
            }
            AudioHIconKind.LINK_OFF -> {
                drawArc(color, -35f, 100f, false, Offset(w * 0.13f, h * 0.27f), Size(w * 0.40f, h * 0.44f), style = stroke)
                drawArc(color, 145f, 100f, false, Offset(w * 0.47f, h * 0.29f), Size(w * 0.40f, h * 0.44f), style = stroke)
                drawLine(color, Offset(w * 0.22f, h * 0.80f), Offset(w * 0.78f, h * 0.20f), stroke.width, StrokeCap.Round)
            }
            AudioHIconKind.CLOSE -> {
                drawLine(color, Offset(w * 0.26f, h * 0.26f), Offset(w * 0.74f, h * 0.74f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.74f, h * 0.26f), Offset(w * 0.26f, h * 0.74f), stroke.width, StrokeCap.Round)
            }
            AudioHIconKind.BACK -> {
                drawLine(color, Offset(w * 0.64f, h * 0.20f), Offset(w * 0.34f, h * 0.50f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.34f, h * 0.50f), Offset(w * 0.64f, h * 0.80f), stroke.width, StrokeCap.Round)
            }
            AudioHIconKind.CHEVRON -> {
                drawLine(color, Offset(w * 0.38f, h * 0.22f), Offset(w * 0.64f, h * 0.50f), stroke.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.64f, h * 0.50f), Offset(w * 0.38f, h * 0.78f), stroke.width, StrokeCap.Round)
            }
            AudioHIconKind.IMAGE -> {
                drawRoundRect(
                    color,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.08f),
                    style = stroke
                )
                drawCircle(color, radius = w * 0.065f, center = Offset(w * 0.34f, h * 0.38f))
                drawPath(
                    path {
                        moveTo(w * 0.18f, h * 0.72f)
                        lineTo(w * 0.42f, h * 0.48f)
                        lineTo(w * 0.58f, h * 0.64f)
                        lineTo(w * 0.70f, h * 0.54f)
                        lineTo(w * 0.84f, h * 0.70f)
                    },
                    color,
                    style = stroke
                )
            }
            AudioHIconKind.MOTION -> {
                drawCircle(color, radius = s * 0.36f, style = stroke)
                drawPath(
                    path {
                        moveTo(w * 0.43f, h * 0.34f)
                        lineTo(w * 0.70f, h * 0.50f)
                        lineTo(w * 0.43f, h * 0.66f)
                        close()
                    },
                    color
                )
            }
            AudioHIconKind.PALETTE -> {
                drawCircle(color, radius = s * 0.36f, style = stroke)
                drawCircle(color, radius = s * 0.05f, center = Offset(w * 0.38f, h * 0.40f))
                drawCircle(color, radius = s * 0.05f, center = Offset(w * 0.55f, h * 0.34f))
                drawCircle(color, radius = s * 0.05f, center = Offset(w * 0.66f, h * 0.52f))
                drawCircle(color, radius = s * 0.05f, center = Offset(w * 0.46f, h * 0.66f))
            }
            AudioHIconKind.CHECK -> {
                drawPath(
                    path {
                        moveTo(w * 0.22f, h * 0.52f)
                        lineTo(w * 0.42f, h * 0.72f)
                        lineTo(w * 0.78f, h * 0.30f)
                    },
                    color,
                    style = stroke
                )
            }
            AudioHIconKind.LOCK -> {
                drawRoundRect(
                    color,
                    topLeft = Offset(w * 0.20f, h * 0.42f),
                    size = Size(w * 0.60f, h * 0.42f),
                    cornerRadius = CornerRadius(w * 0.09f),
                    style = stroke
                )
                drawArc(
                    color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.31f, h * 0.18f),
                    size = Size(w * 0.38f, h * 0.44f),
                    style = stroke
                )
                drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.50f, h * 0.61f))
            }
            AudioHIconKind.SUN -> {
                drawCircle(color, radius = s * 0.17f, style = stroke)
                repeat(8) { index ->
                    val angle = Math.toRadians(index * 45.0)
                    val x = (w * 0.5f + kotlin.math.cos(angle).toFloat() * w * 0.32f)
                    val y = (h * 0.5f + kotlin.math.sin(angle).toFloat() * h * 0.32f)
                    val x2 = (w * 0.5f + kotlin.math.cos(angle).toFloat() * w * 0.41f)
                    val y2 = (h * 0.5f + kotlin.math.sin(angle).toFloat() * h * 0.41f)
                    drawLine(color, Offset(x, y), Offset(x2, y2), stroke.width, StrokeCap.Round)
                }
            }
            AudioHIconKind.MOON -> {
                drawArc(
                    color,
                    startAngle = 80f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.14f),
                    size = Size(w * 0.58f, h * 0.70f),
                    style = stroke
                )
            }
            AudioHIconKind.AUTO -> {
                drawCircle(color, radius = s * 0.36f, style = stroke)
                drawPath(
                    path {
                        moveTo(w * 0.34f, h * 0.66f)
                        lineTo(w * 0.50f, h * 0.28f)
                        lineTo(w * 0.66f, h * 0.66f)
                    },
                    color,
                    style = stroke
                )
                drawLine(color, Offset(w * 0.40f, h * 0.54f), Offset(w * 0.60f, h * 0.54f), stroke.width, StrokeCap.Round)
            }
            AudioHIconKind.INFO -> {
                drawCircle(color, radius = s * 0.38f, style = stroke)
                drawCircle(color, radius = s * 0.045f, center = Offset(w * 0.50f, h * 0.31f))
                drawLine(
                    color,
                    Offset(w * 0.50f, h * 0.45f),
                    Offset(w * 0.50f, h * 0.70f),
                    stroke.width,
                    StrokeCap.Round
                )
            }
            AudioHIconKind.RESET -> {
                drawArc(
                    color,
                    startAngle = 40f,
                    sweepAngle = 280f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke
                )
                drawPath(
                    path {
                        moveTo(w * 0.22f, h * 0.18f)
                        lineTo(w * 0.24f, h * 0.42f)
                        lineTo(w * 0.46f, h * 0.36f)
                    },
                    color,
                    style = stroke
                )
            }
        }
    }
}
