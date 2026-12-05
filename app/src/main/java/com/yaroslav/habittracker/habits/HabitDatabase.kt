package com.yaroslav.habittracker.habits

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.Junction
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import com.yaroslav.habittracker.calendar.CalendarDao
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.journal.JournalDao
import com.yaroslav.habittracker.journal.JournalEntry
import com.yaroslav.habittracker.planning.WeekReviewDao
import com.yaroslav.habittracker.planning.WeekTaskMove
import com.yaroslav.habittracker.planning.WeeklyGoalChange
import com.yaroslav.habittracker.planning.effectiveWeeklyGoal
import com.yaroslav.habittracker.today.DayFocusDao
import com.yaroslav.habittracker.today.FocusPin
import com.yaroslav.habittracker.today.FocusPreset
import com.yaroslav.habittracker.planning.PlanSkip
import com.yaroslav.habittracker.settings.RestoreDao
import com.yaroslav.habittracker.planning.ReminderSnooze
import com.yaroslav.habittracker.planning.ReminderSnoozeDao
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.TaskDao
import com.yaroslav.habittracker.tasks.TaskProject
import com.yaroslav.habittracker.tasks.TaskStep
import com.yaroslav.habittracker.timer.ActiveTimer
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.timer.SessionHabit
import com.yaroslav.habittracker.timer.TimerDao
import com.yaroslav.habittracker.work.ShiftReminder
import com.yaroslav.habittracker.work.ShiftTemplate
import com.yaroslav.habittracker.work.WorkCycle
import com.yaroslav.habittracker.work.WorkDao
import com.yaroslav.habittracker.work.WorkShift
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters.previousOrSame
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val MILLIS_PER_MINUTE = 60_000L
internal const val ALL_WEEKDAYS = 127

@Entity(tableName = "habits")
data class Habit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    @ColumnInfo(defaultValue = "127") val weekdays: Int = ALL_WEEKDAYS,
    val targetMinutes: Int? = null,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    val weeklyGoal: Int? = null,
    @ColumnInfo(defaultValue = "'$DEFAULT_MOSAIC_TEMPLATE'")
    val mosaicTemplate: String = DEFAULT_MOSAIC_TEMPLATE,
    val reminderMinute: Int? = null,
    @Embedded(prefix = "quantity_") val quantityGoal: QuantityGoal? = null,
    @Embedded(prefix = "fallback_") val fallbackRule: FallbackRule? = null,
    @ColumnInfo(defaultValue = "''") val mosaicOrder: String = "",
) {
    internal val canMarkSimply: Boolean get() = targetMinutes == null && quantityGoal == null

    internal val mosaicPattern: MosaicTemplate
        get() = MosaicTemplate.fromId(mosaicTemplate) ?: MosaicTemplate.Square

    fun isScheduled(day: DayOfWeek): Boolean = weekdays and weekdayBit(day) != 0
}

internal fun LocalDate.weekStart(): LocalDate = with(previousOrSame(DayOfWeek.MONDAY))

internal fun weekdayBit(day: DayOfWeek): Int = 1 shl (day.value - 1)

