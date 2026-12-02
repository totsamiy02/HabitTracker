package com.yaroslav.habittracker.habits

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R

@Composable
internal fun Mosaic(
    completedDays: Int,
    modifier: Modifier = Modifier,
    highlightNext: Boolean = false,
    emphasizeLast: Boolean = false,
    onMarkToday: (() -> Unit)? = null,
    layout: MosaicLayout = mosaicLayout(completedDays),
    selectedCell: Long? = null,
    onCellTap: ((Long) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val currentCellTap by rememberUpdatedState(onCellTap)

    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val pitch = maxWidth / layout.side
        val next = completedDays.toLong() + 1

        val touch = if (onCellTap == null) Modifier else Modifier.pointerInput(layout) {
            detectTapGestures { point ->
                val step = size.width.toFloat() / layout.side
                val row = (point.y / step).toInt()
                val column = (point.x / step).toInt()
                if (row in 0 until layout.side && column in 0 until layout.side) {
                    val cell = layout.dayAt(row, column)
                    if (cell > 0) currentCellTap?.invoke(cell)
                }
            }
        }
        Canvas(Modifier.fillMaxSize().then(touch)) {
            val step = size.width / layout.side
            val gap = step * 0.16f
            val tile = step - gap
            val corner = CornerRadius(tile * 0.2f)
            val lineWidth = minOf(1.dp.toPx(), tile * 0.12f)

            for (row in 0 until layout.side) {
                for (column in 0 until layout.side) {
                    val cell = layout.dayAt(row, column)
                    if (cell == 0L) continue
                    val day = layout.earningAt(cell)
                    val filled = day <= completedDays
                    val current = highlightNext && day == next
                    val origin = Offset(column * step + gap / 2, row * step + gap / 2)
                    val tileSize = Size(tile, tile)
                    val fill = when {
                        filled -> colors.primary
                        current -> colors.primaryContainer
                        else -> colors.surfaceVariant
                    }

                    drawRoundRect(fill, origin, tileSize, corner)
                    if (!filled) {
                        drawRoundRect(
                            color = if (current) colors.primary else colors.outlineVariant,
                            topLeft = origin,
                            size = tileSize,
                            cornerRadius = corner,
                            style = Stroke(lineWidth),
                        )
                    }
                    if (cell == selectedCell) {
                        drawRoundRect(colors.onPrimary, origin + Offset(lineWidth, lineWidth),
                            Size(tile - 2 * lineWidth, tile - 2 * lineWidth), corner, style = Stroke(lineWidth * 2))
                    }
                    val center = origin + Offset(tile / 2, tile / 2)
                    val arm = tile * 0.15f
                    val stroke = minOf(2.dp.toPx(), tile * 0.1f)
                    if (current) {
                        drawLine(
                            colors.onPrimaryContainer,
                            center - Offset(arm, 0f),
                            center + Offset(arm, 0f),
                            stroke,
                            StrokeCap.Round,
                        )
                        drawLine(
                            colors.onPrimaryContainer,
                            center - Offset(0f, arm),
                            center + Offset(0f, arm),
                            stroke,
                            StrokeCap.Round,
                        )
                    } else if (emphasizeLast && day == completedDays.toLong()) {
                        val bend = center + Offset(-arm * 0.25f, arm * 0.66f)
                        drawLine(
                            colors.onPrimary,
                            center - Offset(arm, 0f),
                            bend,
                            stroke,
                            StrokeCap.Round,
                        )
                        drawLine(
                            colors.onPrimary,
                            bend,
                            center + Offset(arm, -arm * 0.85f),
                            stroke,
                            StrokeCap.Round,
                        )
                    }
                }
            }
        }

        if (highlightNext && onMarkToday != null) {
            val label = stringResource(R.string.habit_mark_today)
            for (row in 0 until layout.side) {
                for (column in 0 until layout.side) {
                    if (layout.dayAt(row, column) == layout.cellFor(next)) {
                        Box(
                            Modifier
                                .offset(x = pitch * column, y = pitch * row)
                                .size(pitch)
                                .semantics { contentDescription = label }
                                .clickable(role = Role.Button, onClick = onMarkToday)
                        )
                    }
                }
            }
        }
    }
}
