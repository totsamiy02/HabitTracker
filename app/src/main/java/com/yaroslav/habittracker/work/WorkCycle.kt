package com.yaroslav.habittracker.work

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.ZonedDateTime

internal enum class WorkRhythm(val onDays: Int, val period: Int) {
    TwoTwo(2, 4), FiveTwo(5, 7),
}

@Entity(tableName = "work_cycles")
data class WorkCycle(
    @PrimaryKey val startDay: Long,
    val onDays: Int,
    val title: String,
    val night: Boolean,
    @Embedded val hours: ShiftHours,
    val hourlyKopecks: Long?,
) {
    internal val rhythm: WorkRhythm?
        get() = WorkRhythm.entries.firstOrNull { it.onDays == onDays }

    internal fun isValid() = startDay in workDays && rhythm != null &&
        validShiftDetails(title, hours, hourlyKopecks)

    internal fun shiftOn(day: Long): WorkShift? {
        val pattern = rhythm ?: return null
        val offset = day - startDay
        if (offset < 0 || offset % pattern.period >= pattern.onDays) return null
        return WorkShift(
            id = -(day - workDays.first + 1),
            day = day,
            title = title,
            night = night,
            planned = hours,
            hourlyKopecks = hourlyKopecks,
            cycleDay = day,
        )
    }
}

internal data class UpcomingWork(val shift: WorkShift, val openDay: LocalDate, val ongoing: Boolean)

internal class WorkSchedule(
    shifts: List<WorkShift> = emptyList(),
    val cycles: List<WorkCycle> = emptyList(),
) {
    private val overrides = shifts.mapNotNull { it.cycleDay }.toSet()
    private val byDay = shifts.filterNot { it.cancelled }.groupBy { it.day }
    private val savedCycles = shifts.filter { it.cycleDay != null && !it.cancelled }.associateBy { it.cycleDay }
    private val manual = shifts.filter { it.cycleDay == null }.associateBy { it.id }

    fun withCycle(cycle: WorkCycle): List<WorkCycle> =
        if (cycle in cycles) cycles else cycles.filter { it.startDay < cycle.startDay } + cycle

    fun shifts(first: Long, last: Long, rules: List<WorkCycle> = cycles): List<WorkShift> =
        (maxOf(first, workDays.first)..minOf(last, workDays.last)).flatMap { on(it, rules) }

    private fun on(day: Long, rules: List<WorkCycle> = cycles): List<WorkShift> {
        val saved = byDay[day].orEmpty()
        if (day in overrides) return saved
        val index = rules.binarySearchBy(day, selector = WorkCycle::startDay)
        val cycle = rules.getOrNull(if (index < 0) -index - 2 else index)
        val generated = cycle?.shiftOn(day) ?: return saved
        if (saved.any { it.cycleDay == null &&
                it.planned.startMinute == generated.planned.startMinute &&
                it.planned.endMinute == generated.planned.endMinute
            }) return saved
        return (saved + generated).sortedBy { it.hours.startMinute }
    }

    fun forReminder(setting: ShiftReminder): WorkShift? = if (setting.cycle) {
        savedCycles[setting.key] ?: on(setting.key).firstOrNull { it.cycleDay == setting.key }
    } else manual[setting.key]

    fun upcoming(now: ZonedDateTime): UpcomingWork? {
        val today = now.toLocalDate()
        val day = today.toEpochDay()
        if (day !in workDays) return null
        for (date in maxOf(day - 1, workDays.first)..day) {
            for (shift in on(date)) {
                if (shift.actual != null) continue
                val start = shift.startAt(now)
                val endDate = LocalDate.ofEpochDay(date + if (shift.hours.crossesMidnight) 1 else 0)
                val end = endDate.atMinute(shift.hours.endMinute).atZone(now.zone)
                if (now >= start && now < end) return UpcomingWork(shift, today, ongoing = true)
            }
        }
        val last = if (cycles.isEmpty()) byDay.keys.maxOrNull() ?: return null else workDays.last
        for (date in day..last) {
            val next = on(date).filter { it.actual == null && it.startAt(now) > now }
                .minByOrNull { it.hours.startMinute }
            if (next != null) return UpcomingWork(next, LocalDate.ofEpochDay(date), ongoing = false)
        }
        return null
    }
}

private fun WorkShift.startAt(now: ZonedDateTime) =
    LocalDate.ofEpochDay(day).atMinute(hours.startMinute).atZone(now.zone)

private fun LocalDate.atMinute(minute: Int) = atTime(minute / 60, minute % 60)
