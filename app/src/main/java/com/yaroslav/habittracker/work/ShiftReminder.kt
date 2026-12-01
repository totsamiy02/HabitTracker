package com.yaroslav.habittracker.work

import androidx.room.Entity

internal val SHIFT_REMINDER_LEADS = listOf(15, 30, 60, 120)

@Entity(tableName = "shift_reminders", primaryKeys = ["cycle", "key"])
data class ShiftReminder(val cycle: Boolean, val key: Long, val minutesBefore: Int) {
    internal fun isValid(): Boolean = minutesBefore in SHIFT_REMINDER_LEADS &&
        (if (cycle) key in workDays else key > 0)
}

internal fun WorkShift.reminderSetting(minutesBefore: Int): ShiftReminder =
    ShiftReminder(cycleDay != null, cycleDay ?: id, minutesBefore)
