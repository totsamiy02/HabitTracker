package com.yaroslav.habittracker.habits

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import java.time.LocalDate

internal const val MAX_HABIT_QUANTITY = 9_999
internal const val HABIT_UNIT_LIMIT = 18
internal const val HABIT_RULE_LIMIT = 120
internal val habitEntryDays = LocalDate.of(1900, 1, 1).toEpochDay()..LocalDate.of(2100, 12, 31).toEpochDay()

data class QuantityGoal(val amount: Int, val unit: String, val upperLimit: Boolean) {
    internal fun isValid(): Boolean =
        amount in (if (upperLimit) 0 else 1)..MAX_HABIT_QUANTITY &&
            unit.isNotBlank() && unit.length <= HABIT_UNIT_LIMIT

    internal fun metBy(count: Int): Boolean = if (upperLimit) count <= amount else count >= amount
}

data class FallbackRule(val condition: String, val action: String, val counts: Boolean) {
    internal fun isValid(): Boolean =
        condition.isNotBlank() && condition.length <= HABIT_RULE_LIMIT &&
            action.isNotBlank() && action.length <= HABIT_RULE_LIMIT
}

@Entity(
    tableName = "habit_day_logs",
    primaryKeys = ["habitId", "day"],
    indices = [Index(value = ["habitId", "mosaicSlot"], unique = true)],
    foreignKeys = [ForeignKey(entity = Habit::class, parentColumns = ["id"],
        childColumns = ["habitId"], onDelete = ForeignKey.CASCADE)],
)
data class HabitDayLog(
    val habitId: Long,
    val day: Long,
    val quantity: Int? = null,
    val quantityUnit: String? = null,
    val quantityMet: Boolean? = null,
    val limitConfirmed: Boolean = false,
    val fallback: String? = null,
    val fallbackMet: Boolean = false,
    val mosaicSlot: Long? = null,
    @ColumnInfo(defaultValue = "0") val missed: Boolean = false,
) {
    internal fun isEmpty(): Boolean = quantity == null && fallback == null && mosaicSlot == null
    internal fun isValid(): Boolean =
        day in habitEntryDays && (quantity == null || quantity in 0..MAX_HABIT_QUANTITY) &&
            (quantityUnit == null) == (quantity == null) &&
            (quantityUnit == null || quantityUnit.isNotBlank() && quantityUnit.length <= HABIT_UNIT_LIMIT) &&
            (quantityMet == null || quantity != null) && (!limitConfirmed || quantityMet != null) &&
            (fallback == null || (fallback.isNotBlank() && fallback.length <= HABIT_RULE_LIMIT)) &&
            (!fallbackMet || fallback != null) && (mosaicSlot == null || mosaicSlot in 1..MAX_MOSAIC_CELL) &&
            (!missed || mosaicSlot != null) && !isEmpty()

    internal val completed: Boolean get() = quantityMet == true || fallbackMet
}

@Entity(
    tableName = "habit_pauses",
    primaryKeys = ["habitId", "startDay"],
    indices = [Index(value = ["habitId", "endDay"])],
    foreignKeys = [ForeignKey(entity = Habit::class, parentColumns = ["id"],
        childColumns = ["habitId"], onDelete = ForeignKey.CASCADE)],
)
data class HabitPause(val habitId: Long, val startDay: Long, val endDay: Long) {
    internal fun isValid(): Boolean = startDay in habitEntryDays && endDay in habitEntryDays && startDay <= endDay
    internal fun covers(day: Long): Boolean = day in startDay..endDay
}

internal fun List<HabitPause>.withPause(added: HabitPause): List<HabitPause> =
    (this + added).sortedBy { it.startDay }.fold(mutableListOf()) { merged, pause ->
        val previous = merged.lastOrNull()
        if (previous != null && pause.startDay <= previous.endDay + 1) {
            merged[merged.lastIndex] = previous.copy(endDay = maxOf(previous.endDay, pause.endDay))
        } else {
            merged.add(pause)
        }
        merged
    }
