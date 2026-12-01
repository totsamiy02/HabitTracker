package com.yaroslav.habittracker.settings

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.calendar.DayPlan
import com.yaroslav.habittracker.habits.Habit
import com.yaroslav.habittracker.habits.HabitCompletion
import com.yaroslav.habittracker.habits.HabitDatabase
import com.yaroslav.habittracker.habits.HabitSnapshot
import com.yaroslav.habittracker.habits.MosaicTemplate
import com.yaroslav.habittracker.habits.mosaicLayout
import com.yaroslav.habittracker.planning.PlanSkip
import com.yaroslav.habittracker.planning.WORKDAYS
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.tasks.TaskProject
import com.yaroslav.habittracker.tasks.TaskReminder
import com.yaroslav.habittracker.tasks.TaskRepeat
import com.yaroslav.habittracker.tasks.TaskStep
import com.yaroslav.habittracker.work.ShiftReminder
import com.yaroslav.habittracker.timer.FocusSession
import com.yaroslav.habittracker.timer.SessionHabit
import com.yaroslav.habittracker.timer.TimerMoment
import com.yaroslav.habittracker.timer.TimerRepository
import com.yaroslav.habittracker.work.ShiftHours
import com.yaroslav.habittracker.work.ShiftTemplate
import com.yaroslav.habittracker.work.WorkCycle
import com.yaroslav.habittracker.work.WorkRepository
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreRepositoryTest {
    private val day = LocalDate.of(2026, 11, 26).toEpochDay()
    private val template = ShiftTemplate(1, "Ночная смена", true, ShiftHours(1_320, 360, 30), 40_000)
    private val shift = template.shift(day).copy(id = 2, actual = ShiftHours(1_320, 300, 30))
    private val snapshot = HabitSnapshot(
        habitats(),
        listOf(HabitCompletion(8, day)),
        listOf(FocusSession("focus", day, 1_800_000, null, 1_800_000, planId = 6)),
        listOf(SessionHabit("focus", 8)),
        listOf(DayPlan(6, "Учёба", day, 120, 8, 30, WORKDAYS, 5)),
        listOf(PlanSkip(6, day + 1)),
        listOf(ChecklistTask(4, "Собрать конспект", day + 2, true)),
        shifts = listOf(shift),
        templates = listOf(template),
    )

    @Test
    fun roundTripRestoresAllRecordsOnAnEmptyInstallation() = withDatabase { database ->
        val repository = RestoreRepository(database)
        val empty = repository.counts()
        assertFalse(empty.hasRecords)

        val backup = readBackup(snapshot.toBackupDocument().byteInputStream())
        assertEquals(BACKUP_FORMAT, backup.version)
        assertEquals(RestoreResult.Applied, repository.replace(backup.snapshot, empty))
        assertEquals(snapshot, database.habits().snapshot())
        assertEquals(1, database.habits().record(8)?.progress(day)?.completedDays)
    }

    @Test
    fun legacyCopyAndDamagedFilesAreHandledWithoutChangingExistingData() = withDatabase { database ->
        val repository = RestoreRepository(database)
        repository.replace(snapshot, repository.counts())
        val legacy = """
            {
              "formatVersion": 1,
              "mosaic": {"template":"growing_square","initialSide":4},
              "habits": [{"id":1,"name":"Прогулка","description":""}],
              "completions": [{"habitId":1,"date":"2026-11-26"}]
            }
        """.trimIndent()
        val decoded = readBackup(legacy.byteInputStream())
        assertEquals(1, decoded.version)
        assertEquals(127, decoded.snapshot.habits.single().weekdays)
        assertEquals(listOf(HabitCompletion(1, day)), decoded.snapshot.completions)
        assertThrows(UnsupportedBackup::class.java) {
            readBackup(legacy.replace("\"formatVersion\": 1", "\"formatVersion\": 99").byteInputStream())
        }
        assertThrows(InvalidBackup::class.java) {
            readBackup(legacy.replace("\"habitId\":1", "\"habitId\":2").byteInputStream())
        }
        assertEquals(snapshot, database.habits().snapshot())
        assertEquals(RestoreResult.Applied, repository.replace(decoded.snapshot, repository.counts()))
        assertEquals(decoded.snapshot, database.habits().snapshot())
    }

    @Test
    fun versionFourCopyRemainsReadableAndInvalidShiftCannotTouchExistingData() = withDatabase { database ->
        val repository = RestoreRepository(database)
        repository.replace(snapshot, repository.counts())
        val legacy = JSONObject(snapshot.toBackupDocument()).apply {
            put("formatVersion", 4)
            remove("shifts")
            remove("shiftTemplates")
        }
        val decoded = readBackup(legacy.toString().byteInputStream())
        assertEquals(4, decoded.version)
        assertEquals(snapshot.copy(shifts = emptyList(), templates = emptyList()), decoded.snapshot)

        val damaged = JSONObject(snapshot.toBackupDocument())
        damaged.getJSONArray("shifts").getJSONObject(0).getJSONObject("actual").put("breakMinutes", 1_439)
        assertThrows(InvalidBackup::class.java) { readBackup(damaged.toString().byteInputStream()) }
        assertEquals(snapshot, database.habits().snapshot())
    }

    @Test
    fun activeTimerAndWriteFailureLeaveTheDatabaseIntact() = withDatabase { database ->
        val repository = RestoreRepository(database)
        val empty = repository.counts()
        repository.replace(snapshot, empty)
        assertEquals(RestoreResult.Changed(snapshot.counts()), repository.replace(snapshot, empty))

        val timer = TimerRepository(database) { TimerMoment(1_000, 1_000, 1) }
        val active = timer.start(60_000, setOf(8))
        assertEquals(RestoreResult.RunningTimer, repository.replace(snapshot, snapshot.counts()))
        timer.finish(active.id, expiredOnly = false)

        try {
            repository.replace(snapshot.copy(links = listOf(SessionHabit("focus", 123))), snapshot.counts())
            throw AssertionError("Expected a foreign-key failure")
        } catch (_: SQLiteConstraintException) {
            assertEquals(snapshot, database.habits().snapshot())
        }
    }

    @Test
    fun cycleRoundTripRestoresRulesOverridesSkipsAndConfirmedHours() = withDatabase { database ->
        val repository = RestoreRepository(database)
        val work = WorkRepository(database)
        repository.replace(snapshot, repository.counts())

        val first = WorkCycle(day, 2, template.title, true, template.hours, template.hourlyKopecks)
        work.save(first, emptyList())
        work.save(first, emptyList())
        assertEquals(listOf(first), database.work().allCycles())

        val edited = requireNotNull(first.shiftOn(day + 1)).copy(
            day = day + 2, planned = ShiftHours(1_200, 360, 15),
        )
        val confirmed = requireNotNull(first.shiftOn(day + 4)).copy(actual = ShiftHours(1_310, 350, 20))
        work.save(edited)
        work.save(edited)
        work.save(confirmed)
        work.delete(requireNotNull(first.shiftOn(day + 5)))
        val revision = first.copy(startDay = day + 3, onDays = 5, title = "Дневная смена",
            night = false, hours = ShiftHours(480, 990, 30))
        work.save(revision, listOf(first))
        work.save(revision, listOf(first))

        val exported = database.habits().snapshot()
        assertEquals(3, exported.counts().shifts)
        assertEquals(2, exported.counts().cycles)
        assertEquals(1, exported.counts().shiftSkips)
        val document = exported.toBackupDocument()
        val decoded = readBackup(document.byteInputStream())
        assertEquals(exported, decoded.snapshot)

        val duplicate = JSONObject(document)
        val entries = duplicate.getJSONArray("shifts")
        val exception = entries.getJSONObject(1)
        entries.put(JSONObject(exception.toString()).put("id", 999))
        assertThrows(InvalidBackup::class.java) {
            readBackup(duplicate.toString().byteInputStream())
        }
        assertEquals(exported, database.habits().snapshot())

        repository.replace(snapshot, repository.counts())
        assertEquals(RestoreResult.Applied, repository.replace(decoded.snapshot, repository.counts()))
        assertEquals(exported, database.habits().snapshot())
        val restored = database.work().schedule().shifts(day, day + 6)
        assertEquals(listOf(day, day + 2, day + 3, day + 4, day + 6), restored.map { it.day })
        assertEquals(edited.planned, restored.single { it.day == day + 2 }.planned)
        assertEquals(confirmed.actual, restored.single { it.day == day + 4 }.actual)
        assertEquals(revision.title, restored.single { it.day == day + 3 }.title)
    }

    @Test
    fun versionFiveCopiesPreserveManualShiftsAndTemplates() = withDatabase { database ->
        val legacy = JSONObject(snapshot.toBackupDocument()).apply {
            put("formatVersion", 5)
            remove("workCycles")
            getJSONArray("shifts").getJSONObject(0).apply {
                remove("cycleDate")
                remove("cancelled")
            }
        }
        val decoded = readBackup(legacy.toString().byteInputStream())
        assertEquals(5, decoded.version)
        assertEquals(snapshot, decoded.snapshot)
        val repository = RestoreRepository(database)
        assertEquals(RestoreResult.Applied, repository.replace(decoded.snapshot, repository.counts()))
        assertEquals(snapshot, database.habits().snapshot())
    }

    @Test
    fun copyPreservesArchiveWeeklyGoalAndPriorityAndStillReadsVersionSix() = withDatabase { database ->
        val repository = RestoreRepository(database)
        val enriched = snapshot.copy(
            habits = snapshot.habits.map { it.copy(archived = true, weeklyGoal = 3) },
            tasks = snapshot.tasks.map { it.copy(priority = 1) },
        )
        val document = enriched.toBackupDocument()
        val decoded = readBackup(document.byteInputStream())
        assertEquals(BACKUP_FORMAT, decoded.version)
        assertEquals(1, decoded.snapshot.counts().archivedHabits)
        assertEquals(RestoreResult.Applied, repository.replace(decoded.snapshot, repository.counts()))
        assertEquals(enriched, database.habits().snapshot())

        val legacy = JSONObject(document).apply {
            put("formatVersion", 6)
            getJSONArray("habits").getJSONObject(0).apply {
                remove("archived")
                remove("weeklyGoal")
            }
            getJSONArray("tasks").getJSONObject(0).remove("priority")
        }
        assertEquals(snapshot, readBackup(legacy.toString().byteInputStream()).snapshot)

        val invalid = JSONObject(document)
        invalid.getJSONArray("habits").getJSONObject(0).put("weeklyGoal", 8)
        assertThrows(InvalidBackup::class.java) { readBackup(invalid.toString().byteInputStream()) }
        invalid.getJSONArray("habits").getJSONObject(0).put("weeklyGoal", 3)
        invalid.getJSONArray("tasks").getJSONObject(0).put("priority", 2)
        assertThrows(InvalidBackup::class.java) { readBackup(invalid.toString().byteInputStream()) }
        assertEquals(enriched, database.habits().snapshot())
    }

    @Test
    fun focusNotesAndPomodoroRoundsSurviveRestoreAndLegacyCopiesLoad() = withDatabase { database ->
        val repository = RestoreRepository(database)
        val enriched = snapshot.copy(sessions = snapshot.sessions.map { it.copy(note = "Строка 1\nСтрока 2", pomodoroRounds = 2) })
        val document = enriched.toBackupDocument()
        val decoded = readBackup(document.byteInputStream())
        assertEquals(BACKUP_FORMAT, decoded.version)
        assertEquals(RestoreResult.Applied, repository.replace(decoded.snapshot, repository.counts()))
        assertEquals(enriched, database.habits().snapshot())

        val legacy = JSONObject(document).apply {
            put("formatVersion", 7)
            getJSONArray("sessions").getJSONObject(0).apply {
                remove("note")
                remove("pomodoroRounds")
            }
        }
        assertEquals(snapshot, readBackup(legacy.toString().byteInputStream()).snapshot)
        val invalid = JSONObject(document)
        invalid.getJSONArray("sessions").getJSONObject(0).put("pomodoroRounds", 99)
        assertThrows(InvalidBackup::class.java) { readBackup(invalid.toString().byteInputStream()) }
        assertEquals(enriched, database.habits().snapshot())
    }

    @Test
    fun chosenMosaicAndTwoHundredMarksSurviveRestoreAndVersionEightUsesSquare() = withDatabase { database ->
        val repository = RestoreRepository(database)
        val marks = (day - 199..day).map { HabitCompletion(8, it) }
        val decorated = snapshot.copy(
            habits = snapshot.habits.map { it.copy(mosaicTemplate = MosaicTemplate.Heart.id) },
            completions = marks,
        )
        val document = decorated.toBackupDocument()
        val decoded = readBackup(document.byteInputStream())
        assertEquals(BACKUP_FORMAT, decoded.version)
        assertEquals(RestoreResult.Applied, repository.replace(decoded.snapshot, repository.counts()))
        assertEquals(decorated, database.habits().snapshot())
        val progress = checkNotNull(database.habits().record(8)).progress(day)
        assertEquals(200, progress.completedDays)
        assertEquals(243L, progress.mosaicLayout().capacity)

        val versionEight = JSONObject(document).apply {
            put("formatVersion", 8)
            getJSONArray("habits").getJSONObject(0).remove("mosaicTemplate")
        }
        val legacy = readBackup(versionEight.toString().byteInputStream())
        assertEquals(8, legacy.version)
        assertEquals(snapshot.copy(completions = marks), legacy.snapshot)
        assertEquals(RestoreResult.Applied, repository.replace(legacy.snapshot, repository.counts()))
        assertEquals(225L, checkNotNull(database.habits().record(8)).progress(day).mosaicLayout().capacity)

        val invalid = JSONObject(document)
        invalid.getJSONArray("habits").getJSONObject(0).put("mosaicTemplate", "unknown")
        assertThrows(InvalidBackup::class.java) { readBackup(invalid.toString().byteInputStream()) }
        assertEquals(legacy.snapshot, database.habits().snapshot())
    }

    @Test
    fun projectsStepsRepeatsAndAllReminderTypesRoundTrip() = withDatabase { database ->
        val repository = RestoreRepository(database)
        val saved = snapshot.tasks.single()
        val project = TaskProject(1, "Личное")
        val schedule = TaskRepeat(2, 1, 7)
        val settings = snapshot.copy(
            habits = snapshot.habits.map { it.copy(reminderMinute = 1_260) },
            tasks = listOf(
                saved.copy(plannedDay = day, completedDay = day, projectId = project.id,
                    repeat = schedule, reminder = TaskReminder(day, 1_200), nextId = 5, touched = true),
                saved.copy(id = 5, plannedDay = day + 7, deadlineDay = day + 9, done = false,
                    projectId = project.id, repeat = schedule, reminder = TaskReminder(day + 7, 1_200)),
            ),
            projects = listOf(project),
            steps = listOf(TaskStep(saved.id, 0, "Открыть файл", true), TaskStep(5, 0, "Открыть файл")),
            shiftReminders = listOf(ShiftReminder(false, shift.id, 30)),
        )
        val document = settings.toBackupDocument()
        val decoded = readBackup(document.byteInputStream())
        assertEquals(BACKUP_FORMAT, decoded.version)
        assertEquals(RestoreResult.Applied, repository.replace(decoded.snapshot, repository.counts()))
        assertEquals(settings, database.habits().snapshot())

        val oldFormat = JSONObject(snapshot.toBackupDocument()).apply {
            put("formatVersion", 9)
            remove("taskProjects")
            remove("taskSteps")
            remove("shiftReminders")
        }
        assertEquals(snapshot, readBackup(oldFormat.toString().byteInputStream()).snapshot)

        val bad = JSONObject(document)
        bad.getJSONArray("tasks").getJSONObject(0).put("projectId", 99)
        assertThrows(InvalidBackup::class.java) { readBackup(bad.toString().byteInputStream()) }
        assertEquals(settings, database.habits().snapshot())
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

    private fun habitats() = listOf(Habit(8, "Учёба", "Читать"))
}
