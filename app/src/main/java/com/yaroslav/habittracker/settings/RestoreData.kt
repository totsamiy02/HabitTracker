package com.yaroslav.habittracker.settings

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.withTransaction
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitCompletion
import com.yaroslav.habittracker.habits.HabitDatabase
import com.yaroslav.habittracker.habits.HabitSnapshot
import com.yaroslav.habittracker.journal.JournalEntry
import com.yaroslav.habittracker.planning.WeeklyGoalChange
import com.yaroslav.habittracker.planning.WeekTaskMove
import com.yaroslav.habittracker.habits.HabitDayLog
import com.yaroslav.habittracker.habits.HabitPause
import com.yaroslav.habittracker.today.FocusPin
import com.yaroslav.habittracker.today.FocusPreset
import com.yaroslav.habittracker.planning.PlanSkip
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.TaskProject
import com.yaroslav.habittracker.tasks.TaskStep
import com.yaroslav.habittracker.work.ShiftReminder
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.timer.SessionHabit
import com.yaroslav.habittracker.work.ShiftTemplate
import com.yaroslav.habittracker.work.WorkCycle
import com.yaroslav.habittracker.work.WorkShift

internal data class BackupCounts(
    val habits: Int,
    val marks: Int,
    val sessions: Int,
    val plans: Int,
    val tasks: Int,
    val shifts: Int = 0,
    val templates: Int = 0,
    val cycles: Int = 0,
    val shiftSkips: Int = 0,
    val archivedHabits: Int = 0,
    val projects: Int = 0,
    val steps: Int = 0,
    val reminders: Int = 0,
    val habitLogs: Int = 0,
    val pauses: Int = 0,
    val focusPins: Int = 0,
    val focusTemplates: Int = 0,
    val journalEntries: Int = 0,
    val goalChanges: Int = 0,
    val weekTaskMoves: Int = 0,
) {
    val hasRecords: Boolean get() = habits + marks + sessions + plans + tasks + shifts + templates + cycles + shiftSkips + projects + steps + reminders + habitLogs + pauses + focusPins + focusTemplates + journalEntries + goalChanges + weekTaskMoves > 0
}

internal fun HabitSnapshot.counts() =
    BackupCounts(
        habits.size, completions.size, sessions.size, plans.size, tasks.size,
        shifts.count { !it.cancelled }, templates.size, cycles.size, shifts.count { it.cancelled },
        habits.count { it.archived }, projects.size, steps.size,
        habits.count { it.reminderMinute != null } + tasks.count { it.reminder != null } + shiftReminders.size,
        habitLogs.size, habitPauses.size, focusPins.size, focusPresets.size,
        journalEntries.size, goalChanges.size, weekTaskMoves.size,
    )

@Dao
internal interface RestoreDao {
    @Query(
        """
        SELECT
            (SELECT count(*) FROM habits) AS habits,
            (SELECT count(*) FROM habits WHERE archived = 1) AS archivedHabits,
            (SELECT count(*) FROM habit_completions) AS marks,
            (SELECT count(*) FROM focus_sessions) AS sessions,
            (SELECT count(*) FROM day_plans) AS plans,
            (SELECT count(*) FROM tasks) AS tasks,
            (SELECT count(*) FROM work_shifts WHERE cancelled = 0) AS shifts,
            (SELECT count(*) FROM shift_templates) AS templates,
            (SELECT count(*) FROM work_cycles) AS cycles,
            (SELECT count(*) FROM work_shifts WHERE cancelled = 1) AS shiftSkips,
            (SELECT count(*) FROM task_projects) AS projects,
            (SELECT count(*) FROM task_steps) AS steps,
            ((SELECT count(*) FROM habits WHERE reminderMinute IS NOT NULL) +
                (SELECT count(*) FROM tasks WHERE reminder_day IS NOT NULL) +
                (SELECT count(*) FROM shift_reminders)) AS reminders,
            (SELECT count(*) FROM habit_day_logs) AS habitLogs,
            (SELECT count(*) FROM habit_pauses) AS pauses,
            (SELECT count(*) FROM focus_pins) AS focusPins,
            (SELECT count(*) FROM focus_presets) AS focusTemplates,
            (SELECT count(*) FROM journal_entries) AS journalEntries,
            (SELECT count(*) FROM weekly_goal_changes) AS goalChanges,
            (SELECT count(*) FROM week_task_moves) AS weekTaskMoves
        """,
    )
    suspend fun counts(): BackupCounts

    @Query("DELETE FROM focus_sessions")
    suspend fun clearSessions()

    @Query("DELETE FROM day_plans")
    suspend fun clearPlans()

