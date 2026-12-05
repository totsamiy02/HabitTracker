package com.yaroslav.habittracker.habits

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaroslav.habittracker.settings.InvalidBackup
import com.yaroslav.habittracker.settings.RestoreRepository
import com.yaroslav.habittracker.settings.RestoreResult
import com.yaroslav.habittracker.settings.readBackup
import com.yaroslav.habittracker.settings.toBackupDocument
import com.yaroslav.habittracker.tasks.ChecklistTask
import com.yaroslav.habittracker.timer.TimerMoment
import com.yaroslav.habittracker.timer.TimerRepository
import com.yaroslav.habittracker.today.DayFocusRepository
import com.yaroslav.habittracker.today.FocusDayType
import com.yaroslav.habittracker.today.FocusPreset
import com.yaroslav.habittracker.today.taskFocusRequest
import com.yaroslav.habittracker.work.ShiftHours
import com.yaroslav.habittracker.work.WorkShift
import java.time.LocalDate
import java.time.ZoneId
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
class DayFocusAndHabitsTest {
    private val date = LocalDate.of(2026, 12, 2)
    private val day = date.toEpochDay()

    @Test
    fun flexibleMarksRespectGoalsFallbackAndPauseWhilePreservingHistory() = withDatabase { db ->
        val dao = db.habits()
        val days = HabitDayRepository(db)
        val read = dao.insert(Habit(name = "Чтение", description = "", quantityGoal = QuantityGoal(10, "стр.", false)))
        val snacks = dao.insert(Habit(name = "Перекусы", description = "", quantityGoal = QuantityGoal(2, "шт.", true)))
        val training = dao.insert(Habit(name = "Тренировка", description = "",
            fallbackRule = FallbackRule("После смены нет сил", "5 минут разминки", false)))

        days.recordQuantity(read, day, 9, false)
        assertFalse(checkNotNull(dao.record(read)).progress(day).completedToday)
        days.recordQuantity(read, day, 10, false)
        days.recordQuantity(read, day, 11, false)
        assertEquals(1, checkNotNull(dao.record(read)).progress(day).completedDays)

        days.recordQuantity(snacks, day, 0, false)
        assertEquals(0, checkNotNull(dao.record(snacks)).progress(day).completedDays)
        days.recordQuantity(snacks, day, 0, true)
        assertEquals(1, checkNotNull(dao.record(snacks)).progress(day).completedDays)
        days.recordQuantity(snacks, day + 1, 3, true)
        val over = checkNotNull(dao.record(snacks)).progress(day + 1)
        assertFalse(over.completedToday)
        assertTrue(over.logToday?.limitConfirmed == true)
        assertEquals(1, over.completedDays)

        days.recordFallback(training, day, true)
        val old = checkNotNull(dao.find(training))
        assertEquals(0, checkNotNull(dao.record(training)).progress(day).completedDays)
        dao.update(old.copy(fallbackRule = old.fallbackRule?.copy(counts = true)))
        days.recordFallback(training, day + 1, true)
        dao.markSeveral(setOf(training), day + 1)
        val combined = checkNotNull(dao.record(training)).progress(day + 1)
        assertEquals(1, combined.completedDays)
        assertFalse(combined.logs.single { it.day == day }.fallbackMet)
        assertEquals("5 минут разминки", combined.logToday?.fallback)

        days.savePause(HabitPause(read, day + 1, day + 21), day, null)
        assertTrue(checkNotNull(dao.record(read)).progress(day + 21).pauseToday != null)
        assertNull(checkNotNull(dao.record(read)).progress(day + 22).pauseToday)
        assertTrue(runCatching { days.recordQuantity(read, day + 2, 20, false) }.isFailure)
        days.cancelPause(read, day + 1, day + 4)
        assertEquals(HabitPause(read, day + 1, day + 3), dao.pauses(read).single())
        assertNull(checkNotNull(dao.record(read)).progress(day + 4).pauseToday)
        assertEquals(1, checkNotNull(dao.record(read)).progress(day + 4).completedDays)
    }

