package com.vian.agent.ui.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 浏览器专用矢量图标集（Kiln Porcelain 窑瓷线性几何）。
 *
 * 项目不引入 material-icons-extended 体积包，所有浏览器图标用轻量化 Canvas 路径绘制，
 * 与左侧导航轨及页眉几何保持一致的笔触比例与圆角端点，并完整响应浅/深双主题 tint。
 */
object BrowserIcons {

    @Composable
    fun Back(tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val stroke = Stroke(width = s * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val midY = s * 0.50f
            drawLine(tint, Offset(s * 0.80f, midY), Offset(s * 0.22f, midY), stroke.width, StrokeCap.Round)
            val head = Path().apply {
                moveTo(s * 0.48f, s * 0.22f)
                lineTo(s * 0.20f, midY)
                lineTo(s * 0.48f, s * 0.78f)
            }
            drawPath(head, tint, style = stroke)
        }
    }

    @Composable
    fun Forward(tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val stroke = Stroke(width = s * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val midY = s * 0.50f
            drawLine(tint, Offset(s * 0.20f, midY), Offset(s * 0.78f, midY), stroke.width, StrokeCap.Round)
            val head = Path().apply {
                moveTo(s * 0.52f, s * 0.22f)
                lineTo(s * 0.80f, midY)
                lineTo(s * 0.52f, s * 0.78f)
            }
            drawPath(head, tint, style = stroke)
        }
    }

