package com.yaroslav.habittracker.habits

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yaroslav.habittracker.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun Mosaic(
    completedDays: Int,
    modifier: Modifier = Modifier,
    highlightNext: Boolean = false,
    emphasizeDay: Long? = null,
    onMarkToday: (() -> Unit)? = null,
    layout: MosaicLayout = mosaicLayout(completedDays),
    selectedCell: Long? = null,
    onCellTap: ((Long) -> Unit)? = null,
    onCellDoubleTap: ((Long) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val currentCellTap by rememberUpdatedState(onCellTap)
    val currentCellDoubleTap by rememberUpdatedState(onCellDoubleTap)

    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val pitch = maxWidth / layout.side
        val acceptsDoubleTap = onCellDoubleTap != null
        val touch = if (onCellTap == null) Modifier else Modifier.pointerInput(layout, acceptsDoubleTap) {
            coroutineScope {
                var pendingTap: Job? = null
                var pendingCell: Long? = null
                val timeout = viewConfiguration.doubleTapTimeoutMillis
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    val step = size.width.toFloat() / layout.side
                    val row = (up.position.y / step).toInt()
                    val column = (up.position.x / step).toInt()
                    if (row !in 0 until layout.side || column !in 0 until layout.side) return@awaitEachGesture
                    val cell = layout.dayAt(row, column)
                    if (cell == 0L) return@awaitEachGesture
                    up.consume()
                    if (!acceptsDoubleTap) {
                        currentCellTap?.invoke(cell)
                    } else {
                        val first = pendingCell
                        pendingTap?.cancel()
                        pendingCell = null
                        if (first == cell && up.uptimeMillis - down.uptimeMillis <= timeout) {
                            currentCellDoubleTap?.invoke(cell)
                        } else {
                            first?.let { currentCellTap?.invoke(it) }
                            pendingCell = cell
                            pendingTap = launch {
                                delay(timeout)
                                pendingCell = null
                                currentCellTap?.invoke(cell)
                            }
                        }
                    }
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
                    val mark = layout.markAt(cell)
                    val filled = layout.isFilled(cell)
                    val missed = mark?.missed == true
                    val current = highlightNext && cell == layout.nextCell
                    val origin = Offset(column * step + gap / 2, row * step + gap / 2)
                    val tileSize = Size(tile, tile)
                    val fill = when {
                        missed -> colors.errorContainer
                        filled -> colors.primary
                        current -> colors.primaryContainer
                        else -> colors.surfaceVariant
                    }

                    drawRoundRect(fill, origin, tileSize, corner)
                    if (!filled) {
                        drawRoundRect(
                            color = when {
                                missed -> colors.error
                                current -> colors.primary
                                else -> colors.outlineVariant
                            },
                            topLeft = origin,
                            size = tileSize,
                            cornerRadius = corner,
                            style = Stroke(lineWidth),
                        )
                    }
                    if (cell == selectedCell) {
                        drawRoundRect(if (filled) colors.onPrimary else colors.onErrorContainer, origin + Offset(lineWidth, lineWidth),
                            Size(tile - 2 * lineWidth, tile - 2 * lineWidth), corner, style = Stroke(lineWidth * 2))
                    }
                    val center = origin + Offset(tile / 2, tile / 2)
                    val arm = tile * 0.15f
                    val stroke = minOf(2.dp.toPx(), tile * 0.1f)
                    if (missed) {
                        drawLine(colors.onErrorContainer, center - Offset(arm, arm), center + Offset(arm, arm), stroke, StrokeCap.Round)
                        drawLine(colors.onErrorContainer, center - Offset(arm, -arm), center + Offset(arm, -arm), stroke, StrokeCap.Round)
                    } else if (current) {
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
                    } else if (filled && emphasizeDay != null && mark?.day == emphasizeDay) {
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
                    if (layout.dayAt(row, column) == layout.nextCell) {
                        Box(
                            Modifier
                                .offset(x = pitch * column, y = pitch * row)
                                .size(pitch)
                                .semantics {
                                    contentDescription = label
                                    role = Role.Button
                                    onClick(label) { onMarkToday(); true }
                                }
                        )
                    }
                }
            }
        }
    }
}
