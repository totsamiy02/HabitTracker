package com.yaroslav.habittracker.tasks

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CALENDAR_YEARS
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

internal const val TASK_TITLE_LIMIT = 100
internal const val MAX_TASK_STEPS = 30
internal val taskDays = LocalDate.of(CALENDAR_YEARS.first, 1, 1).toEpochDay()..
    LocalDate.of(CALENDAR_YEARS.last, 12, 31).toEpochDay()

internal enum class TaskPriority(val value: Int, val label: Int) {
    Low(-1, R.string.task_priority_low),
    Normal(0, R.string.task_priority_normal),
    High(1, R.string.task_priority_high),
}

internal data class DueTasks(val overdue: List<ChecklistTask>, val today: List<ChecklistTask>)

internal fun List<ChecklistTask>.dueTasks(day: Long): DueTasks {
    val overdue = filter { !it.done && it.deadlineDay != null && it.deadlineDay < day }
    val overdueIds = overdue.mapTo(hashSetOf()) { it.id }
    return DueTasks(
        overdue = overdue,
        today = filter { (it.deadlineDay == day || it.plannedDay == day) && it.id !in overdueIds }.sortedBy { it.done },
    )
}

@Entity(tableName = "task_projects")
data class TaskProject(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String)

@Entity(
    tableName = "task_steps",
    primaryKeys = ["taskId", "position"],
    foreignKeys = [ForeignKey(
        entity = ChecklistTask::class,
        parentColumns = ["id"],
        childColumns = ["taskId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class TaskStep(val taskId: Long, val position: Int, val title: String, val done: Boolean = false)

data class TaskReminder(val day: Long, val minute: Int) {
    internal fun isValid(): Boolean = day in taskDays && minute in 0..1439
}

@Entity(tableName = "tasks")
data class ChecklistTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val deadlineDay: Long? = null,
    val done: Boolean = false,
    @ColumnInfo(defaultValue = "0") val priority: Int = 0,
    val plannedDay: Long? = null,
    val completedDay: Long? = null,
    val projectId: Long? = null,
    @Embedded(prefix = "repeat_") val repeat: TaskRepeat? = null,
    @Embedded(prefix = "reminder_") val reminder: TaskReminder? = null,
    val nextId: Long? = null,
    @ColumnInfo(defaultValue = "0") val touched: Boolean = false,
) {
    internal val inInbox: Boolean get() = !done && plannedDay == null && deadlineDay == null

    internal fun isValid(): Boolean = title.isNotBlank() && title.length <= TASK_TITLE_LIMIT &&
        priority in -1..1 && listOfNotNull(plannedDay, deadlineDay, completedDay).all { it in taskDays } &&
        (done || completedDay == null) && (repeat?.isValid() != false) && (reminder?.isValid() != false) &&
        (repeat?.mode != RepeatMode.Calendar.code || plannedDay != null || deadlineDay != null)
}

internal data class TaskRecord(
    @Embedded val task: ChecklistTask,
    @Relation(parentColumn = "id", entityColumn = "taskId") val steps: List<TaskStep>,
) {
    val orderedSteps: List<TaskStep> get() = steps.sortedBy { it.position }
}

@Dao
internal interface TaskDao {
    @Transaction
    @Query("""
        SELECT * FROM tasks ORDER BY done, priority DESC,
            COALESCE(plannedDay, deadlineDay) IS NULL, COALESCE(plannedDay, deadlineDay), id
    """)
    fun observeRecords(): Flow<List<TaskRecord>>

    @Query("SELECT * FROM task_projects ORDER BY title COLLATE NOCASE, id")
    fun observeProjects(): Flow<List<TaskProject>>

    @Transaction
    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun record(id: Long): TaskRecord?

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun find(id: Long): ChecklistTask?

    @Query("SELECT * FROM task_projects WHERE id = :id")
    suspend fun findProject(id: Long): TaskProject?

    @Query("SELECT * FROM tasks WHERE done = 0 AND reminder_day IS NOT NULL")
    suspend fun reminderTasks(): List<ChecklistTask>

    @Insert
    suspend fun insert(task: ChecklistTask): Long

    @Insert
    suspend fun insert(project: TaskProject): Long

    @Update
    suspend fun update(task: ChecklistTask): Int

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM task_steps WHERE taskId = :id")
    suspend fun clearSteps(id: Long)

    @Insert
    suspend fun insertSteps(steps: List<TaskStep>)

    @Query("UPDATE task_steps SET done = :done WHERE taskId = :id AND position = :position AND done <> :done")
    suspend fun setStep(id: Long, position: Int, done: Boolean): Int

    @Query("UPDATE tasks SET touched = 1 WHERE id = :id")
    suspend fun touch(id: Long)
}