    @Test
    fun pastMarksRespectDatesAndSurviveBackupAndRestore() = withDatabase { db ->
        val dao = db.habits()
        val days = HabitDayRepository(db)
        val id = dao.insert(Habit(name = "Зарядка", description = "",
            fallbackRule = FallbackRule("Не успеваю", "Разминка", true)))
        val quantity = dao.insert(Habit(name = "Чтение", description = "", quantityGoal = QuantityGoal(10, "стр.", false)))
        days.savePause(HabitPause(id, day - 4, day - 4), day - 5, null)
        days.recordFallback(id, day - 3, true)
        days.recordQuantity(quantity, day - 2, 10, false)

        assertTrue(days.markPast(id, day - 1, day))
        assertTrue(days.markPast(id, day - 2, day))
        assertFalse(days.markPast(id, day - 1, day))
        assertFalse(days.markPast(id, day - 3, day))
        assertTrue(runCatching { days.markPast(id, day - 4, day) }.isFailure)
        assertTrue(runCatching { days.markPast(id, day, day) }.isFailure)
        assertTrue(runCatching { days.markPast(id, day + 1, day) }.isFailure)
        assertTrue(runCatching { days.markPast(quantity, day - 1, day) }.isFailure)

        val record = checkNotNull(dao.observeRecord(id).first())
        assertFalse(record.progress(day).completedToday)
        assertEquals(3, record.progress(day).completedDays)
        assertEquals(listOf(day - 1, day - 2), record.progress(day).marks)
        assertTrue(record.progress(day - 1).completedToday)
        assertTrue(record.progress(day - 3).completedToday)

        dao.setArchived(id, true)
        assertTrue(runCatching { days.markPast(id, day - 5, day) }.isFailure)
        val snapshot = dao.snapshot()
        val restored = readBackup(snapshot.toBackupDocument().byteInputStream()).snapshot
        val restore = RestoreRepository(db)
        assertEquals(RestoreResult.Applied, restore.replace(restored, restore.counts()))
        assertEquals(snapshot, dao.snapshot())
    }

    @Test
    fun missedDaysOccupyTheirCellsAndCanBeRemovedWithoutMovingNeighbors() = withDatabase { db ->
        val dao = db.habits()
        val days = HabitDayRepository(db)
        val habit = dao.insert(Habit(name = "Прогулка", description = ""))
        val pattern = MosaicTemplate.Square
        assertTrue(days.markPast(habit, day - 1, day))

        days.editMosaicCell(habit, day, pattern, 12, displayedDay = null, missed = true)
        val missed = checkNotNull(dao.record(habit)).progress(day)
        assertTrue(missed.missedToday)
        assertEquals(1, missed.completedDays)
        assertEquals(MosaicDay(day, 2, true), missed.mosaicLayout().markAt(12))

        days.editMosaicCell(habit, day, pattern, 13, displayedDay = null, missed = false)
        assertEquals(1, checkNotNull(dao.record(habit)).progress(day).completedDays)

        days.setMissed(habit, day - 2, day, true)
        assertTrue(checkNotNull(dao.record(habit)).progress(day - 2).missedToday)
        assertFalse(checkNotNull(dao.record(habit)).progress(day).weekCompletedDays.contains(day - 2))

        val snapshot = dao.snapshot()
        val restored = readBackup(snapshot.toBackupDocument().byteInputStream()).snapshot
        val restore = RestoreRepository(db)
        assertEquals(RestoreResult.Applied, restore.replace(restored, restore.counts()))
        assertEquals(snapshot, dao.snapshot())
        assertEquals(day, checkNotNull(dao.record(habit)).progress(day).mosaicLayout().markAt(12)?.day)

        days.editMosaicCell(habit, day, pattern, 12, displayedDay = day, missed = true)
        val cleared = checkNotNull(dao.record(habit)).progress(day)
        assertFalse(cleared.missedToday)
        assertFalse(cleared.mosaicLayout().isOccupied(12))
        assertEquals(day - 1, cleared.mosaicLayout().markAt(1)?.day)

        days.editMosaicCell(habit, day, pattern, 14, displayedDay = null, missed = false)
        val filled = checkNotNull(dao.record(habit)).progress(day)
        assertTrue(filled.completedToday)
        assertEquals(2, filled.completedDays)
        assertEquals(day, filled.mosaicLayout().markAt(14)?.day)
        days.editMosaicCell(habit, day, pattern, 1, displayedDay = day - 1, missed = false)
        val afterUndo = checkNotNull(dao.record(habit)).progress(day)
        assertEquals(1, afterUndo.completedDays)
        assertFalse(afterUndo.mosaicLayout().isOccupied(1))
        assertEquals(day, afterUndo.mosaicLayout().markAt(14)?.day)
    }

