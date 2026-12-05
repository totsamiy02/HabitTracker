package com.yaroslav.habittracker.habits

import kotlin.math.max
import kotlin.math.sqrt

internal const val INITIAL_MOSAIC_SIDE = 4

data class MosaicDay(val day: Long, val slot: Long, val missed: Boolean)

internal class MosaicLayout(
    private val completedDays: Int,
    private val template: MosaicTemplate,
    private val order: Map<Long, Long> = emptyMap(),
    allowNext: Boolean = false,
    days: List<MosaicDay>? = null,
) {
    private val bySlot = days?.associateBy(MosaicDay::slot)
    private val cellBySlot = order.entries.associate { (cell, slot) -> slot to cell }
    val nextSlot = if (bySlot == null) completedDays.toLong() + 1
        else (1L..bySlot.size.toLong() + 1).first { it !in bySlot }
    val nextCell = cellFor(nextSlot)
    private val lastSlot = bySlot?.keys?.maxOrNull() ?: completedDays.toLong()
    private val farthestPlaced = order.entries.filter { (_, slot) ->
        if (bySlot == null) slot <= completedDays else slot in bySlot
    }.maxOfOrNull { it.key } ?: 0L
    private val visibleThrough = maxOf(lastSlot, farthestPlaced, if (allowNext) maxOf(nextSlot, nextCell) else 0L)
    private val previousDays = (visibleThrough - 1).coerceAtLeast(0)

    fun earningAt(cell: Long): Long = order[cell] ?: cell
    fun cellFor(earning: Long): Long = cellBySlot[earning] ?: earning
    fun markAt(cell: Long): MosaicDay? = bySlot?.get(earningAt(cell))
    fun isFilled(cell: Long): Boolean =
        if (bySlot == null) earningAt(cell) <= completedDays else markAt(cell)?.missed == false
    fun isOccupied(cell: Long): Boolean = isFilled(cell) || markAt(cell)?.missed == true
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
): MosaicLayout = MosaicLayout(completedDays, pattern, habit.cellOrder().forPattern(pattern), allowNext, mosaicDays)
