package com.yaroslav.habittracker.tasks

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yaroslav.habittracker.HabitTrackerApplication
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface TaskState {
    data object Loading : TaskState
    data object Failed : TaskState
    data class Ready(val records: List<TaskRecord>, val projects: List<TaskProject>) : TaskState {
        val items: List<ChecklistTask> get() = records.map { it.task }
    }
}

internal class TaskViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HabitTrackerApplication
    private val repository = TaskRepository(app.database)
    private val attempt = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val tasks = attempt.flatMapLatest {
        repository.observe().map<TaskState.Ready, TaskState> { it }.catch { emit(TaskState.Failed) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TaskState.Loading)

    var showInbox by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun retry() = attempt.update { it + 1 }
    fun clearError() { failed = false }

    fun save(task: ChecklistTask, steps: List<TaskStep>? = null, saved: () -> Unit) = write {
        repository.save(task.copy(title = task.title.trim()), steps)
        saved()
    }

    fun createProject(title: String, saved: (Long) -> Unit) = write {
        saved(repository.createProject(title))
    }

    fun toggle(task: ChecklistTask, changed: () -> Unit = {}) = write {
        if (repository.setDone(task.id, task.done, LocalDate.now())) changed()
    }

    fun markStep(id: Long, step: TaskStep, done: Boolean) = write {
        repository.markStep(id, step.position, done)
    }

    private fun write(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        viewModelScope.launch {
            try {
                action()
                app.refreshReminders()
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
