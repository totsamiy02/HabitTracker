package com.yaroslav.habittracker.habits

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.work.ShiftHours
import com.yaroslav.habittracker.work.ShiftTemplate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarMigrationTest {
    @Test
    fun versionTwoMarksSessionsAndActiveTimerSurviveCalendarMigration() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "calendar-migration-${UUID.randomUUID()}.db"
        val schema = readSchema(2)
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                old.setForeignKeyConstraintsEnabled(true)
                createSchema(old, schema, 2)
                old.execSQL("INSERT INTO habits (id, name, description, targetMinutes) VALUES (9, 'Учёба', '', 2)")
                old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, 14000)")
                old.execSQL(
                    """
                    INSERT INTO focus_sessions (id, day, durationMillis, startedAtMillis, endedAtMillis)
                    VALUES ('previous-session', 15000, 120000, 100000, 220000)
                    """.trimIndent(),
                )
                old.execSQL("INSERT INTO session_habits (sessionId, habitId) VALUES ('previous-session', 9)")
                old.execSQL(
                    """
                    INSERT INTO active_timer (
                        slot, id, limitMillis, selectedHabitIds, startedAtMillis, zoneId,
                        accumulatedMillis, runningSinceWall, bootCount
                    ) VALUES (1, 'previous-timer', 60000, '9', 220000, 'UTC', 15000, 235000, 1)
                    """.trimIndent(),
                )
            }

            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val snapshot = database.habits().snapshot()
                assertEquals("Учёба", snapshot.habits.single().name)
                assertEquals(14_000L, snapshot.completions.single().day)
                assertEquals("previous-session", snapshot.sessions.single().id)
                assertEquals(9L, snapshot.links.single().habitId)
                assertNull(snapshot.sessions.single().planId)
                assertTrue(snapshot.plans.isEmpty())

                val draft = checkNotNull(database.timer().active())
                assertEquals("previous-timer", draft.id)
                assertEquals(15_000L, draft.accumulatedMillis)
                assertEquals(listOf(9L), draft.habitIds)
                assertNull(draft.planId)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun existingPlanSurvivesVersionFourWithNoRepeatOrReminder() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "planning-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(3), 3)
                old.execSQL("INSERT INTO day_plans (id, title, day, minuteOfDay) VALUES (7, 'Учёба', 20000, 540)")
                old.execSQL(
                    """
                    INSERT INTO focus_sessions (id, day, durationMillis, endedAtMillis, planId)
                    VALUES ('linked', 20000, 60000, 60000, 7)
                    """.trimIndent(),
                )
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val snapshot = database.habits().snapshot()
                val plan = snapshot.plans.single()
                assertEquals(7L, plan.id)
                assertEquals(540, plan.minuteOfDay)
                assertEquals(0, plan.repeatMask)
                assertNull(plan.durationMinutes)
                assertNull(plan.reminderMinutes)
                assertEquals(7L, snapshot.sessions.single().planId)
                assertTrue(snapshot.tasks.isEmpty())
                assertTrue(snapshot.skips.isEmpty())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionFourDataSurvivesWorkScheduleMigration() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "work-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(4), 4)
                old.execSQL("INSERT INTO habits (id, name, description) VALUES (9, 'Учёба', '')")
                old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, 20000)")
                old.execSQL("INSERT INTO day_plans (id, title, day, minuteOfDay) VALUES (7, 'Конспект', 20000, 540)")
                old.execSQL("INSERT INTO tasks (id, title, deadlineDay, done) VALUES (3, 'Задача', 20000, 1)")
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val before = database.habits().snapshot()
                assertEquals("Учёба", before.habits.single().name)
                assertEquals(20_000L, before.completions.single().day)
                assertEquals("Конспект", before.plans.single().title)
                assertTrue(before.tasks.single().done)
                assertTrue(before.shifts.isEmpty())
                assertTrue(before.templates.isEmpty())

                val template = ShiftTemplate(title = "Дневная", night = false, hours = ShiftHours(540, 1_080, 30))
                val templateId = database.work().insertTemplate(template)
                val shift = template.shift(20_000)
                val shiftId = database.work().insertShift(shift)
                assertEquals(1, database.work().updateTemplate(template.copy(id = templateId, title = "Новая")))
                assertEquals(
                    before.copy(shifts = listOf(shift.copy(id = shiftId)), templates = listOf(template.copy(id = templateId, title = "Новая"))),
                    database.habits().snapshot(),
                )
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionFiveShiftsAndTemplatesSurviveCycleMigration() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "cycle-migration-${UUID.randomUUID()}.db"
        val template = ShiftTemplate(4, "Ночная", true, ShiftHours(1320, 360, 30), 40_000)
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(5), 5)
                old.execSQL(
                    """
                    INSERT INTO shift_templates (id, title, night, hourlyKopecks, startMinute, endMinute, breakMinutes)
                    VALUES (4, 'Ночная', 1, 40000, 1320, 360, 30)
                    """.trimIndent(),
                )
                old.execSQL(
                    """
                    INSERT INTO work_shifts (id, day, title, night, hourlyKopecks, startMinute, endMinute,
                        breakMinutes, actual_startMinute, actual_endMinute, actual_breakMinutes)
                    VALUES (3, 20000, 'Ночная', 1, 40000, 1320, 360, 30, 1300, 350, 20)
                    """.trimIndent(),
                )
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val snapshot = database.habits().snapshot()
                val shift = snapshot.shifts.single()
                assertEquals(template.shift(20_000).copy(id = 3, actual = ShiftHours(1300, 350, 20)), shift)
                assertNull(shift.cycleDay)
                assertFalse(shift.cancelled)
                assertEquals(listOf(template), snapshot.templates)
                assertTrue(snapshot.cycles.isEmpty())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionSixTasksAndHabitsKeepTheirDataAndGetSafeDefaults() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "habits-tasks-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(6), 6)
                old.execSQL("INSERT INTO habits (id, name, description) VALUES (9, 'Чтение', 'Вечером')")
                old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, 20000)")
                old.execSQL("INSERT INTO tasks (id, title, deadlineDay, done) VALUES (3, 'Посылка', 20000, 1)")
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val snapshot = database.habits().snapshot()
                val habit = snapshot.habits.single()
                val task = snapshot.tasks.single()
                assertEquals("Вечером", habit.description)
                assertFalse(habit.archived)
                assertNull(habit.weeklyGoal)
                assertEquals(listOf(HabitCompletion(9, 20_000)), snapshot.completions)
                assertEquals("Посылка", task.title)
                assertEquals(20_000L, task.deadlineDay)
                assertTrue(task.done)
                assertEquals(0, task.priority)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionSevenTimerAndSessionSurviveFocusUpgrade() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "focus-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(7), 7)
                old.execSQL(
                    "INSERT INTO focus_sessions (id, day, durationMillis, endedAtMillis) VALUES ('legacy', 20000, 33000, 55000)",
                )
                old.execSQL(
                    """
                    INSERT INTO active_timer (slot, id, selectedHabitIds, startedAtMillis, zoneId,
                        accumulatedMillis, runningSinceWall, bootCount)
                    VALUES (1, 'previous-active', '', 55000, 'UTC', 1000, 56000, 1)
                    """.trimIndent(),
                )
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val active = checkNotNull(database.timer().active())
                assertEquals("previous-active", active.id)
                assertEquals(1_000L, active.accumulatedMillis)
                assertNull(active.pomodoro)
                val session = checkNotNull(database.timer().session("legacy"))
                assertEquals(33_000L, session.durationMillis)
                assertNull(session.note)
                assertNull(session.pomodoroRounds)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionEightHabitsKeepAllMarksAndCanChangeMosaics() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "mosaic-migration-${UUID.randomUUID()}.db"
        val firstDay = 20_000L
        val lastDay = firstDay + 199
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(8), 8)
                old.execSQL("INSERT INTO habits (id, name, description, weeklyGoal) VALUES (9, 'Reading', '', 3)")
                for (day in firstDay..lastDay) {
                    old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, ?)", arrayOf(day))
                }
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val dao = database.habits()
                val original = checkNotNull(dao.record(9))
                assertEquals(MosaicTemplate.Square.id, original.habit.mosaicTemplate)
                assertEquals(200, original.progress(lastDay).completedDays)
                assertEquals(3, original.habit.weeklyGoal)

                assertEquals(1, dao.setMosaicTemplate(9, MosaicTemplate.Heart.id))
                assertEquals(1, dao.setArchived(9, true))
                assertEquals(0, dao.setMosaicTemplate(9, MosaicTemplate.Fir.id))
                assertEquals(1, dao.setArchived(9, false))
                val changed = checkNotNull(dao.record(9))
                assertEquals(MosaicTemplate.Heart.id, changed.habit.mosaicTemplate)
                assertEquals(original.marks, changed.marks)
                assertEquals(243L, changed.progress(lastDay).mosaicLayout().capacity)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionNineKeepsHabitsAndPreviousTaskStatus() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "tasks-reminders-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(9), 9)
                old.execSQL("INSERT INTO habits (id, name, description, mosaicTemplate) VALUES (9, 'Reading', '', 'heart')")
                old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, 20000)")
                old.execSQL("INSERT INTO tasks (id, title, deadlineDay, done, priority) VALUES (2, 'Done', 20001, 1, 1)")
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val task = checkNotNull(database.tasks().find(2))
                assertEquals(20_001L, task.deadlineDay)
                assertEquals(true, task.done)
                assertEquals(1, task.priority)
                assertNull(task.completedDay)
                assertNull(task.reminder)
                val habit = checkNotNull(database.habits().record(9))
                assertEquals("heart", habit.habit.mosaicTemplate)
                assertEquals(1, habit.progress(20_000).completedDays)
                assertNull(habit.habit.reminderMinute)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionTenPreservesHabitMosaicAndRemindersWithNewDefaults() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "flex-habit-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(10), 10)
                old.execSQL("INSERT INTO habits (id, name, description, mosaicTemplate, reminderMinute) VALUES (9, 'Reading', '', 'heart', 720)")
                old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, 20000)")
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val snapshot = database.habits().snapshot()
                val habit = snapshot.habits.single()
                assertEquals("heart", habit.mosaicTemplate)
                assertEquals(720, habit.reminderMinute)
                assertEquals("", habit.mosaicOrder)
                assertNull(habit.quantityGoal)
                assertNull(habit.fallbackRule)
                assertEquals(20_000L, snapshot.completions.single().day)
                assertTrue(snapshot.habitLogs.isEmpty() && snapshot.focusPins.isEmpty())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionElevenPreservesDateOfTaskAndAnchorsOldWeeklyGoal() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "week-review-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(11), 11)
                old.execSQL("INSERT INTO habits (id, name, description, weeklyGoal) VALUES (9, 'Reading', '', 3)")
                old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, 20000)")
                old.execSQL("INSERT INTO tasks (id, title, done, completedDay) VALUES (2, 'Done', 1, 20001)")
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val snapshot = database.habits().snapshot()
                assertEquals(3, snapshot.goalChanges.single().target)
                assertEquals(java.time.LocalDate.now().weekStart().toEpochDay(), snapshot.goalChanges.single().startDay)
                assertEquals(20_001L, snapshot.tasks.single().completedDay)
                assertEquals(20_000L, snapshot.completions.single().day)
                assertTrue(snapshot.journalEntries.isEmpty())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test
    fun versionTwelveKeepsFlexibleLogsAndExistingMosaicOrder() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "mosaic-day-migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                createSchema(old, readSchema(12), 12)
                old.execSQL("INSERT INTO habits (id, name, description, mosaicOrder) VALUES (9, 'Reading', '', 'growing_square:1=12,12=1')")
                old.execSQL("INSERT INTO habit_completions (habitId, day) VALUES (9, 20000)")
                old.execSQL("INSERT INTO habit_day_logs (habitId, day, quantity, quantityUnit, quantityMet, limitConfirmed, fallbackMet) VALUES (9, 20001, 7, 'pages', 0, 0, 0)")
            }
            val database = Room.databaseBuilder(context, HabitDatabase::class.java, name).build()
            try {
                val progress = checkNotNull(database.habits().record(9)).progress(20_001)
                assertEquals(7, progress.logToday?.quantity)
                assertEquals(false, progress.missedToday)
                assertEquals(20_000L, progress.mosaicLayout().markAt(12)?.day)
                assertEquals(1, progress.completedDays)
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }

    private fun readSchema(version: Int): JSONObject {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val schemaPath = "com.yaroslav.habittracker.habits.HabitDatabase/$version.json"
        return assets.open(schemaPath).bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("database")
        }
    }

    private fun createSchema(database: SQLiteDatabase, schema: JSONObject, version: Int) {
        val entities = schema.getJSONArray("entities")
        for (index in 0 until entities.length()) {
            val entity = entities.getJSONObject(index)
            val name = entity.getString("tableName")
            database.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", name))
            val indices = entity.optJSONArray("indices") ?: JSONArray()
            for (position in 0 until indices.length()) {
                val sql = indices.getJSONObject(position).getString("createSql")
                database.execSQL(sql.replace("\${TABLE_NAME}", name))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (index in 0 until setup.length()) database.execSQL(setup.getString(index))
        database.version = version
    }
}
