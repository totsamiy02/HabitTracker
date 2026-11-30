package com.yaroslav.habittracker.tasks

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.yaroslav.habittracker.HabitTrackerApplication
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.calendar.CALENDAR_YEARS
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal const val TASK_TITLE_LIMIT = 100

internal enum class TaskPriority(val value: Int, val label: Int) {
    Low(-1, R.string.task_priority_low),
    Normal(0, R.string.task_priority_normal),
    High(1, R.string.task_priority_high),
}

internal data class DueTasks(val overdue: List<ChecklistTask>, val today: List<ChecklistTask>)

internal fun List<ChecklistTask>.dueTasks(day: Long): DueTasks = DueTasks(
    overdue = filter { !it.done && it.deadlineDay != null && it.deadlineDay < day },
    today = filter { it.deadlineDay == day }.sortedBy { it.done },
)

@Entity(tableName = "tasks")
data class ChecklistTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val deadlineDay: Long? = null,
    val done: Boolean = false,
    @ColumnInfo(defaultValue = "0") val priority: Int = 0,
)

@Dao
internal interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY done, priority DESC, deadlineDay IS NULL, deadlineDay, id")
    fun observe(): Flow<List<ChecklistTask>>

    @Insert
    suspend fun insert(task: ChecklistTask)

    @Query("UPDATE tasks SET title = :title, deadlineDay = :deadline, priority = :priority WHERE id = :id")
    suspend fun update(id: Long, title: String, deadline: Long?, priority: Int): Int

    @Query("UPDATE tasks SET done = :done WHERE id = :id AND done = :expected")
    suspend fun setDone(id: Long, done: Boolean, expected: Boolean): Int
}

internal sealed interface TaskState {
    data object Loading : TaskState
    data object Failed : TaskState
    data class Ready(val items: List<ChecklistTask>) : TaskState
}

internal class TaskViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = (application as HabitTrackerApplication).database.tasks()
    private val attempt = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val tasks = attempt.flatMapLatest {
        dao.observe()
            .map<List<ChecklistTask>, TaskState> { TaskState.Ready(it) }
            .catch { emit(TaskState.Failed) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TaskState.Loading)

    fun retry() = attempt.update { it + 1 }

    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun clearError() {
        failed = false
    }

    fun save(id: Long?, title: String, deadline: LocalDate?, priority: TaskPriority, saved: () -> Unit) {
        val normalized = title.trim()
        if (normalized.length !in 1..TASK_TITLE_LIMIT) return
        if (deadline != null && deadline.year !in CALENDAR_YEARS) return
        write {
            val day = deadline?.toEpochDay()
            if (id == null) dao.insert(ChecklistTask(title = normalized, deadlineDay = day, priority = priority.value))
            else check(dao.update(id, normalized, day, priority.value) == 1)
            saved()
        }
    }

    fun toggle(task: ChecklistTask, changed: () -> Unit = {}) = write {
        if (dao.setDone(task.id, !task.done, task.done) == 1) changed()
    }

    private fun write(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        viewModelScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
}
