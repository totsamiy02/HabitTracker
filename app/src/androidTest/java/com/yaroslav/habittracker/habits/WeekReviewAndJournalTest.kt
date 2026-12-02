package com.yaroslav.habittracker.habits

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.journal.JournalEntry
import com.yaroslav.habittracker.planning.WeekReviewRepository
import com.yaroslav.habittracker.settings.InvalidBackup
import com.yaroslav.habittracker.settings.RestoreRepository
import com.yaroslav.habittracker.settings.RestoreResult
import com.yaroslav.habittracker.settings.readBackup
import com.yaroslav.habittracker.settings.toBackupDocument
import com.yaroslav.habittracker.settings.withLegacyGoals
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.TaskRepository
import com.yaroslav.habittracker.work.ShiftHours
import com.yaroslav.habittracker.work.WorkShift
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeekReviewAndJournalTest {
    private val lastWeek = LocalDate.of(2026, 11, 23)
    private val week = lastWeek.toEpochDay()
    private val current = lastWeek.plusWeeks(1)
    private val today = current.plusDays(2)

    @Test
    fun reviewUsesCloseDatesAndPreservesDeadlinesOnMove() = withDatabase { db ->
        val tasks = db.tasks()
        val completed = tasks.insert(ChecklistTask(title = "Закрыта", plannedDay = week - 2))
        TaskRepository(db).setDone(completed, false, lastWeek.plusDays(1))
        tasks.insert(ChecklistTask(title = "Без даты закрытия", done = true, plannedDay = week + 1))
        val moved = tasks.insert(ChecklistTask(title = "Перенос", plannedDay = week + 3, deadlineDay = week + 9))
        val stay = tasks.insert(ChecklistTask(title = "Оставить", deadlineDay = week + 6))
        tasks.insert(ChecklistTask(title = "Входящие"))
        db.work().insertShift(WorkShift(day = week + 2, title = "Ночная", night = true,
            planned = ShiftHours(1200, 480, 60), actual = ShiftHours(1200, 420, 60)))

        val reviews = WeekReviewRepository(db)
        val before = reviews.readWeek(lastWeek, today)
        assertEquals(listOf(completed), before.completed.map { it.id })
        assertEquals(week + 1, before.completed.single().completedDay)
        assertEquals(listOf(moved, stay), before.open.map { it.id })
        assertEquals(660, before.plannedMinutes)
        assertEquals(600, before.actualMinutes)
        val moveTo = today.toEpochDay() + 1
        assertEquals(1, reviews.moveTasks(lastWeek, today, moveTo, setOf(moved, completed)))
        assertEquals(0, reviews.moveTasks(lastWeek, today, moveTo, setOf(moved)))
        assertEquals(week + 9, tasks.find(moved)?.deadlineDay)
        assertEquals(moveTo, tasks.find(moved)?.plannedDay)
        assertEquals(listOf(stay), reviews.readWeek(lastWeek, today).open.map { it.id })
        assertEquals(moveTo, reviews.readWeek(lastWeek, today).moved.single().move.toDay)
        assertEquals(listOf(moved), reviews.readWeek(current, today).open.map { it.id })
    }

    @Test
    fun weeklyGoalChangesRemainHistoricalAndFutureGoalStartsOnMonday() = withDatabase { db ->
        val habit = db.habits().insert(Habit(name = "Чтение", description = ""))
        val reviews = WeekReviewRepository(db)
        reviews.setGoal(habit, 4, lastWeek, lastWeek)
        db.habits().markSeveral(setOf(habit), week + 1)
        db.habits().markSeveral(setOf(habit), week + 4)
        reviews.setGoal(habit, 3, current, today)
        reviews.setGoal(habit, 2, current.plusWeeks(1), today)
        val history = reviews.readWeek(lastWeek, today).goals.single()
        assertEquals(4, history.goal)
        assertEquals(2, history.completed)
        assertNull(reviews.readWeek(lastWeek.minusWeeks(1), today).goals.single().goal)
        assertEquals(3, reviews.readWeek(current, today).goals.single().goal)
        val record = checkNotNull(db.habits().record(habit))
        assertEquals(3, record.progress(today.toEpochDay()).habit.weeklyGoal)
        assertEquals(2, record.progress(current.plusWeeks(1).toEpochDay()).habit.weeklyGoal)
        assertTrue(runCatching { reviews.setGoal(habit, 6, lastWeek, today) }.isFailure)
    }

    @Test
    fun journalGoalHistoryAndWeekMovesRoundTripAndLegacyCopyStillReads() = withDatabase { db ->
        val journal = db.journal()
        assertFalse(JournalEntry(week, "", null).isValid())
        assertFalse(JournalEntry(week, "День", 6).isValid())
        journal.save(JournalEntry(week, "Короткая заметка", null))
        journal.save(JournalEntry(week, "Отредактированная заметка", 4))
        journal.save(JournalEntry(week + 1, "", 2))
        assertEquals(listOf(week + 1, week), journal.observe().first().map { it.day })
        val habit = db.habits().insert(Habit(name = "Прогулка", description = ""))
        val reviews = WeekReviewRepository(db)
        reviews.setGoal(habit, 3, lastWeek, lastWeek)
        val task = db.tasks().insert(ChecklistTask(title = "Задача", plannedDay = week + 2, deadlineDay = week + 8))
        reviews.moveTasks(lastWeek, today, today.toEpochDay(), setOf(task))

        val original = db.habits().snapshot()
        val file = original.toBackupDocument()
        assertEquals(original, readBackup(file.byteInputStream()).snapshot)
        val previous = readBackup(JSONObject(file).put("formatVersion", 11).toString().byteInputStream()).withLegacyGoals(today)
        assertEquals(11, previous.version)
        assertTrue(previous.snapshot.journalEntries.isEmpty() && previous.snapshot.weekTaskMoves.isEmpty())
        assertEquals(current.toEpochDay(), previous.snapshot.goalChanges.single().startDay)

        val bad = JSONObject(file)
        val entries = bad.getJSONArray("journal")
        entries.put(entries.getJSONObject(0))
        assertThrows(InvalidBackup::class.java) { readBackup(bad.toString().byteInputStream()) }
        assertEquals(original, db.habits().snapshot())
        val restore = RestoreRepository(db)
        assertEquals(RestoreResult.Applied, restore.replace(previous.snapshot, restore.counts()))
        assertEquals(previous.snapshot, db.habits().snapshot())
        assertEquals(RestoreResult.Applied, restore.replace(readBackup(file.byteInputStream()).snapshot, restore.counts()))
        assertEquals(original, db.habits().snapshot())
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