@Entity(
    tableName = "habit_completions",
    primaryKeys = ["habitId", "day"],
    indices = [Index("day")],
    foreignKeys = [
        ForeignKey(
            entity = Habit::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class HabitCompletion(val habitId: Long, val day: Long)

data class HabitRecord(
    @Embedded val habit: Habit,
    @Relation(parentColumn = "id", entityColumn = "habitId")
    val marks: List<HabitCompletion>,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(SessionHabit::class, parentColumn = "habitId", entityColumn = "sessionId"),
    )
    val sessions: List<FocusSession>,
    @Relation(parentColumn = "id", entityColumn = "habitId")
    val logs: List<HabitDayLog> = emptyList(),
    @Relation(parentColumn = "id", entityColumn = "habitId")
    val pauses: List<HabitPause> = emptyList(),
    @Relation(parentColumn = "id", entityColumn = "habitId")
    val goalHistory: List<WeeklyGoalChange> = emptyList(),
) {
    fun progress(day: Long): HabitProgress {
        val minutes = durationsByDay()
        val completedDates = completedDates(minutes)
        val weekStart = LocalDate.ofEpochDay(day).weekStart().toEpochDay()
        return HabitProgress(
            habit = habit.copy(weeklyGoal = effectiveWeeklyGoal(habit, goalHistory, weekStart, weekStart)),
            completedDays = completedDates.size,
            completedToday = day in completedDates,
            weekCompletedDays = completedDates.filterTo(mutableSetOf()) { it in weekStart..weekStart + 6 },
            todayMillis = minutes[day] ?: 0L,
            marks = marks.map { it.day }.sortedDescending(),
            logs = logs.sortedByDescending { it.day },
            pauses = pauses.sortedByDescending { it.startDay },
            today = day,
            previousScheduledMissed = previousScheduledMissed(day, completedDates),
            mosaicDays = mosaicDays(completedDates),
            sessions = sessions.sortedWith(compareByDescending<FocusSession> { it.day }
                .thenByDescending { it.endedAtMillis }),
        )
    }

    private fun mosaicDays(completed: Set<Long>): List<MosaicDay> {
        val placed = logs.mapNotNull { log ->
            val slot = log.mosaicSlot ?: return@mapNotNull null
            val done = log.day in completed
            if (done || log.missed) MosaicDay(log.day, slot, missed = !done) else null
        }
        val slots = placed.mapTo(mutableSetOf()) { it.slot }
        val days = placed.mapTo(mutableSetOf()) { it.day }
        var slot = 1L
        return placed + completed.sorted().filterNot(days::contains).map { day ->
            while (slot in slots) slot++
            MosaicDay(day, slot++, missed = false)
        }
    }

    private fun previousScheduledMissed(day: Long, completed: Set<Long>): Boolean {
        val previous = (1L..7L).map { day - it }.firstOrNull {
            habit.isScheduled(LocalDate.ofEpochDay(it).dayOfWeek) && pauses.none { pause -> pause.covers(it) }
        } ?: return false
        return previous !in completed && completed.any { it < previous }
    }

    private fun durationsByDay(): Map<Long, Long> =
        sessions.groupingBy { it.day }.fold(0L) { sum, session -> sum + session.durationMillis }

    internal fun completedDates(): Set<Long> = completedDates(durationsByDay())

    private fun completedDates(minutes: Map<Long, Long>): Set<Long> {
        val completedDates = marks.mapTo(mutableSetOf()) { it.day }
        logs.filter { it.completed }.mapTo(completedDates) { it.day }
        habit.targetMinutes?.let { goal ->
            for ((date, duration) in minutes) {
                if (duration >= goal * MILLIS_PER_MINUTE) completedDates.add(date)
            }
        }
        return completedDates
    }
}

data class HabitProgress(
    val habit: Habit,
    val completedDays: Int,
    val completedToday: Boolean,
    val todayMillis: Long = 0,
    val marks: List<Long> = emptyList(),
    val sessions: List<FocusSession> = emptyList(),
    val weekCompletedDays: Set<Long> = emptySet(),
    val logs: List<HabitDayLog> = emptyList(),
    val pauses: List<HabitPause> = emptyList(),
    val today: Long = 0L,
    val previousScheduledMissed: Boolean = false,
    val mosaicDays: List<MosaicDay>? = null,
) {
    val missedToday: Boolean get() = !completedToday && logToday?.missed == true

    internal fun canClearMosaicDay(mark: MosaicDay): Boolean {
        if (mark.missed) return true
        if (mark.day !in marks || logs.any { it.day == mark.day && it.completed }) return false
        val target = habit.targetMinutes ?: return true
        return sessions.filter { it.day == mark.day }.sumOf { it.durationMillis } < target * MILLIS_PER_MINUTE
    }

    val pauseToday: HabitPause? get() = pauses.firstOrNull { it.covers(today) }
    val logToday: HabitDayLog? get() = logs.firstOrNull { it.day == today }
}

data class HabitSnapshot(
    val habits: List<Habit>,
    val completions: List<HabitCompletion>,
    val sessions: List<FocusSession>,
    val links: List<SessionHabit>,
    val plans: List<DayPlan>,
    val skips: List<PlanSkip>,
    val tasks: List<ChecklistTask>,
    val shifts: List<WorkShift> = emptyList(),
    val templates: List<ShiftTemplate> = emptyList(),
    val cycles: List<WorkCycle> = emptyList(),
    val projects: List<TaskProject> = emptyList(),
    val steps: List<TaskStep> = emptyList(),
    val shiftReminders: List<ShiftReminder> = emptyList(),
    val habitLogs: List<HabitDayLog> = emptyList(),
    val habitPauses: List<HabitPause> = emptyList(),
    val focusPins: List<FocusPin> = emptyList(),
    val focusPresets: List<FocusPreset> = emptyList(),
    val journalEntries: List<JournalEntry> = emptyList(),
    val goalChanges: List<WeeklyGoalChange> = emptyList(),
    val weekTaskMoves: List<WeekTaskMove> = emptyList(),
)

@Dao
interface HabitDao {
    @Transaction
    @Query("SELECT * FROM habits ORDER BY id DESC")
    fun observeRecords(): Flow<List<HabitRecord>>

    @Transaction
    @Query("SELECT * FROM habits ORDER BY id DESC")
    suspend fun allRecords(): List<HabitRecord>

    @Transaction
    @Query("SELECT * FROM habits WHERE id IN (:ids) ORDER BY id DESC")
    suspend fun records(ids: Set<Long>): List<HabitRecord>

    fun observeProgress(day: Long): Flow<List<HabitProgress>> =
        observeRecords().map { records -> records.map { it.progress(day) } }

    @Transaction
    @Query("SELECT * FROM habits WHERE id = :id")
    suspend fun record(id: Long): HabitRecord?

    @Transaction
    @Query("SELECT * FROM habits WHERE id = :id")
    fun observeRecord(id: Long): Flow<HabitRecord?>

    @Query("SELECT * FROM habits WHERE id = :id")
    suspend fun find(id: Long): Habit?

    @Query("UPDATE habits SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean): Int

    @Query("UPDATE habits SET weeklyGoal = :goal WHERE id = :id AND archived = 0")
    suspend fun setWeeklyGoal(id: Long, goal: Int?): Int

    @Query("UPDATE habits SET mosaicTemplate = :template WHERE id = :id AND archived = 0")
    suspend fun setMosaicTemplate(id: Long, template: String): Int

    @Query("UPDATE habits SET reminderMinute = :minute WHERE id = :id AND archived = 0")
    suspend fun setReminder(id: Long, minute: Int?): Int

    @Query("UPDATE habits SET mosaicOrder = :order WHERE id = :id AND archived = 0")
    suspend fun setMosaicOrder(id: Long, order: String): Int

    @Query("SELECT * FROM habit_day_logs WHERE habitId = :id AND day = :day")
    suspend fun dayLog(id: Long, day: Long): HabitDayLog?

    @Upsert
    suspend fun putDayLog(log: HabitDayLog)

    @Delete
    suspend fun deleteDayLog(log: HabitDayLog)

    @Query("SELECT * FROM habit_pauses WHERE habitId = :id ORDER BY startDay")
    suspend fun pauses(id: Long): List<HabitPause>

    @Query("SELECT EXISTS(SELECT 1 FROM habit_pauses WHERE habitId = :id AND :day BETWEEN startDay AND endDay)")
    suspend fun isPaused(id: Long, day: Long): Boolean

    @Query("DELETE FROM habit_pauses WHERE habitId = :id")
    suspend fun clearPauses(id: Long)

    @Insert
    suspend fun insertPauses(pauses: List<HabitPause>)

    @Query("SELECT * FROM habit_day_logs ORDER BY habitId, day")
    suspend fun allDayLogs(): List<HabitDayLog>

    @Query("SELECT * FROM habit_pauses ORDER BY habitId, startDay")
    suspend fun allPauses(): List<HabitPause>

    @Query("SELECT * FROM focus_pins ORDER BY day, position")
    suspend fun allFocusPins(): List<FocusPin>

    @Query("SELECT * FROM focus_presets ORDER BY dayType")
    suspend fun allFocusPresets(): List<FocusPreset>

    @Query("SELECT * FROM habits WHERE archived = 0 AND targetMinutes IS NULL AND quantity_amount IS NULL ORDER BY id")
    suspend fun widgetHabits(): List<Habit>

    @Query("SELECT * FROM habits WHERE archived = 0 AND reminderMinute IS NOT NULL")
    suspend fun reminderHabits(): List<Habit>

    @Query("""
        SELECT COALESCE(SUM(focus_sessions.durationMillis), 0)
        FROM focus_sessions JOIN session_habits ON session_habits.sessionId = focus_sessions.id
        WHERE session_habits.habitId = :id AND focus_sessions.day = :day
    """)
    suspend fun trackedMillis(id: Long, day: Long): Long

    @Insert
    suspend fun insert(habit: Habit): Long

    @Update
    suspend fun update(habit: Habit)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun mark(completion: HabitCompletion): Long

    @Delete
    suspend fun removeMark(completion: HabitCompletion)

    @Query("SELECT EXISTS(SELECT 1 FROM habit_completions WHERE habitId = :habitId AND day = :day)")
    suspend fun hasMark(habitId: Long, day: Long): Boolean

    @Transaction
    suspend fun moveMark(habitId: Long, from: Long, to: Long): Boolean {
        if (!hasMark(habitId, from)) return false
        if (from == to) return true
        if (mark(HabitCompletion(habitId, to)) == -1L) return false
        removeMark(HabitCompletion(habitId, from))
        return true
    }

    @Transaction
    suspend fun markSeveral(habitIds: Set<Long>, day: Long) {
        for (id in habitIds) {
            val habit = find(id) ?: continue
            if (!habit.archived && habit.canMarkSimply && !isPaused(id, day)) mark(HabitCompletion(id, day))
        }
    }

    @Query("SELECT * FROM habits ORDER BY id")
    suspend fun allHabits(): List<Habit>

    @Query("SELECT * FROM habit_completions ORDER BY habitId, day")
    suspend fun allCompletions(): List<HabitCompletion>

    @Query("SELECT COUNT(*) FROM focus_sessions")
    fun observeSessionCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM day_plans")
    fun observePlanCount(): Flow<Int>

    @Query("SELECT * FROM focus_sessions ORDER BY day, endedAtMillis, id")
    suspend fun allSessions(): List<FocusSession>

    @Query("SELECT * FROM session_habits ORDER BY sessionId, habitId")
    suspend fun allLinks(): List<SessionHabit>

    @Query("SELECT * FROM day_plans ORDER BY day, minuteOfDay, id")
    suspend fun allPlans(): List<DayPlan>

    @Query("SELECT * FROM plan_skips ORDER BY planId, day")
    suspend fun allSkips(): List<PlanSkip>

    @Query("SELECT * FROM tasks ORDER BY id")
    suspend fun allTasks(): List<ChecklistTask>

    @Query("SELECT * FROM task_projects ORDER BY id")
    suspend fun allProjects(): List<TaskProject>

    @Query("SELECT * FROM task_steps ORDER BY taskId, position")
    suspend fun allTaskSteps(): List<TaskStep>

    @Query("SELECT * FROM shift_reminders ORDER BY cycle, `key`")
    suspend fun allShiftReminders(): List<ShiftReminder>

    @Query("SELECT * FROM work_shifts ORDER BY day, startMinute, id")
    suspend fun allShifts(): List<WorkShift>

    @Query("SELECT * FROM shift_templates ORDER BY id")
    suspend fun allTemplates(): List<ShiftTemplate>

    @Query("SELECT * FROM work_cycles ORDER BY startDay")
    suspend fun allWorkCycles(): List<WorkCycle>

    @Query("SELECT * FROM journal_entries ORDER BY day")
    suspend fun allJournalEntries(): List<JournalEntry>

    @Query("SELECT * FROM weekly_goal_changes ORDER BY habitId, startDay")
    suspend fun allGoalChanges(): List<WeeklyGoalChange>

    @Query("SELECT * FROM week_task_moves ORDER BY taskId, weekStart")
    suspend fun allWeekTaskMoves(): List<WeekTaskMove>

    @Transaction
    suspend fun snapshot() = HabitSnapshot(
        allHabits(), allCompletions(), allSessions(), allLinks(), allPlans(), allSkips(), allTasks(),
        allShifts(), allTemplates(), allWorkCycles(), allProjects(), allTaskSteps(), allShiftReminders(),
        allDayLogs(), allPauses(), allFocusPins(), allFocusPresets(),
        allJournalEntries(), allGoalChanges(), allWeekTaskMoves(),
    )
}

@Database(
    entities = [
        Habit::class, HabitCompletion::class, FocusSession::class, SessionHabit::class,
        ActiveTimer::class, DayPlan::class, PlanSkip::class, ChecklistTask::class,
        WorkShift::class, ShiftTemplate::class, WorkCycle::class,
        TaskProject::class, TaskStep::class, ShiftReminder::class, ReminderSnooze::class,
        HabitDayLog::class, HabitPause::class, FocusPin::class, FocusPreset::class,
        JournalEntry::class, WeeklyGoalChange::class, WeekTaskMove::class,
    ],
    version = 13,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12, spec = WeeklyGoalMigration::class),
        AutoMigration(from = 12, to = 13),
    ],
)
abstract class HabitDatabase : RoomDatabase() {
    abstract fun habits(): HabitDao
    internal abstract fun timer(): TimerDao
    internal abstract fun calendar(): CalendarDao
    internal abstract fun tasks(): TaskDao
    internal abstract fun work(): WorkDao
    internal abstract fun restore(): RestoreDao
    internal abstract fun snoozes(): ReminderSnoozeDao
    internal abstract fun dayFocus(): DayFocusDao
    internal abstract fun journal(): JournalDao
    internal abstract fun weekReview(): WeekReviewDao
}


internal class WeeklyGoalMigration : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO weekly_goal_changes (habitId, startDay, target) " +
                "SELECT id, ?, weeklyGoal FROM habits WHERE weeklyGoal IS NOT NULL",
            arrayOf(LocalDate.now().weekStart().toEpochDay()),
        )
    }
}
