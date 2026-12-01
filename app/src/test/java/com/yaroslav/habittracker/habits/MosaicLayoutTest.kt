package com.yaroslav.habittracker.habits

import org.junit.Assert.assertEquals
import org.junit.Test

class MosaicLayoutTest {
    @Test
    fun growsAndPreservesPreviousCells() {
        val first = mosaicLayout(16)
        val second = mosaicLayout(17)

        assertEquals(4, mosaicLayout(0).side)
        assertEquals(16L, first.capacity)
        assertEquals(25L, second.capacity)
        for (row in 0 until first.side) {
            for (column in 0 until first.side) {
                assertEquals(first.dayAt(row, column), second.dayAt(row, column))
            }
        }
        assertEquals(17L, second.dayAt(row = 0, column = 4))
    }

    @Test
    fun heartRemainsOneGrowingSilhouetteThroughTwoHundredDays() {
        val expected = listOf(
            Triple(27, 7, 27L),
            Triple(28, 14, 108L),
            Triple(108, 14, 108L),
            Triple(109, 21, 243L),
            Triple(200, 21, 243L),
        )
        for ((days, side, capacity) in expected) {
            val layout = mosaicLayout(days, MosaicTemplate.Heart)
            assertEquals(side, layout.side)
            assertEquals(capacity, layout.capacity)
            val cells = (0 until layout.side).flatMap { row ->
                (0 until layout.side).map { column -> layout.dayAt(row, column) }
            }
            assertEquals(days, cells.count { it in 1L..days.toLong() })
            assertEquals((1L..capacity).toList(), cells.filter { it > 0 }.sorted())
        }
    }

    @Test
    fun everySilhouetteKeepsEarnedCellsAtEachGrowthStep() {
        for (template in MosaicTemplate.entries - MosaicTemplate.Square) {
            for (scale in 1..3) {
                val oldCapacity = template.initialCapacity * scale * scale
                val old = mosaicLayout(oldCapacity, template)
                val grown = mosaicLayout(oldCapacity + 1, template)
                for (row in 0 until old.side) {
                    for (column in 0 until old.side) {
                        val expandedRow = row + row / scale
                        val expandedColumn = column + column / scale
                        assertEquals(old.dayAt(row, column), grown.dayAt(expandedRow, expandedColumn))
                    }
                }
                val accepted = (0 until grown.side).flatMap { row ->
                    (0 until grown.side).map { column -> grown.dayAt(row, column) }.filter { it > 0 }
                }
                assertEquals((1L..grown.capacity).toList(), accepted.sorted())
            }
        }
    }

    @Test
    fun eachCellHasADistinctDayAcrossMultipleStages() {
        for (days in listOf(0, 16, 17, 25, 26, 36, 37, 100, 101)) {
            val layout = mosaicLayout(days)
            val orderedDays = (0 until layout.side).flatMap { row ->
                (0 until layout.side).map { column -> layout.dayAt(row, column) }
            }.sorted()

            assertEquals((1L..layout.capacity).toList(), orderedDays)
        }
    }
}