    @Test
    fun arbitraryCellPlacementUsesOneDayAndRetainsPositionAcrossPatternsAndGrowth() = withDatabase { db ->
        val dao = db.habits()
        val days = HabitDayRepository(db)
        val id = dao.insert(Habit(name = "Мозаика", description = "", mosaicTemplate = MosaicTemplate.Heart.id))

        days.placeCell(id, day, MosaicTemplate.Heart, null, 25)
        assertTrue(runCatching { days.placeCell(id, day, MosaicTemplate.Heart, null, 24) }.isFailure)
        assertEquals(1, checkNotNull(dao.record(id)).progress(day).completedDays)
        days.placeCell(id, day, MosaicTemplate.Heart, 25, 16)
        for (offset in 1L..199L) dao.markSeveral(setOf(id), day + offset)
        val progress = checkNotNull(dao.record(id)).progress(day + 199)
        assertEquals(200, progress.completedDays)
        val layout = progress.mosaicLayout()
        assertEquals(243L, layout.capacity)
        assertEquals(1L, layout.earningAt(16))
        val filled = (1L..layout.capacity).count { layout.earningAt(it) <= progress.completedDays }
        assertEquals(200, filled)
        assertEquals(16L, layout.cellFor(1))
        assertEquals(1L, progress.mosaicLayout(MosaicTemplate.Square).cellFor(1))
        dao.setMosaicTemplate(id, MosaicTemplate.Square.id)
        dao.setMosaicTemplate(id, MosaicTemplate.Heart.id)
        assertEquals(16L, checkNotNull(dao.record(id)).progress(day + 199).mosaicLayout().cellFor(1))
    }

    @Test
    fun focusPlansSaveOnceAndProductBackupRestoresAllNewRecords() = withDatabase { db ->
        val dao = db.habits()
        val habit = dao.insert(Habit(name = "Чтение", description = "", quantityGoal = QuantityGoal(10, "стр.", false)))
        val simpler = dao.insert(Habit(name = "Зарядка", description = ""))
        val taskDao = db.tasks()
        val ids = (1..4).map { taskDao.insert(ChecklistTask(title = "Задача " + it)) }
        val focus = DayFocusRepository(db)
        db.work().insertShift(WorkShift(day = day - 1, title = "Ночная", night = true, planned = ShiftHours(1200, 480, 60)))
        assertEquals(FocusDayType.AfterNight, focus.observe(day).first().type)
        assertEquals(15, focus.observe(day).first().preset.workMinutes)
        assertEquals(FocusDayType.Off, focus.observe(day + 2).first().type)
        assertTrue(runCatching { focus.savePins(day, ids) }.isFailure)
        focus.savePins(day, ids.take(3))
        assertEquals(ids.take(3), focus.observe(day).first().pinnedIds)
        focus.saveTemplates(listOf(FocusPreset(FocusDayType.Off.key, 2, 40)))
        val planId = focus.schedule(ids.first(), day + 2, 660)
        assertEquals(planId, focus.schedule(ids.first(), day + 2, 660))
        val plan = checkNotNull(db.calendar().find(planId))
        assertEquals(40, plan.durationMinutes)

        var time = TimerMoment(date.plusDays(2).atTime(11, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), 500, 1)
        val timers = TimerRepository(db) { time }
        val request = taskFocusRequest(plan.title, checkNotNull(plan.durationMinutes), plan.id)
        val running = timers.start(request.limitMillis, request.habitIds, request.planId, request.pomodoro, request.taskTitle)
        time = time.copy(wallMillis = time.wallMillis + 60_000, elapsedMillis = time.elapsedMillis + 60_000)
        assertEquals(plan.title, timers.finish(running.id, expiredOnly = false)?.taskTitle)
        HabitDayRepository(db).apply {
            recordQuantity(habit, day, 10, false)
            savePause(HabitPause(habit, day + 3, day + 14), day, null)
            placeCell(simpler, day, MosaicTemplate.Square, null, 12)
        }
        val snapshot = dao.snapshot()
        val exported = snapshot.toBackupDocument()
        assertEquals(snapshot, readBackup(exported.byteInputStream()).snapshot)

        val oldDocument = JSONObject(exported).put("formatVersion", 10)
        val old = readBackup(oldDocument.toString().byteInputStream()).snapshot
        assertTrue(old.focusPins.isEmpty() && old.habitLogs.isEmpty())
        assertEquals(snapshot.completions, old.completions)

        val invalid = JSONObject(exported).apply {
            getJSONArray("habits").getJSONObject(0).put("mosaicOrder", "square:2=3")
        }
        assertThrows(InvalidBackup::class.java) { readBackup(invalid.toString().byteInputStream()) }
        assertEquals(snapshot, dao.snapshot())

        val restore = RestoreRepository(db)
        assertEquals(RestoreResult.Applied, restore.replace(old, restore.counts()))
        assertEquals(old, dao.snapshot())
        assertEquals(RestoreResult.Applied, restore.replace(readBackup(exported.byteInputStream()).snapshot, restore.counts()))
        assertEquals(snapshot, dao.snapshot())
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
