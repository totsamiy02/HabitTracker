package com.yaroslav.habittracker.planning

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitDatabase
import com.yaroslav.habittracker.habits.habitEntryDays
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.taskDays
import com.yaroslav.habittracker.work.WorkShift
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.flow.map

@Entity(
    tableName = "weekly_goal_changes",
    primaryKeys = ["habitId", "startDay"],
    foreignKeys = [ForeignKey(entity = Habit::class, parentColumns = ["id"],
        childColumns = ["habitId"], onDelete = ForeignKey.CASCADE)],
)
data class WeeklyGoalChange(val habitId: Long, val startDay: Long, val target: Int?) {
    internal fun isValid(): Boolean =
        startDay in habitEntryDays && LocalDate.ofEpochDay(startDay).dayOfWeek == DayOfWeek.MONDAY &&
            (target == null || target in 1..7)
}

internal fun effectiveWeeklyGoal(
    habit: Habit,
    history: List<WeeklyGoalChange>,
    weekStart: Long,
    currentWeek: Long,
): Int? {
    val latest = history.filter { it.startDay <= weekStart }.maxByOrNull { it.startDay }
    if (latest != null) return latest.target
    return habit.weeklyGoal.takeIf { history.isEmpty() && weekStart >= currentWeek }
}

@Entity(
    tableName = "week_task_moves",
    primaryKeys = ["taskId", "weekStart"],
    indices = [Index("weekStart")],
    foreignKeys = [ForeignKey(entity = ChecklistTask::class, parentColumns = ["id"],
        childColumns = ["taskId"], onDelete = ForeignKey.CASCADE)],
)
data class WeekTaskMove(val taskId: Long, val weekStart: Long, val toDay: Long) {
    internal fun isValid(): Boolean =
        weekStart in taskDays && toDay in taskDays && toDay >= weekStart + 7 &&
            LocalDate.ofEpochDay(weekStart).dayOfWeek == DayOfWeek.MONDAY
}

@Dao
internal interface WeekReviewDao {
    @Query("SELECT * FROM weekly_goal_changes WHERE habitId = :habitId ORDER BY startDay")
    suspend fun goalHistory(habitId: Long): List<WeeklyGoalChange>

    @Query("SELECT * FROM week_task_moves WHERE weekStart = :week ORDER BY taskId")
    suspend fun moves(week: Long): List<WeekTaskMove>

    @Query("SELECT * FROM tasks ORDER BY id")
    suspend fun tasks(): List<ChecklistTask>

    @Upsert
    suspend fun putGoal(goal: WeeklyGoalChange)

    @Upsert
    suspend fun putMoves(moves: List<WeekTaskMove>)
}

internal data class ReviewGoal(
    val habit: Habit,
    val history: List<WeeklyGoalChange>,
    val goal: Int?,
    val completed: Int,
)

internal data class ReviewedMove(val task: ChecklistTask, val move: WeekTaskMove)

internal data class WeekReview(
    val start: LocalDate,
    val completed: List<ChecklistTask>,
    val open: List<ChecklistTask>,
    val moved: List<ReviewedMove>,
    val shifts: List<WorkShift>,
    val goals: List<ReviewGoal>,
) {
    val plannedMinutes: Int get() = shifts.sumOf { it.planned.paidMinutes }
    val actualMinutes: Int get() = shifts.sumOf { it.actual?.paidMinutes ?: 0 }
}

internal fun ChecklistTask.belongsToReview(days: LongRange): Boolean =
    (plannedDay ?: deadlineDay)?.let { it in days } == true

internal class WeekReviewRepository(private val database: HabitDatabase) {
    private val dao = database.weekReview()

    fun observe(start: LocalDate, today: LocalDate) = database.invalidationTracker.createFlow(
        "tasks", "week_task_moves", "work_shifts", "work_cycles", "weekly_goal_changes", "habits",
        "habit_completions", "habit_day_logs", "focus_sessions", "session_habits",
    ).map { readWeek(start, today) }

    suspend fun readWeek(start: LocalDate, today: LocalDate) = database.withTransaction {
        val first = start.toEpochDay()
        val days = first..first + 6
        val current = today.weekStart().toEpochDay()
        val tasks = dao.tasks()
        val byId = tasks.associateBy { it.id }
        WeekReview(
            start = start,
            completed = tasks.filter { it.done && it.completedDay?.let { day -> day in days } == true }
                .sortedByDescending { it.completedDay },
            open = tasks.filter { !it.done && it.belongsToReview(days) }
                .sortedBy { it.plannedDay ?: it.deadlineDay },
            moved = dao.moves(first).mapNotNull { move ->
                val task = byId[move.taskId] ?: return@mapNotNull null
                if (!task.done && task.belongsToReview(days)) null else ReviewedMove(task, move)
            },
            shifts = database.work().schedule().shifts(first, days.last),
            goals = database.habits().allRecords().mapNotNull { record ->
                val goal = effectiveWeeklyGoal(record.habit, record.goalHistory, first, current)
                if (goal == null && (record.habit.archived || (record.habit.weeklyGoal == null && record.goalHistory.isEmpty()))) {
                    return@mapNotNull null
                }
                if (record.habit.archived && first >= current) return@mapNotNull null
                ReviewGoal(record.habit, record.goalHistory, goal, record.completedDates().count {
                    it in days && it <= today.toEpochDay()
                })
            },
        )
    }

    suspend fun moveTasks(start: LocalDate, today: LocalDate, to: Long, ids: Set<Long>): Int =
        database.withTransaction {
            val first = start.toEpochDay()
            val days = first..first + 6
            require(start.dayOfWeek == DayOfWeek.MONDAY && start <= today.weekStart())
            require(to in taskDays && to > days.last && to >= today.toEpochDay() && ids.isNotEmpty())
            val taskDao = database.tasks()
            val eligible = ids.mapNotNull { taskDao.find(it) }.filter { !it.done && it.belongsToReview(days) }
            for (task in eligible) check(taskDao.update(task.copy(plannedDay = to, touched = true)) == 1)
            dao.putMoves(eligible.map { WeekTaskMove(it.id, first, to) })
            eligible.size
        }

    suspend fun setGoal(id: Long, target: Int?, start: LocalDate, today: LocalDate) = database.withTransaction {
        val current = today.weekStart()
        require(start == current || start == current.plusWeeks(1))
        val change = WeeklyGoalChange(id, start.toEpochDay(), target)
        require(change.isValid())
        val habitDao = database.habits()
        val habit = requireNotNull(habitDao.find(id))
        check(!habit.archived)
        if (start > current && dao.goalHistory(id).isEmpty()) {
            dao.putGoal(WeeklyGoalChange(id, current.toEpochDay(), habit.weeklyGoal))
        }
        dao.putGoal(change)
        if (start == current) check(habitDao.setWeeklyGoal(id, target) == 1)
    }
}
