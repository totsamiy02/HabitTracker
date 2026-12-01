package com.yaroslav.habittracker.tasks

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.habits.HabitDatabase
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskRepositoryTest {
    @Test
    fun overdueTasksFollowPriorityAndCanBeCompletedAndReopened() = withDatabase { database ->
        val dao = database.tasks()
        val tasks = TaskRepository(database)
        val day = 20_000L
        val date = LocalDate.ofEpochDay(day)
        dao.insert(ChecklistTask(1, "Посылка", day - 2))
        dao.insert(ChecklistTask(2, "Оплата", day - 1, priority = 1))
        dao.insert(ChecklistTask(3, "Выполнено", day - 1, done = true))
        dao.insert(ChecklistTask(4, "Сегодня", day))
        dao.insert(ChecklistTask(5, "Позже", day + 1))
        dao.insert(ChecklistTask(6, "Без срока"))
        suspend fun visible() = tasks.observe().first().items.dueTasks(day)
        assertEquals(listOf(2L, 1L), visible().overdue.map { it.id })
        assertEquals(listOf(4L), visible().today.map { it.id })
        assertTrue(tasks.setDone(2, false, date))
        assertFalse(tasks.setDone(2, false, date))
        assertEquals(day, dao.find(2)?.completedDay)
        assertEquals(listOf(1L), visible().overdue.map { it.id })
        assertTrue(tasks.setDone(2, true, date))
        assertNull(dao.find(2)?.completedDay)
        tasks.save(requireNotNull(dao.find(2)).copy(priority = -1))
        assertEquals(listOf(1L, 2L), visible().overdue.map { it.id })
        tasks.save(requireNotNull(dao.find(3)).copy(priority = 1))
        assertTrue(dao.find(3)?.done == true)
    }

    @Test
    fun concurrentCompletionMakesOneNextTaskAndUndoPreservesAnEditedOccurrence() = withDatabase { database ->
        val tasks = TaskRepository(database)
        val dao = database.tasks()
        val now = LocalDate.of(2026, 12, 1)
        val project = tasks.createProject("Квартира")
        val id = tasks.save(ChecklistTask(
            title = "Фильтр", projectId = project,
            repeat = TaskRepeat(RepeatMode.AfterCompletion.code, RepeatUnit.Weeks.code, 1),
        ), listOf(TaskStep(0, 0, "Шаг", true)))
        assertTrue(requireNotNull(dao.find(id)).inInbox)
        val results = coroutineScope { (1..4).map { async { tasks.setDone(id, false, now) } }.map { it.await() } }
        assertEquals(1, results.count { it })
        val following = requireNotNull(dao.find(id)?.nextId)
        val next = requireNotNull(dao.record(following))
        assertEquals(now.plusWeeks(1).toEpochDay(), next.task.plannedDay)
        assertEquals(project, next.task.projectId)
        assertEquals(listOf(TaskStep(following, 0, "Шаг")), next.orderedSteps)
        assertTrue(tasks.setDone(id, true, now))
        assertNull(dao.find(following))

        assertTrue(tasks.setDone(id, false, now))
        val replacement = requireNotNull(dao.find(id)?.nextId)
        tasks.markStep(replacement, 0, true)
        assertTrue(tasks.setDone(id, true, now))
        assertNotNull(dao.find(replacement))
        assertTrue(tasks.setDone(id, false, now))
        assertEquals(replacement, dao.find(id)?.nextId)
        assertEquals(2, tasks.observe().first().items.size)
        assertTrue(requireNotNull(dao.record(replacement)).steps.single().done)
    }

    private fun withDatabase(block: suspend (HabitDatabase) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        try {
            block(database)
        } finally {
            database.close()
        }
    }
}
