package com.yaroslav.habittracker.habits

internal const val MAX_MOSAIC_CELL = 1_000_000L

/** Keys are stable layout cell numbers and values are the days that fill them. */
internal class MosaicOrder private constructor(private val patterns: Map<MosaicTemplate, Map<Long, Long>>) {
    fun forPattern(pattern: MosaicTemplate): Map<Long, Long> = patterns[pattern].orEmpty()

    fun swap(pattern: MosaicTemplate, from: Long, to: Long): MosaicOrder {
        require(from in 1..MAX_MOSAIC_CELL && to in 1..MAX_MOSAIC_CELL)
        val cells = forPattern(pattern).toMutableMap()
        val previous = cells[from] ?: from
        val next = cells[to] ?: to
        cells[from] = next
        cells[to] = previous
        return MosaicOrder(patterns + (pattern to cells.filter { (cell, day) -> cell != day }))
    }

    fun encode(): String = patterns.entries.sortedBy { it.key.id }.filter { it.value.isNotEmpty() }
        .joinToString("|") { (pattern, cells) ->
            pattern.id + ":" + cells.toSortedMap().entries.joinToString(",") { (cell, day) ->
                cell.toString() + "=" + day
            }
        }

    companion object {
        val Empty = MosaicOrder(emptyMap())

        fun decode(encoded: String): MosaicOrder? {
            if (encoded.isEmpty()) return Empty
            val patterns = mutableMapOf<MosaicTemplate, Map<Long, Long>>()
            for (record in encoded.split('|')) {
                val parts = record.split(':', limit = 2)
                val pattern = MosaicTemplate.fromId(parts.first()) ?: return null
                if (pattern in patterns || parts.size != 2) return null
                val cells = mutableMapOf<Long, Long>()
                for (pair in parts[1].split(',')) {
                    val numbers = pair.split('=', limit = 2)
                    val cell = numbers.first().toLongOrNull() ?: return null
                    val day = numbers.getOrNull(1)?.toLongOrNull() ?: return null
                    if (cell !in 1..MAX_MOSAIC_CELL || day !in 1..MAX_MOSAIC_CELL || cell == day || cells.put(cell, day) != null) {
                        return null
                    }
                }
                if (cells.keys != cells.values.toSet()) return null
                patterns[pattern] = cells
            }
            return MosaicOrder(patterns)
        }
    }
}

internal fun Habit.cellOrder(): MosaicOrder = MosaicOrder.decode(mosaicOrder) ?: MosaicOrder.Empty
