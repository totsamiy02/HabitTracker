package com.yaroslav.habittracker.habits

import kotlin.math.max
import kotlin.math.sqrt

internal const val INITIAL_MOSAIC_SIDE = 4

internal class MosaicLayout(
    completedDays: Int,
    private val template: MosaicTemplate,
    private val order: Map<Long, Long> = emptyMap(),
    allowNext: Boolean = false,
) {
    private val farthestFilled = order.entries.filter { it.value <= completedDays }.maxOfOrNull { it.key } ?: 0L
    private val next = completedDays.toLong() + if (allowNext) 1 else 0
    private val visibleThrough = maxOf(next, farthestFilled, if (allowNext) cellFor(next) else 0L)
    private val previousDays = (visibleThrough - 1).coerceAtLeast(0)

    fun earningAt(cell: Long): Long = order[cell] ?: cell
    fun cellFor(earning: Long): Long = order.entries.firstOrNull { it.value == earning }?.key ?: earning
    private val scale = sqrt((previousDays / template.initialCapacity).toDouble()).toInt() + 1
    val side: Int = if (template == MosaicTemplate.Square) {
        max(INITIAL_MOSAIC_SIDE, sqrt(previousDays.toDouble()).toInt() + 1)
    } else {
        template.initialSide * scale
    }

    val capacity: Long = if (template == MosaicTemplate.Square) {
        side.toLong() * side
    } else {
        template.initialCapacity.toLong() * scale * scale
    }

    /** The day that fills this cell, or zero for cells outside the silhouette. */
    fun dayAt(row: Int, column: Int): Long {
        if (template == MosaicTemplate.Square) {
            val edge = max(row, column)
            if (edge < INITIAL_MOSAIC_SIDE) return 1L + row * INITIAL_MOSAIC_SIDE + column
            return edge.toLong() * edge + addedCellOffset(row, column, edge) + 1
        }

        val tile = template.tileAt(row / scale, column / scale)
        if (tile == 0) return 0
        val tileRow = row % scale
        val tileColumn = column % scale
        val edge = max(tileRow, tileColumn)
        // Each growth step adds a row and a column inside every base tile.
        // Previously earned cells retain their day numbers in the finer grid.
        val previousStage = template.initialCapacity.toLong() * edge * edge
        val cellsPerTile = 2L * edge + 1
        return previousStage + (tile - 1) * cellsPerTile + addedCellOffset(tileRow, tileColumn, edge) + 1
    }

    private fun addedCellOffset(row: Int, column: Int, edge: Int): Int =
        if (column == edge && row < edge) row else edge + column
}

internal fun mosaicLayout(
    completedDays: Int,
    template: MosaicTemplate = MosaicTemplate.Square,
): MosaicLayout = MosaicLayout(completedDays, template)

internal fun HabitProgress.mosaicLayout(
    pattern: MosaicTemplate = habit.mosaicPattern,
    allowNext: Boolean = false,
): MosaicLayout = MosaicLayout(completedDays, pattern, habit.cellOrder().forPattern(pattern), allowNext)
