package com.yaroslav.habittracker.habits

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HabitDatabaseTest {
    @Test
    fun archivingRetainsWeeklyGoalAndHistoryAndExcludesBulkMarking() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        try {
            val dao = database.habits()
            val monday = LocalDate.of(2026, 11, 30).toEpochDay()
            val id = dao.insert(Habit(name = "Чтение", description = "", weeklyGoal = 3))
            dao.markSeveral(setOf(id), monday)
            dao.markSeveral(setOf(id), monday + 2)
            val before = checkNotNull(dao.record(id)).progress(monday + 3)
            assertEquals(2, before.completedDays)
            assertEquals(setOf(monday, monday + 2), before.weekCompletedDays)

            assertEquals(1, dao.setArchived(id, true))
            dao.markSeveral(setOf(id), monday + 3)
            assertEquals(0, dao.setWeeklyGoal(id, 5))
            val archived = checkNotNull(dao.record(id)).progress(monday + 3)
            assertTrue(archived.habit.archived)
            assertEquals(before.copy(habit = before.habit.copy(archived = true)), archived)

            assertEquals(1, dao.setArchived(id, false))
            assertEquals(before, checkNotNull(dao.record(id)).progress(monday + 3))
            assertEquals(1, dao.setWeeklyGoal(id, null))
            assertNull(dao.find(id)?.weeklyGoal)
        } finally {
            database.close()
        }
    }

    @Test
    fun recordsOnlyOneCompletionPerDayAndPersistsAfterReopening() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "test-habit-${UUID.randomUUID()}.db"
        val day = LocalDate.of(2026, 11, 26).toEpochDay()

        val builder = Room.databaseBuilder(context, HabitDatabase::class.java, databaseName)
        var database = builder.build()
        try {
            val dao = database.habits()
            val habitId = dao.insert(Habit(name = "Прогулка", description = "После работы"))
            dao.mark(HabitCompletion(habitId, day))
            dao.mark(HabitCompletion(habitId, day))
            dao.mark(HabitCompletion(habitId, day + 1))
            assertFalse(dao.moveMark(habitId, day - 1, day + 2))
            assertFalse(dao.moveMark(habitId, day, day + 1))
            assertTrue(dao.moveMark(habitId, day, day - 1))
            assertTrue(dao.moveMark(habitId, day - 1, day))

            database.close()
            database = builder.build()
            val reopenedDao = database.habits()
            val current = reopenedDao.observeProgress(day).first().single()
            assertEquals(habitId, current.habit.id)
            assertEquals("После работы", current.habit.description)
            assertTrue(current.completedToday)
            assertEquals(2, current.completedDays)
            assertFalse(reopenedDao.observeProgress(day + 2).first().single().completedToday)
            assertEquals(listOf(day, day + 1), reopenedDao.snapshot().completions.map { it.day })
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
        Unit
    }
}
