package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.data.model.SpeedSample
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.ObsidianOutlineSubtle

@Composable
fun SpeedSparklineCanvas(
    samples: List<SpeedSample>,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(78.dp)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Horizontal telemetry guide lines
        for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(
                color = ObsidianOutlineSubtle,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx()
            )
        }

        if (samples.size < 2) {
            drawLine(
                color = ElectricCyan.copy(alpha = 0.25f),
                start = Offset(0f, h - 6.dp.toPx()),
                end = Offset(w, h - 6.dp.toPx()),
                strokeWidth = 1.5.dp.toPx()
            )
            return@Canvas
        }

        val maxVal = samples.maxOf {
            maxOf(it.downloadBytesPerSec, it.uploadBytesPerSec)
        }.coerceAtLeast(1024L).toFloat()

        val stepX = w / (samples.size - 1).coerceAtLeast(1)
        val topPadding = 8.dp.toPx()
        val bottomPadding = 6.dp.toPx()
        val usableHeight = (h - topPadding - bottomPadding).coerceAtLeast(1f)

        val downPath = Path()
        val downFillPath = Path()
        val upPath = Path()

        samples.forEachIndexed { index, sample ->
            val x = index * stepX
            val downY = topPadding + usableHeight * (1f - (sample.downloadBytesPerSec / maxVal).coerceIn(0f, 1f))
            val upY = topPadding + usableHeight * (1f - (sample.uploadBytesPerSec / maxVal).coerceIn(0f, 1f))

            if (index == 0) {
                downPath.moveTo(x, downY)
                downFillPath.moveTo(x, h)
                downFillPath.lineTo(x, downY)
                upPath.moveTo(x, upY)
            } else {
                downPath.lineTo(x, downY)
                downFillPath.lineTo(x, downY)
                upPath.lineTo(x, upY)
            }
        }
        downFillPath.lineTo(w, h)
        downFillPath.close()

        // Download area fill
        drawPath(
            path = downFillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    ElectricCyan.copy(alpha = 0.24f),
                    ElectricCyan.copy(alpha = 0.0f)
                )
            )
        )

        // Download line
        drawPath(
            path = downPath,
            color = ElectricCyan,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // Upload line
        drawPath(
            path = upPath,
            color = EmeraldShield.copy(alpha = 0.85f),
            style = Stroke(
                width = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}
