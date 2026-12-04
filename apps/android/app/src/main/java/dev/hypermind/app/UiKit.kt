package dev.hypermind.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Small drawing and text helpers shared by the HyperMind screens. */

internal typealias IconDrawing = DrawScope.(Color) -> Unit

internal val IconStroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)

internal fun linePath(vararg points: Pair<Float, Float>, close: Boolean = false): Path = Path().apply {
    moveTo(points[0].first, points[0].second)
    for (index in 1 until points.size) lineTo(points[index].first, points[index].second)
    if (close) close()
}

internal fun DrawScope.line(color: Color, vararg points: Pair<Float, Float>, close: Boolean = false) {
    drawPath(linePath(*points, close = close), color, style = IconStroke)
}

internal fun DrawScope.ring(color: Color, x: Float, y: Float, radius: Float) {
    drawCircle(color, radius, Offset(x, y), style = IconStroke)
}

internal fun DrawScope.arc(color: Color, left: Float, top: Float, size: Float, startAngle: Float, sweepAngle: Float) {
    drawArc(color, startAngle, sweepAngle, false, Offset(left, top), Size(size, size), style = IconStroke)
}

internal fun DrawScope.box(color: Color, left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
    drawRoundRect(color, Offset(left, top), Size(right - left, bottom - top), CornerRadius(radius, radius), style = IconStroke)
}

internal fun DrawScope.dot(color: Color, x: Float, y: Float, radius: Float = 0.95f) {
    drawCircle(color, radius, Offset(x, y))
}

@Composable
internal fun SystemBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = view.context.activity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = true
        }
    }
}

private fun Context.activity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Composable
internal fun Label(
    text: String,
    color: Color,
    size: Int,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size.sp,
        lineHeight = (size * 1.35f).sp,
        fontWeight = weight,
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
    )
}

@Composable
internal fun Icon(drawing: IconDrawing, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val scale = minOf(size.width, size.height) / 24f
        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            drawing(color)
        }
    }
}
