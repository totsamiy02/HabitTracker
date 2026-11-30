package com.yaroslav.habittracker.planning

import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.work.ShiftHours
import com.yaroslav.habittracker.work.WorkShift
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatisticsTest {
    @Test
    fun monthTotalsUseShiftStartDateAndKeepBothPlannedAndConfirmedHours() {
        val date = LocalDate.of(2026, 11, 30)
        val day = date.toEpochDay()
        val shift = WorkShift(1, day, "Ночная", true, ShiftHours(1320, 360, 30),
            actual = ShiftHours(1320, 345, 30))
        val sessions = listOf(FocusSession("session", day + 1, 37_000, null, 55_000))
        val data = StatisticsData(listOf(shift),
            listOf(FocusPlan(day + 1, DayPlan(1, "Чтение", day + 1, 480, durationMinutes = 25))),
            sessions, emptyList())
        val november = StatsRange.forDate(date, StatsUnit.Month)
        val december = StatsRange.forDate(date.plusDays(1), StatsUnit.Month)
        assertEquals(StatsAmounts(450 * 60_000L, 435 * 60_000L), data.amounts(november, work = true))
        assertEquals(StatsAmounts(0, 0), data.amounts(december, work = true))
        assertEquals(StatsAmounts(25 * 60_000L, 37_000), data.amounts(december, work = false))
        assertEquals(december.days.toList(), december.buckets(StatsUnit.Month).flatMap { it.days })
    }

    @Test
    fun goalWeekRetainsMondayMarksWhenMonthStartsOnTuesday() {
        val monday = LocalDate.of(2026, 11, 30)
        val day = monday.toEpochDay()
        val habit = Habit(1, "Чтение", "", weeklyGoal = 2)
        val archived = HabitDates(habit.copy(id = 2, archived = true), setOf(day))
        val data = StatisticsData(emptyList(), emptyList(), emptyList(),
            listOf(HabitDates(habit, setOf(day, day + 2)), archived))
        val month = StatsRange.forDate(monday.plusDays(3), StatsUnit.Month)
        val row = data.goalWeeks(month, monday.plusDays(3)).single()
        assertEquals(monday, row.range.from)
        assertTrue(row.current)
        assertEquals(listOf(WeekGoal(habit, 2, 2)), row.goals)
    }
}
