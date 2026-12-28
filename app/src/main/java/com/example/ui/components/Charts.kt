package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.DailyActivityPoint
import com.example.core.MasteryDistribution
import com.example.ui.theme.StatusLearning
import com.example.ui.theme.StatusMastered
import com.example.ui.theme.StatusNew
import com.example.ui.theme.StatusReview

@Composable
fun ActivityBarChart(
    points: List<DailyActivityPoint>,
    modifier: Modifier = Modifier
) {
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val maxVal = (points.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
        ) {
            if (points.isEmpty()) return@Canvas
            val slotWidth = size.width / points.size
            val barWidth = (slotWidth * 0.48f).coerceAtMost(32.dp.toPx())
            val maxBarHeight = size.height - 12.dp.toPx()

            points.forEachIndexed { idx, point ->
                val centerX = slotWidth * idx + slotWidth / 2f
                val left = centerX - barWidth / 2f
                // Background track
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(left, 6.dp.toPx()),
                    size = Size(barWidth, maxBarHeight),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                // Active bar
                if (point.count > 0) {
                    val ratio = point.count.toFloat() / maxVal.toFloat()
                    val h = (maxBarHeight * ratio).coerceAtLeast(8.dp.toPx())
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(left, 6.dp.toPx() + (maxBarHeight - h)),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            points.forEach { pt ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        text = pt.count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (pt.count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = pt.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun MasteryDonutChart(
    distribution: MasteryDistribution,
    modifier: Modifier = Modifier
) {
    val total = (distribution.newCount + distribution.learningCount + distribution.reviewCount + distribution.masteredCount)
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val segments = listOf(
        Triple("Mastered", distribution.masteredCount, StatusMastered),
        Triple("Review", distribution.reviewCount, StatusReview),
        Triple("Learning", distribution.learningCount, StatusLearning),
        Triple("New", distribution.newCount, StatusNew)
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Canvas(modifier = Modifier.size(116.dp)) {
            val strokePx = 16.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            if (total == 0) {
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            } else {
                var startAngle = -90f
                segments.forEach { (_, count, color) ->
                    if (count > 0) {
                        val sweep = (count.toFloat() / total.toFloat()) * 360f
                        drawArc(
                            color = color,
                            startAngle = startAngle,
                            sweepAngle = (sweep - 2f).coerceAtLeast(1.5f),
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Butt)
                        )
                        startAngle += sweep
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            segments.forEach { (label, count, color) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = color,
                            shape = CircleShape,
                            modifier = Modifier.size(10.dp)
                        ) {}
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun TrendLineChart(
    values: List<Int>,
    labels: List<String>,
    lineColor: Color = MaterialTheme.colorScheme.tertiary,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val maxVal = (values.maxOrNull() ?: 0).coerceAtLeast(1)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
        ) {
            if (values.size < 2) return@Canvas
            val padH = 12.dp.toPx()
            val padV = 12.dp.toPx()
            val usableW = size.width - padH * 2
            val usableH = size.height - padV * 2

            // subtle horizontal guides
            drawLine(gridColor, Offset(padH, padV), Offset(size.width - padH, padV), strokeWidth = 1f)
            drawLine(gridColor, Offset(padH, padV + usableH / 2f), Offset(size.width - padH, padV + usableH / 2f), strokeWidth = 1f)
            drawLine(gridColor, Offset(padH, size.height - padV), Offset(size.width - padH, size.height - padV), strokeWidth = 1f)

            val stepX = usableW / (values.size - 1)
            val path = Path()
            values.forEachIndexed { idx, value ->
                val x = padH + idx * stepX
                val y = padV + usableH * (1f - (value.toFloat() / maxVal.toFloat()))
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
            values.forEachIndexed { idx, value ->
                val x = padH + idx * stepX
                val y = padV + usableH * (1f - (value.toFloat() / maxVal.toFloat()))
                drawCircle(color = lineColor, radius = 4.dp.toPx(), center = Offset(x, y))
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            labels.forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
