package com.yaroslav.habittracker.tasks

import androidx.room.withTransaction
import com.yaroslav.habittracker.habits.HabitDatabase
import java.time.LocalDate
import kotlinx.coroutines.flow.combine

internal class TaskRepository(private val database: HabitDatabase) {
    private val dao = database.tasks()

    fun observe() = combine(dao.observeRecords(), dao.observeProjects()) { records, projects ->
        TaskState.Ready(records, projects)
    }

    suspend fun save(task: ChecklistTask, steps: List<TaskStep>? = null): Long = database.withTransaction {
        require(task.isValid())
        require(task.projectId?.let { dao.findProject(it) != null } != false)
        val old = task.id.takeIf { it > 0 }?.let { requireNotNull(dao.find(it)) }
        val id = if (old == null) dao.insert(task.copy(id = 0)) else {
            check(dao.update(task.copy(
                done = old.done, completedDay = old.completedDay, nextId = old.nextId, touched = true,
            )) == 1)
            old.id
        }
        if (steps != null) {
            require(steps.size <= MAX_TASK_STEPS)
            val converted = steps.mapIndexed { index, step ->
                val title = step.title.trim()
                require(title.length in 1..TASK_TITLE_LIMIT)
                TaskStep(id, index, title, step.done)
            }
            dao.clearSteps(id)
            dao.insertSteps(converted)
        }
        id
    }

    suspend fun createProject(title: String): Long {
        val normalized = title.trim()
        require(normalized.length in 1..TASK_TITLE_LIMIT)
        return dao.insert(TaskProject(title = normalized))
    }

    suspend fun markStep(id: Long, position: Int, done: Boolean) = database.withTransaction {
        if (dao.setStep(id, position, done) == 1) dao.touch(id)
    }

    suspend fun setDone(id: Long, expected: Boolean, date: LocalDate): Boolean = database.withTransaction {
        val record = dao.record(id) ?: return@withTransaction false
        val current = record.task
        if (current.done != expected) return@withTransaction false
        var nextId = current.nextId
        if (!expected && nextId == null) {
            current.nextOccurrence(date)?.let { occurrence ->
                val generatedId = dao.insert(occurrence)
                dao.insertSteps(record.orderedSteps.map { it.copy(taskId = generatedId, done = false) })
                nextId = generatedId
            }
        } else if (expected && nextId != null) {
            val next = dao.find(requireNotNull(nextId))
            if (next?.touched != true && next?.done != true) {
                next?.let { dao.delete(it.id) }
                nextId = null
            }
        }
        check(dao.update(current.copy(
            done = !expected,
            completedDay = date.toEpochDay().takeIf { !expected && it in taskDays },
            nextId = nextId,
            touched = true,
        )) == 1)
        true
    }
}
