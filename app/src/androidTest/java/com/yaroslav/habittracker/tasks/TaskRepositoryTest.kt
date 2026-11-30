package com.yaroslav.habittracker.tasks

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.habits.HabitDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskRepositoryTest {
    @Test
    fun overdueTasksFollowPriorityAndCanBeCompletedAndReopened() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        try {
            val tasks = database.tasks()
            val day = 20_000L
            tasks.insert(ChecklistTask(1, "Посылка", day - 2))
            tasks.insert(ChecklistTask(2, "Оплата", day - 1, priority = 1))
            tasks.insert(ChecklistTask(3, "Выполнено", day - 1, done = true))
            tasks.insert(ChecklistTask(4, "Сегодня", day))
            tasks.insert(ChecklistTask(5, "Позже", day + 1))
            tasks.insert(ChecklistTask(6, "Без срока"))
            assertEquals(listOf(2L, 1L), tasks.observe().first().dueTasks(day).overdue.map { it.id })
            assertEquals(listOf(4L), tasks.observe().first().dueTasks(day).today.map { it.id })
            assertEquals(1, tasks.setDone(2L, done = true, expected = false))
            assertEquals(0, tasks.setDone(2L, done = true, expected = false))
            assertEquals(listOf(1L), tasks.observe().first().dueTasks(day).overdue.map { it.id })
            assertEquals(1, tasks.setDone(2L, done = false, expected = true))
            assertEquals(1, tasks.update(2L, "Оплата", day - 1, priority = -1))
            assertEquals(listOf(1L, 2L), tasks.observe().first().dueTasks(day).overdue.map { it.id })
            assertEquals(1, tasks.update(3L, "Выполнено", day - 1, priority = 1))
            assertEquals(true, tasks.observe().first().single { it.id == 3L }.done)
        } finally {
            database.close()
        }
    }
}