    @Query("DELETE FROM habits")
    suspend fun clearHabits()

    @Query("DELETE FROM tasks")
    suspend fun clearTasks()

    @Query("DELETE FROM task_projects")
    suspend fun clearProjects()

    @Query("DELETE FROM shift_reminders")
    suspend fun clearShiftReminders()

    @Query("DELETE FROM reminder_snoozes")
    suspend fun clearSnoozes()

    @Query("DELETE FROM work_shifts")
    suspend fun clearShifts()

    @Query("DELETE FROM shift_templates")
    suspend fun clearTemplates()

    @Query("DELETE FROM work_cycles")
    suspend fun clearCycles()

    @Query("DELETE FROM focus_presets")
    suspend fun clearFocusPresets()

    @Query("DELETE FROM journal_entries")
    suspend fun clearJournal()

    @Insert
    suspend fun insertJournal(items: List<JournalEntry>)

    @Insert
    suspend fun insertGoalChanges(items: List<WeeklyGoalChange>)

    @Insert
    suspend fun insertWeekTaskMoves(items: List<WeekTaskMove>)

    @Insert
    suspend fun insertDayLogs(items: List<HabitDayLog>)

    @Insert
    suspend fun insertPauses(items: List<HabitPause>)

    @Insert
    suspend fun insertFocusPins(items: List<FocusPin>)

    @Insert
    suspend fun insertFocusPresets(items: List<FocusPreset>)

    @Insert
    suspend fun insertCycles(items: List<WorkCycle>)

    @Insert
    suspend fun insertHabits(items: List<Habit>)

    @Insert
    suspend fun insertMarks(items: List<HabitCompletion>)

    @Insert
    suspend fun insertPlans(items: List<DayPlan>)

    @Insert
    suspend fun insertSkips(items: List<PlanSkip>)

    @Insert
    suspend fun insertSessions(items: List<FocusSession>)

    @Insert
    suspend fun insertLinks(items: List<SessionHabit>)

    @Insert
    suspend fun insertTasks(items: List<ChecklistTask>)

    @Insert
    suspend fun insertProjects(items: List<TaskProject>)

    @Insert
    suspend fun insertSteps(items: List<TaskStep>)

    @Insert
    suspend fun insertShiftReminders(items: List<ShiftReminder>)

    @Insert
    suspend fun insertShifts(items: List<WorkShift>)

    @Insert
    suspend fun insertTemplates(items: List<ShiftTemplate>)
}

internal sealed interface RestoreResult {
    data object Applied : RestoreResult
    data object RunningTimer : RestoreResult
    data class Changed(val counts: BackupCounts) : RestoreResult
}

internal class RestoreRepository(private val database: HabitDatabase) {
    private val dao = database.restore()

    suspend fun counts() = dao.counts()

    suspend fun replace(snapshot: HabitSnapshot, expected: BackupCounts): RestoreResult = database.withTransaction {
        if (database.timer().active() != null) return@withTransaction RestoreResult.RunningTimer
        val current = dao.counts()
        if (current != expected) return@withTransaction RestoreResult.Changed(current)

        dao.clearSessions()
        dao.clearPlans()
        dao.clearHabits()
        dao.clearTasks()
        dao.clearProjects()
        dao.clearShiftReminders()
        dao.clearSnoozes()
        dao.clearShifts()
        dao.clearTemplates()
        dao.clearCycles()
        dao.clearFocusPresets()
        dao.clearJournal()
        dao.insertHabits(snapshot.habits)
        dao.insertMarks(snapshot.completions)
        dao.insertPlans(snapshot.plans)
        dao.insertSkips(snapshot.skips)
        dao.insertSessions(snapshot.sessions)
        dao.insertLinks(snapshot.links)
        dao.insertProjects(snapshot.projects)
        dao.insertTasks(snapshot.tasks)
        dao.insertSteps(snapshot.steps)
        dao.insertShiftReminders(snapshot.shiftReminders)
        dao.insertShifts(snapshot.shifts)
        dao.insertTemplates(snapshot.templates)
        dao.insertCycles(snapshot.cycles)
        dao.insertDayLogs(snapshot.habitLogs)
        dao.insertPauses(snapshot.habitPauses)
        dao.insertFocusPins(snapshot.focusPins)
        dao.insertFocusPresets(snapshot.focusPresets)
        dao.insertJournal(snapshot.journalEntries)
        dao.insertGoalChanges(snapshot.goalChanges)
        dao.insertWeekTaskMoves(snapshot.weekTaskMoves)
        RestoreResult.Applied
    }
}
