package com.yaroslav.habittracker.work

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkCycleTest {
    private val date = LocalDate.of(2026, 12, 31)
    private val day = date.toEpochDay()
    private val cycle = WorkCycle(day, 2, "Ночная", true, ShiftHours(1320, 360, 30), 40_000)

    @Test
    fun cycleStartsOnChosenDateAndCrossesMonthAndYear() {
        val schedule = WorkSchedule(cycles = listOf(cycle))
        assertEquals(listOf(day, day + 1, day + 4, day + 5),
            schedule.shifts(day - 1, day + 6).map { it.day })
        val fiveTwo = cycle.copy(onDays = 5)
        assertEquals(listOf(day, day + 1, day + 2, day + 3, day + 4, day + 7),
            schedule.shifts(day - 1, day + 7, listOf(fiveTwo)).map { it.day })
    }

    @Test
    fun previewKeepsExistingManualShiftWithoutDuplicatingTheTimeSlot() {
        val manual = WorkShift(1, day, "Вручную", false, cycle.hours, actual = cycle.hours)
        val schedule = WorkSchedule(listOf(manual))
        val proposed = schedule.withCycle(cycle)
        assertEquals(listOf(manual), schedule.shifts(day, day, proposed))
        assertTrue(schedule.shifts(day + 1, day + 1).isEmpty())
        assertEquals(day + 1, schedule.shifts(day + 1, day + 1, proposed).single().cycleDay)
    }

    @Test
    fun todayPrefersOngoingNightAndThenUpcomingShiftAndUsesCorrectDate() {
        val following = date.plusDays(1)
        val zone = ZoneId.of("Europe/Moscow")
        val schedule = WorkSchedule(cycles = listOf(cycle))
        val running = requireNotNull(schedule.upcoming(following.atTime(5, 59).atZone(zone)))
        assertTrue(running.ongoing)
        assertEquals(day, running.shift.day)
        assertEquals(following, running.openDay)

        val upcoming = requireNotNull(schedule.upcoming(following.atTime(6, 0).atZone(zone)))
        assertFalse(upcoming.ongoing)
        assertEquals(day + 1, upcoming.shift.day)
        assertEquals(following, upcoming.openDay)
        assertNull(WorkSchedule().upcoming(following.atNoon(zone)))
    }

    private fun LocalDate.atNoon(zone: ZoneId) = atTime(12, 0).atZone(zone)
}
