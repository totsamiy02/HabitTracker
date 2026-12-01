package com.yaroslav.habittracker.tasks

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskRepeatTest {
    @Test
    fun calendarMonthKeepsChosenDayAndDateOffsets() {
        val due = LocalDate.of(2026, 12, 15)
        val day = due.toEpochDay()
        val task = ChecklistTask(
            title = "Internet", plannedDay = day - 3, deadlineDay = day,
            reminder = TaskReminder(day - 2, 19 * 60),
            repeat = TaskRepeat(RepeatMode.Calendar.code, RepeatUnit.Months.code, 1, 15),
        )
        val next = requireNotNull(task.nextOccurrence(due.minusWeeks(2)))
        assertEquals(due.plusMonths(1).toEpochDay(), next.deadlineDay)
        assertEquals(due.plusMonths(1).minusDays(3).toEpochDay(), next.plannedDay)
        assertEquals(TaskReminder(due.plusMonths(1).minusDays(2).toEpochDay(), 19 * 60), next.reminder)
    }

    @Test
    fun shortMonthsDoNotChangeTheCalendarDay() {
        val january = LocalDate.of(2026, 1, 31)
        val task = ChecklistTask(title = "Last day", deadlineDay = january.toEpochDay(),
            repeat = TaskRepeat(RepeatMode.Calendar.code, RepeatUnit.Months.code, 1, 31))
        val february = requireNotNull(task.nextOccurrence(january))
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), february.deadlineDay)
        assertEquals(LocalDate.of(2026, 3, 31).toEpochDay(),
            february.nextOccurrence(LocalDate.of(2026, 2, 28))?.deadlineDay)
    }

    @Test
    fun afterCompletionUsesActualDateAndWeeklyRepeatKeepsWeekday() {
        val oldDay = LocalDate.of(2026, 12, 1)
        val done = oldDay.plusDays(4)
        val task = ChecklistTask(title = "Filter", plannedDay = oldDay.toEpochDay(),
            repeat = TaskRepeat(RepeatMode.AfterCompletion.code, RepeatUnit.Months.code, 1))
        val next = requireNotNull(task.nextOccurrence(done))
        assertEquals(done.plusMonths(1).toEpochDay(), next.plannedDay)
        assertNull(next.deadlineDay)
        val weekly = task.copy(repeat = TaskRepeat(RepeatMode.Calendar.code, RepeatUnit.Weeks.code, 1))
        assertEquals(oldDay.plusWeeks(3).toEpochDay(), weekly.nextOccurrence(oldDay.plusDays(17))?.plannedDay)
    }

    @Test
    fun plannedAndOverdueDoNotDuplicateTheSameTask() {
        val day = LocalDate.of(2026, 12, 1).toEpochDay()
        val prior = ChecklistTask(1, "Overdue", deadlineDay = day - 1, plannedDay = day)
        val scheduled = ChecklistTask(2, "Start", deadlineDay = day + 3, plannedDay = day)
        val lists = listOf(prior, scheduled).dueTasks(day)
        assertEquals(listOf(prior), lists.overdue)
        assertEquals(listOf(scheduled), lists.today)
    }
}