    @Composable
    fun Reload(tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.10f
            val pad = s * 0.18f
            val arcSize = s - pad * 2f
            drawArc(
                color = tint,
                startAngle = -55f,
                sweepAngle = 295f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = Size(arcSize, arcSize),
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            val arrow = Path().apply {
                moveTo(s * 0.64f, s * 0.14f)
                lineTo(s * 0.84f, s * 0.20f)
                lineTo(s * 0.74f, s * 0.39f)
            }
            drawPath(arrow, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Close(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.11f
            val pad = s * 0.24f
            drawLine(tint, Offset(pad, pad), Offset(s - pad, s - pad), sw, StrokeCap.Round)
            drawLine(tint, Offset(s - pad, pad), Offset(pad, s - pad), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Home(tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val roof = Path().apply {
                moveTo(s * 0.15f, s * 0.48f)
                lineTo(s * 0.50f, s * 0.18f)
                lineTo(s * 0.85f, s * 0.48f)
            }
            drawPath(roof, tint, style = stroke)
            val body = Path().apply {
                moveTo(s * 0.24f, s * 0.44f)
                lineTo(s * 0.24f, s * 0.82f)
                lineTo(s * 0.76f, s * 0.82f)
                lineTo(s * 0.76f, s * 0.44f)
            }
            drawPath(body, tint, style = stroke)
            drawLine(tint, Offset(s * 0.44f, s * 0.82f), Offset(s * 0.44f, s * 0.58f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.56f, s * 0.82f), Offset(s * 0.56f, s * 0.58f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.44f, s * 0.58f), Offset(s * 0.56f, s * 0.58f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Plus(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.11f
            val mid = s * 0.50f
            val pad = s * 0.20f
            drawLine(tint, Offset(mid, pad), Offset(mid, s - pad), sw, StrokeCap.Round)
            drawLine(tint, Offset(pad, mid), Offset(s - pad, mid), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Search(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.10f
            drawCircle(
                color = tint,
                radius = s * 0.27f,
                center = Offset(s * 0.43f, s * 0.43f),
                style = Stroke(width = sw),
            )
            drawLine(tint, Offset(s * 0.63f, s * 0.63f), Offset(s * 0.84f, s * 0.84f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Lock(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            drawArc(
                color = tint,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(s * 0.30f, s * 0.16f),
                size = Size(s * 0.40f, s * 0.38f),
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            drawLine(tint, Offset(s * 0.30f, s * 0.35f), Offset(s * 0.30f, s * 0.46f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.70f, s * 0.35f), Offset(s * 0.70f, s * 0.46f), sw, StrokeCap.Round)
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.20f, s * 0.46f),
                size = Size(s * 0.60f, s * 0.40f),
                cornerRadius = CornerRadius(s * 0.10f, s * 0.10f),
                style = Stroke(width = sw),
            )
        }
    }

    @Composable
    fun Warning(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val tri = Path().apply {
                moveTo(s * 0.50f, s * 0.15f)
                lineTo(s * 0.86f, s * 0.82f)
                lineTo(s * 0.14f, s * 0.82f)
                close()
            }
            drawPath(tri, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
            drawLine(tint, Offset(s * 0.50f, s * 0.40f), Offset(s * 0.50f, s * 0.60f), sw, StrokeCap.Round)
            drawCircle(tint, radius = sw * 0.55f, center = Offset(s * 0.50f, s * 0.72f))
        }
    }

    @Composable
    fun Lan(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.09f
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.16f, s * 0.20f),
                size = Size(s * 0.68f, s * 0.44f),
                cornerRadius = CornerRadius(s * 0.08f, s * 0.08f),
                style = Stroke(width = sw),
            )
            drawLine(tint, Offset(s * 0.50f, s * 0.64f), Offset(s * 0.50f, s * 0.82f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.24f, s * 0.82f), Offset(s * 0.76f, s * 0.82f), sw, StrokeCap.Round)
            drawCircle(tint, radius = sw * 0.55f, center = Offset(s * 0.34f, s * 0.42f))
            drawCircle(tint, radius = sw * 0.55f, center = Offset(s * 0.50f, s * 0.42f))
            drawCircle(tint, radius = sw * 0.55f, center = Offset(s * 0.66f, s * 0.42f))
        }
    }

    @Composable
    fun Star(tint: Color, filled: Boolean, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val cx = s * 0.5f
            val cy = s * 0.52f
            val outer = s * 0.38f
            val inner = s * 0.17f
            val path = Path()
            for (i in 0 until 10) {
                val angle = (-90.0 + i * 36.0) * PI / 180.0
                val r = if (i % 2 == 0) outer else inner
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            if (filled) {
                drawPath(path, tint, style = Fill)
            } else {
                drawPath(path, tint, style = Stroke(width = s * 0.09f, join = StrokeJoin.Round))
            }
        }
    }

    @Composable
    fun Sidebar(tint: Color, active: Boolean = false, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.09f
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.14f, s * 0.18f),
                size = Size(s * 0.72f, s * 0.64f),
                cornerRadius = CornerRadius(s * 0.10f, s * 0.10f),
                style = Stroke(width = sw),
            )
            if (active) {
                drawRoundRect(
                    color = tint.copy(alpha = 0.24f),
                    topLeft = Offset(s * 0.58f, s * 0.21f),
                    size = Size(s * 0.25f, s * 0.58f),
                    cornerRadius = CornerRadius(s * 0.05f, s * 0.05f),
                )
            }
            drawLine(tint, Offset(s * 0.58f, s * 0.18f), Offset(s * 0.58f, s * 0.82f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun MoreVert(tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val r = s * 0.085f
            val cx = s * 0.5f
            drawCircle(tint, radius = r, center = Offset(cx, s * 0.24f))
            drawCircle(tint, radius = r, center = Offset(cx, s * 0.50f))
            drawCircle(tint, radius = r, center = Offset(cx, s * 0.76f))
        }
    }

    /** 四角星芒（Ego Agent 标记 / AI 伴读）。 */
    @Composable
    fun Sparkle(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val c = s * 0.5f
            val path = Path().apply {
                moveTo(c, s * 0.08f)
                quadraticTo(c, c, s * 0.92f, c)
                quadraticTo(c, c, c, s * 0.92f)
                quadraticTo(c, c, s * 0.08f, c)
                quadraticTo(c, c, c, s * 0.08f)
                close()
            }
            drawPath(path, tint, style = Fill)
        }
    }

    @Composable
    fun Globe(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.09f
            val c = Offset(s * 0.5f, s * 0.5f)
            val r = s * 0.36f
            drawCircle(tint, radius = r, center = c, style = Stroke(width = sw))
            drawLine(tint, Offset(c.x - r, c.y), Offset(c.x + r, c.y), sw)
            drawOval(
                color = tint,
                topLeft = Offset(c.x - r * 0.48f, c.y - r),
                size = Size(r * 0.96f, r * 2f),
                style = Stroke(width = sw),
            )
        }
    }

    @Composable
    fun Incognito(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            // 简洁礼帽 + 镜片几何
            drawLine(tint, Offset(s * 0.12f, s * 0.44f), Offset(s * 0.88f, s * 0.44f), sw, StrokeCap.Round)
            val hat = Path().apply {
                moveTo(s * 0.24f, s * 0.44f)
                lineTo(s * 0.34f, s * 0.18f)
                lineTo(s * 0.66f, s * 0.18f)
                lineTo(s * 0.76f, s * 0.44f)
            }
            drawPath(hat, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
            drawCircle(tint, radius = s * 0.13f, center = Offset(s * 0.32f, s * 0.68f), style = Stroke(width = sw))
            drawCircle(tint, radius = s * 0.13f, center = Offset(s * 0.68f, s * 0.68f), style = Stroke(width = sw))
            drawLine(tint, Offset(s * 0.45f, s * 0.68f), Offset(s * 0.55f, s * 0.68f), sw)
        }
    }

    @Composable
    fun Desktop(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.12f, s * 0.18f),
                size = Size(s * 0.76f, s * 0.50f),
                cornerRadius = CornerRadius(s * 0.08f, s * 0.08f),
                style = Stroke(width = sw),
            )
            drawLine(tint, Offset(s * 0.50f, s * 0.68f), Offset(s * 0.50f, s * 0.84f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.32f, s * 0.84f), Offset(s * 0.68f, s * 0.84f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Mobile(tint: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.26f, s * 0.12f),
                size = Size(s * 0.48f, s * 0.76f),
                cornerRadius = CornerRadius(s * 0.10f, s * 0.10f),
                style = Stroke(width = sw),
            )
            drawLine(tint, Offset(s * 0.44f, s * 0.76f), Offset(s * 0.56f, s * 0.76f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun ChevronUp(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val p = Path().apply {
                moveTo(s * 0.22f, s * 0.64f)
                lineTo(s * 0.50f, s * 0.34f)
                lineTo(s * 0.78f, s * 0.64f)
            }
            drawPath(p, tint, style = Stroke(width = s * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ChevronDown(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val p = Path().apply {
                moveTo(s * 0.22f, s * 0.36f)
                lineTo(s * 0.50f, s * 0.66f)
                lineTo(s * 0.78f, s * 0.36f)
            }
            drawPath(p, tint, style = Stroke(width = s * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Trash(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            drawLine(tint, Offset(s * 0.18f, s * 0.26f), Offset(s * 0.82f, s * 0.26f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.38f, s * 0.16f), Offset(s * 0.62f, s * 0.16f), sw, StrokeCap.Round)
            val body = Path().apply {
                moveTo(s * 0.26f, s * 0.26f)
                lineTo(s * 0.31f, s * 0.84f)
                lineTo(s * 0.69f, s * 0.84f)
                lineTo(s * 0.74f, s * 0.26f)
            }
            drawPath(body, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
            drawLine(tint, Offset(s * 0.43f, s * 0.42f), Offset(s * 0.43f, s * 0.70f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.57f, s * 0.42f), Offset(s * 0.57f, s * 0.70f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Download(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            drawLine(tint, Offset(s * 0.50f, s * 0.16f), Offset(s * 0.50f, s * 0.64f), sw, StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(s * 0.30f, s * 0.46f)
                lineTo(s * 0.50f, s * 0.66f)
                lineTo(s * 0.70f, s * 0.46f)
            }
            drawPath(arrow, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(s * 0.20f, s * 0.82f), Offset(s * 0.80f, s * 0.82f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun History(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            drawCircle(tint, radius = s * 0.36f, center = Offset(s * 0.50f, s * 0.50f), style = Stroke(width = sw))
            drawLine(tint, Offset(s * 0.50f, s * 0.28f), Offset(s * 0.50f, s * 0.52f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.50f, s * 0.52f), Offset(s * 0.68f, s * 0.60f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Check(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val p = Path().apply {
                moveTo(s * 0.20f, s * 0.52f)
                lineTo(s * 0.42f, s * 0.74f)
                lineTo(s * 0.82f, s * 0.28f)
            }
            drawPath(p, tint, style = Stroke(width = s * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Shield(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val path = Path().apply {
                moveTo(s * 0.50f, s * 0.12f)
                lineTo(s * 0.82f, s * 0.24f)
                lineTo(s * 0.82f, s * 0.52f)
                quadraticTo(s * 0.82f, s * 0.76f, s * 0.50f, s * 0.88f)
                quadraticTo(s * 0.18f, s * 0.76f, s * 0.18f, s * 0.52f)
                lineTo(s * 0.18f, s * 0.24f)
                close()
            }
            drawPath(path, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Camera(tint: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Canvas(modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.12f, s * 0.28f),
                size = Size(s * 0.76f, s * 0.54f),
                cornerRadius = CornerRadius(s * 0.10f, s * 0.10f),
                style = Stroke(width = sw),
            )
            val topBump = Path().apply {
                moveTo(s * 0.34f, s * 0.28f)
                lineTo(s * 0.40f, s * 0.18f)
                lineTo(s * 0.60f, s * 0.18f)
                lineTo(s * 0.66f, s * 0.28f)
            }
            drawPath(topBump, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
            drawCircle(
                color = tint,
                radius = s * 0.14f,
                center = Offset(s * 0.50f, s * 0.55f),
                style = Stroke(width = sw),
            )
        }
    }
}
