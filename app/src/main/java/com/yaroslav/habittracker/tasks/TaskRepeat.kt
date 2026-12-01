package com.yaroslav.habittracker.tasks

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal enum class RepeatMode(val code: Int) { Calendar(1), AfterCompletion(2) }
internal enum class RepeatUnit(val code: Int) { Days(1), Weeks(2), Months(3) }

data class TaskRepeat(val mode: Int, val unit: Int, val every: Int, val monthDay: Int? = null) {
    internal fun isValid(): Boolean = when (mode) {
        RepeatMode.Calendar.code -> every == 1 && when (unit) {
            RepeatUnit.Days.code, RepeatUnit.Weeks.code -> monthDay == null
            RepeatUnit.Months.code -> monthDay != null && monthDay in 1..31
            else -> false
        }
        RepeatMode.AfterCompletion.code -> every in 1..99 && monthDay == null &&
            RepeatUnit.entries.any { it.code == unit }
        else -> false
    }
}

internal fun ChecklistTask.nextOccurrence(completedOn: LocalDate): ChecklistTask? {
    val rule = repeat?.takeIf(TaskRepeat::isValid) ?: return null
    val anchorDay = deadlineDay ?: plannedDay ?: completedOn.toEpochDay()
    val anchor = LocalDate.ofEpochDay(anchorDay)
    val next = if (rule.mode == RepeatMode.AfterCompletion.code) {
        when (rule.unit) {
            RepeatUnit.Days.code -> completedOn.plusDays(rule.every.toLong())
            RepeatUnit.Weeks.code -> completedOn.plusWeeks(rule.every.toLong())
            else -> completedOn.plusMonths(rule.every.toLong())
        }
    } else {
        when (rule.unit) {
            RepeatUnit.Days.code -> maxOf(anchor, completedOn).plusDays(1)
            RepeatUnit.Weeks.code -> {
                val elapsed = ChronoUnit.DAYS.between(anchor, completedOn).coerceAtLeast(0)
                anchor.plusWeeks(elapsed / 7 + 1)
            }
            else -> {
                val monthDay = requireNotNull(rule.monthDay)
                val limit = maxOf(anchor, completedOn)
                val current = YearMonth.from(limit)
                val candidate = current.atDay(minOf(monthDay, current.lengthOfMonth()))
                if (candidate.isAfter(limit)) candidate else current.plusMonths(1).let {
                    it.atDay(minOf(monthDay, it.lengthOfMonth()))
                }
            }
        }
    }
    val nextDay = next.toEpochDay()
    if (nextDay !in taskDays) return null
    val offset = nextDay - anchorDay
    return copy(
        id = 0,
        deadlineDay = nextDay.takeIf { deadlineDay != null },
        plannedDay = plannedDay?.plus(offset)?.takeIf { it in taskDays }
            ?: nextDay.takeIf { deadlineDay == null },
        done = false,
        completedDay = null,
        reminder = reminder?.let { it.copy(day = it.day + offset) }?.takeIf(TaskReminder::isValid),
        nextId = null,
        touched = false,
    )
}
