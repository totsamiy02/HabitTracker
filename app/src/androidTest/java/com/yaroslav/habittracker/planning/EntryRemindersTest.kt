package com.yaroslav.habittracker.planning

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitDatabase
import com.yaroslav.habittracker.habits.HabitDayRepository
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.TaskReminder
import com.yaroslav.habittracker.work.ShiftHours
import com.yaroslav.habittracker.work.WorkRepository
import com.yaroslav.habittracker.work.WorkCycle
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntryRemindersTest {
    @Test
    fun marksAreIdempotentAndSnoozesSurviveRecreatingTheScheduler() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        val now = ZonedDateTime.parse("2026-12-01T10:00:00Z")
        val day = now.toLocalDate().toEpochDay()
        try {
            val habit = database.habits().insert(Habit(name = "Читать", description = "", reminderMinute = 660))
            val timed = database.habits().insert(Habit(name = "Учёба", description = "",
                targetMinutes = 30, reminderMinute = 660))
            val task = database.tasks().insert(ChecklistTask(title = "Документы", reminder = TaskReminder(day, 660)))
            val reminders = EntryReminders(context, database)
            val initial = reminders.upcoming(now, now)
            val forHabit = initial.single { it.ref.kind == EntryKind.Habit && it.ref.itemId == habit }.ref
            val forTimed = initial.single { it.ref.kind == EntryKind.Habit && it.ref.itemId == timed }
            val forTask = initial.single { it.ref.kind == EntryKind.Task && it.ref.itemId == task }.ref
            val ringing = now.plusHours(1)
            assertFalse(forTimed.actionable)
            assertFalse(reminders.mark(forTimed.ref, ringing))
            assertTrue(reminders.snooze(forHabit, 10, ringing))
            assertFalse(reminders.snooze(forHabit, 30, ringing))
            val recreated = EntryReminders(context, database)
            assertFalse(recreated.mark(forHabit, ringing.plusMinutes(5)))
            assertEquals(ringing.plusMinutes(10).toInstant().toEpochMilli(),
                recreated.upcoming(ringing, ringing).single { it.ref == forHabit }.atMillis)
            assertTrue(recreated.mark(forHabit, ringing.plusMinutes(10)))
            assertFalse(recreated.mark(forHabit, ringing.plusMinutes(10)))
            assertTrue(database.habits().hasMark(habit, day))
            assertTrue(recreated.mark(forTask, ringing))
            assertEquals(day, database.tasks().find(task)?.completedDay)
            assertFalse(recreated.mark(forTask, ringing))
        } finally {
            database.close()
        }
    }

    @Test
    fun explicitMissSkipsOnlyThatDayAndClearingItRestoresTheReminder() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        val now = ZonedDateTime.parse("2026-12-01T10:00:00Z")
        val day = now.toLocalDate().toEpochDay()
        try {
            val habit = database.habits().insert(Habit(name = "Читать", description = "", reminderMinute = 660))
            val days = HabitDayRepository(database)
            val scheduler = EntryReminders(context, database)
            days.setMissed(habit, day, day, true)
            assertEquals(day + 1, scheduler.upcoming(now, now).single().ref.day)
            days.setMissed(habit, day, day, false)
            assertEquals(day, scheduler.upcoming(now, now).single().ref.day)
        } finally {
            database.close()
        }
    }

    @Test
    fun shiftReminderFollowsCycleChangesWithoutStoringAnOverride() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, HabitDatabase::class.java).build()
        val now = ZonedDateTime.parse("2026-12-01T08:00:00Z")
        val day = now.toLocalDate().toEpochDay()
        try {
            val work = WorkRepository(database)
            val cycle = WorkCycle(day, 2, "A", false, ShiftHours(600, 960, 30), null)
            work.save(cycle, emptyList())
            val shift = requireNotNull(cycle.shiftOn(day))
            work.setReminder(shift, 30)
            assertTrue(database.work().allShifts().isEmpty())
            val reminders = EntryReminders(context, database)
            assertEquals(now.plusMinutes(90).toInstant().toEpochMilli(), reminders.upcoming(now, now).single().atMillis)
            val revised = cycle.copy(hours = ShiftHours(660, 960, 30))
            work.save(revised, listOf(cycle))
            assertEquals(now.plusMinutes(150).toInstant().toEpochMilli(), reminders.upcoming(now, now).single().atMillis)
            work.delete(requireNotNull(revised.shiftOn(day)))
            assertTrue(reminders.upcoming(now, now).none { it.ref.kind == EntryKind.Shift })
        } finally {
            database.close()
        }
    }
}
