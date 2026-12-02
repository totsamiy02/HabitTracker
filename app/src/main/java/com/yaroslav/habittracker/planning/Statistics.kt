package com.yaroslav.habittracker.planning

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.yaroslav.habittracker.HabitTrackerApplication
import com.yaroslav.habittracker.calendar.CalendarRepository
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitDatabase
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.work.WORK_FIRST_DATE
import com.yaroslav.habittracker.work.WORK_LAST_DATE
import com.yaroslav.habittracker.work.WorkShift
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal enum class StatsUnit { Week, Month }

internal data class StatsRange(val from: LocalDate, val through: LocalDate) {
    val days: LongRange get() = from.toEpochDay()..through.toEpochDay()

    companion object {
        fun forDate(day: LocalDate, unit: StatsUnit): StatsRange {
            return when (unit) {
                StatsUnit.Month -> {
                    val month = YearMonth.from(day)
                    StatsRange(month.atDay(1), month.atEndOfMonth())
                }
                StatsUnit.Week -> {
                    val monday = day.weekStart()
                    StatsRange(maxOf(monday, WORK_FIRST_DATE), minOf(monday.plusDays(6), WORK_LAST_DATE))
                }
            }
        }
    }
}

internal data class FocusPlan(val day: Long, val event: DayPlan)
internal data class HabitDates(
    val habit: Habit,
    val completed: Set<Long>,
    val goalHistory: List<WeeklyGoalChange> = emptyList(),
)
internal data class WeekGoal(val habit: Habit, val done: Int, val goal: Int)
internal data class GoalWeek(val range: StatsRange, val current: Boolean, val goals: List<WeekGoal>)

internal data class StatisticsData(
    val shifts: List<WorkShift>,
    val plans: List<FocusPlan>,
    val sessions: List<FocusSession>,
    val habits: List<HabitDates>,
) {
    fun amounts(range: StatsRange, work: Boolean): StatsAmounts {
        val days = range.days
        if (work) {
            val selected = shifts.filter { it.day in days }
            return StatsAmounts(
                selected.sumOf { it.planned.paidMinutes * 60_000L },
                selected.sumOf { (it.actual?.paidMinutes ?: 0) * 60_000L },
            )
        }
        return StatsAmounts(
            plans.filter { it.day in days }.sumOf { (it.event.durationMinutes ?: 0) * 60_000L },
            sessions.filter { it.day in days }.sumOf { it.durationMillis },
        )
    }

    fun goalWeeks(range: StatsRange, today: LocalDate): List<GoalWeek> {
        val current = today.weekStart().toEpochDay()
        return generateSequence(range.from.weekStart()) { it.plusWeeks(1) }
            .takeWhile { it <= range.through && it <= today }
            .map { start ->
                val week = StatsRange(start, start.plusDays(6))
                val goals = habits.mapNotNull { item ->
                    val day = start.toEpochDay()
                    if (item.habit.archived && (day >= current || item.goalHistory.isEmpty())) return@mapNotNull null
                    val goal = effectiveWeeklyGoal(item.habit, item.goalHistory, day, current) ?: return@mapNotNull null
                    WeekGoal(item.habit, item.completed.count { it in week.days && it <= today.toEpochDay() }, goal)
                }
                GoalWeek(week, today.toEpochDay() in week.days, goals)
            }.filter { it.goals.isNotEmpty() }.toList()
    }
}

internal data class StatsAmounts(val plan: Long, val actual: Long)

internal fun StatsRange.buckets(unit: StatsUnit): List<StatsRange> {
    val step = if (unit == StatsUnit.Week) 1L else 7L
    return generateSequence(from) { it.plusDays(step) }.takeWhile { it <= through }
        .map { StatsRange(it, minOf(it.plusDays(step - 1), through)) }.toList()
}

internal class StatisticsRepository(private val database: HabitDatabase) {
    private val calendar = CalendarRepository(database)

    fun observe(range: StatsRange) = database.invalidationTracker.createFlow(
        "work_shifts", "work_cycles", "day_plans", "plan_skips", "focus_sessions",
        "session_habits", "habit_completions", "habit_day_logs", "habits", "weekly_goal_changes",
    ).map {
        database.withTransaction {
            val days = range.days
            val schedule = calendar.scheduleInRange(days.first, days.last)
            StatisticsData(
                database.work().schedule().shifts(days.first, days.last),
                days.flatMap { day ->
                    schedule.on(day).filter { it.durationMinutes != null }.map { FocusPlan(day, it) }
                },
                database.calendar().actualSessions(days.first, days.last)
                    .sortedWith(compareByDescending<FocusSession> { it.day }.thenByDescending { it.endedAtMillis }),
                database.habits().allRecords().map { HabitDates(it.habit, it.completedDates(), it.goalHistory) },
            )
        }
    }
}

internal data class WeekState(
    val range: StatsRange,
    val unit: StatsUnit,
    val data: StatisticsData? = null,
    val failed: Boolean = false,
)

internal class WeekViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = StatisticsRepository((application as HabitTrackerApplication).database)
    private data class Query(val date: LocalDate = LocalDate.now(), val unit: StatsUnit = StatsUnit.Week, val attempt: Int = 0)
    private val query = MutableStateFlow(Query())

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = query.flatMapLatest { (date, unit) ->
        val range = StatsRange.forDate(date, unit)
        repository.observe(range).map { WeekState(range, unit, it) }
            .onStart { emit(WeekState(range, unit)) }
            .catch { emit(WeekState(range, unit, failed = true)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000),
        WeekState(StatsRange.forDate(query.value.date, StatsUnit.Week), StatsUnit.Week))

    fun select(unit: StatsUnit) = query.update { it.copy(unit = unit) }

    fun move(direction: Long) = query.update {
        val next = if (it.unit == StatsUnit.Week) it.date.plusWeeks(direction) else it.date.plusMonths(direction)
        if (next in WORK_FIRST_DATE..WORK_LAST_DATE) it.copy(date = next) else it
    }

    fun retry() = query.update { it.copy(attempt = it.attempt + 1) }
}
